package com.pico.spatial.sample.aquarium.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.core.coordinate.SpatialCoordinateSpaceConverter
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ViewCoordinateSpace
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.sample.aquarium.ecs.BoidSystem
import com.pico.spatial.sample.aquarium.ecs.BubbleSystem
import com.pico.spatial.sample.aquarium.ecs.FishStatsFollowSystem
import com.pico.spatial.sample.aquarium.ecs.PopAnimationSystem
import com.pico.spatial.sample.aquarium.ecs.SinkSystem
import com.pico.spatial.sample.aquarium.ecs.TailWagSystem
import com.pico.spatial.sample.aquarium.ecs.WaterRippleSystem
import com.pico.spatial.sample.aquarium.scene.AQUARIUM_WINDOW_DP
import com.pico.spatial.sample.aquarium.scene.AquariumScene
import com.pico.spatial.sample.aquarium.scene.AquariumUiState
import com.pico.spatial.sample.aquarium.scene.FishStatsUi
import com.pico.spatial.ui.design.LinearProgressIndicator
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.dsl.registerSystem
import com.pico.spatial.ui.foundation.dsl.unregisterSystem
import com.pico.spatial.ui.foundation.gesture.SpatialPointerInfo
import com.pico.spatial.ui.foundation.gesture.TargetEntity
import com.pico.spatial.ui.foundation.gesture.detectSpatialPointerEvent
import com.pico.spatial.ui.foundation.gesture.detectSpatialTapGesture
import com.pico.spatial.ui.platform.LengthUnit
import com.pico.spatial.ui.platform.LocalPhysicalLengthConverter
import kotlinx.coroutines.delay

private const val STATS_PANEL_ID = "aquarium-fish-stats"
private const val DRAG_START_DISTANCE_METERS = 0.004f

private data class PointerDragState(
    val hit: Entity,
    var lastPosition: Vector3,
    var accumulatedDelta: Vector3 = Vector3.ZERO,
    var sessionKey: Entity? = null,
)

private fun Vector3.lengthSquared(): Float = x * x + y * y + z * z

