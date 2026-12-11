package com.pico.spatial.sample.aquarium.ecs

import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.Component
import com.pico.spatial.core.ecs.EntityQueryCondition
import com.pico.spatial.core.ecs.SceneUpdateContext
import com.pico.spatial.core.ecs.System
import com.pico.spatial.core.ecs.resource.MeshIndexSizeType
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.MeshVertexAttribute
import com.pico.spatial.core.ecs.resource.MeshVertexAttributeType
import com.pico.spatial.core.ecs.resource.PrimitiveType
import com.pico.spatial.core.ecs.resource.RawMesh
import com.pico.spatial.core.ecs.resource.RawMeshDescriptorBuilder
import com.pico.spatial.core.ecs.resource.RawMeshStreamAttribute
import com.pico.spatial.core.ecs.resource.RawMeshStreamLayout
import com.pico.spatial.core.math.Vector3
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sqrt

/** A dynamic top-water mesh that can carry several independently expanding tap ripples. */
class WaterRippleComponent(
    val mesh: MeshResource,
    val width: Float,
    val depth: Float,
) : Component() {
    private val ripples = ArrayDeque<Ripple>()
    private var surfaceIsDeformed = false

    fun addRipple(x: Float, z: Float) {
        if (ripples.size >= MAX_RIPPLES) ripples.removeFirst()
        ripples.addLast(
            Ripple(
                x = x.coerceIn(-width / 2f, width / 2f),
                z = z.coerceIn(-depth / 2f, depth / 2f),
            )
        )
    }

    /** Returns true while the mesh needs a dynamic vertex-buffer update. */
    internal fun advance(deltaSeconds: Float): Boolean {
        ripples.forEach { it.elapsedSeconds += deltaSeconds.coerceAtLeast(0f) }
        ripples.removeAll { it.elapsedSeconds >= RIPPLE_DURATION_SECONDS }

        if (ripples.isNotEmpty()) {
            surfaceIsDeformed = true
            return true
        }
        if (!surfaceIsDeformed) return false

        // Submit one final flat frame after the last ripple expires.
        surfaceIsDeformed = false
        return true
    }

    internal fun heightAt(x: Float, z: Float): Float {
        if (ripples.isEmpty()) return 0f

        val minimumDimension = min(width, depth)
        val amplitude = minimumDimension * RIPPLE_AMPLITUDE_RATIO
        val wavelength = minimumDimension * RIPPLE_WAVELENGTH_RATIO
        val speed = minimumDimension * RIPPLE_SPEED_RATIO
        val edgeDistance = min(width / 2f - abs(x), depth / 2f - abs(z)).coerceAtLeast(0f)
        val edgeFade = (edgeDistance / (minimumDimension * EDGE_FADE_RATIO)).coerceIn(0f, 1f)

        var height = 0f
        ripples.forEach { ripple ->
            val dx = x - ripple.x
            val dz = z - ripple.z
            val distance = sqrt(dx * dx + dz * dz)
            val waveFront = speed * ripple.elapsedSeconds
            val distanceFromFront = abs(distance - waveFront)
            val ringEnvelope = exp(-distanceFromFront / (wavelength * RING_WIDTH_RATIO))
            val timeEnvelope = exp(-ripple.elapsedSeconds * RIPPLE_DAMPING)
            val phase = (distance - waveFront) * TWO_PI / wavelength
            height += -cos(phase) * amplitude * ringEnvelope * timeEnvelope
        }
        return (height * edgeFade)
            .coerceIn(
                -amplitude * MAX_AMPLITUDE_MULTIPLIER,
                amplitude * MAX_AMPLITUDE_MULTIPLIER,
            )
    }

    override fun clone(): WaterRippleComponent = WaterRippleComponent(mesh, width, depth)

    private data class Ripple(
        val x: Float,
        val z: Float,
        var elapsedSeconds: Float = 0f,
    )

    private companion object {
        const val MAX_RIPPLES = 8
        const val RIPPLE_DURATION_SECONDS = 3.2f
        const val RIPPLE_AMPLITUDE_RATIO = 0.018f
        const val RIPPLE_WAVELENGTH_RATIO = 0.18f
        const val RIPPLE_SPEED_RATIO = 0.72f
        const val RIPPLE_DAMPING = 1.35f
        const val RING_WIDTH_RATIO = 0.62f
        const val EDGE_FADE_RATIO = 0.10f
        const val MAX_AMPLITUDE_MULTIPLIER = 3f
        val TWO_PI = (PI * 2.0).toFloat()
    }
}

class WaterRippleSystem : System() {
    override fun update(context: SceneUpdateContext) {
        context.scene
            .queryEntity(EntityQueryCondition.hasComponent(WaterRippleComponent::class.java))
            .forEach { entity ->
                val water = entity.components[WaterRippleComponent::class.java] ?: return@forEach
                if (!water.advance(context.deltaTime)) return@forEach
                water.mesh.updateRawMeshVertexBuffer(WATER_VERTEX_BUFFER_SLOT) { buffer ->
                    writeWaterVertices(buffer, water.width, water.depth, water)
                    true
                }
            }
    }
}

/** Creates a horizontal dynamic grid with enough subdivisions for smooth localized ripples. */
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
                .isDynamic(true)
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
                writeWaterVertices(buffer, width, depth, null)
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
    water: WaterRippleComponent?,
) {
    val xStep = width / (WATER_GRID_SIZE - 1)
    val zStep = depth / (WATER_GRID_SIZE - 1)
    for (zIndex in 0 until WATER_GRID_SIZE) {
        val z = -depth / 2f + zIndex * zStep
        for (xIndex in 0 until WATER_GRID_SIZE) {
            val x = -width / 2f + xIndex * xStep
            val y = water?.heightAt(x, z) ?: 0f
            val derivativeX =
                if (water == null) {
                    0f
                } else {
                    (water.heightAt(x + xStep / 2f, z) -
                        water.heightAt(x - xStep / 2f, z)) / xStep
                }
            val derivativeZ =
                if (water == null) {
                    0f
                } else {
                    (water.heightAt(x, z + zStep / 2f) -
                        water.heightAt(x, z - zStep / 2f)) / zStep
                }
            val normalLength = sqrt(derivativeX * derivativeX + 1f + derivativeZ * derivativeZ)
            val vertex = zIndex * WATER_GRID_SIZE + xIndex
            val offset = vertex * WATER_VERTEX_STRIDE

            buffer.putFloat(offset + WATER_POSITION_OFFSET, x)
            buffer.putFloat(offset + WATER_POSITION_OFFSET + Float.SIZE_BYTES, y)
            buffer.putFloat(offset + WATER_POSITION_OFFSET + Float.SIZE_BYTES * 2, z)
            buffer.putFloat(offset + WATER_NORMAL_OFFSET, -derivativeX / normalLength)
            buffer.putFloat(offset + WATER_NORMAL_OFFSET + Float.SIZE_BYTES, 1f / normalLength)
            buffer.putFloat(
                offset + WATER_NORMAL_OFFSET + Float.SIZE_BYTES * 2,
                -derivativeZ / normalLength,
            )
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

private const val WATER_GRID_SIZE = 24
private const val WATER_VERTEX_BUFFER_SLOT = 0
private const val WATER_VERTEX_STRIDE = 32
private const val WATER_POSITION_OFFSET = 0
private const val WATER_NORMAL_OFFSET = 12
private const val WATER_UV_OFFSET = 24
private const val WATER_MAX_DISPLACEMENT_RATIO = 0.06f
