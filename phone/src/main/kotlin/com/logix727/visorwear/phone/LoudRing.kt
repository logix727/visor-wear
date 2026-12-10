package com.logix727.visorwear.phone

import android.content.Context
import com.macedonga.visor.kit.Visor
import com.macedonga.visor.kit.protocol.Scope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout

/**
 * "Find my glasses" ring: temporarily turns every writable volume setting on the glasses to its
 * maximum, speaks a short, sharp phrase a few times (short high syllables carry best), then
 * restores the wearer's volume. Without the Settings scope it still rings at current volume.
 */
internal object LoudRing {
    private const val PHRASE = "Beep beep! Here! Beep beep! Here!"

    suspend fun ring(context: Context, visor: Visor, held: Set<Scope>) {
        val restore = mutableListOf<Pair<String, String>>()
        if (Scope.SETTINGS in held) {
            runCatching {
                withTimeout(5_000L) { visor.settings.list() }
                    .filter { it.writable && it.key.contains("volume", ignoreCase = true) && it.range?.max != null }
                    .forEach { s ->
                        val max = s.range!!.max!!.toInt()
                        val current = s.value ?: return@forEach
                        if (current.toDoubleOrNull()?.toInt() != max) {
                            runCatching { visor.settings.set(s.key, max) }.onSuccess { restore.add(s.key to current) }
                        }
                    }
            }.onFailure { EventLog.add(context, "Ring: couldn't raise volume (${it.javaClass.simpleName})") }
            if (restore.isNotEmpty()) EventLog.add(context, "Ring: volume to max on ${restore.size} setting(s)")
        }
        try {
            repeat(3) {
                withTimeout(10_000L) { visor.voice.speak(PHRASE) }
                delay(400)
            }
        } finally {
            restore.forEach { (key, old) ->
                runCatching {
                    old.toDoubleOrNull()?.toInt()?.let { visor.settings.set(key, it) } ?: visor.settings.set(key, old)
                }
            }
        }
    }
}
