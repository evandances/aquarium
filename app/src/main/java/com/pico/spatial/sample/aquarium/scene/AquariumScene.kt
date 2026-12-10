package com.pico.spatial.sample.aquarium.scene

import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.HoverEffectComponent
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.Material
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.sample.aquarium.ecs.BoidComponent
import com.pico.spatial.sample.aquarium.ecs.BubbleComponent
import com.pico.spatial.sample.aquarium.ecs.MovableComponent
import com.pico.spatial.sample.aquarium.ecs.TailWagComponent
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * Builds the whole aquarium out of procedural meshes. Nothing is loaded from disk, so the app stays
 * tiny and every element can be tweaked in code.
 *
 * All coordinates are in metres. The tank root sits at the window centre and everything else is
 * positioned relative to it, which makes the layout independent of where the window is placed.
 *
 * Fish are independent entities with a [BoidComponent], while fish and decor roots also carry a
 * [MovableComponent] so the UI can drag them without knowing how each object was built.
 */
class AquariumScene(private val windowSize: Float) {
    private val tankWidth = windowSize * AquariumConfig.TANK_WIDTH
    private val tankHeight = windowSize * AquariumConfig.TANK_HEIGHT
    private val tankDepth = windowSize * AquariumConfig.TANK_DEPTH
    private val frameThickness = windowSize * AquariumConfig.FRAME_THICKNESS

    private val halfWidth = tankWidth / 2f
    private val halfHeight = tankHeight / 2f
    private val halfDepth = tankDepth / 2f

    private val sandHeight = windowSize * AquariumConfig.SAND_HEIGHT
    private val sandTop = -halfHeight + frameThickness + sandHeight

    private var root: Entity? = null
    private var draggedEntity: Entity? = null
    private var fishCounter = 0

    /** Number of fish currently in the tank. */
    val fishCount: Int get() = fishCounter

    // Shared procedural meshes. Unit-sized; entities scale them.
    private val boxMesh: MeshResource by lazy { MeshResource.createBox(Vector3(1f, 1f, 1f)) }
    private val sphereMesh: MeshResource by lazy { MeshResource.createSphere(1f) }
    private val coneMesh: MeshResource by lazy { MeshResource.createCone(1f, 1f) }

    private val frameMaterial: PhysicallyBasedMaterial by lazy {
        pbr(Color4(0.10f, 0.16f, 0.18f, 1f), roughness = 0.32f)
    }
    private val backdropMaterial: PhysicallyBasedMaterial by lazy {
        pbr(Color4(0.015f, 0.075f, 0.14f, 1f), roughness = 0.9f)
    }
    private val sandMaterial: PhysicallyBasedMaterial by lazy {
        pbr(Color4(0.80f, 0.70f, 0.50f, 1f), roughness = 0.95f)
    }
    private val rockMaterial: PhysicallyBasedMaterial by lazy {
        pbr(Color4(0.33f, 0.32f, 0.31f, 1f), roughness = 0.85f)
    }
    private val plantMaterial: PhysicallyBasedMaterial by lazy {
        pbr(Color4(0.10f, 0.52f, 0.26f, 1f), roughness = 0.7f)
    }
    private val bubbleMaterial: PhysicallyBasedMaterial by lazy {
        pbr(Color4(0.85f, 0.95f, 1f, 0.22f), roughness = 0.05f, blending = BlendingMode.TRANSPARENT)
    }
    private val waterMaterial: PhysicallyBasedMaterial by lazy {
        pbr(Color4(0.30f, 0.68f, 0.85f, 0.05f), roughness = 0.05f, blending = BlendingMode.TRANSPARENT)
    }
    private val eyeMaterial: PhysicallyBasedMaterial by lazy {
        pbr(Color4(0.02f, 0.02f, 0.03f, 1f), roughness = 0.15f)
    }
    private val physicsMaterial: PhysicsMaterialResource by lazy { PhysicsMaterialResource() }

