package com.logix727.visorwear.wear

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import com.logix727.visorwear.shared.WearPaths
import kotlinx.coroutines.launch

/**
 * Wrist viewfinder: ~1 fps preview frames from the glasses camera (phone grabs + downscales them).
 * Tap the image to take a full photo on the glasses. Streaming stops when this screen closes.
 */
class ViewfinderActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent { VisorWatchTheme { ViewfinderScreen(this) } }
    }

    override fun onStart() {
        super.onStart()
        WearViewfinderStore.reset()
        lifecycleScope.launch { WearCommandSender.send(this@ViewfinderActivity, WearPaths.CMD_VIEWFINDER_START) }
    }

    override fun onStop() {
        // Use the app-scoped sender so the stop reaches the phone even as the activity goes away.
        val ctx = applicationContext
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            WearCommandSender.send(ctx, WearPaths.CMD_VIEWFINDER_STOP)
        }
        super.onStop()
    }
}

@androidx.compose.runtime.Composable
private fun ViewfinderScreen(activity: ComponentActivity) {
    val frame by WearViewfinderStore.frame.collectAsState()
    val ended by WearViewfinderStore.ended.collectAsState()
    val snap by WearStateStore.state.collectAsState()
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var note by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(snap.lastStatusMessage) {
        if (snap.lastStatusMessage.startsWith("Viewfinder") || snap.lastStatusMessage.startsWith("Grant")) {
            note = snap.lastStatusMessage
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                note = "Photo!"
                scope.launch { WearCommandSender.send(activity, WearPaths.CMD_PHOTO) }
            },
        contentAlignment = Alignment.Center,
    ) {
        val bmp = frame
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = "Glasses camera preview",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        val label = when {
            ended -> "Preview ended — reopen to resume"
            bmp == null -> note ?: "Waiting for glasses camera…"
            else -> note
        }
        if (label != null) {
            Text(
                text = label,
                textAlign = TextAlign.Center,
                color = Color.White,
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier
                    .align(if (bmp == null) Alignment.Center else Alignment.BottomCenter)
                    .padding(bottom = 18.dp, start = 24.dp, end = 24.dp)
                    .background(Color(0x99000000))
                    .padding(4.dp),
            )
        }
    }
}
