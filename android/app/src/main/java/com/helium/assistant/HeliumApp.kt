package com.helium.assistant

import android.app.Application
import com.helium.assistant.alerts.AlertHelper

class HeliumApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AlertHelper.ensureChannel(this)
    }
}