    fun build(content: SpatialViewContent) {
        if (root != null) return

        val tank = newEntity("aquarium")
        tank.components[TransformComponent::class.java]!!.setPosition(
            Vector3(0f, windowSize * AquariumConfig.TANK_CENTER_Y, 0f)
        )

        buildEnclosure(tank)
        buildDecor(tank)
        buildFish(tank)
        buildBubbles(tank)

        root = tank
        content.addEntity(tank)
    }

    /**
     * Add one more fish to the tank. Pass any [FishSpec] you like, or omit it for a random species,
     * colour, size and cruise speed. Returns false if the scene has not been built yet.
     */
    fun addFish(spec: FishSpec = AquariumConfig.randomFishSpec()): Boolean {
        val tank = root ?: return false
        spawnFish(tank, spec)
        return true
    }

    /** Convenience for callers that want to spawn a completely random fish. */
    fun addRandomFish(): Boolean = addFish(AquariumConfig.randomFishSpec())

    /** Whether [hit] is a movable root or one of its visual children. */
    fun isMovable(hit: Entity): Boolean = findMovableRoot(hit) != null

    /** Pause autonomous fish movement and start its drag animation, if this is a fish. */
    fun beginDrag(hit: Entity?) {
        val entity = findMovableRoot(hit) ?: return
        draggedEntity?.takeIf { it !== entity }?.let(::finishDrag)
        draggedEntity = entity
        entity.components[MovableComponent::class.java]?.isDragging = true
        entity.components[BoidComponent::class.java]?.beginDrag()
    }

    /** Move a fish or prop by a view-local delta, keeping its centre inside the tank. */
    fun dragBy(hit: Entity?, delta: Vector3) {
        val entity = draggedEntity ?: findMovableRoot(hit) ?: return
        val movable = entity.components[MovableComponent::class.java] ?: return
        val transform = entity.components[TransformComponent::class.java] ?: return
        val next = transform.position + delta
        transform.setPosition(
            Vector3(
                next.x.coerceIn(movable.boundsMin.x, movable.boundsMax.x),
                next.y.coerceIn(movable.boundsMin.y, movable.boundsMax.y),
                next.z.coerceIn(movable.boundsMin.z, movable.boundsMax.z),
            )
        )
    }

    /** Resume autonomous fish movement and stop its drag animation. */
    fun endDrag(hit: Entity?) {
        val entity = draggedEntity ?: findMovableRoot(hit) ?: return
        finishDrag(entity)
        if (draggedEntity === entity) draggedEntity = null
    }

    private fun finishDrag(entity: Entity) {
        entity.components[MovableComponent::class.java]?.isDragging = false
        entity.components[BoidComponent::class.java]?.endDrag()
    }

    fun dispose() {
        val tank = root ?: return
        root = null
        draggedEntity = null
        tank.removeFromParent()
        tank.destroy(true)
    }

    private fun buildEnclosure(tank: Entity) {
        val t = frameThickness

        // Back wall and sand.
        addMesh(
            tank, "backdrop", boxMesh, backdropMaterial,
            Vector3(0f, 0f, -halfDepth + t * 0.25f),
            Vector3(tankWidth - t * 2f, tankHeight - t * 2f, t * 0.5f),
        )
        addMesh(
            tank, "sand", boxMesh, sandMaterial,
            Vector3(0f, -halfHeight + t + sandHeight / 2f, 0f),
            Vector3(tankWidth - t * 2f, sandHeight, tankDepth - t * 2f),
        )

        // A faint water volume so the tank reads as glass filled with water.
        addMesh(
            tank, "water", boxMesh, waterMaterial,
            Vector3(0f, 0f, 0f),
            Vector3(tankWidth - t * 2f, tankHeight - t * 2f, tankDepth - t * 2f),
        )

        // Twelve edges of the tank frame.
        for (x in listOf(-halfWidth, halfWidth)) {
            for (z in listOf(-halfDepth, halfDepth)) {
                addMesh(
                    tank, "frame-v", boxMesh, frameMaterial,
                    Vector3(x, 0f, z), Vector3(t, tankHeight, t),
                )
            }
        }
        for (y in listOf(-halfHeight, halfHeight)) {
            for (z in listOf(-halfDepth, halfDepth)) {
                addMesh(
                    tank, "frame-x", boxMesh, frameMaterial,
                    Vector3(0f, y, z), Vector3(tankWidth, t, t),
                )
            }
        }
        for (x in listOf(-halfWidth, halfWidth)) {
            for (y in listOf(-halfHeight, halfHeight)) {
                addMesh(
                    tank, "frame-z", boxMesh, frameMaterial,
                    Vector3(x, y, 0f), Vector3(t, t, tankDepth),
                )
            }
        }
    }

