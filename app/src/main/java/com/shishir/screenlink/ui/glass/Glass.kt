package com.shishir.screenlink.ui.glass

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.Shadow
import com.shishir.screenlink.ui.theme.LocalGlass

/**
 * The real Liquid Glass material:
 *  - API 33+: AGSL lens refraction + chromatic aberration (during motion) + vibrancy + blur
 *  - API 31-32: RenderEffect backdrop blur + specular rim
 *  - older / reduced effects: luminous frosted surface with Fresnel-style rim
 * Content drawn on top stays perfectly sharp — only the background is glass.
 */
@Composable
fun Modifier.liquidGlass(
    shape: Shape,
    tint: Color? = null,
    refraction: Boolean = true,
    aberration: Boolean = false,
    depth: Boolean = false,
    withShadow: Boolean = true,
    blurDp: Float = 2.5f
): Modifier = composed {
    val spec = LocalGlass.current
    val colors = spec.colors
    val t = tint ?: colors.glassTint
    val backdrop = spec.backdrop

    if (backdrop == null || spec.reduce || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
        // Fallback: luminous frosted surface + directional rim (still premium, zero GPU cost)
        val rim = Brush.linearGradient(
            listOf(
                Color.White.copy(alpha = if (colors.dark) 0.28f else 0.85f),
                Color.White.copy(alpha = 0.05f),
                Color.White.copy(alpha = if (colors.dark) 0.12f else 0.4f)
            )
        )
        val solid = if (colors.dark) Color(0xFF17171B).copy(alpha = 0.88f) else Color(0xFFFFFFFF).copy(alpha = 0.86f)
        this
            .then(if (withShadow) Modifier.shadow(10.dp, shape, ambientColor = Color.Black.copy(0.18f), spotColor = Color.Black.copy(0.22f)) else Modifier)
            .clip(shape)
            .background(solid)
            .border(0.8.dp, rim, shape)
    } else {
        val canLens = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && refraction
        this.drawBackdrop(
            backdrop = backdrop,
            shape = { shape },
            effects = {
                vibrancy()
                blur(blurDp.dp.toPx())
                if (canLens) {
                    lens(
                        refractionHeight = 14.dp.toPx(),
                        refractionAmount = 26.dp.toPx(),
                        depthEffect = depth,
                        chromaticAberration = aberration
                    )
                }
            },
            highlight = { Highlight.Default },
            shadow = {
                if (withShadow) Shadow(radius = 18.dp, color = Color.Black.copy(alpha = if (colors.dark) 0.45f else 0.14f))
                else null
            },
            onDrawSurface = { drawRect(t) }
        )
    }
}

/** Stronger lens for selection indicators / knobs — the "loupe" look. */
@Composable
fun Modifier.liquidLens(
    shape: Shape,
    aberration: Boolean = false,
    tint: Color? = null
): Modifier = composed {
    val spec = LocalGlass.current
    val backdrop = spec.backdrop
    if (backdrop == null || spec.reduce || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        val c = spec.colors
        val solid = if (c.dark) Color.White.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.85f)
        this.clip(shape).background(tint ?: solid)
            .border(0.8.dp, Color.White.copy(alpha = if (c.dark) 0.3f else 0.9f), shape)
    } else {
        this.drawBackdrop(
            backdrop = backdrop,
            shape = { shape },
            effects = {
                vibrancy()
                blur(1.dp.toPx())
                lens(
                    refractionHeight = 18.dp.toPx(),
                    refractionAmount = 34.dp.toPx(),
                    depthEffect = false,
                    chromaticAberration = aberration
                )
            },
            highlight = { Highlight.Default },
            shadow = { Shadow(radius = 10.dp, color = Color.Black.copy(alpha = if (spec.colors.dark) 0.4f else 0.16f)) },
            onDrawSurface = { drawRect(tint ?: spec.colors.glassTint.copy(alpha = spec.colors.glassTint.alpha * 0.6f)) }
        )
    }
}

fun glassShape(radiusDp: Int = 24): Shape = RoundedCornerShape(radiusDp.dp)
fun capsule(): Shape = RoundedCornerShape(50)
