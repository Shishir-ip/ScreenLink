package com.shishir.screenlink.ui.screens

import android.app.Activity
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.TextureView
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Brightness2
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowInsetsControllerCompat
import com.kyant.backdrop.backdrops.layerBackdrop
import com.shishir.screenlink.SessionBus
import com.shishir.screenlink.data.DisplayMode
import com.shishir.screenlink.data.Prefs
import com.shishir.screenlink.receiver.ReceiverState
import com.shishir.screenlink.ui.glass.GlassButton
import com.shishir.screenlink.ui.glass.GlassDialog
import com.shishir.screenlink.ui.glass.GlassIconButton
import com.shishir.screenlink.ui.glass.GlassSegmented
import com.shishir.screenlink.ui.glass.GlassTextField
import com.shishir.screenlink.ui.glass.capsule
import com.shishir.screenlink.ui.glass.liquidGlass
import com.shishir.screenlink.ui.theme.LocalGlass
import kotlinx.coroutines.delay

private data class Transform(val sx: Float, val sy: Float, val tx: Float, val ty: Float)

private fun computeTransform(vw: Int, vh: Int, w: Float, h: Float, mode: DisplayMode): Transform {
    if (vw <= 0 || vh <= 0 || w <= 0 || h <= 0) return Transform(1f, 1f, 0f, 0f)
    val fit = minOf(w / vw, h / vh)
    val fill = maxOf(w / vw, h / vh)
    return when (mode) {
        DisplayMode.FIT -> Transform(fit, fit, (w - vw * fit) / 2f, (h - vh * fit) / 2f)
        DisplayMode.FILL -> Transform(fill, fill, (w - vw * fill) / 2f, (h - vh * fill) / 2f)
        DisplayMode.STRETCH -> Transform(w / vw, h / vh, 0f, 0f)
        DisplayMode.SMART -> {
            // Fill when the aspect mismatch is mild (≤ ~1.45), allowing up to 5%
            // anamorphic stretch to reduce cropping. For severe mismatches
            // (portrait phone on landscape tablet) filling would crop most of the
            // content, so keep the whole screen visible instead.
            val va = vw.toFloat() / vh
            val sa = w / h
            val mismatch = maxOf(va, sa) / minOf(va, sa)
            if (mismatch <= 1.45f) {
                val sx = (w / vw).coerceIn(fill / 1.05f, fill)
                val sy = (h / vh).coerceIn(fill / 1.05f, fill)
                Transform(sx, sy, (w - vw * sx) / 2f, (h - vh * sy) / 2f)
            } else {
                Transform(fit, fit, (w - vw * fit) / 2f, (h - vh * fit) / 2f)
            }
        }
    }
}

private fun applyTransform(tv: TextureView, t: Transform) {
    val m = Matrix()
    m.setScale(t.sx, t.sy)
    m.postTranslate(t.tx, t.ty)
    tv.setTransform(m)
}