    private fun buildDecor(tank: Entity) {
        // Three rocks resting on the sand.
        val rocks = listOf(
            Triple(-0.26f, -0.08f, 1.0f),
            Triple(-0.16f, -0.13f, 0.65f),
            Triple(0.27f, -0.05f, 0.8f),
        )
        rocks.forEachIndexed { index, (xRatio, zRatio, scale) ->
            val radius = windowSize * 0.045f * scale
            val rock = addMesh(
                tank, "rock-$index", sphereMesh, rockMaterial,
                Vector3(
                    windowSize * xRatio,
                    sandTop + radius * 0.55f,
                    windowSize * zRatio,
                ),
                Vector3(radius * 1.3f, radius * 0.8f, radius),
            )
            makeMovable(
                rock,
                collisionShape = ShapeResource.createSphere(radius * 1.3f),
                halfExtents = Vector3(radius * 1.3f, radius * 0.8f, radius),
            )
        }

        // Seaweed: thin cones anchored in the sand at the back.
        val plants = listOf(
            floatArrayOf(-0.30f, -0.22f, 1.0f, -6f),
            floatArrayOf(-0.24f, -0.26f, 1.3f, 5f),
            floatArrayOf(-0.18f, -0.21f, 0.85f, 3f),
            floatArrayOf(0.22f, -0.24f, 1.15f, -4f),
            floatArrayOf(0.30f, -0.20f, 0.9f, 7f),
        )
        plants.forEachIndexed { index, p ->
            val height = windowSize * 0.14f * p[2]
            val radius = windowSize * 0.016f
            val plant = addMesh(
                tank, "plant-$index", coneMesh, plantMaterial,
                Vector3(windowSize * p[0], sandTop + height / 2f, windowSize * p[1]),
                Vector3(radius, height, radius),
                EulerAngles(0f, 0f, p[3]),
            )
            makeMovable(
                plant,
                collisionShape = ShapeResource.createBox(Vector3(radius * 2f, height, radius * 2f)),
                halfExtents = Vector3(radius, height / 2f, radius),
            )
        }
    }

    private fun buildFish(tank: Entity) {
        AquariumConfig.FISH.forEach { spec -> spawnFish(tank, spec) }
    }

