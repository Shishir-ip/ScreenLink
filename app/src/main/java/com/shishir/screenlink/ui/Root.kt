package com.shishir.screenlink.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.shishir.screenlink.SessionBus
import com.shishir.screenlink.receiver.ReceiverState
import com.shishir.screenlink.sender.SenderState
import com.shishir.screenlink.ui.glass.capsule
import com.shishir.screenlink.ui.glass.liquidGlass
import com.shishir.screenlink.ui.glass.liquidLens
import com.shishir.screenlink.ui.screens.CastScreen
import com.shishir.screenlink.ui.screens.HomeScreen
import com.shishir.screenlink.ui.screens.SettingsScreen
import com.shishir.screenlink.ui.theme.LocalGlass
import kotlin.math.roundToInt

@Composable
fun Root() {
    // Acyclic backdrop graph:
    //  bgBackdrop records ONLY the ambient background (sampled by in-content glass)
    //  chromeBackdrop records background + content (sampled by the floating tab bar)
    // Glass must never sample the layer that records it — that creates a render-node cycle.
    val bgBackdrop = rememberLayerBackdrop()
    val chromeBackdrop = rememberLayerBackdrop()
    val spec = LocalGlass.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var castMode by rememberSaveable { mutableIntStateOf(0) }
    var playerFullscreen by rememberSaveable { mutableIntStateOf(0) }

    val recvState by SessionBus.receiver.state.collectAsState()
    val sendState by SessionBus.sender.state.collectAsState()
    val live = recvState is ReceiverState.Streaming || sendState is SenderState.Streaming
    val hideBars = playerFullscreen == 1 && tab == 1 && castMode == 1 && recvState is ReceiverState.Streaming

    CompositionLocalProvider(LocalGlass provides spec.copy(backdrop = bgBackdrop)) {
        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .fillMaxSize()
                    .layerBackdrop(chromeBackdrop)
            ) {
                Box(Modifier.fillMaxSize().layerBackdrop(bgBackdrop)) {
                    AmbientBackground()
                }
                AnimatedContent(
                    targetState = tab,
                    transitionSpec = {
                        val dir = if (targetState > initialState) 1 else -1
                        val s = spring<IntOffset>(dampingRatio = 0.92f, stiffness = 380f)
                        (slideInHorizontally(s) { it / 5 * dir } + fadeIn(spring(stiffness = 400f)) + scaleIn(spring(0.92f, 380f), 0.985f))
                            .togetherWith(
                                slideOutHorizontally(s) { -it / 5 * dir } + fadeOut(spring(stiffness = 500f)) + scaleOut(spring(0.92f, 380f), 0.985f)
                            )
                    },
                    label = "page"
                ) { t ->
                    when (t) {
                        0 -> HomeScreen(
                            onSend = { castMode = 0; tab = 1 },
                            onReceive = { castMode = 1; tab = 1 },
                            onReconnect = {
                                castMode = 0; tab = 1
                                SessionBus.pendingReconnect.value = true
                            }
                        )
                        1 -> CastScreen(
                            mode = castMode,
                            onMode = { castMode = it },
                            fullscreen = playerFullscreen == 1,
                            onFullscreen = { playerFullscreen = if (it) 1 else 0 }
                        )
                        else -> SettingsScreen()
                    }
                }
            }
            AnimatedVisibility(
                visible = !hideBars,
                enter = slideInVertically(spring(0.85f, 400f)) { it } + fadeIn(),
                exit = slideOutVertically(spring(0.9f, 400f)) { it } + fadeOut(),
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                CompositionLocalProvider(LocalGlass provides spec.copy(backdrop = chromeBackdrop)) {
                    GlassTabBar(
                        selected = tab,
                        onSelect = { tab = it },
                        live = live,
                        modifier = Modifier
                            .navigationBarsPadding()
                            .padding(bottom = 14.dp)
                    )
                }
            }
        }
    }
}

private data class TabItem(val icon: ImageVector, val label: String)

@Composable
private fun GlassTabBar(selected: Int, onSelect: (Int) -> Unit, live: Boolean, modifier: Modifier = Modifier) {
    val colors = LocalGlass.current.colors
    val items = listOf(
        TabItem(Icons.Rounded.Home, "Home"),
        TabItem(Icons.Rounded.Cast, "Cast"),
        TabItem(Icons.Rounded.Settings, "Settings")
    )
    BoxWithConstraints(modifier.width(302.dp).height(68.dp)) {
        val itemW = maxWidth / items.size
        val itemWPx = with(LocalDensity.current) { itemW.toPx() }
        val offset = remember { Animatable(selected * itemWPx) }
        LaunchedEffect(selected, itemWPx) {
            offset.animateTo(selected * itemWPx, spring(dampingRatio = 0.74f, stiffness = 440f))
        }
        Box(Modifier.fillMaxSize().liquidGlass(capsule(), blurDp = 4f))
        Box(
            Modifier
                .offset { IntOffset(offset.value.roundToInt(), 0) }
                .padding(5.dp)
                .width(itemW - 10.dp)
                .height(58.dp)
                .liquidLens(capsule(), aberration = offset.isRunning)
        )
        Row(Modifier.fillMaxSize()) {
            items.forEachIndexed { i, item ->
                val isSel = i == selected
                val iconScale by animateFloatAsState(
                    if (isSel) 1.08f else 1f,
                    spring(dampingRatio = 0.55f, stiffness = 600f), label = "icon"
                )
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxSize()
                        .clip(capsule())
                        .clickable(remember { MutableInteractionSource() }, indication = null) { onSelect(i) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Box {
                        Icon(
                            item.icon, item.label,
                            tint = if (isSel) colors.fg else colors.muted,
                            modifier = Modifier.size(23.dp).graphicsLayer { scaleX = iconScale; scaleY = iconScale }
                        )
                        if (i == 1 && live) {
                            androidx.compose.foundation.Canvas(
                                Modifier.align(Alignment.TopEnd).offset(x = 4.dp, y = (-2).dp).size(7.dp)
                            ) { drawCircle(colors.fg) }
                        }
                    }
                    Text(
                        item.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isSel) colors.fg else colors.muted,
                        modifier = Modifier.padding(top = 3.dp)
                    )
                }
            }
        }
    }
}
