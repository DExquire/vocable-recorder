package com.vocable.recorder

import android.app.Application
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class VocableApp : Application() {

    @Inject
    lateinit var appStartup: AppStartup

    override fun onCreate() {
        super.onCreate()
        appStartup.run()
    }
}
