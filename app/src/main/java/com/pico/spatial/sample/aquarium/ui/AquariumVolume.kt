package com.pico.spatial.sample.aquarium.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.sample.aquarium.ecs.BoidSystem
import com.pico.spatial.sample.aquarium.ecs.BubbleSystem
import com.pico.spatial.sample.aquarium.ecs.TailWagSystem
import com.pico.spatial.sample.aquarium.scene.AQUARIUM_WINDOW_DP
import com.pico.spatial.sample.aquarium.scene.AquariumCatalog
import com.pico.spatial.sample.aquarium.scene.AquariumScene
import com.pico.spatial.sample.aquarium.scene.AquariumUiState
import com.pico.spatial.sample.aquarium.scene.CatalogItem
import com.pico.spatial.sample.aquarium.scene.FishStatsUi
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.TextField
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.dsl.registerSystem
import com.pico.spatial.ui.foundation.dsl.unregisterSystem
import com.pico.spatial.ui.foundation.gesture.TargetEntity
import com.pico.spatial.ui.foundation.gesture.detectSpatialDragGesture
import com.pico.spatial.ui.foundation.gesture.detectSpatialTapGesture
import com.pico.spatial.ui.platform.LengthUnit
import com.pico.spatial.ui.platform.LocalPhysicalLengthConverter
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private const val STATS_PANEL_ID = "aquarium-fish-stats"

private data class CatalogDragPreview(
    val item: CatalogItem,
    val position: Offset,
)

