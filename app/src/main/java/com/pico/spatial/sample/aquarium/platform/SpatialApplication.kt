package com.pico.spatial.sample.aquarium.platform

import android.app.Application
import com.pico.spatial.sample.aquarium.mainApp
import com.pico.spatial.ui.foundation.dsl.launch

class SpatialApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        launch(::mainApp)
    }
}
