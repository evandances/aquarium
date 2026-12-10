package com.pico.spatial.sample.aquarium.ecs

import com.pico.spatial.core.ecs.Component
import com.pico.spatial.core.ecs.EntityQueryCondition
import com.pico.spatial.core.ecs.SceneUpdateContext
import com.pico.spatial.core.ecs.System
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.EulerAngles
import kotlin.math.sin

/**
 * Swings an entity around its local Y axis. Attach it to a tail pivot (a child of the fish root) so
 * the tail moves while the body follows the swim path.
 */
class TailWagComponent(
    val amplitudeDegrees: Float = 20f,
    val speed: Float = 7f,
    val phase: Float = 0f,
) : Component() {
    var elapsed: Float = 0f

    override fun clone(): TailWagComponent =
        TailWagComponent(amplitudeDegrees, speed, phase).also { it.elapsed = elapsed }
}

class TailWagSystem : System() {
    override fun update(context: SceneUpdateContext) {
        val condition = EntityQueryCondition.hasComponent(TailWagComponent::class.java)
        context.scene.queryEntity(condition).forEach { entity ->
            val wag = entity.components[TailWagComponent::class.java] ?: return@forEach
            val transform = entity.components[TransformComponent::class.java] ?: return@forEach
            wag.elapsed += context.deltaTime
            val angle = wag.amplitudeDegrees * sin(wag.elapsed * wag.speed + wag.phase)
            transform.setEulerAngles(EulerAngles(0f, angle, 0f))
        }
    }
}
