package com.logix727.visorwear.wear

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.MonochromaticImage
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.RangedValueComplicationData
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.SuspendingComplicationDataSourceService
import com.logix727.visorwear.shared.GlassesSnapshot

private fun Context.openAppIntent(): PendingIntent = PendingIntent.getActivity(
    this,
    0,
    Intent(this, WearMainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
)

private fun Context.glassesIcon(): MonochromaticImage =
    MonochromaticImage.Builder(Icon.createWithResource(this, R.drawable.ic_glasses_battery)).build()

/** Charging-case battery (RANGED_VALUE / SHORT_TEXT). */
class CaseBatteryComplicationService : SuspendingComplicationDataSourceService() {
    override fun getPreviewData(type: ComplicationType): ComplicationData? = build(type, 62)

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? =
        build(request.complicationType, WearStateStore.load(this).caseBattery)

    private fun build(type: ComplicationType, value: Int?): ComplicationData? {
        val label = value?.let { "$it%" } ?: "--"
        val desc = PlainComplicationText.Builder("Glasses case battery $label").build()
        return when (type) {
            ComplicationType.RANGED_VALUE -> RangedValueComplicationData.Builder((value ?: 0).coerceIn(0, 100).toFloat(), 0f, 100f, desc)
                .setText(PlainComplicationText.Builder(label).build())
                .setTitle(PlainComplicationText.Builder("Case").build())
                .setMonochromaticImage(glassesIcon())
                .setTapAction(openAppIntent())
                .build()
            ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(PlainComplicationText.Builder(label).build(), desc)
                .setTitle(PlainComplicationText.Builder("Case").build())
                .setMonochromaticImage(glassesIcon())
                .setTapAction(openAppIntent())
                .build()
            else -> null
        }
    }
}

/** One-word glasses state: AI (Live AI on) / REC / ON (worn) / link state. */
class GlassesStatusComplicationService : SuspendingComplicationDataSourceService() {
    override fun getPreviewData(type: ComplicationType): ComplicationData? =
        build(type, GlassesSnapshot(link = "connected", worn = true, battery = 80))

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? =
        build(request.complicationType, WearStateStore.load(this))

    private fun build(type: ComplicationType, s: GlassesSnapshot): ComplicationData? {
        if (type != ComplicationType.SHORT_TEXT) return null
        val word = when {
            s.liveAiActive -> "AI"
            s.recording -> "REC"
            s.link != "connected" -> if (s.link == "connecting") "..." else "OFF"
            s.worn -> "ON"
            s.charging -> "CASE"
            else -> "IDLE"
        }
        return ShortTextComplicationData.Builder(
            PlainComplicationText.Builder(word).build(),
            PlainComplicationText.Builder("Glasses $word").build(),
        )
            .setTitle(PlainComplicationText.Builder(s.battery?.let { "$it%" } ?: "Visor").build())
            .setMonochromaticImage(glassesIcon())
            .setTapAction(openAppIntent())
            .build()
    }
}
