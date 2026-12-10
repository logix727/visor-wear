package com.logix727.visorwear.wear

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.Text
import com.logix727.visorwear.shared.WearPaths
import kotlinx.coroutines.launch

/**
 * Watch flashlight: the whole screen white at full brightness while open. Tap the light to switch to
 * red (keeps night vision). The button below toggles the phone's own torch, e.g. to find the phone.
 */
class FlashlightActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.attributes = window.attributes.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL }
        if (intent?.getBooleanExtra(EXTRA_PHONE, false) == true) {
            // Opened from the tile's "Phone light" chip: flip the phone torch straight away.
            togglePhone()
        }
        setContent {
            val snap by WearStateStore.state.collectAsState()
            var red by remember { mutableStateOf(false) }
            val scope = rememberCoroutineScope()
            Box(
                Modifier.fillMaxSize().background(if (red) Color(0xFFFF2A00) else Color.White).clickable { red = !red },
                contentAlignment = Alignment.BottomCenter,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(bottom = 28.dp),
                ) {
                    Text(if (red) "Tap: white" else "Tap: red", color = Color.Black, textAlign = TextAlign.Center)
                    Button(
                        onClick = { scope.launch { togglePhone() } },
                        colors = ButtonDefaults.buttonColors(containerColor = Color.Black, contentColor = Color.White),
                        label = { Text(if (snap.phoneTorchOn) "Phone light: ON" else "Phone light") },
                    )
                }
            }
        }
    }

    private fun togglePhone() {
        val app = applicationContext
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default).launch {
            WearCommandSender.send(app, WearPaths.CMD_PHONE_TORCH)
                .onFailure { EventLog.add(app, "Phone light: phone not reachable") }
        }
    }

    companion object {
        const val EXTRA_PHONE = "phone_torch"
    }
}
