package com.shishir.screenlink.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.ScreenshotMonitor
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shishir.screenlink.R
import com.shishir.screenlink.SessionBus
import com.shishir.screenlink.data.Prefs
import com.shishir.screenlink.ui.glass.GlassButton
import com.shishir.screenlink.ui.glass.GlassCard
import com.shishir.screenlink.ui.glass.capsule
import com.shishir.screenlink.ui.glass.jiggle
import com.shishir.screenlink.ui.glass.liquidGlass
import com.shishir.screenlink.ui.glass.pressScale
import com.shishir.screenlink.ui.theme.LocalGlass

@Composable
fun HomeScreen(onSend: () -> Unit, onReceive: () -> Unit, onReconnect: () -> Unit) {
    val colors = LocalGlass.current.colors
    val lastName by Prefs.lastName.collectAsState()
    val lastHost by Prefs.lastHost.collectAsState()
    val deviceName by Prefs.deviceName.collectAsState()

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .padding(horizontal = 20.dp)
            .padding(top = 26.dp, bottom = 150.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(52.dp).liquidGlass(CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Image(painterResource(R.drawable.ic_logo), "ScreenLink", Modifier.size(34.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column {
                Text("ScreenLink", style = MaterialTheme.typography.displaySmall, color = colors.fg)
                Text("Your screen, on any screen.", style = MaterialTheme.typography.bodyMedium, color = colors.muted)
            }
        }

        Text(
            "This device · $deviceName",
            style = MaterialTheme.typography.labelMedium,
            color = colors.faint,
            modifier = Modifier.padding(top = 2.dp)
        )

        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val wide = maxWidth > 560.dp
            if (wide) {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    ModeCard("Send this screen", "Mirror this phone to a tablet, phone or any Android display.", Icons.Rounded.Cast, onSend, Modifier.weight(1f))
                    ModeCard("Receive a screen", "Turn this device into a wireless display for another phone.", Icons.Rounded.ScreenshotMonitor, onReceive, Modifier.weight(1f))
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    ModeCard("Send this screen", "Mirror this phone to a tablet, phone or any Android display.", Icons.Rounded.Cast, onSend, Modifier.fillMaxWidth())
                    ModeCard("Receive a screen", "Turn this device into a wireless display for another phone.", Icons.Rounded.ScreenshotMonitor, onReceive, Modifier.fillMaxWidth())
                }
            }
        }

        if (lastName.isNotEmpty() && lastHost.isNotEmpty()) {
            val interaction = remember { MutableInteractionSource() }
            GlassCard(Modifier.fillMaxWidth().pressScale(interaction).clickable(interaction, null) { onReconnect() }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(42.dp).liquidGlass(CircleShape), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Bolt, null, tint = colors.fg, modifier = Modifier.size(20.dp))
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Reconnect to $lastName", style = MaterialTheme.typography.titleMedium, color = colors.fg)
                        Text(lastHost, style = MaterialTheme.typography.bodySmall, color = colors.muted)
                    }
                    Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, tint = colors.muted)
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 4.dp)) {
            FeatureChip(Icons.Rounded.Lock, "Encrypted")
            FeatureChip(Icons.Rounded.Speed, "60 fps")
            FeatureChip(Icons.Rounded.Cast, "Android 10+")
        }

        Text(
            "Open ScreenLink on both devices, pick opposite modes, and connect over the same Wi-Fi, Wi-Fi Direct or a hotspot.",
            style = MaterialTheme.typography.bodySmall,
            color = colors.faint,
            modifier = Modifier.padding(top = 6.dp)
        )
    }
}

@Composable
private fun ModeCard(title: String, desc: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalGlass.current.colors
    val interaction = remember { MutableInteractionSource() }
    var longPressed by remember { mutableStateOf(false) }
    GlassCard(
        modifier
            .pressScale(interaction, 0.975f)
            .jiggle(longPressed)
            .pointerInput(longPressed) {
                detectTapGestures(
                    onPress = { offset ->
                        val press = PressInteraction.Press(offset)
                        interaction.tryEmit(press)
                        val released = tryAwaitRelease()
                        interaction.tryEmit(if (released) PressInteraction.Release(press) else PressInteraction.Cancel(press))
                    },
                    onTap = { if (longPressed) longPressed = false else onClick() },
                    onLongPress = { longPressed = true }
                )
            }
    ) {
        Box(Modifier.size(48.dp).liquidGlass(CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = colors.fg, modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.height(4.dp))
        Text(title, style = MaterialTheme.typography.headlineSmall, color = colors.fg)
        Text(desc, style = MaterialTheme.typography.bodyMedium, color = colors.muted)
        Row(
            Modifier.fillMaxWidth().padding(top = 6.dp),
            horizontalArrangement = Arrangement.End
        ) {
            Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, tint = colors.faint, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun FeatureChip(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String) {
    val colors = LocalGlass.current.colors
    Row(
        Modifier.liquidGlass(capsule(), withShadow = false).padding(horizontal = 13.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(icon, null, tint = colors.muted, modifier = Modifier.size(14.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = colors.muted)
    }
}
