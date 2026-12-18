package com.b612.echoes.platform

import android.app.Application
import com.pico.spatial.ui.foundation.dsl.launch
import com.b612.echoes.mainApp

class SpatialApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        launch(::mainApp)
    }
}
