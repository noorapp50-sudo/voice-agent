package com.seif.voiceagent

import android.app.Application

class AgentApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Prefs.init(this)
        KeyStore.init(this)
        LogStore.add("app", "التطبيق فتح")
    }
}
