package com.shishir.screenlink.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.shishir.screenlink.ui.theme.LocalGlass
import kotlin.math.min

/**
 * Ambient monochrome backdrop — soft drifting light fields that give the
 * glass something real to refract. Pauses when the app is not resumed or
 * when reduced effects are on (battery).
 */
@Composable
fun AmbientBackground(modifier: Modifier = Modifier) {
    val spec = LocalGlass.current
    val c = spec.colors
    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val resumed = lifecycleState == androidx.lifecycle.Lifecycle.State.RESUMED
    val animate = resumed && !spec.reduce

    val t = rememberInfiniteTransition(label = "ambient")
    val p1 by t.animateFloat(
        0f, 1f,
        infiniteRepeatable(tween(36000, easing = LinearEasing), RepeatMode.Reverse), label = "p1"
    )
    val p2 by t.animateFloat(
        1f, 0f,
        infiniteRepeatable(tween(47000, easing = LinearEasing), RepeatMode.Reverse), label = "p2"
    )
    val a1 = if (animate) p1 else 0.35f
    val a2 = if (animate) p2 else 0.65f

    val blobA = if (c.dark) Color(0xFF1B1B21) else Color(0xFFE3E3EA)
    val blobB = if (c.dark) Color(0xFF141419) else Color(0xFFFFFFFF)
    val blobC = if (c.dark) Color(0xFF0E0E12) else Color(0xFFDCDCE4)

    Canvas(modifier.fillMaxSize()) {
        drawRect(c.bg)
        val r = min(size.width, size.height)
        fun blob(cx: Float, cy: Float, radius: Float, color: Color, alpha: Float) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(color.copy(alpha = alpha), color.copy(alpha = 0f)),
                    center = Offset(cx, cy),
                    radius = radius
                ),
                center = Offset(cx, cy),
                radius = radius
            )
        }
        blob(size.width * (0.18f + 0.30f * a1), size.height * (0.16f + 0.14f * a2), r * 0.75f, blobA, if (c.dark) 0.9f else 0.95f)
        blob(size.width * (0.85f - 0.25f * a2), size.height * (0.42f + 0.22f * a1), r * 0.85f, blobB, if (c.dark) 0.8f else 0.9f)
        blob(size.width * (0.35f + 0.35f * a2), size.height * (0.88f - 0.18f * a1), r * 0.7f, blobC, if (c.dark) 0.85f else 0.8f)
    }
}
