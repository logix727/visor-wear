package com.logix727.visorwear.phone

import android.content.Context
import com.macedonga.visor.kit.Visor
import com.macedonga.visor.kit.protocol.Scope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import java.util.concurrent.atomic.AtomicBoolean

/**
 * "Find my glasses" ring. Speaks straight away; meanwhile turns every writable volume setting on the
 * glasses to max and leaves it there (full volume always). The settings round trip runs once per
 * connection, not on every ring. A second tap while ringing is ignored instead of queueing more speech.
 */
internal object LoudRing {
    private const val PHRASE = "Beep beep! Here! Beep beep! Here!"
    private val busy = AtomicBoolean(false)
    @Volatile private var maxedFor: Visor? = null

    /** False when a ring is already playing. */
    suspend fun ring(context: Context, visor: Visor, held: Set<Scope>): Boolean {
        if (!busy.compareAndSet(false, true)) return false
        try {
            coroutineScope {
                if (Scope.SETTINGS in held && maxedFor !== visor) launch { maxVolume(context, visor) }
                // A notification chime plays at once; speech on the glasses takes a few seconds to start.
                if (Scope.NOTIFY in held) launch {
                    repeat(4) { i ->
                        runCatching { visor.notify.post("visorwear-ring-$i", "Find my glasses", "Here!") }
                            .onFailure { if (i == 0) EventLog.add(context, "Ring chime failed: ${it.message}") }
                        delay(1_500)
                    }
                    repeat(4) { i -> runCatching { visor.notify.remove("visorwear-ring-$i") } }
                }
                repeat(3) {
                    withTimeout(10_000L) { visor.voice.speak(PHRASE) }
                    delay(300)
                }
            }
        } finally {
            busy.set(false)
        }
        return true
    }

    private suspend fun maxVolume(context: Context, visor: Visor) {
        runCatching {
            var raised = 0
            withTimeout(5_000L) { visor.settings.list() }
                .filter { it.writable && it.key.contains("volume", ignoreCase = true) && it.range?.max != null }
                .forEach { s ->
                    val max = s.range!!.max!!.toInt()
                    if (s.value?.toDoubleOrNull()?.toInt() != max) {
                        runCatching { visor.settings.set(s.key, max) }.onSuccess { raised++ }
                    }
                }
            maxedFor = visor
            if (raised > 0) EventLog.add(context, "Glasses volume set to max ($raised setting(s))")
        }.onFailure { EventLog.add(context, "Ring: couldn't raise volume (${it.javaClass.simpleName})") }
    }
}
