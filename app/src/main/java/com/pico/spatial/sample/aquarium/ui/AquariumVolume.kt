package com.pico.spatial.sample.aquarium.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.sample.aquarium.ecs.BoidSystem
import com.pico.spatial.sample.aquarium.ecs.BubbleSystem
import com.pico.spatial.sample.aquarium.ecs.TailWagSystem
import com.pico.spatial.sample.aquarium.scene.AQUARIUM_WINDOW_DP
import com.pico.spatial.sample.aquarium.scene.AquariumConfig
import com.pico.spatial.sample.aquarium.scene.AquariumScene
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.dsl.registerSystem
import com.pico.spatial.ui.foundation.dsl.unregisterSystem
import com.pico.spatial.ui.foundation.gesture.TargetEntity
import com.pico.spatial.ui.foundation.gesture.detectSpatialDragGesture
import com.pico.spatial.ui.platform.LengthUnit
import com.pico.spatial.ui.platform.LocalPhysicalLengthConverter

/**
 * The 3D content of the volumetric window plus a small 2D control panel.
 *
 * The scene is built in metres: the physical length of the window is queried from the platform, so
 * the tank keeps real-world proportions regardless of the window's on-device size.
 */
@Composable
fun AquariumVolume(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val converter = LocalPhysicalLengthConverter.current
    val density = LocalDensity.current
    val windowSizeMeters = remember(converter) {
        converter.dpToLength(AQUARIUM_WINDOW_DP.dp, LengthUnit.Meters)
    }
    val scene = remember(windowSizeMeters) { AquariumScene(windowSizeMeters) }
    val movableTargets = remember(scene) { TargetEntity.any(scene::isMovable) }

    DisposableEffect(scene) {
        registerSystem<BoidSystem>()
        registerSystem<TailWagSystem>()
        registerSystem<BubbleSystem>()
        onDispose {
            unregisterSystem<BubbleSystem>()
            unregisterSystem<TailWagSystem>()
            unregisterSystem<BoidSystem>()
            scene.dispose()
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        SpatialView(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(scene, movableTargets, density, converter) {
                    detectSpatialDragGesture(
                        context = context,
                        targetedToEntity = movableTargets,
                        onDragStart = { _, drag -> scene.beginDrag(drag.targetEntity) },
                        onDragEnd = { drag -> scene.endDrag(drag.targetEntity) },
                        onDragCancel = { drag -> scene.endDrag(drag.targetEntity) },
                    ) { drag ->
                        val x = with(density) {
                            converter.dpToLength(drag.dragAmount.x.toDp(), LengthUnit.Meters)
                        }
                        val y = with(density) {
                            converter.dpToLength(drag.dragAmount.y.toDp(), LengthUnit.Meters)
                        }
                        val z = with(density) {
                            converter.dpToLength(drag.dragAmount.z.toDp(), LengthUnit.Meters)
                        }
                        scene.dragBy(drag.targetEntity, Vector3(x, -y, z))
                    }
                },
            initial = { content, _ -> scene.build(content) },
        )

        AquariumPanel(
            modifier = Modifier.align(Alignment.TopStart).padding(28.dp),
        )
    }
}

@Composable
private fun AquariumPanel(
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .background(Color(0xF2FFFFFF), RoundedCornerShape(24.dp))
            .padding(horizontal = 22.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(text = "Aquarium", fontSize = 30.sp)
        Text(text = "Fish: ${AquariumConfig.FISH.size}", fontSize = 17.sp)
        Text(text = "Gaze to highlight, then drag fish and decor", fontSize = 14.sp)
    }
}
