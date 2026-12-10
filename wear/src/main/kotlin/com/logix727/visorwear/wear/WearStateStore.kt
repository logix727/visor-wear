package com.logix727.visorwear.wear

import android.content.ComponentName
import android.content.Context
import androidx.wear.tiles.TileService
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import com.logix727.visorwear.shared.GlassesSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

internal object WearStateStore {
    private const val PREFS = "visor_wear_state"
    private const val KEY_JSON = "snapshot_json"

    private val _state = MutableStateFlow(GlassesSnapshot())
    val state: StateFlow<GlassesSnapshot> = _state.asStateFlow()

    fun load(context: Context): GlassesSnapshot {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_JSON, null)
        val snap = if (raw.isNullOrBlank()) GlassesSnapshot() else GlassesSnapshot.fromJson(raw)
        _state.value = snap
        return snap
    }

    fun save(context: Context, snapshot: GlassesSnapshot) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_JSON, snapshot.toJson())
            .apply()
        _state.value = snapshot
        runCatching { WearOngoing.update(context, snapshot) }
        requestSurfacesUpdate(context)
    }

    fun requestSurfacesUpdate(context: Context) {
        runCatching {
            TileService.getUpdater(context).requestUpdate(VisorTileService::class.java)
            TileService.getUpdater(context).requestUpdate(FindTileService::class.java)
        }
        listOf(
            GlassesBatteryComplicationService::class.java,
            CaseBatteryComplicationService::class.java,
            GlassesStatusComplicationService::class.java,
        ).forEach { cls ->
            runCatching {
                ComplicationDataSourceUpdateRequester.create(context, ComponentName(context, cls)).requestUpdateAll()
            }
        }
    }
}
