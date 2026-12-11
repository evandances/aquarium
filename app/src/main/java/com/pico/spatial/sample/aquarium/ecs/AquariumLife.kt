package com.pico.spatial.sample.aquarium.ecs

import com.pico.spatial.core.ecs.Component
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.EntityQueryCondition
import com.pico.spatial.core.ecs.SceneUpdateContext
import com.pico.spatial.core.ecs.System
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.sample.aquarium.scene.FishSpec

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
    val scale: Float,
    val fishSpec: FishSpec? = null,
) : Component() {
    override fun clone(): SceneElementComponent =
        SceneElementComponent(instanceId, catalogId, scale, fishSpec)
}

/** Identifies one of the reusable 3D models displayed on the catalog shelf. */
class CatalogPreviewComponent(val catalogId: String) : Component() {
    override fun clone(): CatalogPreviewComponent = CatalogPreviewComponent(catalogId)
}

enum class CatalogControlAction {
    TOGGLE,
}

/** Marks the small 3D control used to collapse the catalog shelf. */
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
    /** Release momentum, continuously damped by water or sand friction. */
    var velocity: Vector3 = Vector3.ZERO

    override fun clone(): SinkComponent =
        SinkComponent(bottomY, weight, speedPerWeight).also { it.velocity = velocity }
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
                val movable = entity.components[MovableComponent::class.java]
                val position = transform.position
                val isResting = position.y <= sink.bottomY + RESTING_EPSILON
                val waterDrag =
                    (1f - (WATER_DRAG_PER_SECOND / kotlin.math.sqrt(sink.weight.coerceAtLeast(0.25f))) * seconds)
                        .coerceIn(0f, 1f)

                var velocity = sink.velocity
                var velocityX = velocity.x * waterDrag
                var velocityY = velocity.y * waterDrag
                var velocityZ = velocity.z * waterDrag

                if (isResting) {
                    val sandDrag =
                        (1f - (SAND_FRICTION_BASE + sink.weight * SAND_FRICTION_PER_WEIGHT) * seconds)
                            .coerceIn(0f, 1f)
                    velocityX *= sandDrag
                    velocityY = 0f
                    velocityZ *= sandDrag
                } else {
                    val sinkAcceleration = sink.speedPerWeight * sink.weight * SINK_ACCELERATION_MULTIPLIER
                    val terminalSpeed = sink.speedPerWeight * sink.weight * TERMINAL_SPEED_MULTIPLIER
                    velocityY = (velocityY - sinkAcceleration * seconds).coerceAtLeast(-terminalSpeed)
                }

                var nextX = position.x + velocityX * seconds
                var nextY = position.y + velocityY * seconds
                var nextZ = position.z + velocityZ * seconds

                if (nextY <= sink.bottomY) {
                    nextY = sink.bottomY
                    velocityY = 0f
                }

                if (movable != null) {
                    val minimumBounceSpeed = sink.speedPerWeight * MINIMUM_BOUNCE_SPEED_MULTIPLIER
                    val restitution =
                        (BOUNCE_RESTITUTION_BASE + sink.weight * BOUNCE_RESTITUTION_PER_WEIGHT)
                            .coerceIn(BOUNCE_RESTITUTION_MIN, BOUNCE_RESTITUTION_MAX)
                    if (nextX < movable.boundsMin.x) {
                        nextX = movable.boundsMin.x
                        velocityX = if (velocityX < -minimumBounceSpeed) -velocityX * restitution else 0f
                    } else if (nextX > movable.boundsMax.x) {
                        nextX = movable.boundsMax.x
                        velocityX = if (velocityX > minimumBounceSpeed) -velocityX * restitution else 0f
                    }
                    if (nextZ < movable.boundsMin.z) {
                        nextZ = movable.boundsMin.z
                        velocityZ = if (velocityZ < -minimumBounceSpeed) -velocityZ * restitution else 0f
                    } else if (nextZ > movable.boundsMax.z) {
                        nextZ = movable.boundsMax.z
                        velocityZ = if (velocityZ > minimumBounceSpeed) -velocityZ * restitution else 0f
                    }
                }

                if (kotlin.math.abs(velocityX) < STOP_SPEED) velocityX = 0f
                if (kotlin.math.abs(velocityZ) < STOP_SPEED) velocityZ = 0f
                velocity = Vector3(velocityX, velocityY, velocityZ)
                sink.velocity = velocity
                transform.setPosition(Vector3(nextX, nextY, nextZ))
            }
    }

    private companion object {
        const val RESTING_EPSILON = 0.0001f
        const val WATER_DRAG_PER_SECOND = 1.35f
        const val SAND_FRICTION_BASE = 1.7f
        const val SAND_FRICTION_PER_WEIGHT = 0.55f
        const val SINK_ACCELERATION_MULTIPLIER = 3.2f
        const val TERMINAL_SPEED_MULTIPLIER = 1.35f
        const val MINIMUM_BOUNCE_SPEED_MULTIPLIER = 0.65f
        const val BOUNCE_RESTITUTION_BASE = 0.28f
        const val BOUNCE_RESTITUTION_PER_WEIGHT = 0.08f
        const val BOUNCE_RESTITUTION_MIN = 0.32f
        const val BOUNCE_RESTITUTION_MAX = 0.58f
        const val STOP_SPEED = 0.002f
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
