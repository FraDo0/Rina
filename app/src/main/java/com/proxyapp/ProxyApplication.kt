package com.proxyapp

import android.app.Application
import com.proxyapp.util.Logger

/**
 * Application entry point.  Initializes the global logger and primes the
 * default profile set on first run.
 */
class ProxyApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        Logger.i(TAG, "ProxyApplication created")
    }

    companion object {
        private const val TAG = "ProxyApp"
    }
}
