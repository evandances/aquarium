package com.pico.spatial.sample.aquarium.scene

import com.pico.spatial.core.math.Color4
import kotlin.random.Random

/** Reference edge used to size the aquarium itself. */
const val AQUARIUM_WINDOW_DP = 1200

/** Extra horizontal room for the 3D catalog placed to the aquarium's left. */
const val AQUARIUM_CONTAINER_WIDTH_DP = 1600

/** Extra vertical room for the 3D trash target beneath the catalog. */
const val AQUARIUM_CONTAINER_HEIGHT_DP = 1400

/** Default volumetric depth of the window container. */
const val AQUARIUM_CONTAINER_DEPTH_DP = 1200

/** Resize range preserves the default proportions from 15% through 200% size. */
const val AQUARIUM_CONTAINER_MIN_WIDTH_DP = 240
const val AQUARIUM_CONTAINER_MIN_HEIGHT_DP = 210
const val AQUARIUM_CONTAINER_MIN_DEPTH_DP = 180
const val AQUARIUM_CONTAINER_MAX_WIDTH_DP = 3200
const val AQUARIUM_CONTAINER_MAX_HEIGHT_DP = 2800
const val AQUARIUM_CONTAINER_MAX_DEPTH_DP = 2400
const val AQUARIUM_CONTAINER_MIN_SCALE = 0.15f
const val AQUARIUM_CONTAINER_MAX_SCALE = 2.00f

/**
 * One fish. Everything about a fish is data, so adding a species is a one-line change in
 * [AquariumConfig.FISH] — or call `AquariumScene.addFish(spec)` with your own spec at runtime.
 */
data class FishSpec(
    val id: String,
    val bodyColor: Color4,
    val finColor: Color4,
    /** Body length relative to the window edge. */
    val size: Float,
    /** Cruise-speed multiplier: below 1 is calm, above 1 is lively. */
    val speed: Float,
    /** Phase offsets for the wander steering, so a shoal does not move in lockstep. */
    val wanderPhase: Float,
    val verticalPhase: Float,
)

object AquariumConfig {
    /** Tank proportions, relative to the window edge. */
    const val TANK_WIDTH = 0.86f
    const val TANK_HEIGHT = 0.62f
    const val TANK_DEPTH = 0.64f
    const val TANK_CENTER_Y = -0.08f

    const val FRAME_THICKNESS = 0.008f
    const val SAND_HEIGHT = 0.07f
    const val FISH_LENGTH_RATIO = 0.095f

    private const val TWO_PI = 6.2831855f

    /** Fish that are in the tank when the app opens. */
    val FISH = listOf(
        FishSpec(
            id = "clownfish",
            bodyColor = Color4(0.98f, 0.42f, 0.08f, 1f),
            finColor = Color4(1.0f, 0.66f, 0.25f, 1f),
            size = 0.85f,
            speed = 1.0f,
            wanderPhase = 0f,
            verticalPhase = 0.4f,
        ),
        FishSpec(
            id = "blue-tang",
            bodyColor = Color4(0.08f, 0.36f, 0.95f, 1f),
            finColor = Color4(0.16f, 0.22f, 0.62f, 1f),
            size = 1.0f,
            speed = 0.82f,
            wanderPhase = 2.2f,
            verticalPhase = 2.6f,
        ),
        FishSpec(
            id = "yellow-goby",
            bodyColor = Color4(0.99f, 0.78f, 0.12f, 1f),
            finColor = Color4(0.98f, 0.9f, 0.45f, 1f),
            size = 0.72f,
            speed = 1.18f,
            wanderPhase = 4.1f,
            verticalPhase = 4.8f,
        ),
        FishSpec(
            id = "coral-beauty",
            bodyColor = Color4(0.95f, 0.28f, 0.52f, 1f),
            finColor = Color4(1.0f, 0.62f, 0.78f, 1f),
            size = 0.92f,
            speed = 0.95f,
            wanderPhase = 1.1f,
            verticalPhase = 3.7f,
        ),
        FishSpec(
            id = "seafoam",
            bodyColor = Color4(0.16f, 0.72f, 0.58f, 1f),
            finColor = Color4(0.55f, 0.94f, 0.78f, 1f),
            size = 0.78f,
            speed = 1.08f,
            wanderPhase = 5.3f,
            verticalPhase = 0.9f,
        ),
    )

    private data class PaletteEntry(
        val id: String,
        val body: Color4,
        val fin: Color4,
    )

    /** Extra colours used when the user spawns arbitrary fish at runtime. */
    private val PALETTE = listOf(
        PaletteEntry("clownfish", Color4(0.98f, 0.42f, 0.08f, 1f), Color4(1.0f, 0.66f, 0.25f, 1f)),
        PaletteEntry("blue-tang", Color4(0.08f, 0.36f, 0.95f, 1f), Color4(0.16f, 0.22f, 0.62f, 1f)),
        PaletteEntry("yellow-goby", Color4(0.99f, 0.78f, 0.12f, 1f), Color4(0.98f, 0.9f, 0.45f, 1f)),
        PaletteEntry("coral-beauty", Color4(0.95f, 0.28f, 0.52f, 1f), Color4(1.0f, 0.62f, 0.78f, 1f)),
        PaletteEntry("seafoam", Color4(0.16f, 0.72f, 0.58f, 1f), Color4(0.55f, 0.94f, 0.78f, 1f)),
        PaletteEntry("violet", Color4(0.52f, 0.32f, 0.92f, 1f), Color4(0.76f, 0.62f, 1.0f, 1f)),
        PaletteEntry("silver", Color4(0.72f, 0.82f, 0.90f, 1f), Color4(0.90f, 0.95f, 1.0f, 1f)),
        PaletteEntry("ember", Color4(0.88f, 0.16f, 0.12f, 1f), Color4(1.0f, 0.48f, 0.22f, 1f)),
    )

    /** A freshly randomised fish, ready to hand to `AquariumScene.addFish`. */
    fun randomFishSpec(): FishSpec {
        val palette = PALETTE.random()
        return FishSpec(
            id = palette.id,
            bodyColor = palette.body,
            finColor = palette.fin,
            size = 0.7f + Random.nextFloat() * 0.5f,
            speed = 0.8f + Random.nextFloat() * 0.4f,
            wanderPhase = Random.nextFloat() * TWO_PI,
            verticalPhase = Random.nextFloat() * TWO_PI,
        )
    }
}
