package com.pico.spatial.sample.aquarium.ecs

import com.pico.spatial.core.ecs.Component
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.EntityQueryCondition
import com.pico.spatial.core.ecs.SceneUpdateContext
import com.pico.spatial.core.ecs.System
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Vector3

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

/** Identifies one of the reusable 3D models displayed on the catalog shelf. */
class CatalogPreviewComponent(val catalogId: String) : Component() {
    override fun clone(): CatalogPreviewComponent = CatalogPreviewComponent(catalogId)
}

enum class CatalogControlAction {
    PREVIOUS,
    NEXT,
    TOGGLE,
}

/** Marks the small 3D controls used to page and collapse the catalog shelf. */
class CatalogControlComponent(val action: CatalogControlAction) : Component() {
    override fun clone(): CatalogControlComponent = CatalogControlComponent(action)
}

/**
 * Gives non-swimming objects a weight-dependent descent through the water. [bottomY] is the
 * resting centre height on the sand, while [speedPerWeight] keeps the behavior scale-independent.
 */
class SinkComponent(
    val bottomY: Float,
    val weight: Float,
    val speedPerWeight: Float,
) : Component() {
    override fun clone(): SinkComponent = SinkComponent(bottomY, weight, speedPerWeight)
}

class SinkSystem : System() {
    override fun update(context: SceneUpdateContext) {
        val seconds = context.deltaTime.coerceIn(0f, 0.05f)
        if (seconds <= 0f) return

        context.scene
            .queryEntity(EntityQueryCondition.hasComponent(SinkComponent::class.java))
            .forEach { entity ->
                if (entity.components[MovableComponent::class.java]?.isDragging == true) {
                    return@forEach
                }
                val sink = entity.components[SinkComponent::class.java] ?: return@forEach
                val transform = entity.components[TransformComponent::class.java] ?: return@forEach
                if (transform.position.y <= sink.bottomY) return@forEach

                val nextY =
                    (transform.position.y - sink.speedPerWeight * sink.weight * seconds)
                        .coerceAtLeast(sink.bottomY)
                transform.setPosition(Vector3(transform.position.x, nextY, transform.position.z))
            }
    }
}

/**
 * Keeps a sibling anchor above a fish without inheriting the fish's swimming rotation. The
 * attachment panel is parented to this anchor rather than to the fish itself.
 */
class FishStatsFollowComponent(
    var target: Entity? = null,
    var verticalOffset: Float = 0f,
) : Component() {
    override fun clone(): FishStatsFollowComponent = FishStatsFollowComponent(null, verticalOffset)
}

class FishStatsFollowSystem : System() {
    override fun update(context: SceneUpdateContext) {
        context.scene
            .queryEntity(EntityQueryCondition.hasComponent(FishStatsFollowComponent::class.java))
            .forEach { anchor ->
                val follow =
                    anchor.components[FishStatsFollowComponent::class.java] ?: return@forEach
                val targetTransform =
                    follow.target?.components?.get(TransformComponent::class.java) ?: return@forEach
                anchor.components[TransformComponent::class.java]?.setPosition(
                    targetTransform.position + Vector3(0f, follow.verticalOffset, 0f)
                )
            }
    }
}
