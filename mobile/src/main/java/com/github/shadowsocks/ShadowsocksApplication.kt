package com.github.shadowsocks

import android.app.Application

class ShadowsocksApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AppServices.initialize(this)
        NetworkAutoSwitch.restore(this)
    }
}
