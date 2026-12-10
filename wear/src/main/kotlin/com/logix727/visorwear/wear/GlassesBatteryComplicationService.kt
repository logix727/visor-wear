package com.logix727.visorwear.wear

import android.app.PendingIntent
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

class GlassesBatteryComplicationService : SuspendingComplicationDataSourceService() {

    override fun getPreviewData(type: ComplicationType): ComplicationData? = when (type) {
        ComplicationType.RANGED_VALUE -> buildRanged(85, "85%")
        ComplicationType.SHORT_TEXT -> buildShort("85%")
        else -> null
    }

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? {
        val snap = WearStateStore.load(this)
        val battery = snap.battery
        val label = battery?.let { "$it%" } ?: "--"
        return when (request.complicationType) {
            ComplicationType.RANGED_VALUE -> buildRanged(battery ?: 0, label)
            ComplicationType.SHORT_TEXT -> buildShort(label)
            else -> null
        }
    }

    private fun tapIntent(): PendingIntent {
        val intent = Intent(this, WearMainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun icon(): MonochromaticImage =
        MonochromaticImage.Builder(Icon.createWithResource(this, R.drawable.ic_glasses_battery)).build()

    private fun buildRanged(value: Int, label: String): RangedValueComplicationData =
        RangedValueComplicationData.Builder(
            value = value.coerceIn(0, 100).toFloat(),
            min = 0f,
            max = 100f,
            contentDescription = PlainComplicationText.Builder("Glasses battery $label").build(),
        )
            .setText(PlainComplicationText.Builder(label).build())
            .setMonochromaticImage(icon())
            .setTapAction(tapIntent())
            .build()

    private fun buildShort(label: String): ShortTextComplicationData =
        ShortTextComplicationData.Builder(
            text = PlainComplicationText.Builder(label).build(),
            contentDescription = PlainComplicationText.Builder("Glasses battery $label").build(),
        )
            .setMonochromaticImage(icon())
            .setTapAction(tapIntent())
            .build()
}