/** The 3D aquarium, its inventory sidebar, trash target, and fish status attachment. */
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

    var uiState by remember { mutableStateOf(AquariumUiState()) }
    var catalogDrag by remember { mutableStateOf<CatalogDragPreview?>(null) }
    var rootOrigin by remember { mutableStateOf(Offset.Zero) }
    var rootSize by remember { mutableStateOf(IntSize.Zero) }

    DisposableEffect(scene) {
        scene.onUiStateChanged = { uiState = it }
        registerSystem<BoidSystem>()
        registerSystem<TailWagSystem>()
        registerSystem<BubbleSystem>()
        onDispose {
            scene.onUiStateChanged = null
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

    Box(
        modifier =
            modifier.fillMaxSize().onGloballyPositioned { coordinates ->
                rootOrigin = coordinates.positionInWindow()
                rootSize = coordinates.size
            }
    ) {
        SpatialView(
            modifier =
                Modifier.fillMaxSize()
                    .pointerInput(scene) {
                        detectSpatialTapGesture(context, TargetEntity.any()) { tap ->
                            scene.onTapped(tap.targetEntity)
                        }
                    }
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
            initial = { content, attachments ->
                scene.build(content)
                scene.syncStatsAttachment(attachments.entity(STATS_PANEL_ID))
            },
            update = { _, attachments ->
                scene.syncStatsAttachment(attachments.entity(STATS_PANEL_ID))
            },
            attachments = {
                AttachmentPanel(id = STATS_PANEL_ID) {
                    uiState.selectedFish?.let { fish ->
                        FishStatsPanel(
                            fish = fish,
                            onRename = scene::renameSelectedFish,
                            onFeed = scene::feedSelectedFish,
                        )
                    }
                }
            },
        )

        AquariumHud(
            uiState = uiState,
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 24.dp),
        )

        CatalogSidebar(
            items = AquariumCatalog.items,
            onDragStart = { item, windowPosition ->
                catalogDrag = CatalogDragPreview(item, windowPosition - rootOrigin)
            },
            onDrag = { amount ->
                catalogDrag?.let { active ->
                    catalogDrag = active.copy(position = active.position + amount)
                }
            },
            onDragEnd = {
                val completed = catalogDrag
                catalogDrag = null
                if (completed != null && isCatalogDropValid(completed.position, rootSize)) {
                    scene.addCatalogItem(
                        catalogId = completed.item.id,
                        normalizedX = completed.position.x / rootSize.width.toFloat(),
                        normalizedY = completed.position.y / rootSize.height.toFloat(),
                    )
                }
            },
            onDragCancel = { catalogDrag = null },
            modifier = Modifier.align(Alignment.CenterStart).padding(start = 24.dp),
        )

        TrashTarget(
            active = uiState.isDraggingElement,
            modifier = Modifier.align(Alignment.BottomEnd).padding(28.dp),
        )

        catalogDrag?.let { drag -> CatalogDragPreviewCard(drag) }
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
private fun CatalogSidebar(
    items: List<CatalogItem>,
    onDragStart: (CatalogItem, Offset) -> Unit,
    onDrag: (Offset) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by rememberSaveable { mutableStateOf(true) }

    Column(
        modifier =
            modifier
                .widthIn(min = 76.dp, max = 250.dp)
                .heightIn(max = 900.dp)
                .background(Color(0xF2FFFFFF), RoundedCornerShape(24.dp))
                .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Button(onClick = { expanded = !expanded }) {
            Text(if (expanded) "‹ Hide" else "Items ›", fontSize = 16.sp)
        }
        if (expanded) {
            Text("Drag an item into the tank", fontSize = 14.sp)
            Column(
                modifier =
                    Modifier.width(226.dp)
                        .heightIn(max = 730.dp)
                        .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items.forEach { item ->
                    CatalogCard(
                        item = item,
                        onDragStart = onDragStart,
                        onDrag = onDrag,
                        onDragEnd = onDragEnd,
                        onDragCancel = onDragCancel,
                    )
                }
            }
        }
    }
}

@Composable
private fun CatalogCard(
    item: CatalogItem,
    onDragStart: (CatalogItem, Offset) -> Unit,
    onDrag: (Offset) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit,
) {
    var originInWindow by remember { mutableStateOf(Offset.Zero) }
    val currentOnDragStart by rememberUpdatedState(onDragStart)
    val currentOnDrag by rememberUpdatedState(onDrag)
    val currentOnDragEnd by rememberUpdatedState(onDragEnd)
    val currentOnDragCancel by rememberUpdatedState(onDragCancel)
    Row(
        modifier =
            Modifier.width(226.dp)
                .background(Color(0xFFE8F4F7), RoundedCornerShape(16.dp))
                .onGloballyPositioned { originInWindow = it.positionInWindow() }
                .pointerInput(item.id) {
                    detectDragGestures(
                        onDragStart = { local ->
                            currentOnDragStart(item, originInWindow + local)
                        },
                        onDragEnd = currentOnDragEnd,
                        onDragCancel = currentOnDragCancel,
                    ) { change, amount ->
                        change.consume()
                        currentOnDrag(amount)
                    }
                }
                .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(item.symbol, fontSize = 30.sp)
        Column {
            Text(item.displayName, fontSize = 16.sp)
            Text("Future price: ${item.priceCoins} coins", fontSize = 12.sp)
            Text(if (item.initiallyUnlocked) "Available" else "Locked", fontSize = 12.sp)
        }
    }
}

@Composable
private fun CatalogDragPreviewCard(drag: CatalogDragPreview) {
    val halfCardPx = with(LocalDensity.current) { 34.dp.roundToPx() }
    Box(
        modifier =
            Modifier.offset {
                    IntOffset(
                        (drag.position.x - halfCardPx).roundToInt(),
                        (drag.position.y - halfCardPx).roundToInt(),
                    )
                }
                .size(68.dp)
                .background(Color(0xF22F8594), RoundedCornerShape(20.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Text(drag.item.symbol, fontSize = 32.sp, color = Color.White)
    }
}

@Composable
private fun TrashTarget(active: Boolean, modifier: Modifier = Modifier) {
    Column(
        modifier =
            modifier
                .size(width = 180.dp, height = 112.dp)
                .background(
                    if (active) Color(0xE6E84E4E) else Color(0xB3FFFFFF),
                    RoundedCornerShape(24.dp),
                )
                .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text("🗑", fontSize = 30.sp)
        Text(if (active) "Release here to delete" else "Trash", fontSize = 14.sp)
    }
}

@Composable
private fun FishStatsPanel(
    fish: FishStatsUi,
    onRename: (String) -> Unit,
    onFeed: () -> Unit,
) {
    Column(
        modifier =
            Modifier.width(250.dp)
                .background(Color(0xF2FFFFFF), RoundedCornerShape(20.dp))
                .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("Fish details", fontSize = 20.sp)
        TextField(
            value = fish.name,
            onValueChange = onRename,
            modifier = Modifier.width(220.dp),
            placeholder = { Text("Fish name") },
            singleLine = true,
        )
        Text("Hunger: ${fish.hungerPercent}%", fontSize = 14.sp)
        Text(
            if (fish.secondsUntilPoop >= 0) {
                "Next poop: ${fish.secondsUntilPoop}s"
            } else {
                "Feed me so I can poop"
            },
            fontSize = 13.sp,
        )
        Button(onClick = onFeed) { Text("Feed fish", fontSize = 14.sp) }
        Text("Tap the fish again to close", fontSize = 12.sp)
    }
}

private fun isCatalogDropValid(position: Offset, rootSize: IntSize): Boolean {
    if (rootSize.width <= 0 || rootSize.height <= 0) return false
    val outsideSidebar = position.x > rootSize.width * 0.20f
    val insideWindow =
        position.x in 0f..rootSize.width.toFloat() &&
            position.y in 0f..rootSize.height.toFloat()
    val overTrash =
        position.x > rootSize.width * 0.78f && position.y > rootSize.height * 0.78f
    return outsideSidebar && insideWindow && !overTrash
}
