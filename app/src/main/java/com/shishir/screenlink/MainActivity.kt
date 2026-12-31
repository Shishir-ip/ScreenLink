package com.shishir.screenlink

import android.Manifest
import android.content.ClipboardManager
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.shishir.screenlink.data.Prefs
import com.shishir.screenlink.sender.SenderState
import com.shishir.screenlink.ui.Root
import com.shishir.screenlink.ui.theme.ScreenLinkTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val notifPerm = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        // Clipboard sync: read while foreground, apply pending from receiver
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                val listener = ClipboardManager.OnPrimaryClipChangedListener {
                    if (Prefs.clipboardSync.value) {
                        val v = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this@MainActivity)?.toString()
                        if (!v.isNullOrEmpty()) {
                            SessionBus.clipboardCache.value = v
                            if (SessionBus.sender.state.value is SenderState.Streaming) SessionBus.sender.sendClipboard(v)
                        }
                    }
                }
                cm.addPrimaryClipChangedListener(listener)
                // snapshot current clipboard on resume
                val cur = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this@MainActivity)?.toString()
                if (!cur.isNullOrEmpty()) {
                    SessionBus.clipboardCache.value = cur
                    if (Prefs.clipboardSync.value && SessionBus.sender.state.value is SenderState.Streaming) {
                        SessionBus.sender.sendClipboard(cur)
                    }
                }
                // apply clipboard received from the receiver (background writes are restricted)
                SessionBus.pendingClipboard.value?.let { v ->
                    try {
                        cm.setPrimaryClip(android.content.ClipData.newPlainText("ScreenLink", v))
                        SessionBus.pendingClipboard.value = null
                    } catch (_: Exception) {}
                }
                try {
                    awaitCancellation()
                } finally {
                    cm.removePrimaryClipChangedListener(listener)
                }
            }
        }

        setContent {
            ScreenLinkTheme {
                Root()
            }
        }
    }
}

private suspend fun awaitCancellation(): Nothing = kotlinx.coroutines.awaitCancellation()
