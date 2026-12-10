package com.pico.spatial.sample.aquarium.ecs

import com.pico.spatial.core.ecs.Component

/** Per-fish simulation state. Hunger is a percentage where 100 means very hungry. */
class FishLifeComponent(
    var displayName: String,
    var hunger: Float = 24f,
    var digestion: Int = 1,
    var secondsUntilPoop: Float = 14f,
) : Component() {
    override fun clone(): FishLifeComponent =
        FishLifeComponent(displayName, hunger, digestion, secondsUntilPoop)
}

/** A collectible waste item. Tapping it removes it and awards [coinValue] coins. */
class PoopComponent(val coinValue: Int = 1) : Component() {
    override fun clone(): PoopComponent = PoopComponent(coinValue)
}

/** Stable catalog/instance identity for future inventory persistence and purchasing. */
class SceneElementComponent(
    val instanceId: Long,
    val catalogId: String,
) : Component() {
    override fun clone(): SceneElementComponent = SceneElementComponent(instanceId, catalogId)
}
