package com.shishir.screenlink.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shishir.screenlink.BuildConfig
import com.shishir.screenlink.R
import com.shishir.screenlink.data.Prefs
import com.shishir.screenlink.data.Quality
import com.shishir.screenlink.data.ThemeMode
import com.shishir.screenlink.sender.TouchAccessibilityService
import com.shishir.screenlink.ui.glass.GlassButton
import com.shishir.screenlink.ui.glass.GlassCard
import com.shishir.screenlink.ui.glass.GlassDialog
import com.shishir.screenlink.ui.glass.GlassSegmented
import com.shishir.screenlink.ui.glass.GlassSwitch
import com.shishir.screenlink.ui.glass.GlassTextField
import com.shishir.screenlink.ui.glass.liquidGlass
import com.shishir.screenlink.ui.theme.LocalGlass
import com.shishir.screenlink.update.UpdateState
import com.shishir.screenlink.update.Updater

@Composable
fun SettingsScreen() {
    val context = LocalContext.current
    val colors = LocalGlass.current.colors

    val theme by Prefs.themeMode.collectAsState()
    val reduce by Prefs.reduceEffects.collectAsState()
    val quality by Prefs.quality.collectAsState()
    val gameMode by Prefs.gameMode.collectAsState()
    val adaptive by Prefs.adaptiveBitrate.collectAsState()
    val audio by Prefs.audioForward.collectAsState()
    val rotation by Prefs.rotationSync.collectAsState()
    val touch by Prefs.remoteTouch.collectAsState()
    val clipboard by Prefs.clipboardSync.collectAsState()
    val notif by Prefs.notifPeek.collectAsState()
    val autoReconnect by Prefs.autoReconnect.collectAsState()
    val deviceName by Prefs.deviceName.collectAsState()
    val pin by Prefs.receiverPin.collectAsState()
    val updateState by Updater.state.collectAsState()

    var showUpdate by remember { mutableStateOf(false) }
    var editName by remember { mutableStateOf(false) }
    var nameInput by remember { mutableStateOf(deviceName) }
    var editPin by remember { mutableStateOf(false) }
    var pinInput by remember { mutableStateOf(pin) }
    var touchInfo by remember { mutableStateOf(false) }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .padding(horizontal = 20.dp)
            .padding(top = 20.dp, bottom = 150.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Settings", style = MaterialTheme.typography.headlineMedium, color = colors.fg)

        Section("Appearance") {
            GlassSegmented(
                options = listOf("Auto", "Light", "Dark"),
                selected = theme.ordinal,
                onSelect = { Prefs.setTheme(ThemeMode.entries[it]) },
                small = true
            )
            SettingRow("Reduce effects", "Solid surfaces instead of live glass — saves battery on older devices") {
                GlassSwitch(reduce, { Prefs.setBool("reduceEffects", it, Prefs.reduceEffects) })
            }
        }

        Section("Streaming") {
            Text("Default quality", style = MaterialTheme.typography.bodyLarge, color = colors.fg)
            GlassSegmented(
                options = listOf("Smooth", "Balanced", "Sharp"),
                selected = quality.ordinal,
                onSelect = { Prefs.setQuality(Quality.entries[it]) },
                small = true
            )
            SettingRow("Game mode", "60 fps with minimum encoder latency") {
                GlassSwitch(gameMode, { Prefs.setBool("gameMode", it, Prefs.gameMode) })
            }
            SettingRow("Adaptive bitrate", "Adjust quality when Wi-Fi weakens") {
                GlassSwitch(adaptive, { Prefs.setBool("adaptiveBitrate", it, Prefs.adaptiveBitrate) })
            }
            SettingRow("Forward audio", "Play the sender's sound on this device (Android 10+)") {
                GlassSwitch(audio, { Prefs.setBool("audioForward", it, Prefs.audioForward) })
            }
            SettingRow("Sync rotation", "Receiver follows the sender's orientation") {
                GlassSwitch(rotation, { Prefs.setBool("rotationSync", it, Prefs.rotationSync) })
            }
        }

        Section("Control & sharing") {
            SettingRow("Remote touch", "Control the sender from the receiver (needs accessibility)") {
                GlassSwitch(touch, { on ->
                    Prefs.setBool("remoteTouch", on, Prefs.remoteTouch)
                    if (on && !TouchAccessibilityService.isEnabled(context)) touchInfo = true
                })
            }
            SettingRow("Clipboard sync", "Share clipboard while ScreenLink is in foreground") {
                GlassSwitch(clipboard, { Prefs.setBool("clipboardSync", it, Prefs.clipboardSync) })
            }
            SettingRow("Notification peek", "Show sender notifications on the receiver") {
                GlassSwitch(notif, { on ->
                    Prefs.setBool("notifPeek", on, Prefs.notifPeek)
                    if (on) {
                        val enabled = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners") ?: ""
                        if (!enabled.contains(context.packageName)) {
                            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
                    }
                })
            }
        }

        Section("Connection") {
            SettingRow("Auto-reconnect", "Restore the link automatically if it drops") {
                GlassSwitch(autoReconnect, { Prefs.setBool("autoReconnect", it, Prefs.autoReconnect) })
            }
            ClickRow("Device name", deviceName) { nameInput = deviceName; editName = true }
            ClickRow("Receiver PIN", "••••  (tap to change)") { pinInput = pin; editPin = true }
        }

        Section("About") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(56.dp).liquidGlass(RoundedCornerShape(18.dp)), contentAlignment = Alignment.Center) {
                    Image(painterResource(R.drawable.ic_logo), null, Modifier.size(38.dp))
                }
                Spacer(Modifier.width(14.dp))
                Column {
                    Text("ScreenLink", style = MaterialTheme.typography.titleLarge, color = colors.fg)
                    Text("Version ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})", style = MaterialTheme.typography.bodySmall, color = colors.muted)
                }
            }
            Text("A wireless display for any Android. Monochrome Liquid Glass, end-to-end encrypted, built to feel native.",
                style = MaterialTheme.typography.bodyMedium, color = colors.muted)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.Person, null, tint = colors.muted, modifier = Modifier.size(16.dp))
                Text("Developed by ", style = MaterialTheme.typography.bodyMedium, color = colors.muted)
                Text("Shishir", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), color = colors.fg)
            }
            LinkRow(Icons.Rounded.Person, "GitHub profile", "github.com/Shishir-ip") {
                openUrl(context, "https://github.com/Shishir-ip")
            }
            LinkRow(Icons.Rounded.Code, "Source code", "github.com/Shishir-ip/ScreenLink") {
                openUrl(context, "https://github.com/Shishir-ip/ScreenLink")
            }
            GlassButton(
                onClick = { showUpdate = true; Updater.check() },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.SystemUpdate, null, Modifier.size(18.dp))
                Text("Check for updates")
            }
        }

        Text(
            "ScreenLink · free & open source · MIT License",
            style = MaterialTheme.typography.labelSmall,
            color = colors.faint,
            modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 4.dp)
        )
    }

    if (showUpdate) {
        GlassDialog(onDismiss = { if (updateState !is UpdateState.Downloading) { showUpdate = false; Updater.cancel() } }) {
            Text("Software update", style = MaterialTheme.typography.titleLarge, color = colors.fg)
            when (val u = updateState) {
                UpdateState.Idle, UpdateState.Checking -> Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CircularProgressIndicator(color = colors.fg, strokeWidth = 2.5.dp, modifier = Modifier.size(22.dp))
                    Text("Checking for updates…", style = MaterialTheme.typography.bodyMedium, color = colors.muted)
                }
                UpdateState.UpToDate -> {
                    Text("You're up to date.", style = MaterialTheme.typography.titleMedium, color = colors.fg)
                    Text("ScreenLink ${BuildConfig.VERSION_NAME} is the latest version.", style = MaterialTheme.typography.bodyMedium, color = colors.muted)
                    GlassButton(onClick = { showUpdate = false; Updater.cancel() }, modifier = Modifier.fillMaxWidth()) { Text("Done") }
                }
                is UpdateState.Available -> {
                    Text("ScreenLink ${u.version} is available.", style = MaterialTheme.typography.titleMedium, color = colors.fg)
                    if (u.notes.isNotEmpty()) {
                        Text(u.notes.take(400), style = MaterialTheme.typography.bodySmall, color = colors.muted)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        GlassButton(onClick = { showUpdate = false; Updater.cancel() }, modifier = Modifier.weight(1f)) { Text("Cancel") }
                        GlassButton(onClick = { Updater.download(context, u.url) }, prominent = true, modifier = Modifier.weight(1f)) { Text("Download") }
                    }
                }
                is UpdateState.Downloading -> {
                    Text("Downloading… ${u.percent}%", style = MaterialTheme.typography.titleMedium, color = colors.fg)
                    val animated by animateFloatAsState(u.percent / 100f, spring(0.9f, 300f), label = "dl")
                    LinearProgressIndicator(
                        progress = { animated },
                        modifier = Modifier.fillMaxWidth().height(8.dp).clip(CircleShape),
                        color = colors.fg,
                        trackColor = colors.hairline,
                        strokeCap = StrokeCap.Round
                    )
                    GlassButton(onClick = { Updater.cancel() }, modifier = Modifier.fillMaxWidth()) { Text("Cancel") }
                }
                is UpdateState.Ready -> {
                    Text("Download complete.", style = MaterialTheme.typography.titleMedium, color = colors.fg)
                    Text("Tap Install to open the system installer.", style = MaterialTheme.typography.bodyMedium, color = colors.muted)
                    GlassButton(onClick = { Updater.install(context, u.file) }, prominent = true, modifier = Modifier.fillMaxWidth()) { Text("Install") }
                }
                is UpdateState.Error -> {
                    Text("Update check failed", style = MaterialTheme.typography.titleMedium, color = colors.fg)
                    Text(u.message, style = MaterialTheme.typography.bodyMedium, color = colors.muted)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        GlassButton(onClick = { showUpdate = false; Updater.cancel() }, modifier = Modifier.weight(1f)) { Text("Close") }
                        GlassButton(onClick = { Updater.check() }, prominent = true, modifier = Modifier.weight(1f)) { Text("Retry") }
                    }
                }
            }
        }
    }

    if (editName) {
        GlassDialog(onDismiss = { editName = false }) {
            Text("Device name", style = MaterialTheme.typography.titleLarge, color = colors.fg)
            GlassTextField(nameInput, { nameInput = it }, "Name shown to other devices")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                GlassButton(onClick = { editName = false }, modifier = Modifier.weight(1f)) { Text("Cancel") }
                GlassButton(onClick = { if (nameInput.isNotBlank()) Prefs.setDeviceName(nameInput.trim()); editName = false }, prominent = true, modifier = Modifier.weight(1f)) { Text("Save") }
            }
        }
    }

    if (editPin) {
        GlassDialog(onDismiss = { editPin = false }) {
            Text("Receiver PIN", style = MaterialTheme.typography.titleLarge, color = colors.fg)
            Text("Senders must enter this PIN to connect to this device.", style = MaterialTheme.typography.bodyMedium, color = colors.muted)
            GlassTextField(pinInput, { if (it.length <= 4 && it.all { c -> c.isDigit() }) pinInput = it }, "4 digits")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                GlassButton(onClick = { editPin = false }, modifier = Modifier.weight(1f)) { Text("Cancel") }
                GlassButton(onClick = { if (pinInput.length == 4) Prefs.setReceiverPin(pinInput); editPin = false }, prominent = true, modifier = Modifier.weight(1f), enabled = pinInput.length == 4) { Text("Save") }
            }
        }
    }

    if (touchInfo) {
        GlassDialog(onDismiss = { touchInfo = false }) {
            Text("Enable remote touch", style = MaterialTheme.typography.titleLarge, color = colors.fg)
            Text("Android requires the ScreenLink accessibility service to forward touches and text. Enable “ScreenLink” in the next screen — it is only used while you are casting.",
                style = MaterialTheme.typography.bodyMedium, color = colors.muted)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                GlassButton(onClick = { touchInfo = false }, modifier = Modifier.weight(1f)) { Text("Later") }
                GlassButton(
                    onClick = {
                        touchInfo = false
                        context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    },
                    prominent = true, modifier = Modifier.weight(1f)
                ) { Text("Open settings") }
            }
        }
    }
}

private fun openUrl(context: android.content.Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: Exception) {}
}

@Composable
private fun Section(title: String, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    val colors = LocalGlass.current.colors
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            title.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = colors.faint,
            modifier = Modifier.padding(start = 6.dp, top = 6.dp)
        )
        GlassCard(Modifier.fillMaxWidth(), content = content)
    }
}

@Composable
private fun ClickRow(title: String, value: String, onClick: () -> Unit) {
    val colors = LocalGlass.current.colors
    val interaction = remember { MutableInteractionSource() }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(interaction, indication = null, onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = colors.fg)
            Text(value, style = MaterialTheme.typography.bodySmall, color = colors.muted)
        }
        Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, tint = colors.faint, modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun LinkRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, sub: String, onClick: () -> Unit) {
    val colors = LocalGlass.current.colors
    val interaction = remember { MutableInteractionSource() }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(interaction, indication = null, onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = colors.muted, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = colors.fg)
            Text(sub, style = MaterialTheme.typography.bodySmall, color = colors.muted)
        }
        Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, tint = colors.faint, modifier = Modifier.size(16.dp))
    }
}
