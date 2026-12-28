package com.b612.echoes.platform

import android.content.Intent
import android.os.Bundle
import com.b612.echoes.BuildConfig
import com.pico.spatial.ui.platform.stub.SpatialLaunchActivity

class LaunchActivity : SpatialLaunchActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        initialDemoMode = demoMode(intent)
        super.onCreate(savedInstanceState)
    }

    override fun onNewIntent(intent: Intent) {
        initialDemoMode = demoMode(intent)
        setIntent(intent)
        super.onNewIntent(intent)
    }

    private fun demoMode(intent: Intent?): String? {
        if (!BuildConfig.ENABLE_DEMO_EXTRAS) return null
        return when (val mode = intent?.getStringExtra("demo_mode")) {
            "pier", "journey", "reel", "landing", "berth", "sun_station", "boarding", "cockpit",
            "tour", "autopilot", "rose", "twilight", "ring", "well", "ridge", "station", "shadow", "finale",
            "awaken", "sunset", "shortwave", "finale_wide",
            "sahara_noon", "sahara_sunset", "sahara_night", "rose_surface", "rose_surface_night" -> mode
            else -> null
        }
    }

    companion object {
        @Volatile var initialDemoMode: String? = null
            private set
    }
}
