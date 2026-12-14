package com.zulfakar.kidshome.companion

import android.app.Application

class CompanionApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Downloads.init(this)
    }
}
