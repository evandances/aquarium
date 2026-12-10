package com.pico.spatial.sample.aquarium.ecs

import com.pico.spatial.core.ecs.Component
import com.pico.spatial.core.ecs.EntityQueryCondition
import com.pico.spatial.core.ecs.SceneUpdateContext
import com.pico.spatial.core.ecs.System
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * One fish in the flock. [velocity] is in metres per second; bounds are the inner volume the body
 * centre must stay inside. The local +X axis points out of the fish's nose, so the system turns the
 * entity to face its velocity.
 *
 * While the user drags a fish, flocking pauses and the root shakes around its current heading.
 */
class BoidComponent(
    var velocity: Vector3,
    val maxSpeed: Float,
    val minSpeed: Float,
    val maxForce: Float,
    val neighborRadius: Float,
    val separationRadius: Float,
    val boundsMin: Vector3,
    val boundsMax: Vector3,
    val bodyLength: Float,
    val wanderPhase: Float,
    val verticalPhase: Float,
) : Component() {
    var elapsed: Float = 0f
    var previousYaw: Float = 0f
    var dragElapsed: Float = 0f

    fun beginDrag() {
        dragElapsed = 0f
    }

    fun endDrag() {
        dragElapsed = 0f
    }

    override fun clone(): BoidComponent =
        BoidComponent(
            velocity = velocity,
            maxSpeed = maxSpeed,
            minSpeed = minSpeed,
            maxForce = maxForce,
            neighborRadius = neighborRadius,
            separationRadius = separationRadius,
            boundsMin = boundsMin,
            boundsMax = boundsMax,
            bodyLength = bodyLength,
            wanderPhase = wanderPhase,
            verticalPhase = verticalPhase,
        ).also {
            it.elapsed = elapsed
            it.previousYaw = previousYaw
            it.dragElapsed = dragElapsed
        }
}

/**
 * Classic boid steering: every fish accelerates away from close neighbours (separation), towards
 * the average heading of its neighbours (alignment), and towards their centre (cohesion). Soft
 * forces near the glass keep the shoal inside the tank, and a little wander keeps it alive.
 *
 * Neighbour search is O(n²), which is plenty for an aquarium of tens of fish. A spatial hash would
 * be the next step if you want hundreds.
 */
class BoidSystem : System() {
    private data class Member(
        val boid: BoidComponent,
        val transform: TransformComponent,
        val movable: MovableComponent?,
    )

