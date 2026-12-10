package com.logix727.visorwear.wear

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.wear.remote.interactions.RemoteActivityHelper

/** Tile "Open on phone": opens the phone app, then closes. */
class OpenOnPhoneActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val future = runCatching {
            RemoteActivityHelper(this).startRemoteActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse("visorwear://open"))
                    .addCategory(Intent.CATEGORY_BROWSABLE)
                    .addCategory(Intent.CATEGORY_DEFAULT),
            )
        }.getOrNull()
        if (future == null) {
            done(false)
            return
        }
        future.addListener({ done(runCatching { future.get() }.isSuccess) }, mainExecutor)
    }

    private fun done(ok: Boolean) {
        Toast.makeText(this, if (ok) "Opened on your phone" else "Phone not reachable", Toast.LENGTH_SHORT).show()
        finish()
    }
}
