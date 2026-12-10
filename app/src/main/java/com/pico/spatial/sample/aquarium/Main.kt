package com.pico.spatial.sample.aquarium

import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.pico.spatial.sample.aquarium.scene.AQUARIUM_CONTAINER_HEIGHT_DP
import com.pico.spatial.sample.aquarium.scene.AQUARIUM_CONTAINER_WIDTH_DP
import com.pico.spatial.sample.aquarium.scene.AQUARIUM_WINDOW_DP
import com.pico.spatial.sample.aquarium.ui.AquariumVolume
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.foundation.dsl.DefaultWindowContainer
import com.pico.spatial.ui.foundation.dsl.SpatialAppScope

/**
 * Entry point of the app. The window itself is declared in AndroidManifest.xml as a volumetric
 * container (style=2, 1600x1400x1200 dp). The extra room holds the 3D shelf and trash.
 */
fun mainApp(scope: SpatialAppScope) =
    with(scope) {
        DefaultWindowContainer {
            PicoTheme {
                AquariumVolume(
                    modifier =
                        Modifier.windowConstraints(
                            width = AQUARIUM_CONTAINER_WIDTH_DP.dp,
                            height = AQUARIUM_CONTAINER_HEIGHT_DP.dp,
                            depth = AQUARIUM_WINDOW_DP.dp,
                        )
                )
            }
        }
    }
