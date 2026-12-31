package com.shishir.screenlink.ui.glass

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.shishir.screenlink.ui.theme.LocalGlass
import kotlin.math.roundToInt

val PressSpring = spring<Float>(dampingRatio = 0.55f, stiffness = 900f)
val SlideSpring = spring<Float>(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow)
val PageSpring = spring<Float>(dampingRatio = 0.92f, stiffness = 380f)

@Composable
fun Modifier.pressScale(interaction: InteractionSource, pressedScale: Float = 0.965f): Modifier {
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) pressedScale else 1f, PressSpring, label = "press")
    return this.graphicsLayer { scaleX = scale; scaleY = scale }
}

/** Decaying rotation shake — errors, wrong PIN, playful nudges. */
fun Modifier.wobble(trigger: Int, amplitude: Float = 2.6f): Modifier = composed {
    val rot = remember { Animatable(0f) }
    LaunchedEffect(trigger) {
        if (trigger > 0) {
            rot.animateTo(0f, keyframes {
                durationMillis = 460
                amplitude at 70
                -amplitude * 0.8f at 150
                amplitude * 0.5f at 240
                -amplitude * 0.25f at 330
                0f at 460
            })
        }
    }
    this.graphicsLayer { rotationZ = rot.value }
}

/** Continuous iOS-style jiggle while active (long-press / edit feel). */
fun Modifier.jiggle(active: Boolean): Modifier = composed {
    if (!active) return@composed this
    val t = rememberInfiniteTransition(label = "jiggle")
    val rot by t.animateFloat(
        -1.2f, 1.2f,
        infiniteRepeatable(tween(150, easing = LinearEasing), RepeatMode.Reverse),
        label = "rot"
    )
    this.graphicsLayer { rotationZ = rot }
}

@Composable
fun GlassButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    prominent: Boolean = false,
    enabled: Boolean = true,
    shape: Shape = capsule(),
    contentPadding: PaddingValues = PaddingValues(horizontal = 22.dp, vertical = 13.dp),
    content: @Composable RowScope.() -> Unit
) {
    val colors = LocalGlass.current.colors
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Box(
        modifier
            .pressScale(interaction)
            .then(
                if (prominent) Modifier
                    .shadow(12.dp, shape, ambientColor = Color.Black.copy(0.2f), spotColor = Color.Black.copy(0.28f))
                    .clip(shape)
                    .background(colors.fg)
                else Modifier.liquidGlass(shape, aberration = pressed, blurDp = 4f)
            )
            .clickable(interaction, indication = null, enabled = enabled, onClick = onClick)
            .padding(contentPadding),
        contentAlignment = Alignment.Center
    ) {
        CompositionLocalProvider(
            LocalContentColor provides (if (prominent) colors.bg else colors.fg).copy(alpha = if (enabled) 1f else 0.4f)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                content = content
            )
        }
    }
}

@Composable
fun GlassIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    enabled: Boolean = true,
    content: @Composable () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Box(
        modifier
            .size(size)
            .pressScale(interaction, 0.9f)
            .liquidGlass(CircleShape, aberration = pressed)
            .clickable(interaction, indication = null, enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) { content() }
}

@Composable
fun GlassSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val colors = LocalGlass.current.colors
    val density = LocalDensity.current
    val travel = with(density) { 20.dp.toPx() }
    val offset = remember { Animatable(if (checked) travel else 0f) }
    LaunchedEffect(checked) {
        offset.animateTo(if (checked) travel else 0f, spring(dampingRatio = 0.72f, stiffness = 520f))
    }
    val trackColor by animateColorAsState(
        if (checked) colors.fg else colors.fg.copy(alpha = 0.10f), tween(220), label = "track"
    )
    val borderColor by animateColorAsState(
        if (checked) Color.Transparent else colors.fg.copy(alpha = 0.28f), tween(220), label = "border"
    )
    Box(
        modifier
            .size(width = 52.dp, height = 32.dp)
            .liquidGlass(capsule(), withShadow = false)
            .clip(capsule())
            .background(trackColor)
            .border(1.2.dp, borderColor, capsule())
            .clickable(remember { MutableInteractionSource() }, indication = null, enabled = enabled) {
                onCheckedChange(!checked)
            },
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            Modifier
                .offset { IntOffset(offset.value.roundToInt() + with(density) { 3.dp.toPx() }.roundToInt(), 0) }
                .padding(3.dp)
                .size(26.dp)
                .shadow(3.dp, CircleShape, ambientColor = Color.Black.copy(0.25f), spotColor = Color.Black.copy(0.3f))
                .liquidLens(
                    CircleShape,
                    aberration = offset.isRunning,
                    tint = if (colors.dark) Color.White.copy(alpha = 0.92f) else null
                )
        )
    }
}

