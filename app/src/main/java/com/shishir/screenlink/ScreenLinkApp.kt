package com.shishir.screenlink

import android.app.Application
import com.shishir.screenlink.data.Prefs

class ScreenLinkApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Prefs.init(this)
        SessionBus.init(this)
    }
}
