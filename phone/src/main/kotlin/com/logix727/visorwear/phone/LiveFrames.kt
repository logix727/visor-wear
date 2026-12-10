package com.logix727.visorwear.phone

import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.YuvImage
import android.media.Image
import com.macedonga.visor.kit.LiveVideoDecoder
import com.macedonga.visor.kit.Visor
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch

/**
 * Real-time viewfinder frames: subscribes to the glasses' live video stream (`camera.live()`),
 * decodes it with the kit's hardware decoder, and emits a small JPEG at most every [intervalMs].
 * Much faster than a "live photo" per frame, and nothing is saved to the gallery.
 */
internal object LiveFrames {
    fun jpegs(visor: Visor, maxSide: Int, quality: Int, intervalMs: Long): Flow<ByteArray> = callbackFlow {
        var lastSent = 0L
        val decoder = LiveVideoDecoder { image: Image, _: Long ->
            val now = System.currentTimeMillis()
            if (now - lastSent >= intervalMs) {
                lastSent = now
                runCatching { toJpeg(image, maxSide, quality) }.getOrNull()?.let { trySend(it) }
            }
        }
        val job = launch {
            runCatching {
                visor.camera.live().collect { sample ->
                    // Video samples carry width/height; audio samples carry a sample rate.
                    if (sample.header.sampleRate == null) decoder.decode(sample)
                }
            }.onFailure { close(it) }
            close()
        }
        awaitClose {
            job.cancel()
            runCatching { decoder.close() }
        }
    }

    private fun toJpeg(image: Image, maxSide: Int, quality: Int): ByteArray? {
        if (image.format != ImageFormat.YUV_420_888) return null
        val w = image.width
        val h = image.height
        val nv21 = ByteArray(w * h * 3 / 2)
        val y = image.planes[0]
        var pos = 0
        for (row in 0 until h) {
            y.buffer.position(row * y.rowStride)
            y.buffer.get(nv21, pos, w)
            pos += w
        }
        val u = image.planes[1]
        val v = image.planes[2]
        for (row in 0 until h / 2) {
            for (col in 0 until w / 2) {
                nv21[pos++] = v.buffer.get(row * v.rowStride + col * v.pixelStride)
                nv21[pos++] = u.buffer.get(row * u.rowStride + col * u.pixelStride)
            }
        }
        val full = ByteArrayOutputStream().use { out ->
            YuvImage(nv21, ImageFormat.NV21, w, h, null).compressToJpeg(Rect(0, 0, w, h), 85, out)
            out.toByteArray()
        }
        return FrameGrabber.scale(full, maxSide, quality)
    }
}
