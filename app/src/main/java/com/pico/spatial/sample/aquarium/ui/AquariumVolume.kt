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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.sample.aquarium.ecs.BoidSystem
import com.pico.spatial.sample.aquarium.ecs.BubbleSystem
import com.pico.spatial.sample.aquarium.ecs.TailWagSystem
import com.pico.spatial.sample.aquarium.scene.AQUARIUM_WINDOW_DP
import com.pico.spatial.sample.aquarium.scene.AquariumConfig
import com.pico.spatial.sample.aquarium.scene.AquariumScene
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.dsl.registerSystem
import com.pico.spatial.ui.foundation.dsl.unregisterSystem
import com.pico.spatial.ui.foundation.gesture.TargetEntity
import com.pico.spatial.ui.foundation.gesture.detectSpatialTapGesture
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
    val windowSizeMeters = remember(converter) {
        converter.dpToLength(AQUARIUM_WINDOW_DP.dp, LengthUnit.Meters)
    }
    val scene = remember(windowSizeMeters) { AquariumScene(windowSizeMeters) }
    var fishCount by remember { mutableStateOf(AquariumConfig.FISH.size) }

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
                .pointerInput(scene) {
                    detectSpatialTapGesture(context, TargetEntity.any()) { tap ->
                        scene.onTapped(tap.targetEntity)
                    }
                },
            initial = { content, _ -> scene.build(content) },
        )

        AquariumPanel(
            fishCount = fishCount,
            onAddFish = {
                if (scene.addRandomFish()) fishCount += 1
            },
            modifier = Modifier.align(Alignment.TopStart).padding(28.dp),
        )
    }
}

@Composable
private fun AquariumPanel(
    fishCount: Int,
    onAddFish: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .background(Color(0xF2FFFFFF), RoundedCornerShape(24.dp))
            .padding(horizontal = 22.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(text = "Aquarium", fontSize = 30.sp)
        Text(text = "Fish: $fishCount", fontSize = 17.sp)
        Text(text = "Tap a fish to make it dart", fontSize = 14.sp)
        Button(onClick = onAddFish) {
            Text(text = "Add fish", fontSize = 16.sp)
        }
    }
}
