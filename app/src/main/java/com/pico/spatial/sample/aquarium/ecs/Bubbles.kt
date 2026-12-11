package com.pico.spatial.sample.aquarium.ecs

import com.pico.spatial.core.ecs.Component
import com.pico.spatial.core.ecs.EntityQueryCondition
import com.pico.spatial.core.ecs.SceneUpdateContext
import com.pico.spatial.core.ecs.System
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Vector3
import kotlin.math.floor
import kotlin.math.sin

/**
 * Raises a bubble from [bottomY] to [topY] and wraps it back to the bottom. [speed] is measured in
 * full column heights per second, so values around 0.1 look calm.
 */
class BubbleComponent(
    val x: Float,
    val z: Float,
    val bottomY: Float,
    val topY: Float,
    val speed: Float,
    val phase: Float,
    val wobble: Float,
) : Component() {
    var elapsed: Float = 0f
    private var completedRiseCycles: Int = floor(phase.toDouble()).toInt()

    /** Returns true once when this bubble wraps from the surface back to the bottom. */
    internal fun consumeSurfaceArrival(): Boolean {
        val currentCycle = floor((phase + elapsed * speed).toDouble()).toInt()
        if (currentCycle <= completedRiseCycles) return false
        completedRiseCycles = currentCycle
        return true
    }

    override fun clone(): BubbleComponent =
        BubbleComponent(x, z, bottomY, topY, speed, phase, wobble).also {
            it.elapsed = elapsed
            it.completedRiseCycles = completedRiseCycles
        }
}

class BubbleSystem : System() {
    override fun update(context: SceneUpdateContext) {
        val condition = EntityQueryCondition.hasComponent(BubbleComponent::class.java)
        context.scene.queryEntity(condition).forEach { entity ->
            val bubble = entity.components[BubbleComponent::class.java] ?: return@forEach
            val transform = entity.components[TransformComponent::class.java] ?: return@forEach
            bubble.elapsed += context.deltaTime

            val progress = ((bubble.phase + bubble.elapsed * bubble.speed) % 1f + 1f) % 1f
            val y = bubble.bottomY + progress * (bubble.topY - bubble.bottomY)
            val sway = sin(bubble.elapsed * 1.9f + bubble.phase * 6.28f) * bubble.wobble
            transform.setPosition(Vector3(bubble.x + sway, y, bubble.z))
        }
    }
}