@Composable
fun GlassSegmented(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    small: Boolean = false
) {
    val colors = LocalGlass.current.colors
    val height = if (small) 38.dp else 46.dp
    BoxWithConstraints(modifier.fillMaxWidth().height(height)) {
        val n = options.size.coerceAtLeast(1)
        val itemW = maxWidth / n
        val itemWPx = with(LocalDensity.current) { itemW.toPx() }
        val offset = remember { Animatable(selected * itemWPx) }
        LaunchedEffect(selected, itemWPx) {
            offset.animateTo(selected * itemWPx, spring(dampingRatio = 0.8f, stiffness = 460f))
        }
        Box(
            Modifier
                .fillMaxSize()
                .liquidGlass(capsule(), withShadow = false)
        )
        // sliding liquid lens indicator
        Box(
            Modifier
                .offset { IntOffset(offset.value.roundToInt(), 0) }
                .padding(3.dp)
                .width(itemW - 6.dp)
                .height(height - 6.dp)
                .liquidLens(capsule(), aberration = offset.isRunning)
        )
        Row(Modifier.fillMaxSize()) {
            options.forEachIndexed { i, label ->
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxSize()
                        .clip(capsule())
                        .clickable(remember { MutableInteractionSource() }, indication = null) { onSelect(i) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        label,
                        style = if (small) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
                        fontWeight = if (i == selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (i == selected) colors.fg else colors.muted,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
fun GlassSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val colors = LocalGlass.current.colors
    var dragging by remember { mutableFloatStateOf(0f) }
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(34.dp)
    ) {
        val wPx = with(LocalDensity.current) { maxWidth.toPx() }
        val knob = with(LocalDensity.current) { 26.dp.toPx() }
        val x = (value.coerceIn(0f, 1f) * (wPx - knob))
        Box(Modifier.fillMaxSize().liquidGlass(capsule(), withShadow = false))
        Box(
            Modifier
                .fillMaxWidth(value.coerceIn(0f, 1f))
                .height(34.dp)
                .clip(capsule())
                .background(colors.fg.copy(alpha = 0.16f))
        )
        Box(
            Modifier
                .offset { IntOffset(x.roundToInt(), 0) }
                .padding(vertical = 4.dp)
                .size(26.dp)
                .liquidLens(CircleShape, aberration = dragging > 0f)
        )
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(enabled, wPx) {
                    if (!enabled) return@pointerInput
                    detectTapGestures { pos -> onValueChange((pos.x / (wPx - knob)).coerceIn(0f, 1f)) }
                }
                .pointerInput(enabled, wPx) {
                    if (!enabled) return@pointerInput
                    detectHorizontalDragGestures(
                        onDragStart = { dragging = 1f },
                        onDragEnd = { dragging = 0f },
                        onDragCancel = { dragging = 0f }
                    ) { change, _ ->
                        change.consume()
                        onValueChange((change.position.x / (wPx - knob)).coerceIn(0f, 1f))
                    }
                }
        )
    }
}

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(28.dp),
    tint: Color? = null,
    contentPadding: PaddingValues = PaddingValues(20.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = LocalGlass.current.colors
    Column(
        modifier
            .liquidGlass(shape, tint = tint ?: colors.cardTint, blurDp = 6f)
            .padding(contentPadding),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        content = content
    )
}

@Composable
fun GlassTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
    textStyle: TextStyle? = null
) {
    val colors = LocalGlass.current.colors
    Box(
        modifier
            .fillMaxWidth()
            .liquidGlass(capsule(), withShadow = false)
            .padding(horizontal = 18.dp, vertical = 14.dp)
    ) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = singleLine,
            textStyle = (textStyle ?: MaterialTheme.typography.bodyLarge).copy(color = colors.fg),
            cursorBrush = SolidColor(colors.fg),
            modifier = Modifier.fillMaxWidth(),
            decorationBox = { inner ->
                if (value.isEmpty()) {
                    Text(placeholder, style = MaterialTheme.typography.bodyLarge, color = colors.faint)
                }
                inner()
            }
        )
    }
}

@Composable
fun GlassDialog(
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val spec = LocalGlass.current
        val colors = spec.colors
        val backdrop = rememberLayerBackdrop()
        val scale = remember { Animatable(0.92f) }
        LaunchedEffect(Unit) { scale.animateTo(1f, spring(dampingRatio = 0.75f, stiffness = 420f)) }
        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .fillMaxSize()
                    .layerBackdrop(backdrop)
                    .background(colors.bg.copy(alpha = 0.62f))
                    .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onDismiss)
            )
            CompositionLocalProvider(LocalGlass provides spec.copy(backdrop = backdrop)) {
                Column(
                    Modifier
                        .align(Alignment.Center)
                        .padding(28.dp)
                        .graphicsLayer { scaleX = scale.value; scaleY = scale.value; alpha = ((scale.value - 0.92f) / 0.08f).coerceIn(0f, 1f) }
                        .liquidGlass(RoundedCornerShape(32.dp), tint = colors.cardTint.copy(alpha = (colors.cardTint.alpha + 0.25f).coerceAtMost(0.92f)), depth = true, blurDp = 10f)
                        .padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    content = content
                )
            }
        }
    }
}
