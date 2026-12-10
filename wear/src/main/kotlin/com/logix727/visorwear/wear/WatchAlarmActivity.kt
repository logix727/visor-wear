package com.logix727.visorwear.wear

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text

/** Full-screen wrist alarm: one huge Silence button (silences the phone too). */
class WatchAlarmActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            VisorWatchTheme {
                val alert by WatchAlarm.ringing.collectAsState()
                LaunchedEffect(alert) { if (alert == null) finish() }
                Column(
                    Modifier.fillMaxSize().padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("Glasses left behind!", style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                    Button(
                        onClick = { WatchAlarm.silence(this@WatchAlarmActivity, tellPhone = true, why = "watch screen") },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.fillMaxWidth().height(64.dp),
                        label = { Text("Silence", style = MaterialTheme.typography.titleLarge) },
                    )
                    val a = alert
                    if (a?.lat != null && a.lon != null) {
                        Button(
                            onClick = {
                                runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:${a.lat},${a.lon}?q=${a.lat},${a.lon}(Glasses)"))) }
                            },
                            label = { Text("Where") },
                        )
                    }
                }
            }
        }
    }
}