@Composable
fun PlayerView(onExit: () -> Unit) {
    val context = LocalContext.current
    val activity = context as? Activity
    val view = LocalView.current
    val colors = LocalGlass.current.colors

    val state by SessionBus.receiver.state.collectAsState()
    val videoSize by SessionBus.receiver.videoSize.collectAsState()
    val stats by SessionBus.receiver.stats.collectAsState()
    val notifications by SessionBus.receiver.notifications.collectAsState()
    val displayMode by Prefs.displayMode.collectAsState()
    val touchEnabled by Prefs.remoteTouch.collectAsState()

    var controls by remember { mutableStateOf(true) }
    var fakeOff by remember { mutableStateOf(false) }
    var textDialog by remember { mutableStateOf(false) }
    var textInput by remember { mutableStateOf("") }
    var lastTap by remember { mutableLongStateOf(0L) }
    var transform by remember { mutableStateOf(Transform(1f, 1f, 0f, 0f)) }

    BackHandler { if (fakeOff) fakeOff = false else onExit() }

    // immersive + keep awake while displaying
    DisposableEffect(Unit) {
        val window = activity?.window
        val controller = window?.let { WindowInsetsControllerCompat(it, view) }
        controller?.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            controller?.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    // fake-off: pure black (AMOLED pixels off) + minimum brightness
    DisposableEffect(fakeOff) {
        val window = activity?.window
        if (fakeOff) {
            window?.attributes = window.attributes.apply { screenBrightness = 0f }
        } else {
            window?.attributes = window.attributes.apply { screenBrightness = -1f }
        }
        onDispose {
            window?.attributes = window?.attributes?.apply { screenBrightness = -1f }
        }
    }

    LaunchedEffect(controls, fakeOff) {
        if (controls && !fakeOff) {
            delay(4200)
            controls = false
        }
    }

    LaunchedEffect(state) {
        if (state !is ReceiverState.Streaming) onExit()
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        val playerBackdrop = com.kyant.backdrop.backdrops.rememberLayerBackdrop()
        Box(Modifier.fillMaxSize().layerBackdrop(playerBackdrop)) {
        AndroidView(
            factory = { ctx ->
                TextureView(ctx).apply {
                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                        override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                            SessionBus.receiver.surface.value = Surface(st)
                            transform = computeTransform(videoSize.width, videoSize.height, w.toFloat(), h.toFloat(), displayMode)
                            applyTransform(this@apply, transform)
                        }
                        override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {
                            transform = computeTransform(videoSize.width, videoSize.height, w.toFloat(), h.toFloat(), displayMode)
                            applyTransform(this@apply, transform)
                        }
                        override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                            SessionBus.receiver.surface.value = null
                            return true
                        }
                        override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
                    }
                }
            },
            update = { tv ->
                val w = tv.width.toFloat(); val h = tv.height.toFloat()
                if (w > 0 && h > 0) {
                    transform = computeTransform(videoSize.width, videoSize.height, w, h, displayMode)
                    applyTransform(tv, transform)
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        // touch / gesture layer
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(touchEnabled, videoSize, displayMode) {
                    val touchSlop = viewConfiguration.touchSlop
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        // Echo guard: ignore gestures we injected ourselves (loopback).
                        if (android.os.SystemClock.uptimeMillis() <
                            com.shishir.screenlink.sender.TouchAccessibilityService.suppressInputUntil
                        ) {
                            while (true) {
                                val e = awaitPointerEvent()
                                val c = e.changes.firstOrNull() ?: break
                                c.consume()
                                if (!c.pressed) break
                            }
                            return@awaitEachGesture
                        }
                        val downTime = System.currentTimeMillis()
                        var moved = false
                        var last = down.position
                        fun map(p: androidx.compose.ui.geometry.Offset): Pair<Float, Float> {
                            val t = transform
                            val vw = videoSize.width.coerceAtLeast(1)
                            val vh = videoSize.height.coerceAtLeast(1)
                            return ((p.x - t.tx) / t.sx / vw).coerceIn(0f, 1f) to
                                ((p.y - t.ty) / t.sy / vh).coerceIn(0f, 1f)
                        }
                        if (touchEnabled) {
                            val (x, y) = map(last)
                            SessionBus.receiver.sendTouch("down", x, y)
                        }
                        var up = false
                        while (!up) {
                            val event = awaitPointerEvent()
                            val c = event.changes.firstOrNull() ?: break
                            if (!c.pressed) {
                                up = true
                            } else {
                                if ((c.position - last).getDistance() > touchSlop) moved = true
                                if (touchEnabled && moved) {
                                    val (x, y) = map(c.position)
                                    SessionBus.receiver.sendTouch("move", x, y)
                                }
                                last = c.position
                            }
                            c.consume()
                        }
                        val now = System.currentTimeMillis()
                        if (touchEnabled) {
                            val (x, y) = map(last)
                            SessionBus.receiver.sendTouch("up", x, y)
                            if (!moved && now - downTime < 250) {
                                if (now - lastTap < 320) controls = !controls
                                lastTap = now
                            }
                        } else if (!moved) {
                            controls = !controls
                        }
                    }
                }
        )
        }

        CompositionLocalProvider(LocalGlass provides LocalGlass.current.copy(backdrop = playerBackdrop)) {
        // notification peek chips
        Column(
            Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 74.dp, start = 24.dp, end = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            notifications.forEach { n ->
                androidx.compose.animation.AnimatedVisibility(
                    visible = true,
                    enter = slideInVertically { -it / 2 } + fadeIn(),
                    exit = fadeOut()
                ) {
                    Column(
                        Modifier.liquidGlass(capsule(), blurDp = 8f).padding(horizontal = 18.dp, vertical = 10.dp)
                    ) {
                        Text(n.title, style = MaterialTheme.typography.labelMedium, color = colors.fg, maxLines = 1)
                        if (n.text.isNotEmpty()) {
                            Text(n.text, style = MaterialTheme.typography.bodySmall, color = colors.muted, maxLines = 1)
                        }
                    }
                }
            }
        }

        // top control bar
        AnimatedVisibility(
            visible = controls && !fakeOff,
            enter = slideInVertically { -it } + fadeIn(),
            exit = slideOutVertically { -it } + fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Row(
                Modifier
                    .statusBarsPadding()
                    .padding(top = 12.dp, start = 16.dp, end = 16.dp)
                    .liquidGlass(capsule(), blurDp = 8f)
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f, fill = false)) {
                    Text(
                        (state as? ReceiverState.Streaming)?.name ?: "Sender",
                        style = MaterialTheme.typography.titleMedium, color = colors.fg, maxLines = 1
                    )
                    Text(
                        "${stats.fps} fps · ${stats.kbps / 1000f} Mbps · ${stats.rttMs} ms",
                        style = MaterialTheme.typography.labelSmall, color = colors.muted
                    )
                }
                Spacer(Modifier.width(14.dp))
                GlassIconButton(onClick = onExit, size = 38.dp) {
                    Icon(Icons.Rounded.Close, "Exit display", tint = colors.fg, modifier = Modifier.size(18.dp))
                }
            }
        }

        // bottom control bar
        AnimatedVisibility(
            visible = controls && !fakeOff,
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Column(
                Modifier
                    .navigationBarsPadding()
                    .padding(bottom = 16.dp, start = 16.dp, end = 16.dp)
                    .widthIn(max = 480.dp)
                    .fillMaxWidth()
                    .liquidGlass(capsule(), blurDp = 8f)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                GlassSegmented(
                    options = listOf("Fit", "Fill", "Stretch", "Smart"),
                    selected = displayMode.ordinal,
                    onSelect = { Prefs.setDisplayMode(DisplayMode.entries[it]) },
                    small = true
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    GlassIconButton(onClick = { Prefs.setBool("remoteTouch", !touchEnabled, Prefs.remoteTouch) }, size = 42.dp) {
                        Icon(
                            Icons.Rounded.TouchApp, "Remote touch",
                            tint = if (touchEnabled) colors.fg else colors.faint,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    GlassIconButton(onClick = { textDialog = true }, size = 42.dp) {
                        Icon(Icons.Rounded.Keyboard, "Type", tint = colors.fg, modifier = Modifier.size(20.dp))
                    }
                    GlassIconButton(onClick = { SessionBus.receiver.requestClipboard() }, size = 42.dp) {
                        Icon(Icons.Rounded.ContentPaste, "Paste from sender", tint = colors.fg, modifier = Modifier.size(20.dp))
                    }
                    GlassIconButton(onClick = { fakeOff = true }, size = 42.dp) {
                        Icon(Icons.Rounded.Brightness2, "Screen off", tint = colors.fg, modifier = Modifier.size(20.dp))
                    }
                }
                if (touchEnabled) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        GlassButton(onClick = { SessionBus.receiver.sendKey("back") }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, null, Modifier.size(16.dp)); Text("Back", style = MaterialTheme.typography.labelMedium)
                        }
                        GlassButton(onClick = { SessionBus.receiver.sendKey("home") }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
                            Icon(Icons.Rounded.Home, null, Modifier.size(16.dp)); Text("Home", style = MaterialTheme.typography.labelMedium)
                        }
                        GlassButton(onClick = { SessionBus.receiver.sendKey("recents") }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
                            Text("Recents", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
        }

        // fake-off overlay
        if (fakeOff) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            val t0 = System.currentTimeMillis()
                            var up = false
                            while (!up) {
                                val e = awaitPointerEvent()
                                if (e.changes.all { !it.pressed }) up = true
                                e.changes.forEach { it.consume() }
                            }
                            val now = System.currentTimeMillis()
                            if (now - lastTap < 320 && now - t0 < 250) fakeOff = false
                            lastTap = now
                        }
                    }
            )
        }
    }

    if (textDialog) {
        GlassDialog(onDismiss = { textDialog = false }) {
            Text("Type on sender", style = MaterialTheme.typography.titleLarge, color = colors.fg)
            GlassTextField(textInput, { textInput = it }, "Text to send…")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                GlassButton(onClick = { textDialog = false }, modifier = Modifier.weight(1f)) { Text("Cancel") }
                GlassButton(
                    onClick = {
                        SessionBus.receiver.sendText(textInput)
                        textInput = ""
                        textDialog = false
                    },
                    prominent = true, modifier = Modifier.weight(1f)
                ) { Text("Send") }
            }
        }
    }
}
