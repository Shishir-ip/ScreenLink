package com.shishir.screenlink.data

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.random.Random

enum class ThemeMode { AUTO, LIGHT, DARK }
enum class Quality { SMOOTH, BALANCED, SHARP }
enum class DisplayMode { FIT, FILL, STRETCH, SMART }

object Prefs {
    private lateinit var sp: SharedPreferences

    val themeMode = MutableStateFlow(ThemeMode.AUTO)
    val quality = MutableStateFlow(Quality.BALANCED)
    val displayMode = MutableStateFlow(DisplayMode.SMART)
    val gameMode = MutableStateFlow(false)
    val adaptiveBitrate = MutableStateFlow(true)
    val autoReconnect = MutableStateFlow(true)
    val rotationSync = MutableStateFlow(true)
    val notifPeek = MutableStateFlow(true)
    val clipboardSync = MutableStateFlow(true)
    val audioForward = MutableStateFlow(true)
    val remoteTouch = MutableStateFlow(false)
    val reduceEffects = MutableStateFlow(false)
    val discoverable = MutableStateFlow(true)
    val deviceName = MutableStateFlow(Build.MODEL ?: "Android")
    val receiverPin = MutableStateFlow("0000")
    val lastHost = MutableStateFlow("")
    val lastPort = MutableStateFlow(47821)
    val lastName = MutableStateFlow("")
    val lastPin = MutableStateFlow("")

    fun init(context: Context) {
        sp = context.getSharedPreferences("screenlink", Context.MODE_PRIVATE)
        themeMode.value = ThemeMode.valueOf(sp.getString("theme", "AUTO")!!)
        quality.value = Quality.valueOf(sp.getString("quality", "BALANCED")!!)
        displayMode.value = DisplayMode.valueOf(sp.getString("displayMode", "SMART")!!)
        gameMode.value = sp.getBoolean("gameMode", false)
        adaptiveBitrate.value = sp.getBoolean("adaptiveBitrate", true)
        autoReconnect.value = sp.getBoolean("autoReconnect", true)
        rotationSync.value = sp.getBoolean("rotationSync", true)
        notifPeek.value = sp.getBoolean("notifPeek", true)
        clipboardSync.value = sp.getBoolean("clipboardSync", true)
        audioForward.value = sp.getBoolean("audioForward", true)
        remoteTouch.value = sp.getBoolean("remoteTouch", false)
        reduceEffects.value = sp.getBoolean("reduceEffects", false)
        discoverable.value = sp.getBoolean("discoverable", true)
        deviceName.value = sp.getString("deviceName", Build.MODEL ?: "Android")!!
        receiverPin.value = sp.getString("receiverPin", null)
            ?: String.format("%04d", Random.nextInt(10000)).also { sp.edit().putString("receiverPin", it).apply() }
        lastHost.value = sp.getString("lastHost", "")!!
        lastPort.value = sp.getInt("lastPort", 47821)
        lastName.value = sp.getString("lastName", "")!!
        lastPin.value = sp.getString("lastPin", "")!!
    }

    fun setTheme(v: ThemeMode) { themeMode.value = v; sp.edit().putString("theme", v.name).apply() }
    fun setQuality(v: Quality) { quality.value = v; sp.edit().putString("quality", v.name).apply() }
    fun setDisplayMode(v: DisplayMode) { displayMode.value = v; sp.edit().putString("displayMode", v.name).apply() }
    fun setBool(key: String, v: Boolean, flow: MutableStateFlow<Boolean>) {
        flow.value = v; sp.edit().putBoolean(key, v).apply()
    }
    fun setDeviceName(v: String) { deviceName.value = v; sp.edit().putString("deviceName", v).apply() }
    fun setReceiverPin(v: String) { receiverPin.value = v; sp.edit().putString("receiverPin", v).apply() }
    fun rememberDevice(host: String, port: Int, name: String, pin: String) {
        lastHost.value = host; lastPort.value = port; lastName.value = name; lastPin.value = pin
        sp.edit().putString("lastHost", host).putInt("lastPort", port)
            .putString("lastName", name).putString("lastPin", pin).apply()
    }
}