/** The 3D aquarium, its 3D inventory shelf, trash target, and fish status attachment. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AquariumVolume(modifier: Modifier = Modifier, uniformScale: Float = 1f) {
    val context = LocalContext.current
    val converter = LocalPhysicalLengthConverter.current
    val density = LocalDensity.current
    val windowSizeMeters = remember(converter) {
        converter.dpToLength(AQUARIUM_WINDOW_DP.dp, LengthUnit.Meters)
    }
    val scene = remember(windowSizeMeters) { AquariumScene(windowSizeMeters) }
    val coordinateConverter = remember { mutableStateOf<SpatialCoordinateSpaceConverter?>(null) }
    val draggableTargets = remember(scene) { TargetEntity.any(scene::isDraggable) }
    val tappableTargets = remember(scene) { TargetEntity.any(scene::isTappable) }

    var uiState by remember { mutableStateOf(AquariumUiState()) }

    fun SpatialPointerInfo.positionInMeters(): Vector3 =
        Vector3(
            x = with(density) { converter.dpToLength(x.toDp(), LengthUnit.Meters) },
            y = with(density) { -converter.dpToLength(y.toDp(), LengthUnit.Meters) },
            z = with(density) { converter.dpToLength(z.toDp(), LengthUnit.Meters) },
        )

    fun Modifier.multiObjectDrag(): Modifier =
        pointerInput(scene, draggableTargets, density, converter) {
            val pointers = linkedMapOf<PointerId, PointerDragState>()
            try {
                detectSpatialPointerEvent(
                    context = context,
                    targetedToEntity = draggableTargets,
                ) { events ->
                    var consumedDragEvent = false
                    events.forEach { pointer ->
                        val pointerId = pointer.pointerId
                        val position = pointer.positionInMeters()
                        when {
                            pointer.isDownEvent() -> {
                                val hit = pointer.targetedEntity
                                if (hit != null && pointers.size < 2) {
                                    pointers[pointerId] = PointerDragState(hit, position)
                                }
                            }

                            pointer.isUpEvent() || !pointer.pressed -> {
                                pointers.remove(pointerId)?.sessionKey?.let { sessionKey ->
                                    consumedDragEvent = true
                                    scene.endDrag(sessionKey)
                                }
                            }

                            else -> {
                                val state = pointers[pointerId] ?: return@forEach
                                val delta = position - state.lastPosition
                                state.lastPosition = position
                                if (state.sessionKey == null) {
                                    state.accumulatedDelta += delta
                                    if (
                                        state.accumulatedDelta.lengthSquared() >=
                                            DRAG_START_DISTANCE_METERS * DRAG_START_DISTANCE_METERS
                                    ) {
                                        scene.beginDrag(state.hit, state.accumulatedDelta)?.let { sessionKey ->
                                            state.sessionKey = sessionKey
                                            consumedDragEvent = true
                                        }
                                    }
                                } else {
                                    scene.dragBy(state.sessionKey, delta)
                                    consumedDragEvent = true
                                }
                            }
                        }
                    }
                    consumedDragEvent || pointers.values.any { it.sessionKey != null }
                }
            } finally {
                pointers.values.mapNotNull { it.sessionKey }.distinct().forEach(scene::cancelDrag)
            }
        }

    DisposableEffect(scene) {
        scene.onUiStateChanged = { uiState = it }
        registerSystem<BoidSystem>()
        registerSystem<TailWagSystem>()
        registerSystem<BubbleSystem>()
        registerSystem<SinkSystem>()
        registerSystem<PopAnimationSystem>()
        registerSystem<WaterRippleSystem>()
        registerSystem<FishStatsFollowSystem>()
        onDispose {
            scene.onUiStateChanged = null
            coordinateConverter.value = null
            unregisterSystem<FishStatsFollowSystem>()
            unregisterSystem<WaterRippleSystem>()
            unregisterSystem<PopAnimationSystem>()
            unregisterSystem<SinkSystem>()
            unregisterSystem<BubbleSystem>()
            unregisterSystem<TailWagSystem>()
            unregisterSystem<BoidSystem>()
            scene.dispose()
        }
    }

    LaunchedEffect(scene) {
        while (true) {
            delay(1_000)
            scene.tick(1f)
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        SpatialView(
            modifier =
                Modifier.fillMaxSize()
                    .pointerInput(scene, tappableTargets) {
                        detectSpatialTapGesture(context, tappableTargets) { tap ->
                            val viewPosition =
                                coordinateConverter.value?.let { converter ->
                                    converter.convertPosition(
                                        Vector3(tap.position.x, tap.position.y, tap.position.z),
                                        ViewCoordinateSpace.Local,
                                        converter.localSpatialCoordinateSpace,
                                    )
                                }
                            scene.onTapped(tap.targetEntity, viewPosition)
                        }
                    }
                    .multiObjectDrag(),
            initial = { content, attachments ->
                coordinateConverter.value = content
                scene.build(content)
                scene.setUniformScale(uniformScale)
                scene.syncStatsAttachment(attachments.entity(STATS_PANEL_ID))
            },
            update = { content, attachments ->
                coordinateConverter.value = content
                scene.setUniformScale(uniformScale)
                scene.syncStatsAttachment(attachments.entity(STATS_PANEL_ID))
            },
            attachments = {
                AttachmentPanel(id = STATS_PANEL_ID) {
                    uiState.selectedFish?.let { fish ->
                        FishStatsPanel(
                            fish = fish,
                            onRename = scene::renameSelectedFish,
                            onFeed = scene::feedSelectedFish,
                            onEditingChanged = scene::setFishStatsEditing,
                            onClose = scene::closeFishStats,
                        )
                    }
                }
            },
        )

        AquariumHud(
            uiState = uiState,
            modifier =
                Modifier.align(Alignment.TopCenter).padding(top = 24.dp).scale(uniformScale),
        )
    }
}

@Composable
private fun AquariumHud(uiState: AquariumUiState, modifier: Modifier = Modifier) {
    Row(
        modifier =
            modifier
                .background(Color(0xEFFFFFFF), RoundedCornerShape(22.dp))
                .padding(horizontal = 20.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = "Aquarium", fontSize = 26.sp)
        Text(text = "Fish ${uiState.fishCount}", fontSize = 16.sp)
        Text(text = "Coins ${uiState.coins}", fontSize = 16.sp)
    }
}

@Composable
private fun FishStatsPanel(
    fish: FishStatsUi,
    onRename: (String) -> Unit,
    onFeed: () -> Unit,
    onEditingChanged: (Boolean) -> Unit,
    onClose: () -> Unit,
) {
    val focusManager = LocalFocusManager.current
    DisposableEffect(fish.instanceId) {
        onDispose { onEditingChanged(false) }
    }
    Column(
        modifier = Modifier.width(190.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BasicTextField(
                value = fish.name,
                onValueChange = onRename,
                modifier =
                    Modifier.width(156.dp).onFocusChanged { focusState ->
                        onEditingChanged(focusState.isFocused)
                    },
                singleLine = true,
                textStyle =
                    TextStyle(
                        color = Color.White,
                        fontSize = 18.sp,
                        textAlign = TextAlign.Center,
                    ),
                cursorBrush = SolidColor(Color.White),
            )
            Text(
                text = "×",
                fontSize = 20.sp,
                modifier =
                    Modifier.clickable {
                        focusManager.clearFocus()
                        onClose()
                    },
            )
        }
        LinearProgressIndicator(
            progress = { 1f - fish.hungerPercent / 100f },
            modifier =
                Modifier.width(170.dp).clickable(
                    onClick = onFeed,
                ),
        )
    }
}