    /** Builds one fish entity and gives it a boid, so it immediately joins the flock. */
    private fun spawnFish(tank: Entity, spec: FishSpec) {
        val length = windowSize * AquariumConfig.FISH_LENGTH_RATIO * spec.size
        val bodyMaterial = pbr(spec.bodyColor, roughness = 0.42f)
        val finMaterial = pbr(spec.finColor, roughness = 0.62f)

        val maxSpeed = windowSize * 0.20f * spec.speed
        val bodyInset = length * 0.75f
        val boundsMin = Vector3(
            -halfWidth + frameThickness + bodyInset,
            sandTop + bodyInset,
            -halfDepth + frameThickness + bodyInset,
        )
        val boundsMax = Vector3(
            halfWidth - frameThickness - bodyInset,
            halfHeight - frameThickness - bodyInset,
            halfDepth - frameThickness - bodyInset,
        )

        // Start scattered around the middle, then let separation sort out any overlap.
        val spawn = Vector3(
            (Random.nextFloat() - 0.5f) * boundsMax.x * 1.2f,
            (windowSize * 0.03f + (Random.nextFloat() - 0.5f) * windowSize * 0.10f)
                .coerceIn(boundsMin.y, boundsMax.y),
            (Random.nextFloat() - 0.5f) * boundsMax.z * 1.2f,
        )
        val heading = Random.nextFloat() * TWO_PI

        val fish = newEntity("fish-${spec.id}-${fishCounter++}")
        fish.components[TransformComponent::class.java]!!.setPosition(spawn)
        fish.components[BoidComponent::class.java] = BoidComponent(
            velocity = Vector3(cos(heading), 0f, sin(heading)) * (maxSpeed * 0.7f),
            maxSpeed = maxSpeed,
            minSpeed = maxSpeed * 0.45f,
            maxForce = maxSpeed * 2.6f,
            neighborRadius = maxOf(windowSize * 0.30f, length * 2.8f),
            separationRadius = maxOf(length * 1.7f, windowSize * 0.085f),
            boundsMin = boundsMin,
            boundsMax = boundsMax,
            bodyLength = length,
            wanderPhase = spec.wanderPhase,
            verticalPhase = spec.verticalPhase,
        )
        fish.components[InteractableComponent::class.java] = InteractableComponent()
        fish.components[HoverEffectComponent::class.java] = HoverEffectComponent()
        fish.components[MovableComponent::class.java] = MovableComponent(boundsMin, boundsMax)
        fish.components[CollisionComponent::class.java] = CollisionComponent(
            collisionShape = listOf(ShapeResource.createSphere(length * 0.8f)),
            physicsMaterial = physicsMaterial,
        )

        // Body: a unit sphere stretched into a fish-shaped ellipsoid.
        addMesh(
            fish, "body", sphereMesh, bodyMaterial,
            Vector3(0f, 0f, 0f),
            Vector3(length * 0.50f, length * 0.26f, length * 0.17f),
        )

        // Tail: a pivot at the back of the body, wagged by TailWagSystem.
        val tailPivot = newEntity("tail-pivot")
        tailPivot.components[TransformComponent::class.java]!!.setPosition(
            Vector3(-length * 0.42f, 0f, 0f)
        )
        tailPivot.components[TailWagComponent::class.java] = TailWagComponent(
            amplitudeDegrees = 20f,
            speed = 6.5f + spec.speed * 3.5f,
            phase = spec.wanderPhase,
        )
        addMesh(
            tailPivot, "tail", coneMesh, finMaterial,
            Vector3(-length * 0.18f, 0f, 0f),
            Vector3(length * 0.20f, length * 0.16f, length * 0.03f),
            EulerAngles(0f, 0f, 90f),
        )
        fish.addChild(tailPivot)

        // Dorsal fin.
        addMesh(
            fish, "dorsal", coneMesh, finMaterial,
            Vector3(-length * 0.02f, length * 0.23f, 0f),
            Vector3(length * 0.09f, length * 0.18f, length * 0.025f),
        )

        // Pectoral fins, angled out to both sides.
        for (side in listOf(-1f, 1f)) {
            addMesh(
                fish, "pectoral-$side", coneMesh, finMaterial,
                Vector3(length * 0.08f, -length * 0.04f, side * length * 0.16f),
                Vector3(length * 0.08f, length * 0.11f, length * 0.02f),
                EulerAngles(side * 90f, 0f, 0f),
            )
        }

        // Eyes.
        for (side in listOf(-1f, 1f)) {
            addMesh(
                fish, "eye-$side", sphereMesh, eyeMaterial,
                Vector3(length * 0.34f, length * 0.06f, side * length * 0.115f),
                Vector3(length * 0.035f),
            )
        }

        tank.addChild(fish)
    }

