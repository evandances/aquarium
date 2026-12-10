package com.pico.spatial.sample.aquarium.ecs

import com.pico.spatial.core.ecs.Component
import com.pico.spatial.core.math.Vector3

/** Marks an interactable scene object that can be repositioned inside the aquarium. */
class MovableComponent(
    /** Resting bounds used when an item is released anywhere except the trash. */
    val boundsMin: Vector3,
    val boundsMax: Vector3,
) : Component() {
    var isDragging: Boolean = false

    override fun clone(): MovableComponent =
        MovableComponent(boundsMin, boundsMax).also { it.isDragging = isDragging }
}

/** Marks the catalog backdrop as the surface used to swipe through inventory items. */
class CatalogSwipeComponent : Component() {
    override fun clone(): CatalogSwipeComponent = CatalogSwipeComponent()
}