    override fun update(context: SceneUpdateContext) {
        val dt = context.deltaTime.coerceIn(0f, 0.05f)
        if (dt <= 0f) return

        val members = context.scene
            .queryEntity(EntityQueryCondition.hasComponent(BoidComponent::class.java))
            .mapNotNull { entity ->
                val boid = entity.components[BoidComponent::class.java] ?: return@mapNotNull null
                val transform = entity.components[TransformComponent::class.java]
                    ?: return@mapNotNull null
                Member(
                    boid = boid,
                    transform = transform,
                    movable = entity.components[MovableComponent::class.java],
                )
            }
        if (members.isEmpty()) return

        members.forEach { member ->
            val boid = member.boid
            val position = member.transform.position
            boid.elapsed += dt

            if (member.movable?.isDragging == true) {
                boid.dragElapsed += dt
                val shake = boid.dragElapsed * DRAG_SHAKE_SPEED
                member.transform.setEulerAngles(
                    EulerAngles(
                        sin(shake * 0.83f) * DRAG_SHAKE_PITCH,
                        boid.previousYaw + sin(shake * 1.17f) * DRAG_SHAKE_YAW,
                        sin(shake) * DRAG_SHAKE_ROLL,
                    )
                )
                return@forEach
            }

            var separation = Vector3.ZERO
            var alignment = Vector3.ZERO
            var center = Vector3.ZERO
            var neighbors = 0

            members.forEach { other ->
                if (other === member) return@forEach
                val offset = position - other.transform.position
                val distance = offset.length()
                if (distance > boid.neighborRadius) return@forEach

                neighbors++
                alignment += other.boid.velocity
                center += other.transform.position

                if (distance < boid.separationRadius) {
                    separation += if (distance > 1e-4f) {
                        offset / distance * (1f - distance / boid.separationRadius)
                    } else {
                        // Exactly stacked: pick a deterministic direction so they split up.
                        Vector3(cos(boid.elapsed), 0.35f, sin(boid.elapsed))
                    }
                }
            }

            var acceleration = Vector3.ZERO
            if (neighbors > 0) {
                val averageVelocity = alignment / neighbors.toFloat()
                if (averageVelocity.length() > 1e-4f) {
                    acceleration += steer(velocity = boid.velocity, direction = averageVelocity, boid = boid) *
                        ALIGNMENT_WEIGHT
                }
                val neighborCenter = center / neighbors.toFloat()
                acceleration += steer(
                    velocity = boid.velocity,
                    direction = neighborCenter - position,
                    boid = boid,
                ) * COHESION_WEIGHT
            }
            if (separation.length() > 1e-4f) {
                acceleration += steer(
                    velocity = boid.velocity,
                    direction = separation,
                    boid = boid,
                ) * SEPARATION_WEIGHT
            }
            acceleration += boundaryForce(position, boid.velocity, boid) * BOUNDARY_WEIGHT
            acceleration += wanderForce(boid)
            acceleration = clampLength(acceleration, boid.maxForce * MAX_ACCELERATION_FACTOR)

            boid.velocity = clampSpeed(
                boid.velocity + acceleration * dt,
                boid.minSpeed,
                boid.maxSpeed,
            )

            val next = position + boid.velocity * dt
            val clamped = Vector3(
                next.x.coerceIn(boid.boundsMin.x, boid.boundsMax.x),
                next.y.coerceIn(boid.boundsMin.y, boid.boundsMax.y),
                next.z.coerceIn(boid.boundsMin.z, boid.boundsMax.z),
            )
            member.transform.setPosition(clamped)

            // Local +X is forward. Yaw turns towards the heading; pitch follows vertical motion;
            // roll banks into turns. atan2(-z, x) matches the spatial Euler convention (clockwise
            // yaw around +Y).
            val velocity = boid.velocity
            val horizontalSpeed = sqrt(velocity.x * velocity.x + velocity.z * velocity.z)
            val yaw = if (horizontalSpeed > 1e-4f) {
                atan2(-velocity.z, velocity.x) * RAD_TO_DEG
            } else {
                boid.previousYaw
            }
            val pitch = atan2(velocity.y, horizontalSpeed.coerceAtLeast(1e-4f)) * RAD_TO_DEG
            var yawDelta = yaw - boid.previousYaw
            if (yawDelta > 180f) yawDelta -= 360f
            if (yawDelta < -180f) yawDelta += 360f
            val roll = (-yawDelta * BANK_FACTOR).coerceIn(-MAX_BANK_DEGREES, MAX_BANK_DEGREES)

            member.transform.setEulerAngles(EulerAngles(pitch, yaw, roll))
            boid.previousYaw = yaw
        }
    }

    /** Desired velocity towards [direction] at cruise speed, limited to the boid's steering force. */
    private fun steer(velocity: Vector3, direction: Vector3, boid: BoidComponent): Vector3 {
        val length = direction.length()
        if (length < 1e-5f) return Vector3.ZERO
        val desired = direction / length * boid.maxSpeed
        return clampLength(desired - velocity, boid.maxForce)
    }

