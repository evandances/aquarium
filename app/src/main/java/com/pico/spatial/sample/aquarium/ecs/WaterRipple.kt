package com.pico.spatial.sample.aquarium.ecs

import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.Component
import com.pico.spatial.core.ecs.EntityQueryCondition
import com.pico.spatial.core.ecs.SceneUpdateContext
import com.pico.spatial.core.ecs.System
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.MeshIndexSizeType
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.MeshVertexAttribute
import com.pico.spatial.core.ecs.resource.MeshVertexAttributeType
import com.pico.spatial.core.ecs.resource.PrimitiveType
import com.pico.spatial.core.ecs.resource.RawMesh
import com.pico.spatial.core.ecs.resource.RawMeshDescriptorBuilder
import com.pico.spatial.core.ecs.resource.RawMeshStreamAttribute
import com.pico.spatial.core.ecs.resource.RawMeshStreamLayout
import com.pico.spatial.core.ecs.resource.ShaderGraphMaterial
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.core.math.Vector4
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Lightweight CPU state for a GPU-deformed water surface.
 *
 * Each interaction updates one small ripple uniform. The vertex shader owns all distance, wave,
 * damping, displacement, and normal calculations; no vertex data is rewritten after creation.
 */
class WaterRippleComponent(
    private val material: ShaderGraphMaterial,
    val width: Float,
    val depth: Float,
) : Component() {
    private var elapsedSeconds = 0f
    private var activeUntilSeconds = 0f
    private var nextRippleSlot = 0
    private var isAnimating = false

    init {
        val minimumDimension = min(width, depth)
        material.setParameter(
            WATER_SETTINGS_PARAMETER,
            Vector4(
                width,
                depth,
                minimumDimension,
                minimumDimension * RIPPLE_AMPLITUDE_RATIO,
            ),
        )
        material.setParameter(WATER_TIME_PARAMETER, elapsedSeconds)
        repeat(MAX_RIPPLES) { slot ->
            material.setParameter(rippleParameter(slot), Vector4.ZERO)
        }
    }

    fun addRipple(x: Float, z: Float, strength: Float = 1f) {
        material.setParameter(
            rippleParameter(nextRippleSlot),
            Vector4(
                x.coerceIn(-width / 2f, width / 2f),
                z.coerceIn(-depth / 2f, depth / 2f),
                elapsedSeconds,
                strength.coerceIn(MIN_RIPPLE_STRENGTH, MAX_RIPPLE_STRENGTH),
            ),
        )
        material.setParameter(WATER_TIME_PARAMETER, elapsedSeconds)
        nextRippleSlot = (nextRippleSlot + 1) % MAX_RIPPLES
        activeUntilSeconds = maxOf(activeUntilSeconds, elapsedSeconds + RIPPLE_DURATION_SECONDS)
        isAnimating = true
    }

    internal fun contains(x: Float, z: Float): Boolean =
        x in -width / 2f..width / 2f && z in -depth / 2f..depth / 2f

    internal val movableTrailSpacing: Float
        get() = min(width, depth) * MOVABLE_TRAIL_SPACING_RATIO

    internal fun movableRippleStrength(motionSpeed: Float): Float {
        val waterLengthsPerSecond = motionSpeed / min(width, depth)
        val speedFactor =
            (waterLengthsPerSecond / MOVABLE_MAX_STRENGTH_SPEED).coerceIn(0f, 1f)
        return MOVABLE_MIN_RIPPLE_STRENGTH +
            (MOVABLE_MAX_RIPPLE_STRENGTH - MOVABLE_MIN_RIPPLE_STRENGTH) * speedFactor
    }

    internal fun advance(deltaSeconds: Float) {
        elapsedSeconds += deltaSeconds.coerceAtLeast(0f)
        if (!isAnimating) return

        // This is the only per-frame CPU-to-GPU transfer for water animation.
        material.setParameter(WATER_TIME_PARAMETER, elapsedSeconds)
        if (elapsedSeconds >= activeUntilSeconds) isAnimating = false
    }

    override fun clone(): WaterRippleComponent = WaterRippleComponent(material, width, depth)

    private companion object {
        const val MAX_RIPPLES = 8
        const val MIN_RIPPLE_STRENGTH = 0.02f
        const val MAX_RIPPLE_STRENGTH = 1.25f
        const val MOVABLE_MIN_RIPPLE_STRENGTH = 0.35f
        const val MOVABLE_MAX_RIPPLE_STRENGTH = MAX_RIPPLE_STRENGTH
        const val MOVABLE_MAX_STRENGTH_SPEED = 3f
        const val MOVABLE_TRAIL_SPACING_RATIO = 0.04f
        const val RIPPLE_DURATION_SECONDS = 3.8f
        const val RIPPLE_AMPLITUDE_RATIO = 0.014f
        const val WATER_TIME_PARAMETER = "waterTime"
        const val WATER_SETTINGS_PARAMETER = "waterSettings"

        fun rippleParameter(slot: Int): String = "ripple$slot"
    }
}

