package com.pico.spatial.sample.aquarium.ecs

import com.pico.spatial.core.ecs.Component
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.EntityQueryCondition
import com.pico.spatial.core.ecs.SceneUpdateContext
import com.pico.spatial.core.ecs.System
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Vector3

/** Marks an interactable scene object that can be repositioned inside the aquarium. */
class MovableComponent(
    /** Resting bounds used when an item is released anywhere except the trash. */
    val boundsMin: Vector3,
    val boundsMax: Vector3,
) : Component() {
    var isDragging: Boolean = false
    internal var previousWaterSamplePosition: Vector3? = null
    internal var lastWaterTrailPosition: Vector3? = null

    override fun clone(): MovableComponent =
        MovableComponent(boundsMin, boundsMax).also {
            it.isDragging = isDragging
            it.previousWaterSamplePosition = previousWaterSamplePosition
            it.lastWaterTrailPosition = lastWaterTrailPosition
        }
}

/** Removes movable decor after it has completely left the volumetric window. */
class RemoveOutsideWindowComponent(
    val centerBoundsMin: Vector3,
    val centerBoundsMax: Vector3,
) : Component() {
    override fun clone(): RemoveOutsideWindowComponent =
        RemoveOutsideWindowComponent(centerBoundsMin, centerBoundsMax)
}

class RemoveOutsideWindowSystem : System() {
    override fun update(context: SceneUpdateContext) {
        val escaped = mutableListOf<Entity>()
        context.scene
            .queryEntity(EntityQueryCondition.hasComponent(RemoveOutsideWindowComponent::class.java))
            .forEach { entity ->
                if (entity.components[MovableComponent::class.java]?.isDragging == true) {
                    return@forEach
                }
                val cleanup =
                    entity.components[RemoveOutsideWindowComponent::class.java] ?: return@forEach
                val position =
                    entity.components[TransformComponent::class.java]?.position ?: return@forEach
                if (
                    position.x < cleanup.centerBoundsMin.x ||
                        position.x > cleanup.centerBoundsMax.x ||
                        position.y < cleanup.centerBoundsMin.y ||
                        position.y > cleanup.centerBoundsMax.y ||
                        position.z < cleanup.centerBoundsMin.z ||
                        position.z > cleanup.centerBoundsMax.z
                ) {
                    escaped += entity
                }
            }

        escaped.forEach { entity ->
            if (!entity.valid) return@forEach
            entity.removeFromParent()
            entity.destroy(true)
        }
    }
}

/** Marks the catalog backdrop as the surface used to swipe through inventory items. */
class CatalogSwipeComponent : Component() {
    override fun clone(): CatalogSwipeComponent = CatalogSwipeComponent()
}