    private fun makeMovable(
        entity: Entity,
        collisionShape: ShapeResource,
        halfExtents: Vector3,
    ) {
        val boundsMin = Vector3(
            -halfWidth + frameThickness + halfExtents.x,
            sandTop + halfExtents.y,
            -halfDepth + frameThickness + halfExtents.z,
        )
        val boundsMax = Vector3(
            halfWidth - frameThickness - halfExtents.x,
            halfHeight - frameThickness - halfExtents.y,
            halfDepth - frameThickness - halfExtents.z,
        )
        entity.components[InteractableComponent::class.java] = InteractableComponent()
        entity.components[HoverEffectComponent::class.java] = HoverEffectComponent()
        entity.components[MovableComponent::class.java] = MovableComponent(boundsMin, boundsMax)
        entity.components[CollisionComponent::class.java] = CollisionComponent(
            collisionShape = listOf(collisionShape),
            physicsMaterial = physicsMaterial,
        )
    }

    private fun findMovableRoot(hit: Entity?): Entity? {
        var current = hit
        while (current != null) {
            if (current.components[MovableComponent::class.java] != null) return current
            current = current.getParent()
        }
        return null
    }

    private fun buildBubbles(tank: Entity) {
        val bottom = sandTop + windowSize * 0.01f
        val top = halfHeight - frameThickness - windowSize * 0.02f

        BUBBLES.forEachIndexed { index, seed ->
            val radius = windowSize * seed.size
            val x = windowSize * seed.x
            val z = windowSize * seed.z
            val bubble = addMesh(
                tank, "bubble-$index", sphereMesh, bubbleMaterial,
                Vector3(x, bottom, z),
                Vector3(radius),
            )
            bubble.components[BubbleComponent::class.java] = BubbleComponent(
                x = x,
                z = z,
                bottomY = bottom,
                topY = top,
                speed = seed.speed,
                phase = seed.phase,
                wobble = windowSize * 0.006f,
            )
        }
    }

    private fun newEntity(name: String): Entity =
        Entity().apply {
            setName(name)
            components[TransformComponent::class.java] = TransformComponent()
        }

    private fun addMesh(
        parent: Entity,
        name: String,
        mesh: MeshResource,
        material: Material,
        position: Vector3,
        scale: Vector3,
        rotation: EulerAngles? = null,
    ): Entity {
        val entity = newEntity(name)
        entity.components[ModelComponent::class.java] = ModelComponent(mesh, material)
        entity.components[TransformComponent::class.java]!!.apply {
            setPosition(position)
            setScaleVector(scale)
            if (rotation != null) setEulerAngles(rotation)
        }
        parent.addChild(entity)
        return entity
    }

    private fun pbr(
        color: Color4,
        roughness: Float,
        blending: BlendingMode = BlendingMode.OPAQUE,
    ): PhysicallyBasedMaterial =
        PhysicallyBasedMaterial.create(blending).apply {
            setBaseColor(color)
            setRoughness(roughness)
        }

    private data class BubbleSeed(
        val x: Float,
        val z: Float,
        val speed: Float,
        val phase: Float,
        val size: Float,
    )

    private companion object {
        const val TWO_PI = 6.2831855f

        val BUBBLES = listOf(
            BubbleSeed(-0.26f, -0.10f, 0.10f, 0.0f, 0.008f),
            BubbleSeed(-0.20f, 0.05f, 0.13f, 0.35f, 0.006f),
            BubbleSeed(-0.08f, -0.16f, 0.08f, 0.7f, 0.010f),
            BubbleSeed(0.04f, 0.12f, 0.12f, 0.15f, 0.005f),
            BubbleSeed(0.14f, -0.04f, 0.09f, 0.55f, 0.007f),
            BubbleSeed(0.22f, 0.08f, 0.11f, 0.85f, 0.009f),
            BubbleSeed(0.30f, -0.12f, 0.07f, 0.25f, 0.005f),
            BubbleSeed(-0.02f, 0.18f, 0.14f, 0.6f, 0.006f),
        )
    }
}
