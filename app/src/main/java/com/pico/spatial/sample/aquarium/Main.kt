package com.pico.spatial.sample.aquarium

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.pico.spatial.sample.aquarium.scene.AQUARIUM_CONTAINER_WIDTH_DP
import com.pico.spatial.sample.aquarium.scene.AQUARIUM_CONTAINER_MAX_DEPTH_DP
import com.pico.spatial.sample.aquarium.scene.AQUARIUM_CONTAINER_MAX_HEIGHT_DP
import com.pico.spatial.sample.aquarium.scene.AQUARIUM_CONTAINER_MAX_SCALE
import com.pico.spatial.sample.aquarium.scene.AQUARIUM_CONTAINER_MAX_WIDTH_DP
import com.pico.spatial.sample.aquarium.scene.AQUARIUM_CONTAINER_MIN_DEPTH_DP
import com.pico.spatial.sample.aquarium.scene.AQUARIUM_CONTAINER_MIN_HEIGHT_DP
import com.pico.spatial.sample.aquarium.scene.AQUARIUM_CONTAINER_MIN_SCALE
import com.pico.spatial.sample.aquarium.scene.AQUARIUM_CONTAINER_MIN_WIDTH_DP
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
                BoxWithConstraints(
                    modifier =
                        Modifier.windowConstraints(
                            minWidth = AQUARIUM_CONTAINER_MIN_WIDTH_DP.dp,
                            minHeight = AQUARIUM_CONTAINER_MIN_HEIGHT_DP.dp,
                            minDepth = AQUARIUM_CONTAINER_MIN_DEPTH_DP.dp,
                            maxWidth = AQUARIUM_CONTAINER_MAX_WIDTH_DP.dp,
                            maxHeight = AQUARIUM_CONTAINER_MAX_HEIGHT_DP.dp,
                            maxDepth = AQUARIUM_CONTAINER_MAX_DEPTH_DP.dp,
                        ).fillMaxSize()
                ) {
                    val uniformScale =
                        (maxWidth.value / AQUARIUM_CONTAINER_WIDTH_DP.toFloat())
                            .coerceIn(
                                AQUARIUM_CONTAINER_MIN_SCALE,
                                AQUARIUM_CONTAINER_MAX_SCALE,
                            )
                    AquariumVolume(
                        modifier = Modifier.fillMaxSize(),
                        uniformScale = uniformScale,
                    )
                }
            }
        }
    }
