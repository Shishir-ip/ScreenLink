package com.shishir.screenlink.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.shishir.screenlink.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

sealed class UpdateState {
    data object Idle : UpdateState()
    data object Checking : UpdateState()
    data object UpToDate : UpdateState()
    data class Available(val version: String, val url: String, val notes: String, val sizeBytes: Long) : UpdateState()
    data class Downloading(val percent: Int) : UpdateState()
    data class Ready(val file: File) : UpdateState()
    data class Error(val message: String) : UpdateState()
}

object Updater {
    private const val API = "https://api.github.com/repos/Shishir-ip/ScreenLink/releases/latest"
    val state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var downloadJob: Job? = null

    fun check() {
        if (state.value is UpdateState.Checking || state.value is UpdateState.Downloading) return
        state.value = UpdateState.Checking
        scope.launch {
            try {
                val conn = URL(API).openConnection() as HttpURLConnection
                conn.setRequestProperty("Accept", "application/vnd.github+json")
                conn.setRequestProperty("User-Agent", "ScreenLink-Android")
                conn.connectTimeout = 12000
                conn.readTimeout = 12000
                val code = conn.responseCode
                if (code == 404) {
                    // No releases published yet
                    state.value = UpdateState.UpToDate
                    return@launch
                }
                if (code != 200) {
                    state.value = UpdateState.Error("GitHub returned $code")
                    return@launch
                }
                val json = JSONObject(conn.inputStream.bufferedReader().readText())
                val tag = json.optString("tag_name", "").trimStart('v', 'V')
                val notes = json.optString("body", "")
                var apkUrl = ""
                var size = 0L
                val assets = json.optJSONArray("assets")
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val a = assets.getJSONObject(i)
                        if (a.optString("name").endsWith(".apk")) {
                            apkUrl = a.optString("browser_download_url")
                            size = a.optLong("size")
                            break
                        }
                    }
                }
                state.value = if (isNewer(tag, BuildConfig.VERSION_NAME) && apkUrl.isNotEmpty()) {
                    UpdateState.Available(tag, apkUrl, notes, size)
                } else {
                    UpdateState.UpToDate
                }
            } catch (e: Exception) {
                state.value = UpdateState.Error(e.message ?: "Network error")
            }
        }
    }

    fun download(context: Context, url: String) {
        if (state.value is UpdateState.Downloading) return
        state.value = UpdateState.Downloading(0)
        downloadJob = scope.launch {
            var conn: HttpURLConnection? = null
            try {
                val dir = File(context.cacheDir, "update").apply { mkdirs() }
                val out = File(dir, "screenlink-update.apk")
                conn = URL(url).openConnection() as HttpURLConnection
                conn.instanceFollowRedirects = true
                conn.connectTimeout = 15000
                conn.readTimeout = 30000
                conn.setRequestProperty("User-Agent", "ScreenLink-Android")
                val total = conn.contentLengthLong.coerceAtLeast(1L)
                conn.inputStream.use { input ->
                    out.outputStream().use { output ->
                        val buf = ByteArray(64 * 1024)
                        var done = 0L
                        var lastPct = -1
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            output.write(buf, 0, n)
                            done += n
                            val pct = (done * 100 / total).toInt().coerceIn(0, 100)
                            if (pct != lastPct) {
                                lastPct = pct
                                state.value = UpdateState.Downloading(pct)
                            }
                        }
                    }
                }
                state.value = UpdateState.Ready(out)
            } catch (e: Exception) {
                state.value = UpdateState.Error(e.message ?: "Download failed")
            } finally {
                conn?.disconnect()
            }
        }
    }

    fun cancel() {
        downloadJob?.cancel()
        downloadJob = null
        state.value = UpdateState.Idle
    }

    fun install(context: Context, file: File) {
        if (Build.VERSION.SDK_INT >= 26 && !context.packageManager.canRequestPackageInstalls()) {
            val i = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(i)
            return
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    private fun isNewer(remote: String, local: String): Boolean {
        val r = remote.split('.').map { it.toIntOrNull() ?: 0 }
        val l = local.split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(r.size, l.size)) {
            val a = r.getOrElse(i) { 0 }; val b = l.getOrElse(i) { 0 }
            if (a != b) return a > b
        }
        return false
    }
}
