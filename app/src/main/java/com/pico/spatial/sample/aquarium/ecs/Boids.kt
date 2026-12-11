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
import kotlin.math.exp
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
    /** Smoothed visual yaw. Kept under the existing name for snapshot compatibility. */
    var previousYaw: Float = 0f
    var smoothedPitch: Float = 0f
    var smoothedRoll: Float = 0f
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
            it.smoothedPitch = smoothedPitch
            it.smoothedRoll = smoothedRoll
            it.dragElapsed = dragElapsed
        }
}

/**
 * A simple obstacle the boid simulation can avoid without putting every fish in the physics
 * solver. [halfHeight] is the half-length of a vertical capsule's centre line; zero makes a
 * sphere. The obstacle transform supplies its current centre, so dragged decor is handled too.
 */
class BoidObstacleComponent(
    val radius: Float,
    val halfHeight: Float = 0f,
) : Component() {
    override fun clone(): BoidObstacleComponent = BoidObstacleComponent(radius, halfHeight)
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

    private data class Obstacle(
        val position: Vector3,
        val radius: Float,
        val halfHeight: Float,
    )

    private data class Motion(
        val position: Vector3,
        val velocity: Vector3,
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

        // Snapshot obstacle transforms once so all fish react to the same scene state this frame.
        // The default aquarium has only eight obstacles, making this O(fish * obstacles) pass
        // substantially cheaper than issuing a physics cast for every fish.
        val obstacles =
            context.scene
                .queryEntity(EntityQueryCondition.hasComponent(BoidObstacleComponent::class.java))
                .mapNotNull { entity ->
                    val obstacle =
                        entity.components[BoidObstacleComponent::class.java]
                            ?: return@mapNotNull null
                    val transform =
                        entity.components[TransformComponent::class.java]
                            ?: return@mapNotNull null
                    Obstacle(transform.position, obstacle.radius, obstacle.halfHeight)
                }

        members.forEach { member ->
            val boid = member.boid
            val position = member.transform.position
            boid.elapsed += dt

            if (member.movable?.isDragging == true) {
                boid.dragElapsed += dt
                val shake = boid.dragElapsed * DRAG_SHAKE_SPEED
                boid.smoothedPitch = sin(shake * 0.83f) * DRAG_SHAKE_PITCH
                boid.smoothedRoll = sin(shake) * DRAG_SHAKE_ROLL
                member.transform.setEulerAngles(
                    EulerAngles(
                        boid.smoothedPitch,
                        boid.previousYaw + sin(shake * 1.17f) * DRAG_SHAKE_YAW,
                        boid.smoothedRoll,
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
            acceleration += obstacleForce(position, boid.velocity, boid, obstacles) * OBSTACLE_WEIGHT
            acceleration += wanderForce(boid)
            acceleration = clampLength(acceleration, boid.maxForce * MAX_ACCELERATION_FACTOR)

            var velocity =
                clampSpeed(
                    boid.velocity + acceleration * dt,
                    boid.minSpeed,
                    boid.maxSpeed,
                )

            val resolved = resolveObstaclePenetration(position + velocity * dt, velocity, boid, obstacles)
            velocity = resolved.velocity
            boid.velocity = velocity
            val clamped =
                Vector3(
                    resolved.position.x.coerceIn(boid.boundsMin.x, boid.boundsMax.x),
                    resolved.position.y.coerceIn(boid.boundsMin.y, boid.boundsMax.y),
                    resolved.position.z.coerceIn(boid.boundsMin.z, boid.boundsMax.z),
                )
            member.transform.setPosition(clamped)

            // Local +X is forward. Yaw turns towards the heading; pitch follows vertical motion;
            // roll banks into turns. The shortest-angle interpolation avoids the +/-180 degree
            // seam, while rate limits prevent a strong steering correction from snapping the
            // model even when the velocity changes abruptly.
            val horizontalSpeed = sqrt(velocity.x * velocity.x + velocity.z * velocity.z)
            val targetYaw =
                if (horizontalSpeed > 1e-4f) {
                    atan2(-velocity.z, velocity.x) * RAD_TO_DEG
                } else {
                    boid.previousYaw
                }
            val targetPitch =
                atan2(velocity.y, horizontalSpeed.coerceAtLeast(1e-4f)) * RAD_TO_DEG
            val yawError = shortestAngleDelta(boid.previousYaw, targetYaw)
            val turnAlpha = smoothingAlpha(TURN_RESPONSE, dt)
            val yawStep =
                (yawError * turnAlpha).coerceIn(
                    -MAX_YAW_SPEED_DEGREES * dt,
                    MAX_YAW_SPEED_DEGREES * dt,
                )
            val smoothedYaw = normalizeAngle(boid.previousYaw + yawStep)
            boid.smoothedPitch =
                moveTowards(
                    boid.smoothedPitch,
                    targetPitch,
                    PITCH_RESPONSE,
                    MAX_PITCH_SPEED_DEGREES,
                    dt,
                )
            val targetRoll =
                (-yawError * BANK_FACTOR).coerceIn(-MAX_BANK_DEGREES, MAX_BANK_DEGREES)
            boid.smoothedRoll =
                moveTowards(
                    boid.smoothedRoll,
                    targetRoll,
                    ROLL_RESPONSE,
                    MAX_ROLL_SPEED_DEGREES,
                    dt,
                )

            member.transform.setEulerAngles(
                EulerAngles(boid.smoothedPitch, smoothedYaw, boid.smoothedRoll)
            )
            boid.previousYaw = smoothedYaw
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
     * Predicts a short distance along the fish's path and steers around nearby spherical or
     * vertical-capsule obstacles. The lateral component makes the fish commit to passing on one
     * side instead of braking directly in front of an obstacle.
     */
    private fun obstacleForce(
        position: Vector3,
        velocity: Vector3,
        boid: BoidComponent,
        obstacles: List<Obstacle>,
    ): Vector3 {
        val speed = velocity.length()
        if (speed < 1e-5f || obstacles.isEmpty()) return Vector3.ZERO

        val forward = velocity / speed
        val lookAhead =
            (speed * OBSTACLE_LOOK_AHEAD_SECONDS)
                .coerceAtLeast(boid.bodyLength * MIN_LOOK_AHEAD_BODY_LENGTHS)
        val predicted = position + forward * lookAhead
        val fishRadius = boid.bodyLength * FISH_COLLISION_RADIUS_RATIO
        var result = Vector3.ZERO

        obstacles.forEach { obstacle ->
            val closest = closestPointOnObstacle(predicted, obstacle)
            val predictedOffset = predicted - closest
            val predictedDistance = predictedOffset.length()
            val hardRadius = obstacle.radius + fishRadius
            val influenceRadius = hardRadius + boid.bodyLength * OBSTACLE_MARGIN_BODY_LENGTHS
            if (predictedDistance >= influenceRadius) return@forEach

            val currentOffset = position - closestPointOnObstacle(position, obstacle)
            val away =
                when {
                    predictedDistance > 1e-5f -> predictedOffset / predictedDistance
                    currentOffset.length() > 1e-5f -> currentOffset.normalize()
                    else -> stableSide(forward, boid)
                }
            var lateral = away - forward * dot(away, forward)
            lateral =
                if (lateral.length() > 1e-5f) {
                    lateral.normalize()
                } else {
                    stableSide(forward, boid)
                }

            val proximity =
                (1f - (predictedDistance - hardRadius).coerceAtLeast(0f) /
                        (influenceRadius - hardRadius).coerceAtLeast(1e-5f))
                    .coerceIn(0f, 1f)
            val desiredDirection = forward * 0.35f + lateral * 1.15f + away * 0.75f
            result += steer(velocity, desiredDirection, boid) * (proximity * proximity)
        }

        return clampLength(result, boid.maxForce * MAX_OBSTACLE_FORCE_FACTOR)
    }

    /** Last-resort overlap correction for decor moved directly onto a fish by the user. */
    private fun resolveObstaclePenetration(
        candidatePosition: Vector3,
        candidateVelocity: Vector3,
        boid: BoidComponent,
        obstacles: List<Obstacle>,
    ): Motion {
        var resolvedPosition = candidatePosition
        var resolvedVelocity = candidateVelocity
        val fishRadius = boid.bodyLength * FISH_COLLISION_RADIUS_RATIO

        obstacles.forEach { obstacle ->
            val closest = closestPointOnObstacle(resolvedPosition, obstacle)
            val offset = resolvedPosition - closest
            val distance = offset.length()
            val minimumDistance = obstacle.radius + fishRadius
            if (distance >= minimumDistance) return@forEach

            val normal =
                if (distance > 1e-5f) {
                    offset / distance
                } else {
                    stableSide(resolvedVelocity, boid)
                }
            resolvedPosition = closest + normal * minimumDistance
            val inwardSpeed = dot(resolvedVelocity, normal)
            if (inwardSpeed < 0f) {
                resolvedVelocity -= normal * inwardSpeed
            }
        }
        val resolvedSpeed = resolvedVelocity.length()
        if (resolvedSpeed < boid.minSpeed) {
            resolvedVelocity =
                if (resolvedSpeed > 1e-5f) {
                    resolvedVelocity / resolvedSpeed * boid.minSpeed
                } else {
                    stableSide(candidateVelocity, boid) * boid.minSpeed
                }
        }
        return Motion(resolvedPosition, resolvedVelocity)
    }

    private fun closestPointOnObstacle(point: Vector3, obstacle: Obstacle): Vector3 =
        Vector3(
            obstacle.position.x,
            point.y.coerceIn(
                obstacle.position.y - obstacle.halfHeight,
                obstacle.position.y + obstacle.halfHeight,
            ),
            obstacle.position.z,
        )

    private fun stableSide(forward: Vector3, boid: BoidComponent): Vector3 {
        var side = Vector3(-forward.z, 0f, forward.x)
        if (side.length() < 1e-5f) side = Vector3(1f, 0f, 0f)
        val sign = if (sin(boid.wanderPhase + boid.verticalPhase) >= 0f) 1f else -1f
        return side.normalize() * sign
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

    private fun dot(first: Vector3, second: Vector3): Float =
        first.x * second.x + first.y * second.y + first.z * second.z

    private fun shortestAngleDelta(from: Float, to: Float): Float =
        normalizeAngle(to - from)

    private fun normalizeAngle(angle: Float): Float {
        var normalized = angle % 360f
        if (normalized > 180f) normalized -= 360f
        if (normalized < -180f) normalized += 360f
        return normalized
    }

    private fun smoothingAlpha(response: Float, dt: Float): Float =
        (1f - exp(-response * dt)).coerceIn(0f, 1f)

    private fun moveTowards(
        current: Float,
        target: Float,
        response: Float,
        maximumSpeed: Float,
        dt: Float,
    ): Float {
        val step =
            ((target - current) * smoothingAlpha(response, dt))
                .coerceIn(-maximumSpeed * dt, maximumSpeed * dt)
        return current + step
    }

    private companion object {
        const val SEPARATION_WEIGHT = 2.2f
        const val ALIGNMENT_WEIGHT = 1.0f
        const val COHESION_WEIGHT = 0.55f
        const val BOUNDARY_WEIGHT = 2.2f
        const val OBSTACLE_WEIGHT = 2.8f
        const val WANDER_WEIGHT = 0.35f
        const val MAX_ACCELERATION_FACTOR = 2.5f
        const val MAX_OBSTACLE_FORCE_FACTOR = 1.8f
        const val OBSTACLE_LOOK_AHEAD_SECONDS = 0.42f
        const val MIN_LOOK_AHEAD_BODY_LENGTHS = 1.15f
        const val OBSTACLE_MARGIN_BODY_LENGTHS = 0.85f
        const val FISH_COLLISION_RADIUS_RATIO = 0.30f
        const val TURN_RESPONSE = 7.5f
        const val PITCH_RESPONSE = 6.0f
        const val ROLL_RESPONSE = 5.0f
        const val MAX_YAW_SPEED_DEGREES = 145f
        const val MAX_PITCH_SPEED_DEGREES = 80f
        const val MAX_ROLL_SPEED_DEGREES = 110f
        const val BANK_FACTOR = 0.55f
        const val MAX_BANK_DEGREES = 18f
        const val DRAG_SHAKE_SPEED = 24f
        const val DRAG_SHAKE_PITCH = 5f
        const val DRAG_SHAKE_YAW = 4f
        const val DRAG_SHAKE_ROLL = 12f
        const val RAD_TO_DEG = 57.29578f
    }
}