    /**
     * Push away from each wall, proportional to how deep inside the margin the fish is. The result
     * is a steering force, not a hard clamp, so fish can still graze the glass while turning.
     */
    private fun boundaryForce(
        position: Vector3,
        velocity: Vector3,
        boid: BoidComponent,
    ): Vector3 {
        val marginX = edgeMargin(boid.boundsMax.x - boid.boundsMin.x, boid.bodyLength)
        val marginY = edgeMargin(boid.boundsMax.y - boid.boundsMin.y, boid.bodyLength)
        val marginZ = edgeMargin(boid.boundsMax.z - boid.boundsMin.z, boid.bodyLength)

        var push = Vector3.ZERO
        if (position.x < boid.boundsMin.x + marginX) {
            push += Vector3(
                (1f - (position.x - boid.boundsMin.x) / marginX).coerceIn(0f, 1f),
                0f,
                0f,
            )
        }
        if (position.x > boid.boundsMax.x - marginX) {
            push += Vector3(
                -(1f - (boid.boundsMax.x - position.x) / marginX).coerceIn(0f, 1f),
                0f,
                0f,
            )
        }
        if (position.y < boid.boundsMin.y + marginY) {
            push += Vector3(
                0f,
                (1f - (position.y - boid.boundsMin.y) / marginY).coerceIn(0f, 1f),
                0f,
            )
        }
        if (position.y > boid.boundsMax.y - marginY) {
            push += Vector3(
                0f,
                -(1f - (boid.boundsMax.y - position.y) / marginY).coerceIn(0f, 1f),
                0f,
            )
        }
        if (position.z < boid.boundsMin.z + marginZ) {
            push += Vector3(
                0f,
                0f,
                (1f - (position.z - boid.boundsMin.z) / marginZ).coerceIn(0f, 1f),
            )
        }
        if (position.z > boid.boundsMax.z - marginZ) {
            push += Vector3(
                0f,
                0f,
                -(1f - (boid.boundsMax.z - position.z) / marginZ).coerceIn(0f, 1f),
            )
        }

        if (push.length() < 1e-4f) return Vector3.ZERO
        return steer(velocity, push, boid)
    }

    /**
     * Wall force should begin about a body length out, but never cover more than a quarter of the
     * axis or the opposing walls would cancel each other for a large fish.
     */
    private fun edgeMargin(span: Float, bodyLength: Float): Float =
        (span * 0.12f)
            .coerceAtLeast(bodyLength * 0.9f)
            .coerceAtMost(span * 0.25f)

    /** A slow, smooth drift so a fish with no neighbours still explores the tank. */
    private fun wanderForce(boid: BoidComponent): Vector3 {
        val t = boid.elapsed
        val direction = Vector3(
            cos(t * 0.7f + boid.wanderPhase),
            sin(t * 1.1f + boid.verticalPhase) * 0.35f,
            sin(t * 0.9f + boid.wanderPhase * 1.7f),
        )
        if (direction.length() < 1e-4f) return Vector3.ZERO
        return direction.normalize() * (boid.maxForce * WANDER_WEIGHT)
    }

    private fun clampLength(vector: Vector3, max: Float): Vector3 {
        val length = vector.length()
        return if (length > max && length > 1e-6f) {
            vector / length * max
        } else {
            vector
        }
    }

    private fun clampSpeed(vector: Vector3, min: Float, max: Float): Vector3 {
        val length = vector.length()
        if (length < 1e-5f) return vector
        val target = length.coerceIn(min, max)
        return vector / length * target
    }

    private companion object {
        const val SEPARATION_WEIGHT = 2.2f
        const val ALIGNMENT_WEIGHT = 1.0f
        const val COHESION_WEIGHT = 0.55f
        const val BOUNDARY_WEIGHT = 2.2f
        const val WANDER_WEIGHT = 0.35f
        const val MAX_ACCELERATION_FACTOR = 2.5f
        const val BANK_FACTOR = 2.5f
        const val MAX_BANK_DEGREES = 18f
        const val DRAG_SHAKE_SPEED = 24f
        const val DRAG_SHAKE_PITCH = 5f
        const val DRAG_SHAKE_YAW = 4f
        const val DRAG_SHAKE_ROLL = 12f
        const val RAD_TO_DEG = 57.29578f
    }
}
