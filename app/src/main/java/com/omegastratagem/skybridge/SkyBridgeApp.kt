package com.omegastratagem.skybridge

import android.app.Application
import android.util.Log

class SkyBridgeApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Log.i(TAG, "SkyBridge v1.0 — Omega-Stratagem")
    }

    companion object {
        const val TAG = "SkyBridge"
    }
}
