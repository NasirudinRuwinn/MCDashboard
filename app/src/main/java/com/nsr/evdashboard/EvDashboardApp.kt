package com.nsr.evdashboard

import android.app.Application
import android.content.Context
import android.content.res.Configuration

/**
 * Application class; owns the single [AppContainer] for the process. Registered in the manifest
 * with `android:name=".EvDashboardApp"`.
 */
class EvDashboardApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }

    /** Keeps [AppContainer.systemDarkMode] in sync with the system dark mode setting. */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (::container.isInitialized) container.updateSystemDarkMode(newConfig)
    }
}

/** The app's [AppContainer], reachable from any [Context] of this app. */
val Context.appContainer: AppContainer
    get() = (applicationContext as EvDashboardApp).container
