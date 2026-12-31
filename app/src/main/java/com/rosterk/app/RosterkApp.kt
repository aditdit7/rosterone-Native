package com.rosterk.app

import android.app.Application

class RosterkApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Api.init(this)
        Push.channels(this)
    }
}
