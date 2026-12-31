package com.shishir.screenlink.sender

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Back-channel input: dispatches gestures, global actions and text coming
 * from the receiver. Enabled explicitly by the user in system settings.
 */
class TouchAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile var instance: TouchAccessibilityService? = null; private set

        /**
         * Echo guard: while gestures are being injected, the local player must
         * ignore touch input. Only relevant when sender and receiver run on the
         * same device (loopback) - on a real two-device link this flag lives on
         * the sender, which has no active player, so it never suppresses anything.
         */
        @Volatile var suppressInputUntil: Long = 0L

        fun isEnabled(context: android.content.Context): Boolean {
            val enabled = android.provider.Settings.Secure.getString(
                context.contentResolver,
                android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            return enabled.contains("${context.packageName}/${TouchAccessibilityService::class.java.name}")
        }
    }

    override fun onServiceConnected() {
        instance = this
    }

    override fun onAccessibilityEvent(event: android.view.accessibility.AccessibilityEvent?) {}
    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        return super.onUnbind(intent)
    }

    fun dispatchStroke(path: Path, startTime: Long, durationMs: Long) {
        try {
            val dur = durationMs.coerceAtLeast(1)
            suppressInputUntil = android.os.SystemClock.uptimeMillis() + dur + 150
            val stroke = GestureDescription.StrokeDescription(path, 0, dur)
            dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
        } catch (_: Exception) {}
    }

    fun global(key: String) {
        val action = when (key) {
            "back" -> GLOBAL_ACTION_BACK
            "home" -> GLOBAL_ACTION_HOME
            "recents" -> GLOBAL_ACTION_RECENTS
            "notifications" -> GLOBAL_ACTION_NOTIFICATIONS
            else -> return
        }
        performGlobalAction(action)
    }

    fun inputText(text: String) {
        if (text.isEmpty()) return
        try {
            val focus = findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            if (focus != null && focus.isEditable) {
                val current = focus.text?.toString() ?: ""
                val args = Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, current + text)
                }
                focus.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
                focus.recycle()
            } else {
                val clip = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                clip.setPrimaryClip(android.content.ClipData.newPlainText("ScreenLink", text))
            }
        } catch (_: Exception) {}
    }
}
