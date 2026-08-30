package com.github.shadowsocks

import android.app.Application

object AppServices {
    private var initialized = false
    lateinit var application: Application
        private set

    lateinit var profileRepository: ProfileRepository
        private set
    lateinit var frontProxyConfigStore: FrontProxyConfigStore
        private set
    lateinit var appSettingsStore: AppSettingsStore
        private set
    lateinit var coreDnsDefaultsProvider: CoreDnsDefaultsProvider
        private set
    lateinit var tunnelController: TunnelController
        private set

    fun initialize(application: Application) {
        if (initialized) return
        this.application = application
        profileRepository = RoomProfileRepository(application)
        appSettingsStore = AppSettingsStore(application)
        coreDnsDefaultsProvider = CoreDnsDefaultsProvider(application)
        frontProxyConfigStore = FrontProxyConfigStore(application)
        tunnelController = TunnelController(profileRepository)
        initialized = true
    }
}