class WaterRippleSystem : System() {
    override fun update(context: SceneUpdateContext) {
        val waterEntity =
            context.scene
                .queryEntity(EntityQueryCondition.hasComponent(WaterRippleComponent::class.java))
                .firstOrNull() ?: return
        val water = waterEntity.components[WaterRippleComponent::class.java] ?: return
        val waterSurfaceY =
            waterEntity.components[TransformComponent::class.java]?.position?.y ?: return

        water.advance(context.deltaTime)

        context.scene
            .queryEntity(EntityQueryCondition.hasComponent(MovableComponent::class.java))
            .forEach { entity ->
                val movable = entity.components[MovableComponent::class.java] ?: return@forEach
                val position =
                    entity.components[TransformComponent::class.java]?.position ?: return@forEach
                val previousPosition = movable.previousWaterSamplePosition
                val previousY = previousPosition?.y
                val halfExtentY = (waterSurfaceY - movable.boundsMax.y).coerceAtLeast(0f)
                val crossedSurface =
                    previousY?.let { previousCenterY ->
                        if (position.y >= previousCenterY) {
                            previousCenterY + halfExtentY <=
                                waterSurfaceY + SURFACE_CROSSING_EPSILON &&
                                position.y + halfExtentY >
                                    waterSurfaceY + SURFACE_CROSSING_EPSILON
                        } else {
                            previousCenterY - halfExtentY >=
                                waterSurfaceY - SURFACE_CROSSING_EPSILON &&
                                position.y - halfExtentY <
                                    waterSurfaceY - SURFACE_CROSSING_EPSILON
                        }
                    } ?: false
                val isInsideWater = water.contains(position.x, position.z)
                var emittedCrossingRipple = false
                if (crossedSurface && isInsideWater) {
                    val verticalDistance =
                        previousY?.let { previousCenterY ->
                            abs(position.y - previousCenterY)
                        } ?: 0f
                    val verticalSpeed =
                        if (context.deltaTime > 0f) {
                            verticalDistance / context.deltaTime
                        } else {
                            0f
                        }
                    water.addRipple(
                        position.x,
                        position.z,
                        water.movableRippleStrength(verticalSpeed),
                    )
                    emittedCrossingRipple = true
                }

                val intersectsSurface =
                    position.y - halfExtentY <= waterSurfaceY + SURFACE_CROSSING_EPSILON &&
                        position.y + halfExtentY >= waterSurfaceY - SURFACE_CROSSING_EPSILON
                if (movable.isDragging && intersectsSurface && isInsideWater) {
                    val trailStart = movable.lastWaterTrailPosition
                    if (trailStart == null) {
                        if (!emittedCrossingRipple) {
                            water.addRipple(
                                position.x,
                                position.z,
                                water.movableRippleStrength(0f),
                            )
                        }
                        movable.lastWaterTrailPosition = position
                    } else {
                        val distance = trailStart.horizontalDistanceTo(position)
                        if (distance >= water.movableTrailSpacing) {
                            val segmentCount =
                                ceil(distance / water.movableTrailSpacing)
                                    .toInt()
                                    .coerceIn(1, MAX_MOVABLE_RIPPLES_PER_FRAME)
                            val frameDistance =
                                previousPosition?.horizontalDistanceTo(position) ?: distance
                            val horizontalSpeed =
                                if (context.deltaTime > 0f) frameDistance / context.deltaTime else 0f
                            val strength = water.movableRippleStrength(horizontalSpeed)
                            repeat(segmentCount) { index ->
                                val progress = (index + 1f) / segmentCount
                                water.addRipple(
                                    x = trailStart.x + (position.x - trailStart.x) * progress,
                                    z = trailStart.z + (position.z - trailStart.z) * progress,
                                    strength = strength,
                                )
                            }
                            movable.lastWaterTrailPosition = position
                        }
                    }
                } else {
                    movable.lastWaterTrailPosition = null
                }
                movable.previousWaterSamplePosition = position
            }

        context.scene
            .queryEntity(EntityQueryCondition.hasComponent(BubbleComponent::class.java))
            .forEach { entity ->
                val bubble = entity.components[BubbleComponent::class.java] ?: return@forEach
                if (bubble.consumeSurfaceArrival() && water.contains(bubble.x, bubble.z)) {
                    water.addRipple(bubble.x, bubble.z, BUBBLE_RIPPLE_STRENGTH)
                }
            }
    }

    private companion object {
        const val SURFACE_CROSSING_EPSILON = 0.0001f
        const val BUBBLE_RIPPLE_STRENGTH = 0.06f
        const val MAX_MOVABLE_RIPPLES_PER_FRAME = 8
    }
}

private fun Vector3.horizontalDistanceTo(other: Vector3): Float {
    val deltaX = other.x - x
    val deltaZ = other.z - z
    return sqrt(deltaX * deltaX + deltaZ * deltaZ)
}

