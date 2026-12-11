package com.pico.spatial.sample.aquarium.ecs

import com.pico.spatial.core.ecs.Component
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.EntityQueryCondition
import com.pico.spatial.core.ecs.SceneUpdateContext
import com.pico.spatial.core.ecs.System
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Vector3

/** Briefly expands an entity before shrinking and removing it from the scene. */
class PopAnimationComponent(
    val startScale: Vector3,
    val durationSeconds: Float = DEFAULT_DURATION_SECONDS,
) : Component() {
    var elapsedSeconds: Float = 0f

    override fun clone(): PopAnimationComponent =
        PopAnimationComponent(startScale, durationSeconds).also {
            it.elapsedSeconds = elapsedSeconds
        }

    private companion object {
        const val DEFAULT_DURATION_SECONDS = 0.28f
    }
}

class PopAnimationSystem : System() {
    override fun update(context: SceneUpdateContext) {
        val finished = mutableListOf<Entity>()
        context.scene
            .queryEntity(EntityQueryCondition.hasComponent(PopAnimationComponent::class.java))
            .forEach { entity ->
                val animation =
                    entity.components[PopAnimationComponent::class.java] ?: return@forEach
                val transform = entity.components[TransformComponent::class.java] ?: return@forEach
                animation.elapsedSeconds += context.deltaTime.coerceAtLeast(0f)
                val progress =
                    (animation.elapsedSeconds / animation.durationSeconds).coerceIn(0f, 1f)
                val scale = popScale(progress)
                transform.setScaleVector(
                    Vector3(
                        animation.startScale.x * scale,
                        animation.startScale.y * scale,
                        animation.startScale.z * scale,
                    )
                )
                if (progress >= 1f) finished += entity
            }

        finished.forEach { entity ->
            if (!entity.valid) return@forEach
            entity.removeFromParent()
            entity.destroy(true)
        }
    }

    private fun popScale(progress: Float): Float {
        if (progress < EXPAND_PORTION) {
            val expansionProgress = progress / EXPAND_PORTION
            val remaining = 1f - expansionProgress
            val eased = 1f - remaining * remaining * remaining
            return 1f + (PEAK_SCALE - 1f) * eased
        }

        val collapseProgress = (progress - EXPAND_PORTION) / (1f - EXPAND_PORTION)
        return PEAK_SCALE * (1f - collapseProgress * collapseProgress)
    }

    private companion object {
        const val EXPAND_PORTION = 0.36f
        const val PEAK_SCALE = 1.4f
    }
}
