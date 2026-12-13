package com.my.apk

import android.app.Application

class SmartEarningApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppLanguageManager.init(this)
        AntiCrackShield.install(this)
        if (BuildConfig.APP_EDITION != "META_IG" && BuildConfig.APP_EDITION != "DARK_WEB") {
            ensureFirebaseInitialized(this)
        }
        if (BuildConfig.APP_EDITION != "DARK_WEB") {
            MetaCreateRateGuard.init(this)
        }
        AntiCaptureShield.init(this)
        AuthIntegrityGuard.install(this)
    }
}