/** Creates the immutable horizontal grid that the water vertex shader displaces. */
fun createWaterRippleMesh(width: Float, depth: Float): MeshResource {
    val vertexCount = WATER_GRID_SIZE * WATER_GRID_SIZE
    val indexCount = (WATER_GRID_SIZE - 1) * (WATER_GRID_SIZE - 1) * 6
    val maximumDisplacement = min(width, depth) * WATER_MAX_DISPLACEMENT_RATIO
    val descriptor =
        RawMeshDescriptorBuilder().use { builder ->
            builder
                .streamLayout(
                    RawMeshStreamLayout(
                        bufferSlot = WATER_VERTEX_BUFFER_SLOT,
                        stride = WATER_VERTEX_STRIDE,
                    )
                )
                .streamAttribute(
                    RawMeshStreamAttribute(
                        MeshVertexAttribute.POSITION,
                        MeshVertexAttributeType.FLOAT3,
                        false,
                        WATER_POSITION_OFFSET,
                        0,
                    )
                )
                .streamAttribute(
                    RawMeshStreamAttribute(
                        MeshVertexAttribute.NORMAL,
                        MeshVertexAttributeType.FLOAT3,
                        false,
                        WATER_NORMAL_OFFSET,
                        0,
                    )
                )
                .streamAttribute(
                    RawMeshStreamAttribute(
                        MeshVertexAttribute.UV0,
                        MeshVertexAttributeType.FLOAT2,
                        false,
                        WATER_UV_OFFSET,
                        0,
                    )
                )
                .vertexCount(vertexCount)
                .indexCount(indexCount)
                .indexType(MeshIndexSizeType.UNSIGNED_SHORT)
                .isDynamic(false)
                .boundingBox(
                    BoundingBox(
                        center = Vector3.ZERO,
                        halfExtent = Vector3(width / 2f, maximumDisplacement, depth / 2f),
                    )
                )
                .addSubMesh(0, indexCount, 0, "water-surface", PrimitiveType.TRIANGLES)
                .build()
        }

    return descriptor.use { value ->
        RawMesh.create(value).use { rawMesh ->
            check(rawMesh.populateVertexBuffer(WATER_VERTEX_BUFFER_SLOT) { buffer ->
                writeWaterVertices(buffer, width, depth)
                true
            })
            check(rawMesh.populateIndicesBuffer { buffer ->
                writeWaterIndices(buffer)
                true
            })
            MeshResource.createWithRawMesh(rawMesh, "AquariumWaterRipple")
        }
    }
}

private fun writeWaterVertices(
    buffer: ByteBuffer,
    width: Float,
    depth: Float,
) {
    val xStep = width / (WATER_GRID_SIZE - 1)
    val zStep = depth / (WATER_GRID_SIZE - 1)

    for (zIndex in 0 until WATER_GRID_SIZE) {
        val z = -depth / 2f + zIndex * zStep
        for (xIndex in 0 until WATER_GRID_SIZE) {
            val x = -width / 2f + xIndex * xStep
            val vertex = zIndex * WATER_GRID_SIZE + xIndex
            val offset = vertex * WATER_VERTEX_STRIDE

            buffer.putFloat(offset + WATER_POSITION_OFFSET, x)
            buffer.putFloat(offset + WATER_POSITION_OFFSET + Float.SIZE_BYTES, 0f)
            buffer.putFloat(offset + WATER_POSITION_OFFSET + Float.SIZE_BYTES * 2, z)
            buffer.putFloat(offset + WATER_NORMAL_OFFSET, 0f)
            buffer.putFloat(offset + WATER_NORMAL_OFFSET + Float.SIZE_BYTES, 1f)
            buffer.putFloat(offset + WATER_NORMAL_OFFSET + Float.SIZE_BYTES * 2, 0f)
            buffer.putFloat(offset + WATER_UV_OFFSET, xIndex.toFloat() / (WATER_GRID_SIZE - 1))
            buffer.putFloat(
                offset + WATER_UV_OFFSET + Float.SIZE_BYTES,
                zIndex.toFloat() / (WATER_GRID_SIZE - 1),
            )
        }
    }
}

private fun writeWaterIndices(buffer: ByteBuffer) {
    var byteOffset = 0
    for (z in 0 until WATER_GRID_SIZE - 1) {
        for (x in 0 until WATER_GRID_SIZE - 1) {
            val topLeft = z * WATER_GRID_SIZE + x
            val bottomLeft = (z + 1) * WATER_GRID_SIZE + x
            intArrayOf(
                    topLeft,
                    bottomLeft,
                    topLeft + 1,
                    topLeft + 1,
                    bottomLeft,
                    bottomLeft + 1,
                )
                .forEach { index ->
                    buffer.putShort(byteOffset, index.toShort())
                    byteOffset += Short.SIZE_BYTES
                }
        }
    }
}

private const val WATER_GRID_SIZE = 40
private const val WATER_VERTEX_BUFFER_SLOT = 0
private const val WATER_VERTEX_STRIDE = 32
private const val WATER_POSITION_OFFSET = 0
private const val WATER_NORMAL_OFFSET = 12
private const val WATER_UV_OFFSET = 24
private const val WATER_MAX_DISPLACEMENT_RATIO = 0.06f
