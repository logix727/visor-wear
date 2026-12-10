package com.logix727.visorwear.phone

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import com.macedonga.visor.kit.Visor
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Grabs one frame from the glasses camera (`camera.takeLivePhoto`) as a downscaled JPEG. */
internal object FrameGrabber {
    suspend fun grab(context: Context, visor: Visor, maxSide: Int, quality: Int = 80): ByteArray? {
        val photo = withTimeoutOrNull(8_000L) {
            runCatching { visor.camera.takeLivePhoto() }
                .onFailure { EventLog.add(context, "Live photo error: ${it.javaClass.simpleName}: ${it.message}") }
                .getOrNull()
        } ?: return null
        return withContext(Dispatchers.Default) {
            val raw = photo.data?.takeIf { it.isNotBlank() }?.let { data ->
                runCatching { Base64.decode(data.substringAfter("base64,"), Base64.DEFAULT) }.getOrNull()
            } ?: photo.uri?.takeIf { it.isNotBlank() }?.let { uri ->
                runCatching {
                    context.contentResolver.openInputStream(Uri.parse(uri))?.use { it.readBytes() }
                }.getOrNull()
            } ?: return@withContext null
            scale(raw, maxSide, quality)
        }
    }

    fun scale(raw: ByteArray, maxSide: Int, quality: Int): ByteArray? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
        val decoded = BitmapFactory.decodeByteArray(raw, 0, raw.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return null
        val ratio = maxSide.toFloat() / maxOf(decoded.width, decoded.height)
        val bmp = if (ratio < 1f) {
            Bitmap.createScaledBitmap(decoded, (decoded.width * ratio).toInt(), (decoded.height * ratio).toInt(), true)
                .also { if (it !== decoded) decoded.recycle() }
        } else {
            decoded
        }
        return ByteArrayOutputStream().use { out ->
            bmp.compress(Bitmap.CompressFormat.JPEG, quality, out)
            bmp.recycle()
            out.toByteArray()
        }
    }
}
