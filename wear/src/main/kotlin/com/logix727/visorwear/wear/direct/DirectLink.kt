package com.logix727.visorwear.wear.direct

import android.content.Context
import com.logix727.visorwear.shared.GlassesIdentity
import com.logix727.visorwear.shared.GlassesSnapshot
import com.logix727.visorwear.wear.EventLog
import com.logix727.visorwear.wear.WearStateStore
import com.macedonga.visor.core.connection.CAMERA_VIDEO_STARTED
import com.macedonga.visor.core.connection.GlassesConnection
import com.macedonga.visor.core.connection.GlassesState
import com.macedonga.visor.core.connection.RealSessionHostFactory
import com.macedonga.visor.core.connection.Shutter
import com.macedonga.visor.core.identity.IdentityBundle
import com.macedonga.visor.core.identity.IdentityStore
import com.macedonga.visor.core.identity.KeystoreSealer
import com.macedonga.visor.core.session.LinkState
import com.macedonga.visor.core.transport.LeKeeper
import java.io.File
import java.time.Instant
import java.util.Base64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * The watch's own session with the glasses, built on Visor's connection stack (AGPL-3.0).
 * Needs the owner identity, which the phone sends only when the user turns on "Let the watch
 * connect directly". Only one host may hold the glasses, so this runs only while the phone is gone
 * (Auto) or when the user picks "Watch only".
 */
internal object DirectLink {
    private const val SEALER_ALIAS = "visorwear.identity"

    private var scope: CoroutineScope? = null
    private var connection: GlassesConnection? = null
    private var stateJob: Job? = null

    private val _active = MutableStateFlow(false)
    val active: StateFlow<Boolean> = _active.asStateFlow()

    private fun store(context: Context) =
        IdentityStore(File(context.filesDir, IdentityStore.DIRECTORY), KeystoreSealer(SEALER_ALIAS))

    fun hasIdentity(context: Context): Boolean = runCatching { store(context).chosen() != null }.getOrDefault(false)

    /** Stores the owner identity sealed with the watch's Android Keystore. */
    fun importIdentity(context: Context, id: GlassesIdentity) {
        require(id.serial.isNotBlank() && id.glassesAddress.isNotBlank() && id.privateKeyPemB64.isNotBlank()) {
            "Identity is incomplete"
        }
        val bundle = IdentityBundle(
            privateKeyPem = Base64.getDecoder().decode(id.privateKeyPemB64),
            glassesAddress = id.glassesAddress,
            serial = id.serial,
            createdAt = Instant.now().toString(),
            provenance = id.provenance.ifBlank { "change-owner" },
            state = id.state.ifBlank { "verified" },
            devicePublicKey = id.devicePublicKeyB64?.let { runCatching { Base64.getDecoder().decode(it) }.getOrNull() },
        )
        store(context).importAll(listOf(bundle), current = bundle.serial)
        EventLog.add(context, "Direct link: identity stored for ${id.serial.takeLast(4)}")
    }

    fun forgetIdentity(context: Context) {
        val s = store(context)
        runCatching { s.all().forEach { s.remove(it.serial) } }
        EventLog.add(context, "Direct link: identity removed")
    }

    @Synchronized
    fun start(context: Context) {
        if (connection != null) return
        val app = context.applicationContext
        if (!hasIdentity(app)) {
            EventLog.add(app, "Direct link: no identity — turn it on from the phone")
            return
        }
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val c = GlassesConnection(store(app), RealSessionHostFactory(WatchTransportFactory(app, LeKeeper(app))))
        scope = s
        connection = c
        _active.value = true
        c.start(s)
        EventLog.add(app, "Direct link: connecting")
        stateJob = s.launch {
            c.state.collect { st -> publish(app, st) }
        }
    }

    @Synchronized
    fun stop(context: Context) {
        val c = connection ?: return
        val s = scope
        connection = null
        scope = null
        stateJob = null
        _active.value = false
        CoroutineScope(Dispatchers.Default).launch {
            runCatching { c.stop() }
            s?.cancel()
        }
        EventLog.add(context, "Direct link: released glasses")
    }

    val ready: Boolean get() = connection?.state?.value?.link == LinkState.READY

    suspend fun photo(): Boolean = connection?.let { Shutter(it).photo() } ?: false

    suspend fun toggleVideo(): Boolean = connection?.let { Shutter(it).toggle() } ?: false

    private var lightJob: kotlinx.coroutines.Job? = null

    /** Glasses LED as a light: a short clip, off on the next tap or after 30 s. */
    suspend fun toggleLight(context: Context): Boolean {
        val c = connection ?: return false
        val recording = c.state.value.device?.camera == CAMERA_VIDEO_STARTED
        if (lightJob?.isActive == true || recording) {
            lightJob?.cancel()
            lightJob = null
            val ok = !recording || Shutter(c).toggle()
            WearStateStore.save(context, WearStateStore.state.value.copy(glassesLightOn = false, lastStatusMessage = "Glasses light off"))
            return ok
        }
        if (!Shutter(c).toggle()) return false
        WearStateStore.save(context, WearStateStore.state.value.copy(glassesLightOn = true, lastStatusMessage = "Glasses light on (30 s)"))
        lightJob = scope?.launch {
            kotlinx.coroutines.delay(30_000L)
            if (c.state.value.device?.camera == CAMERA_VIDEO_STARTED) Shutter(c).toggle()
            WearStateStore.save(context, WearStateStore.state.value.copy(glassesLightOn = false, lastStatusMessage = "Glasses light off"))
        }
        return true
    }

    private fun publish(context: Context, st: GlassesState) {
        val d = st.device
        val prev = WearStateStore.state.value
        val case = d?.case?.takeIf { it.known && it.present && it.scale > 0 }
        val snap = prev.copy(
            route = "direct",
            link = when (st.link) {
                LinkState.READY -> "connected"
                LinkState.CONNECTING, LinkState.LINK_SETUP, LinkState.TRUST -> "connecting"
                else -> "disconnected"
            },
            battery = d?.battery?.percent?.toInt() ?: prev.battery,
            charging = d?.battery?.charging ?: prev.charging,
            caseBattery = case?.let { (it.level * 100L / it.scale).toInt() } ?: prev.caseBattery,
            worn = d?.worn ?: prev.worn,
            recording = d?.camera == CAMERA_VIDEO_STARTED,
            throttling = d?.thermal?.throttling ?: prev.throttling,
            storageFreeMb = d?.storage?.freeMb ?: prev.storageFreeMb,
            storageTotalMb = d?.storage?.totalMb ?: prev.storageTotalMb,
            lastStatusMessage = if (st.link == LinkState.READY) "Connected directly" else st.reason.ifBlank { "Connecting directly…" },
            updatedAtMs = System.currentTimeMillis(),
        )
        WearStateStore.save(context, snap)
    }
}
