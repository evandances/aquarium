package com.pico.spatial.sample.aquarium.scene

import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.HoverEffectComponent
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.LoadType
import com.pico.spatial.core.ecs.LookAtComponent
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.PhysicsVelocityComponent
import com.pico.spatial.core.ecs.PhysicsWorldComponent
import com.pico.spatial.core.ecs.RigidBodyComponent
import com.pico.spatial.core.ecs.SortAsUIElementComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.AssetBundle
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.Material
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.Resource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.ecs.resource.ShaderGraphMaterial
import com.pico.spatial.core.ecs.simulation.CollisionDetectionMode
import com.pico.spatial.core.ecs.simulation.CollisionFilter
import com.pico.spatial.core.ecs.simulation.CollisionInfoDetailLevel
import com.pico.spatial.core.ecs.simulation.CollisionResponseMode
import com.pico.spatial.core.ecs.simulation.MassProperties
import com.pico.spatial.core.ecs.simulation.RigidBodyMode
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.sample.aquarium.ecs.BoidComponent
import com.pico.spatial.sample.aquarium.ecs.BoidObstacleComponent
import com.pico.spatial.sample.aquarium.ecs.BubbleComponent
import com.pico.spatial.sample.aquarium.ecs.CatalogControlAction
import com.pico.spatial.sample.aquarium.ecs.CatalogControlComponent
import com.pico.spatial.sample.aquarium.ecs.CatalogPreviewComponent
import com.pico.spatial.sample.aquarium.ecs.CatalogSwipeComponent
import com.pico.spatial.sample.aquarium.ecs.FishLifeComponent
import com.pico.spatial.sample.aquarium.ecs.FishStatsFollowComponent
import com.pico.spatial.sample.aquarium.ecs.MovableComponent
import com.pico.spatial.sample.aquarium.ecs.PoopComponent
import com.pico.spatial.sample.aquarium.ecs.PopAnimationComponent
import com.pico.spatial.sample.aquarium.ecs.RemoveOutsideWindowComponent
import com.pico.spatial.sample.aquarium.ecs.SceneElementComponent
import com.pico.spatial.sample.aquarium.ecs.SinkComponent
import com.pico.spatial.sample.aquarium.ecs.TailWagComponent
import com.pico.spatial.sample.aquarium.ecs.WaterRippleComponent
import com.pico.spatial.sample.aquarium.ecs.createWaterRippleMesh
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

data class FishStatsUi(
    val instanceId: Long,
    val name: String,
    val hungerPercent: Int,
    val secondsUntilPoop: Int,
)

data class AquariumUiState(
    val coins: Int = 0,
    val fishCount: Int = 0,
    val selectedFish: FishStatsUi? = null,
)

/** Builds and owns all procedural aquarium entities plus their lightweight simulation state. */
class AquariumScene(
    private val windowSize: Float,
    private val restoredSnapshot: AquariumSceneSnapshot? = null,
) {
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
    private val dragSessions = linkedMapOf<Entity, DragSession>()
    private var selectedFish: Entity? = null
    private var statsAttachment: Entity? = null
    private var statsAnchor: Entity? = null
    private var selectedStatsRemaining = 0f
    private var statsEditing = false
    private var nextInstanceId = 1L
    private var fishCounter = 0
    private var coins = 0
    private val fishEntities = linkedSetOf<Entity>()
    private val poopEntities = linkedSetOf<Entity>()
    private val catalogItemEntities = mutableListOf<Entity>()
    private var catalogItemsRoot: Entity? = null
    private var catalogScrollPosition = 0f
    private var catalogExpanded = true
    private var trashLidPivot: Entity? = null
    private var waterSurface: Entity? = null
    private var waterAssetBundle: AssetBundle? = null
    private var uniformScale = 1f
    private val sceneResources = mutableListOf<Resource>()

    var onUiStateChanged: ((AquariumUiState) -> Unit)? = null

    val fishCount: Int get() = fishEntities.size
    val waterRippleStrokeSpacing: Float
        get() = minOf(tankWidth, tankDepth) * WATER_RIPPLE_STROKE_SPACING_RATIO

    private val boxMesh: MeshResource by lazy {
        sceneResource(MeshResource.createBox(Vector3(1f, 1f, 1f)))
    }
    private val sphereMesh: MeshResource by lazy { sceneResource(MeshResource.createSphere(1f)) }
    private val coneMesh: MeshResource by lazy { sceneResource(MeshResource.createCone(1f, 1f)) }

    private val frameMaterial by lazy {
        sceneResource(pbr(Color4(0.10f, 0.16f, 0.18f, 1f), roughness = 0.32f))
    }
    private val backdropMaterial by lazy {
        sceneResource(pbr(Color4(0.015f, 0.075f, 0.14f, 1f), roughness = 0.9f))
    }
    private val sandMaterial by lazy {
        sceneResource(pbr(Color4(0.80f, 0.70f, 0.50f, 1f), roughness = 0.95f))
    }
    private val rockMaterial by lazy {
        sceneResource(pbr(Color4(0.33f, 0.32f, 0.31f, 1f), roughness = 0.85f))
    }
    private val plantMaterial by lazy {
        sceneResource(pbr(Color4(0.10f, 0.52f, 0.26f, 1f), roughness = 0.7f))
    }
    private val poopMaterial by lazy {
        sceneResource(pbr(Color4(0.30f, 0.16f, 0.07f, 1f), roughness = 0.92f))
    }
    private val catalogMaterial by lazy {
        sceneResource(
            pbr(
                Color4(0.08f, 0.20f, 0.24f, 0.72f),
                roughness = 0.72f,
                blending = BlendingMode.TRANSPARENT,
            )
        )
    }
    private val catalogAccentMaterial by lazy {
        sceneResource(pbr(Color4(0.18f, 0.70f, 0.72f, 1f), roughness = 0.38f))
    }
    private val catalogClipMaterial by lazy {
        sceneResource(pbr(Color4(0.08f, 0.20f, 0.24f, 1f), roughness = 0.72f))
    }
    private val trashMaterial by lazy {
        sceneResource(pbr(Color4(0.64f, 0.11f, 0.12f, 1f), roughness = 0.65f))
    }
    private val trashAccentMaterial by lazy {
        sceneResource(pbr(Color4(0.96f, 0.34f, 0.24f, 1f), roughness = 0.42f))
    }
    private val bubbleMaterial by lazy {
        sceneResource(
            pbr(
                Color4(0.85f, 0.95f, 1f, 0.22f),
                roughness = 0.05f,
                blending = BlendingMode.TRANSPARENT,
            )
        )
    }
    private val waterMaterial by lazy {
        AssetBundle.load(WATER_RIPPLE_BUNDLE, LoadType.FROM_ASSETS).let { bundle ->
            waterAssetBundle = bundle
            sceneResource(
                ShaderGraphMaterial.loadFromAssetBundle(bundle, WATER_RIPPLE_MATERIAL_PATH)
            )
        }
    }
    private val eyeMaterial by lazy {
        sceneResource(pbr(Color4(0.02f, 0.02f, 0.03f, 1f), roughness = 0.15f))
    }
    private val physicsMaterial by lazy { sceneResource(PhysicsMaterialResource()) }
    private val rockPhysicsMaterial by lazy {
        sceneResource(
            PhysicsMaterialResource(
                staticFriction = 0.92f,
                dynamicFriction = 0.72f,
                restitution = ROCK_RESTITUTION,
            )
        )
    }

    fun build(content: SpatialViewContent) {
        if (root != null) return

        val tank = newEntity("aquarium")
        tank.components[PhysicsWorldComponent::class.java] =
            PhysicsWorldComponent(gravity = Vector3(0f, -ROCK_GRAVITY, 0f))
        tank.components[TransformComponent::class.java]!!.setPosition(
            Vector3(0f, windowSize * AquariumConfig.TANK_CENTER_Y, 0f)
        )
        root = tank

        buildEnclosure(tank)
        if (restoredSnapshot == null) {
            buildDecor(tank)
            buildFish(tank)
        } else {
            restorePersistentScene(tank, restoredSnapshot)
        }
        buildBubbles(tank)
        buildCatalog(tank)
        buildTrash(tank)

        statsAnchor =
            newEntity("fish-stats-anchor").also { anchor ->
                anchor.components[FishStatsFollowComponent::class.java] = FishStatsFollowComponent()
                tank.addChild(anchor)
            }

        content.addEntity(tank)
        emitUiState()
    }

    /** Uniformly scales the complete scene as the volumetric window is resized. */
    fun setUniformScale(scale: Float) {
        val nextScale =
            scale.coerceIn(AQUARIUM_CONTAINER_MIN_SCALE, AQUARIUM_CONTAINER_MAX_SCALE)
        if (abs(nextScale - uniformScale) < UNIFORM_SCALE_EPSILON) return
        uniformScale = nextScale
        root?.components?.get(TransformComponent::class.java)?.apply {
            setScaleVector(Vector3(uniformScale))
            setPosition(
                Vector3(0f, windowSize * AquariumConfig.TANK_CENTER_Y * uniformScale, 0f)
            )
        }
    }

    fun addFish(spec: FishSpec = AquariumConfig.randomFishSpec()): Boolean {
        val tank = root ?: return false
        spawnFish(tank, spec)
        emitUiState()
        return true
    }

    fun addRandomFish(): Boolean = addFish(AquariumConfig.randomFishSpec())

    fun isDraggable(hit: Entity): Boolean =
        findMovableRoot(hit) != null ||
            findCatalogPreviewRoot(hit) != null ||
            findCatalogSwipeTarget(hit) != null

    fun isTappable(hit: Entity): Boolean =
        findCatalogControl(hit) != null ||
            findAncestorWithPoop(hit) != null ||
            findAncestorWithBubble(hit) != null ||
            findAncestorWithFishLife(hit) != null

    fun isWaterSurface(hit: Entity): Boolean = findAncestorWithWaterRipple(hit) != null

    fun waterLocalPosition(viewPosition: Vector3): Vector3? =
        waterSurface?.convertPositionFrom(viewPosition, null)

    fun addWaterRipple(localPosition: Vector3, strength: Float = 1f) {
        waterSurface
            ?.components
            ?.get(WaterRippleComponent::class.java)
            ?.addRipple(localPosition.x, localPosition.z, strength)
    }

    fun beginDrag(hit: Entity?, initialDelta: Vector3 = Vector3.ZERO): Entity? {
        if (dragSessions.size >= MAX_CONCURRENT_DRAGS) return null
        val localInitialDelta = initialDelta * (1f / uniformScale)
        findCatalogSwipeTarget(hit)?.let { target ->
            if (target in dragSessions) return null
            dragSessions[target] = CatalogSwipeDrag(target)
            scrollCatalog(localInitialDelta.y)
            return target
        }
        findCatalogPreviewRoot(hit)?.let { preview ->
            if (preview in dragSessions) return null
            val session = CatalogItemDrag(preview)
            dragSessions[preview] = session
            dragCatalogItem(session, localInitialDelta)
            return preview
        }
        val entity = findMovableRoot(hit) ?: return null
        if (entity in dragSessions) return null
        entity.components[MovableComponent::class.java]?.isDragging = true
        entity.components[BoidComponent::class.java]?.beginDrag()
        entity.components[RigidBodyComponent::class.java]?.let { rigidBody ->
            rigidBody.rigidBodyMode = RigidBodyMode.KINEMATIC
            rigidBody.isAffectedByGravity = false
            entity.components[PhysicsVelocityComponent::class.java] =
                PhysicsVelocityComponent(Vector3.ZERO, Vector3.ZERO)
        }
        dragSessions[entity] = MovableDrag(entity)
        emitUiState()
        return entity
    }

    /** During a drag, objects can leave the tank far enough to reach the visible trash target. */
    fun dragBy(hit: Entity?, delta: Vector3) {
        val key = findDragKey(hit) ?: return
        val localDelta = delta * (1f / uniformScale)
        when (val session = dragSessions[key]) {
            is CatalogSwipeDrag -> scrollCatalog(localDelta.y)
            is CatalogItemDrag -> dragCatalogItem(session, localDelta)
            is MovableDrag -> {
                moveFreely(session.entity, localDelta)
                recordDragVelocity(session, localDelta)
                updateTrashLidForActiveDrags()
            }
            null -> Unit
        }
    }

    fun endDrag(hit: Entity?) {
        val key = findDragKey(hit) ?: return
        when (val session = dragSessions.remove(key)) {
            is CatalogItemDrag -> finishCatalogDrag(session)
            is MovableDrag -> {
                if (isInsideTrash(session.entity)) {
                    deleteSceneElement(session.entity)
                } else {
                    restoreAfterDrag(session.entity, session.releaseVelocity)
                }
            }
            is CatalogSwipeDrag, null -> Unit
        }
        updateTrashLidForActiveDrags()
        emitUiState()
    }

    fun cancelDrag(hit: Entity?) {
        val key = findDragKey(hit) ?: return
        when (val session = dragSessions.remove(key)) {
            is CatalogItemDrag -> session.ghost?.let(::removeCatalogGhost)
            is MovableDrag -> restoreAfterDrag(session.entity)
            is CatalogSwipeDrag, null -> Unit
        }
        updateTrashLidForActiveDrags()
        emitUiState()
    }

    /** Taps select fish, pop bubbles, or collect poop. */
    fun onTapped(hit: Entity?) {
        findCatalogControl(hit)?.let { control ->
            handleCatalogControl(control)
            return
        }
        val poop = findAncestorWithPoop(hit)
        if (poop != null) {
            collectPoop(poop)
            return
        }
        val bubble = findAncestorWithBubble(hit)
        if (bubble != null) {
            popBubble(bubble)
            return
        }
        val fish = findAncestorWithFishLife(hit) ?: return
        if (selectedFish === fish) {
            clearFishSelection()
        } else {
            selectedFish = fish
            selectedStatsRemaining = STATS_VISIBLE_SECONDS
            statsEditing = false
        }
        emitUiState()
    }

    fun closeFishStats() {
        clearFishSelection()
        emitUiState()
    }

    fun setFishStatsEditing(editing: Boolean) {
        statsEditing = editing && selectedFish != null
        if (statsEditing) selectedStatsRemaining = STATS_VISIBLE_SECONDS
    }

    fun feedSelectedFish() {
        val fish = selectedFish?.takeIf { it.valid && it in fishEntities } ?: return
        val life = fish.components[FishLifeComponent::class.java] ?: return
        life.hunger = (life.hunger - FEEDING_AMOUNT).coerceAtLeast(0f)
        life.digestion += 1
        life.secondsUntilPoop = minOf(life.secondsUntilPoop, FED_POOP_DELAY_SECONDS)
        selectedStatsRemaining = STATS_VISIBLE_SECONDS
        emitUiState()
    }

    fun renameSelectedFish(name: String) {
        val fish = selectedFish?.takeIf { it.valid && it in fishEntities } ?: return
        val life = fish.components[FishLifeComponent::class.java] ?: return
        life.displayName = name.take(MAX_FISH_NAME_LENGTH)
        selectedStatsRemaining = STATS_VISIBLE_SECONDS
        emitUiState()
    }

    /** Advances hunger, poop production, and the selected-fish auto-hide timer. */
    fun tick(seconds: Float) {
        if (seconds <= 0f || root == null) return

        fishEntities.toList().forEach { fish ->
            val life = fish.components[FishLifeComponent::class.java] ?: return@forEach
            life.hunger = (life.hunger + HUNGER_PER_SECOND * seconds).coerceAtMost(100f)
            if (life.digestion > 0) {
                life.secondsUntilPoop -= seconds
                if (life.secondsUntilPoop <= 0f) {
                    spawnPoop(fish)
                    life.digestion -= 1
                    life.secondsUntilPoop =
                        if (life.digestion > 0) FED_POOP_DELAY_SECONDS else IDLE_POOP_DISPLAY_SECONDS
                }
            }
        }

        if (selectedFish != null && !statsEditing) {
            selectedStatsRemaining = (selectedStatsRemaining - seconds).coerceAtLeast(0f)
            if (selectedStatsRemaining == 0f) clearFishSelection()
        }
        emitUiState()
    }

    /**
     * Parents the panel to a world-up sibling anchor. A system copies only the fish position, so
     * swimming pitch, yaw, and roll never leak into the UI orientation.
     */
    fun syncStatsAttachment(panel: Entity?) {
        val attachment = panel ?: return
        val anchor = statsAnchor ?: return
        val follow = anchor.components[FishStatsFollowComponent::class.java] ?: return
        statsAttachment = attachment
        val fish = selectedFish
        if (fish == null || !fish.valid || fish !in fishEntities) {
            follow.target = null
            attachment.enabled = false
            return
        }

        attachment.enabled = true
        if (attachment.getParent() !== anchor) {
            attachment.removeFromParent()
            anchor.addChild(attachment)
        }
        val bodyLength = fish.components[BoidComponent::class.java]?.bodyLength ?: windowSize * 0.08f
        follow.target = fish
        follow.verticalOffset = bodyLength * 0.95f
        attachment.components[TransformComponent::class.java]?.apply {
            setPosition(Vector3.ZERO)
            setEulerAngles(EulerAngles(0f, 0f, 0f))
        }
        if (attachment.components[LookAtComponent::class.java] == null) {
            attachment.components[LookAtComponent::class.java] =
                LookAtComponent().apply {
                    alignLocalUpToWorldUp = true
                    setViewerAsTarget()
                }
        }
    }

    /** Captures only durable scene state; transient effects and interaction state are excluded. */
    fun snapshot(): AquariumSceneSnapshot? {
        val tank = root?.takeIf(Entity::valid) ?: return null
        val elements =
            tank.getChildren()
                .mapNotNull { entity -> snapshotElement(entity) }
                .sortedBy(PersistedSceneElement::instanceId)
        val persistedPoop =
            poopEntities.mapNotNull { entity ->
                val position =
                    entity.components[TransformComponent::class.java]?.position
                        ?: return@mapNotNull null
                val collectible =
                    entity.components[PoopComponent::class.java] ?: return@mapNotNull null
                PersistedPoop(position, collectible.coinValue)
            }
        return AquariumSceneSnapshot(
            coins = coins,
            nextInstanceId = nextInstanceId,
            fishCounter = fishCounter,
            catalogScrollPosition = catalogScrollPosition,
            catalogExpanded = catalogExpanded,
            elements = elements,
            poop = persistedPoop,
        )
    }

    fun dispose() {
        val tank = root ?: return
        statsAttachment?.apply {
            enabled = false
            removeFromParent()
        }
        statsAttachment = null
        statsAnchor?.components?.get(FishStatsFollowComponent::class.java)?.target = null
        statsAnchor = null
        root = null
        dragSessions.clear()
        selectedFish = null
        fishEntities.clear()
        poopEntities.clear()
        catalogItemEntities.clear()
        catalogItemsRoot = null
        trashLidPivot = null
        waterSurface = null
        tank.removeFromParent()
        tank.destroy(true)
        sceneResources.asReversed().forEach { resource ->
            if (resource.valid) resource.close()
        }
        sceneResources.clear()
        waterAssetBundle?.close()
        waterAssetBundle = null
    }

    private fun snapshotElement(entity: Entity): PersistedSceneElement? {
        if (!entity.valid) return null
        val instance =
            entity.components[SceneElementComponent::class.java] ?: return null
        val transform = entity.components[TransformComponent::class.java] ?: return null
        val life = entity.components[FishLifeComponent::class.java]
        val boid = entity.components[BoidComponent::class.java]
        val kind =
            when {
                life != null && boid != null -> PersistedElementKind.FISH
                instance.catalogId.startsWith("rock-") -> PersistedElementKind.ROCK
                instance.catalogId.startsWith("plant-") -> PersistedElementKind.PLANT
                else -> return null
            }
        val fish =
            if (kind == PersistedElementKind.FISH) {
                val spec = instance.fishSpec ?: return null
                PersistedFishState(
                    spec = spec,
                    displayName = life?.displayName ?: return null,
                    hunger = life.hunger,
                    digestion = life.digestion,
                    secondsUntilPoop = life.secondsUntilPoop,
                    velocity = boid?.velocity ?: return null,
                    boidElapsed = boid.elapsed,
                    previousYaw = boid.previousYaw,
                )
            } else {
                null
            }
        return PersistedSceneElement(
            instanceId = instance.instanceId,
            catalogId = instance.catalogId,
            kind = kind,
            scale = instance.scale,
            position = transform.position,
            rotation = transform.eulerAngles,
            fish = fish,
        )
    }

    private fun restorePersistentScene(tank: Entity, snapshot: AquariumSceneSnapshot) {
        coins = snapshot.coins.coerceAtLeast(0)
        val maximumScroll =
            (AquariumCatalog.items.size - CATALOG_VISIBLE_ITEMS).coerceAtLeast(0).toFloat()
        catalogScrollPosition = snapshot.catalogScrollPosition.coerceIn(0f, maximumScroll)
        catalogExpanded = snapshot.catalogExpanded

        snapshot.elements.sortedBy(PersistedSceneElement::instanceId).forEach { persisted ->
            val entity =
                when (persisted.kind) {
                    PersistedElementKind.ROCK ->
                        spawnRock(
                            tank = tank,
                            requestedPosition = persisted.position,
                            scale = persisted.scale,
                            catalogId = persisted.catalogId,
                            instanceId = persisted.instanceId,
                            positionIsCenter = true,
                        )
                    PersistedElementKind.PLANT ->
                        spawnPlant(
                            tank = tank,
                            requestedPosition = persisted.position,
                            scale = persisted.scale,
                            catalogId = persisted.catalogId,
                            instanceId = persisted.instanceId,
                            positionIsCenter = true,
                        )
                    PersistedElementKind.FISH -> {
                        val fish = persisted.fish ?: return@forEach
                        spawnFish(
                            tank = tank,
                            spec = fish.spec,
                            requestedPosition = persisted.position,
                            catalogId = persisted.catalogId,
                            instanceId = persisted.instanceId,
                        ).also { restored ->
                            restored.components[FishLifeComponent::class.java]?.apply {
                                displayName = fish.displayName.take(MAX_FISH_NAME_LENGTH)
                                hunger = fish.hunger.coerceIn(0f, 100f)
                                digestion = fish.digestion.coerceAtLeast(0)
                                secondsUntilPoop = fish.secondsUntilPoop.coerceAtLeast(0f)
                            }
                            restored.components[BoidComponent::class.java]?.apply {
                                velocity = fish.velocity
                                elapsed = fish.boidElapsed.coerceAtLeast(0f)
                                previousYaw = fish.previousYaw
                                smoothedPitch = persisted.rotation.pitch
                                smoothedRoll = persisted.rotation.roll
                            }
                        }
                    }
                }
            entity.components[TransformComponent::class.java]?.apply {
                setPosition(persisted.position)
                setEulerAngles(persisted.rotation)
            }
        }
        snapshot.poop.forEach { persisted ->
            spawnPoopAt(tank, persisted.position, persisted.coinValue)
        }
        nextInstanceId = maxOf(nextInstanceId, snapshot.nextInstanceId)
        fishCounter = maxOf(fishCounter, snapshot.fishCounter)
    }

    private fun buildEnclosure(tank: Entity) {
        val t = frameThickness
        addMesh(
            tank,
            "backdrop",
            boxMesh,
            backdropMaterial,
            Vector3(0f, 0f, -halfDepth + t * 0.25f),
            Vector3(tankWidth - t * 2f, tankHeight - t * 2f, t * 0.5f),
        )
        addMesh(
            tank,
            "sand",
            boxMesh,
            sandMaterial,
            Vector3(0f, -halfHeight + t + sandHeight / 2f, 0f),
            Vector3(tankWidth - t * 2f, sandHeight, tankDepth - t * 2f),
        )
        val waterWidth = tankWidth - t * 2f
        val waterDepth = tankDepth - t * 2f
        val waterMesh = createWaterRippleMesh(waterWidth, waterDepth)
        val water = addMesh(
            tank,
            "water-surface",
            waterMesh,
            waterMaterial,
            Vector3(0f, halfHeight - t, 0f),
            Vector3.ONE,
        )
        water.components[WaterRippleComponent::class.java] =
            WaterRippleComponent(
                material = waterMaterial,
                width = waterWidth,
                depth = waterDepth,
            )
        water.components[InteractableComponent::class.java] = InteractableComponent()
        water.components[CollisionComponent::class.java] =
            interactionCollision(ShapeResource.createBox(Vector3(waterWidth, t, waterDepth)))
        waterSurface = water

        for (x in listOf(-halfWidth, halfWidth)) {
            for (z in listOf(-halfDepth, halfDepth)) {
                addMesh(tank, "frame-v", boxMesh, frameMaterial, Vector3(x, 0f, z), Vector3(t, tankHeight, t))
            }
        }
        for (y in listOf(-halfHeight, halfHeight)) {
            for (z in listOf(-halfDepth, halfDepth)) {
                addMesh(tank, "frame-x", boxMesh, frameMaterial, Vector3(0f, y, z), Vector3(tankWidth, t, t))
            }
        }
        for (x in listOf(-halfWidth, halfWidth)) {
            for (y in listOf(-halfHeight, halfHeight)) {
                addMesh(tank, "frame-z", boxMesh, frameMaterial, Vector3(x, y, 0f), Vector3(t, t, tankDepth))
            }
        }
        buildPhysicsBounds(tank)
    }

    private fun buildPhysicsBounds(tank: Entity) {
        val wallThickness = frameThickness * 1.5f
        val interiorWidth = tankWidth - frameThickness * 2f
        val interiorDepth = tankDepth - frameThickness * 2f
        val interiorHeight = halfHeight - sandTop
        addStaticCollider(
            tank,
            "physics-floor",
            Vector3(0f, sandTop - wallThickness / 2f, 0f),
            Vector3(interiorWidth, wallThickness, interiorDepth),
        )
        for (direction in listOf(-1f, 1f)) {
            addStaticCollider(
                tank,
                "physics-side-x-$direction",
                Vector3(direction * (halfWidth - frameThickness / 2f), (sandTop + halfHeight) / 2f, 0f),
                Vector3(wallThickness, interiorHeight, interiorDepth),
            )
            addStaticCollider(
                tank,
                "physics-side-z-$direction",
                Vector3(0f, (sandTop + halfHeight) / 2f, direction * (halfDepth - frameThickness / 2f)),
                Vector3(interiorWidth, interiorHeight, wallThickness),
            )
        }
    }

    private fun addStaticCollider(parent: Entity, name: String, position: Vector3, size: Vector3) {
        val collider = newEntity(name)
        collider.components[TransformComponent::class.java]!!.setPosition(position)
        collider.components[CollisionComponent::class.java] = physicsCollision(ShapeResource.createBox(size))
        parent.addChild(collider)
    }

    private fun buildDecor(tank: Entity) {
        listOf(
                Triple(-0.26f, -0.08f, 1.0f),
                Triple(-0.16f, -0.13f, 0.65f),
                Triple(0.27f, -0.05f, 0.8f),
            )
            .forEach { (xRatio, zRatio, scale) ->
                spawnRock(
                    tank,
                    Vector3(windowSize * xRatio, sandTop, windowSize * zRatio),
                    scale,
                    "rock-round",
                )
            }

        listOf(
                floatArrayOf(-0.30f, -0.22f, 1.0f, -6f),
                floatArrayOf(-0.24f, -0.26f, 1.3f, 5f),
                floatArrayOf(-0.18f, -0.21f, 0.85f, 3f),
                floatArrayOf(0.22f, -0.24f, 1.15f, -4f),
                floatArrayOf(0.30f, -0.20f, 0.9f, 7f),
            )
            .forEach { plant ->
                spawnPlant(
                    tank,
                    Vector3(windowSize * plant[0], sandTop, windowSize * plant[1]),
                    plant[2],
                    "plant-tall",
                    plant[3],
                )
            }
    }

    private fun buildFish(tank: Entity) {
        AquariumConfig.FISH.forEach { spawnFish(tank, it) }
    }

    private fun buildCatalog(tank: Entity) {
        val shelf = newEntity("catalog-shelf")
        tank.addChild(shelf)
        catalogItemsRoot = shelf

        val catalogBack =
            addMesh(
                shelf,
                "catalog-back",
                boxMesh,
                catalogMaterial,
                Vector3(
                    CATALOG_CENTER_X * windowSize,
                    0f,
                    (CATALOG_FRONT_Z - 0.04f) * windowSize,
                ),
                Vector3(
                    windowSize * CATALOG_BACK_WIDTH,
                    windowSize * CATALOG_BACK_HALF_HEIGHT * 2f,
                    windowSize * CATALOG_BACK_DEPTH,
                ),
            )
        catalogBack.components[CatalogSwipeComponent::class.java] = CatalogSwipeComponent()
        catalogBack.components[InteractableComponent::class.java] = InteractableComponent()
        catalogBack.components[HoverEffectComponent::class.java] = HoverEffectComponent()
        catalogBack.components[CollisionComponent::class.java] =
            interactionCollision(
                ShapeResource.createBox(
                    Vector3(
                        windowSize * CATALOG_BACK_WIDTH,
                        windowSize * CATALOG_BACK_HALF_HEIGHT * 2f,
                        windowSize * CATALOG_BACK_DEPTH,
                    )
                )
            )
        buildCatalogClipGuards(shelf)
        createCatalogControl(
            tank,
            CatalogControlAction.TOGGLE,
            Vector3(
                (-halfWidth / windowSize - 0.025f) * windowSize,
                windowSize * 0.305f,
                CATALOG_FRONT_Z * windowSize,
            ),
            EulerAngles(0f, 0f, if (catalogExpanded) 90f else -90f),
        )
        buildCatalogItems()
        shelf.enabled = catalogExpanded
    }

    /** Opaque foreground rails make the catalog backing act as a vertical crop viewport. */
    private fun buildCatalogClipGuards(shelf: Entity) {
        listOf(-1f, 1f).forEach { direction ->
            val size =
                Vector3(
                    windowSize * CATALOG_BACK_WIDTH,
                    windowSize * CATALOG_CLIP_GUARD_HEIGHT,
                    windowSize * CATALOG_CLIP_GUARD_DEPTH,
                )
            val guard =
                addMesh(
                    shelf,
                    "catalog-clip-${if (direction > 0f) "top" else "bottom"}",
                    boxMesh,
                    catalogClipMaterial,
                    Vector3(
                        CATALOG_CENTER_X * windowSize,
                        direction * CATALOG_CLIP_GUARD_CENTER_Y * windowSize,
                        CATALOG_CLIP_GUARD_CENTER_Z * windowSize,
                    ),
                    size,
                )
            guard.components[CatalogSwipeComponent::class.java] = CatalogSwipeComponent()
            guard.components[InteractableComponent::class.java] = InteractableComponent()
            guard.components[CollisionComponent::class.java] =
                interactionCollision(ShapeResource.createBox(size))
        }
    }

    private fun buildCatalogItems() {
        val shelf = catalogItemsRoot ?: return
        catalogItemEntities.forEach { entity ->
            entity.removeFromParent()
            entity.destroy(true)
        }
        catalogItemEntities.clear()

        AquariumCatalog.items.forEach { item ->
            val preview =
                createCatalogModel(
                    parent = shelf,
                    item = item,
                    name = "catalog-${item.id}",
                    position = Vector3.ZERO,
                    opacity = 1f,
                    interactive = item.initiallyUnlocked,
                )
            addMesh(
                preview,
                "catalog-stage-${item.id}",
                boxMesh,
                catalogAccentMaterial,
                Vector3(
                    0f,
                    -CATALOG_ITEM_SPACING * 0.5f * windowSize,
                    -0.012f * windowSize,
                ),
                Vector3(windowSize * 0.16f, windowSize * 0.006f, windowSize * 0.035f),
            )
            catalogItemEntities += preview
        }
        updateCatalogItemPositions()
    }

    private fun updateCatalogItemPositions() {
        catalogItemEntities.forEachIndexed { index, entity ->
            val yRatio =
                CATALOG_FIRST_ITEM_Y -
                    (index - catalogScrollPosition) * CATALOG_ITEM_SPACING
            val y = yRatio * windowSize
            entity.components[TransformComponent::class.java]?.setPosition(
                Vector3(CATALOG_CENTER_X * windowSize, y, CATALOG_FRONT_Z * windowSize)
            )
            val fullyInsideBacking =
                yRatio + CATALOG_ITEM_TOP_EXTENT <= CATALOG_BACK_HALF_HEIGHT &&
                    yRatio - CATALOG_ITEM_BOTTOM_EXTENT >= -CATALOG_BACK_HALF_HEIGHT
            entity.enabled = fullyInsideBacking
        }
    }

    private fun buildTrash(tank: Entity) {
        val trash = newEntity("trash")
        trash.components[TransformComponent::class.java]!!.setPosition(
            Vector3(
                CATALOG_CENTER_X * windowSize,
                TRASH_CENTER_Y * windowSize,
                CATALOG_FRONT_Z * windowSize,
            )
        )
        addMesh(
            trash,
            "trash-body",
            boxMesh,
            trashMaterial,
            Vector3.ZERO,
            Vector3(windowSize * 0.105f, windowSize * 0.075f, windowSize * 0.075f),
        )
        addMesh(
            trash,
            "trash-rim",
            boxMesh,
            trashAccentMaterial,
            Vector3(0f, windowSize * 0.044f, 0f),
            Vector3(windowSize * 0.12f, windowSize * 0.012f, windowSize * 0.087f),
        )
        listOf(-0.027f, 0f, 0.027f).forEachIndexed { index, x ->
            addMesh(
                trash,
                "trash-slat-$index",
                boxMesh,
                trashAccentMaterial,
                Vector3(x * windowSize, 0f, windowSize * 0.041f),
                Vector3(windowSize * 0.009f, windowSize * 0.052f, windowSize * 0.006f),
            )
        }
        val lidPivot = newEntity("trash-lid-pivot")
        lidPivot.components[TransformComponent::class.java]!!.setPosition(
            Vector3(0f, windowSize * 0.054f, -windowSize * 0.043f)
        )
        addMesh(
            lidPivot,
            "trash-lid",
            boxMesh,
            trashAccentMaterial,
            Vector3(0f, 0f, windowSize * 0.043f),
            Vector3(windowSize * 0.125f, windowSize * 0.012f, windowSize * 0.087f),
        )
        addMesh(
            lidPivot,
            "trash-handle",
            boxMesh,
            trashAccentMaterial,
            Vector3(0f, windowSize * 0.012f, windowSize * 0.043f),
            Vector3(windowSize * 0.045f, windowSize * 0.012f, windowSize * 0.018f),
        )
        trash.addChild(lidPivot)
        trashLidPivot = lidPivot
        trash.components[InteractableComponent::class.java] = InteractableComponent()
        trash.components[HoverEffectComponent::class.java] = HoverEffectComponent()
        trash.components[CollisionComponent::class.java] =
            interactionCollision(
                ShapeResource.createBox(
                    Vector3(windowSize * 0.13f, windowSize * 0.12f, windowSize * 0.10f)
                )
            )
        tank.addChild(trash)
    }

    private fun createCatalogControl(
        parent: Entity,
        action: CatalogControlAction,
        position: Vector3,
        rotation: EulerAngles,
    ): Entity {
        val control =
            addMesh(
                parent,
                "catalog-${action.name.lowercase()}",
                coneMesh,
                catalogAccentMaterial,
                position,
                Vector3(windowSize * 0.026f, windowSize * 0.045f, windowSize * 0.026f),
                rotation,
            )
        control.components[CatalogControlComponent::class.java] = CatalogControlComponent(action)
        control.components[InteractableComponent::class.java] = InteractableComponent()
        control.components[HoverEffectComponent::class.java] = HoverEffectComponent()
        control.components[CollisionComponent::class.java] =
            interactionCollision(ShapeResource.createSphere(windowSize * 0.038f))
        return control
    }

    private fun createCatalogModel(
        parent: Entity,
        item: CatalogItem,
        name: String,
        position: Vector3,
        opacity: Float,
        interactive: Boolean,
    ): Entity {
        val model = newEntity(name)
        model.components[TransformComponent::class.java]!!.setPosition(position)
        val translucent = opacity < 1f

        val collisionShape =
            when (item.kind) {
                CatalogItemKind.ROCK -> {
                    val radius = rockRadius(item.scale)
                    val visualMaterial =
                        if (translucent) {
                            pbr(
                                Color4(0.33f, 0.32f, 0.31f, 1f),
                                roughness = 0.85f,
                                blending = BlendingMode.TRANSPARENT,
                                opacity = opacity,
                            )
                        } else {
                            rockMaterial
                        }
                    addMesh(
                        model,
                        "rock",
                        sphereMesh,
                        visualMaterial,
                        Vector3.ZERO,
                        Vector3(radius * 1.3f, radius * 0.8f, radius),
                    )
                    ShapeResource.createSphere(radius * 1.3f)
                }
                CatalogItemKind.PLANT -> {
                    val height = plantHeight(item.scale)
                    val radius = plantRadius(item.scale)
                    val visualMaterial =
                        if (translucent) {
                            pbr(
                                Color4(0.10f, 0.52f, 0.26f, 1f),
                                roughness = 0.7f,
                                blending = BlendingMode.TRANSPARENT,
                                opacity = opacity,
                            )
                        } else {
                            plantMaterial
                        }
                    addMesh(
                        model,
                        "plant",
                        coneMesh,
                        visualMaterial,
                        Vector3.ZERO,
                        Vector3(radius, height, radius),
                    )
                    ShapeResource.createBox(Vector3(radius * 2f, height, radius * 2f))
                }
                CatalogItemKind.FISH -> {
                    val spec = item.fishSpec ?: AquariumConfig.FISH.first()
                    val length = windowSize * AquariumConfig.FISH_LENGTH_RATIO * spec.size
                    val blending =
                        if (translucent) BlendingMode.TRANSPARENT else BlendingMode.OPAQUE
                    addFishGeometry(
                        fish = model,
                        length = length,
                        bodyMaterial =
                            pbr(
                                spec.bodyColor,
                                roughness = 0.42f,
                                blending = blending,
                                opacity = opacity,
                            ),
                        finMaterial =
                            pbr(
                                spec.finColor,
                                roughness = 0.62f,
                                blending = blending,
                                opacity = opacity,
                            ),
                        eyeVisualMaterial =
                            if (translucent) {
                                pbr(
                                    Color4(0.02f, 0.02f, 0.03f, 1f),
                                    roughness = 0.15f,
                                    blending = BlendingMode.TRANSPARENT,
                                    opacity = opacity,
                                )
                            } else {
                                eyeMaterial
                            },
                    )
                    ShapeResource.createSphere(length * 0.72f)
                }
            }

        if (interactive) {
            model.components[CatalogPreviewComponent::class.java] = CatalogPreviewComponent(item.id)
            model.components[InteractableComponent::class.java] = InteractableComponent()
            model.components[HoverEffectComponent::class.java] = HoverEffectComponent()
            model.components[CollisionComponent::class.java] =
                interactionCollision(collisionShape)
        }
        parent.addChild(model)
        if (translucent) applyRenderBiasToHierarchy(model, DRAG_PREVIEW_DISTANCE_BIAS)
        return model
    }

    private fun handleCatalogControl(control: Entity) {
        when (control.components[CatalogControlComponent::class.java]?.action) {
            CatalogControlAction.TOGGLE -> {
                catalogExpanded = !catalogExpanded
                catalogItemsRoot?.enabled = catalogExpanded
                control.components[TransformComponent::class.java]?.setEulerAngles(
                    EulerAngles(0f, 0f, if (catalogExpanded) 90f else -90f)
                )
            }
            null -> Unit
        }
    }

    private fun scrollCatalog(deltaY: Float) {
        if (!catalogExpanded) return
        val maximum = (AquariumCatalog.items.size - CATALOG_VISIBLE_ITEMS).coerceAtLeast(0).toFloat()
        catalogScrollPosition =
            (catalogScrollPosition + deltaY / (windowSize * CATALOG_ITEM_SPACING))
                .coerceIn(0f, maximum)
        updateCatalogItemPositions()
    }

    private fun dragCatalogItem(session: CatalogItemDrag, delta: Vector3) {
        if (session.isScrolling) {
            scrollCatalog(delta.y)
            return
        }
        session.accumulated += delta
        val ghost = session.ghost
        if (ghost != null) {
            moveFreely(ghost, delta)
            return
        }
        if (session.accumulated.length() < windowSize * CATALOG_DRAG_INTENT_THRESHOLD) return

        val accumulated = session.accumulated
        if (abs(accumulated.y) > abs(accumulated.x) * CATALOG_SWIPE_DIRECTION_BIAS) {
            session.isScrolling = true
            scrollCatalog(accumulated.y)
            session.accumulated = Vector3.ZERO
            return
        }
        val tank = root ?: return
        val catalogId =
            session.preview.components[CatalogPreviewComponent::class.java]?.catalogId ?: return
        val item = AquariumCatalog.find(catalogId)?.takeIf { it.initiallyUnlocked } ?: return
        val position = session.preview.components[TransformComponent::class.java]?.position ?: return
        session.ghost =
            createCatalogModel(
                parent = tank,
                item = item,
                name = "catalog-drag-${item.id}",
                position = Vector3(position.x, position.y, position.z),
                opacity = CATALOG_DRAG_OPACITY,
                interactive = false,
            )
        session.item = item
        session.ghost?.let { moveFreely(it, accumulated) }
        session.accumulated = Vector3.ZERO
    }

    private fun finishCatalogDrag(session: CatalogItemDrag) {
        val ghost = session.ghost ?: return
        val position = ghost.components[TransformComponent::class.java]?.position
        removeCatalogGhost(ghost)
        val item = session.item
        if (item != null && position != null && isInsideAquarium(position)) {
            spawnCatalogItem(item, position)
        }
    }

    private fun applyRenderBiasToHierarchy(entity: Entity, bias: Float) {
        if (entity.components[ModelComponent::class.java] != null) {
            entity.components[SortAsUIElementComponent::class.java] =
                SortAsUIElementComponent(distanceBias = bias)
        }
        entity.getChildren().forEach { child -> applyRenderBiasToHierarchy(child, bias) }
    }

    private fun removeCatalogGhost(ghost: Entity) {
        ghost.removeFromParent()
        ghost.destroy(true)
    }

    private fun spawnCatalogItem(item: CatalogItem, position: Vector3) {
        val tank = root ?: return
        when (item.kind) {
            CatalogItemKind.ROCK -> {
                val halfHeight = rockRadius(item.scale) * 0.8f
                spawnRock(
                    tank,
                    Vector3(position.x, position.y - halfHeight, position.z),
                    item.scale,
                    item.id,
                )
            }
            CatalogItemKind.PLANT -> {
                val halfHeight = plantHeight(item.scale) / 2f
                spawnPlant(
                    tank,
                    Vector3(position.x, position.y - halfHeight, position.z),
                    item.scale,
                    item.id,
                )
            }
            CatalogItemKind.FISH ->
                spawnFish(tank, item.fishSpec ?: return, position, item.id)
        }
    }

    private fun isInsideAquarium(position: Vector3): Boolean =
        position.x in (-halfWidth + frameThickness)..(halfWidth - frameThickness) &&
            position.y in sandTop..(halfHeight - frameThickness)

    private fun moveFreely(entity: Entity, delta: Vector3) {
        val transform = entity.components[TransformComponent::class.java] ?: return
        val next = transform.position + delta
        transform.setPosition(
            Vector3(
                next.x.coerceIn(-windowSize * 0.66f, windowSize * 0.58f),
                next.y.coerceIn(-windowSize * 0.50f, windowSize * 0.52f),
                next.z.coerceIn(-windowSize * 0.45f, windowSize * 0.45f),
            )
        )
    }

    private fun spawnRock(
        tank: Entity,
        requestedPosition: Vector3,
        scale: Float,
        catalogId: String,
        instanceId: Long? = null,
        positionIsCenter: Boolean = false,
    ): Entity {
        val radius = rockRadius(scale)
        val halfExtents = Vector3(radius * 1.3f, radius * 0.8f, radius)
        val bounds = movableBounds(halfExtents)
        val rock = newEntity("rock-${nextInstanceId}")
        rock.components[TransformComponent::class.java]!!.setPosition(
            clamp(
                Vector3(
                    requestedPosition.x,
                    requestedPosition.y + if (positionIsCenter) 0f else halfExtents.y,
                    requestedPosition.z,
                ),
                bounds,
            )
        )
        addMesh(
            rock,
            "rock-visual",
            sphereMesh,
            rockMaterial,
            Vector3.ZERO,
            halfExtents,
        )
        makeMovable(
            rock,
            ShapeResource.createSphere(radius * ROCK_COLLIDER_RADIUS_RATIO),
            bounds,
            catalogId,
            scale,
            instanceId,
            physical = true,
        )
        rock.components[BoidObstacleComponent::class.java] =
            BoidObstacleComponent(radius = halfExtents.x)
        rock.components[RemoveOutsideWindowComponent::class.java] =
            removeOutsideWindowComponent(halfExtents)
        val mass = ROCK_WEIGHT * scale
        val inertia = (mass * radius * radius * 0.4f).coerceAtLeast(0.0001f)
        rock.components[RigidBodyComponent::class.java] =
            RigidBodyComponent().apply {
                massProperties = MassProperties(mass = mass, inertia = Vector3(inertia))
                rigidBodyMode = RigidBodyMode.DYNAMIC
                isAffectedByGravity = true
                linearDamping = ROCK_LINEAR_DAMPING
                angularDamping = ROCK_ANGULAR_DAMPING
                collisionDetectionMode = CollisionDetectionMode.CONTINUOUS_DYNAMIC
            }
        tank.addChild(rock)
        return rock
    }

    private fun spawnPlant(
        tank: Entity,
        requestedPosition: Vector3,
        scale: Float,
        catalogId: String,
        tilt: Float = 0f,
        instanceId: Long? = null,
        positionIsCenter: Boolean = false,
    ): Entity {
        val height = plantHeight(scale)
        val radius = plantRadius(scale)
        val halfExtents = Vector3(radius, height / 2f, radius)
        val bounds = movableBounds(halfExtents)
        val plant =
            addMesh(
                tank,
                "plant-${nextInstanceId}",
                coneMesh,
                plantMaterial,
                clamp(
                    Vector3(
                        requestedPosition.x,
                        requestedPosition.y + if (positionIsCenter) 0f else halfExtents.y,
                        requestedPosition.z,
                    ),
                    bounds,
                ),
                Vector3(radius, height, radius),
                EulerAngles(0f, 0f, tilt),
            )
        makeMovable(
            plant,
            ShapeResource.createBox(Vector3(radius * 2f, height, radius * 2f)),
            bounds,
            catalogId,
            scale,
            instanceId,
        )
        val avoidanceRadius = radius + height * PLANT_TILT_CLEARANCE_RATIO
        plant.components[BoidObstacleComponent::class.java] =
            BoidObstacleComponent(
                radius = avoidanceRadius,
                halfHeight = (height / 2f - avoidanceRadius).coerceAtLeast(0f),
            )
        plant.components[RemoveOutsideWindowComponent::class.java] =
            removeOutsideWindowComponent(halfExtents)
        plant.components[SinkComponent::class.java] =
            SinkComponent(
                bottomY = bounds.min.y,
                weight = PLANT_WEIGHT * scale,
                speedPerWeight = windowSize * SINK_SPEED_PER_WEIGHT,
            )
        return plant
    }

    private fun spawnFish(
        tank: Entity,
        spec: FishSpec,
        requestedPosition: Vector3? = null,
        catalogId: String = "fish-${spec.id}",
        instanceId: Long? = null,
    ): Entity {
        val length = windowSize * AquariumConfig.FISH_LENGTH_RATIO * spec.size
        val bodyMaterial = pbr(spec.bodyColor, roughness = 0.42f)
        val finMaterial = pbr(spec.finColor, roughness = 0.62f)
        val maxSpeed = windowSize * 0.20f * spec.speed
        val bodyInset = length * 0.75f
        val bounds =
            Bounds(
                min = Vector3(
                    -halfWidth + frameThickness + bodyInset,
                    sandTop + bodyInset,
                    -halfDepth + frameThickness + bodyInset,
                ),
                max = Vector3(
                    halfWidth - frameThickness - bodyInset,
                    halfHeight - frameThickness - bodyInset,
                    halfDepth - frameThickness - bodyInset,
                ),
            )
        val spawn =
            requestedPosition?.let { clamp(it, bounds) }
                ?: Vector3(
                    (Random.nextFloat() - 0.5f) * bounds.max.x * 1.2f,
                    (windowSize * 0.03f + (Random.nextFloat() - 0.5f) * windowSize * 0.10f)
                        .coerceIn(bounds.min.y, bounds.max.y),
                    (Random.nextFloat() - 0.5f) * bounds.max.z * 1.2f,
                )
        val heading = Random.nextFloat() * TWO_PI
        val initialVelocity =
            Vector3(cos(heading), 0f, sin(heading)) * (maxSpeed * 0.7f)
        val initialYaw = atan2(-initialVelocity.z, initialVelocity.x) * RAD_TO_DEG
        val ordinal = ++fishCounter
        val resolvedInstanceId = claimInstanceId(instanceId)

        val fish = newEntity("fish-${spec.id}-$ordinal")
        fish.components[TransformComponent::class.java]!!.apply {
            setPosition(spawn)
            setEulerAngles(EulerAngles(0f, initialYaw, 0f))
        }
        fish.components[BoidComponent::class.java] =
            BoidComponent(
                velocity = initialVelocity,
                maxSpeed = maxSpeed,
                minSpeed = maxSpeed * 0.45f,
                maxForce = maxSpeed * 2.6f,
                neighborRadius = maxOf(windowSize * 0.30f, length * 2.8f),
                separationRadius = maxOf(length * 1.7f, windowSize * 0.085f),
                boundsMin = bounds.min,
                boundsMax = bounds.max,
                bodyLength = length,
                wanderPhase = spec.wanderPhase,
                verticalPhase = spec.verticalPhase,
            ).also { it.previousYaw = initialYaw }
        fish.components[FishLifeComponent::class.java] =
            FishLifeComponent(
                displayName = "${speciesName(spec)} $ordinal",
                hunger = 16f + Random.nextFloat() * 22f,
                secondsUntilPoop = 10f + Random.nextFloat() * 10f,
            )
        fish.components[SceneElementComponent::class.java] =
            SceneElementComponent(resolvedInstanceId, catalogId, spec.size, spec)
        fish.components[InteractableComponent::class.java] = InteractableComponent()
        fish.components[HoverEffectComponent::class.java] = HoverEffectComponent()
        fish.components[MovableComponent::class.java] = MovableComponent(bounds.min, bounds.max)
        fish.components[CollisionComponent::class.java] =
            interactionCollision(ShapeResource.createSphere(length * 1.12f))

        addFishGeometry(
            fish = fish,
            length = length,
            bodyMaterial = bodyMaterial,
            finMaterial = finMaterial,
            tailWag =
                TailWagComponent(
                    amplitudeDegrees = 20f,
                    speed = 6.5f + spec.speed * 3.5f,
                    phase = spec.wanderPhase,
                ),
        )

        tank.addChild(fish)
        fishEntities += fish
        return fish
    }

    private fun addFishGeometry(
        fish: Entity,
        length: Float,
        bodyMaterial: Material,
        finMaterial: Material,
        eyeVisualMaterial: Material = eyeMaterial,
        tailWag: TailWagComponent? = null,
    ) {
        addMesh(
            fish,
            "body",
            sphereMesh,
            bodyMaterial,
            Vector3.ZERO,
            Vector3(length * 0.50f, length * 0.26f, length * 0.17f),
        )

        val tailPivot = newEntity("tail-pivot")
        tailPivot.components[TransformComponent::class.java]!!.setPosition(
            Vector3(-length * 0.42f, 0f, 0f)
        )
        if (tailWag != null) {
            tailPivot.components[TailWagComponent::class.java] = tailWag
        }
        addMesh(
            tailPivot,
            "tail",
            coneMesh,
            finMaterial,
            Vector3(-length * 0.18f, 0f, 0f),
            Vector3(length * 0.20f, length * 0.16f, length * 0.03f),
            EulerAngles(0f, 0f, 90f),
        )
        fish.addChild(tailPivot)

        addMesh(
            fish,
            "dorsal",
            coneMesh,
            finMaterial,
            Vector3(-length * 0.02f, length * 0.23f, 0f),
            Vector3(length * 0.09f, length * 0.18f, length * 0.025f),
        )
        for (side in listOf(-1f, 1f)) {
            addMesh(
                fish,
                "pectoral-$side",
                coneMesh,
                finMaterial,
                Vector3(length * 0.08f, -length * 0.04f, side * length * 0.16f),
                Vector3(length * 0.08f, length * 0.11f, length * 0.02f),
                EulerAngles(side * 90f, 0f, 0f),
            )
            addMesh(
                fish,
                "eye-$side",
                sphereMesh,
                eyeVisualMaterial,
                Vector3(length * 0.34f, length * 0.06f, side * length * 0.115f),
                Vector3(length * 0.035f),
            )
        }
    }

    private fun spawnPoop(fish: Entity) {
        val tank = root ?: return
        val fishPosition = fish.components[TransformComponent::class.java]?.position ?: return
        val radius = windowSize * 0.010f
        val position =
            Vector3(
                fishPosition.x,
                (fishPosition.y - windowSize * 0.025f).coerceAtLeast(sandTop + radius),
                fishPosition.z,
            )
        spawnPoopAt(tank, position)
    }

    private fun spawnPoopAt(tank: Entity, position: Vector3, coinValue: Int = 1) {
        val radius = windowSize * 0.010f
        val poop =
            addMesh(
                tank,
                "poop-${nextInstanceId++}",
                sphereMesh,
                poopMaterial,
                position,
                Vector3(radius * 1.1f, radius * 0.75f, radius),
            )
        poop.components[PoopComponent::class.java] = PoopComponent(coinValue.coerceAtLeast(0))
        poop.components[InteractableComponent::class.java] = InteractableComponent()
        poop.components[HoverEffectComponent::class.java] = HoverEffectComponent()
        poop.components[CollisionComponent::class.java] =
            interactionCollision(ShapeResource.createSphere(radius * 1.2f))
        poop.components[SinkComponent::class.java] =
            SinkComponent(
                bottomY = sandTop + radius * 0.75f,
                weight = POOP_WEIGHT,
                speedPerWeight = windowSize * SINK_SPEED_PER_WEIGHT,
            )
        poopEntities += poop
    }

    private fun makeMovable(
        entity: Entity,
        collisionShape: ShapeResource,
        bounds: Bounds,
        catalogId: String,
        scale: Float,
        instanceId: Long? = null,
        physical: Boolean = false,
    ) {
        entity.components[SceneElementComponent::class.java] =
            SceneElementComponent(claimInstanceId(instanceId), catalogId, scale)
        entity.components[InteractableComponent::class.java] = InteractableComponent()
        entity.components[HoverEffectComponent::class.java] = HoverEffectComponent()
        entity.components[MovableComponent::class.java] = MovableComponent(bounds.min, bounds.max)
        entity.components[CollisionComponent::class.java] =
            if (physical) physicsCollision(collisionShape) else interactionCollision(collisionShape)
    }

    private fun claimInstanceId(requested: Long?): Long {
        val instanceId = requested ?: nextInstanceId
        nextInstanceId = maxOf(nextInstanceId, instanceId + 1)
        return instanceId
    }

    private fun rockRadius(scale: Float): Float = windowSize * ROCK_RADIUS_RATIO * scale

    private fun plantHeight(scale: Float): Float = windowSize * PLANT_HEIGHT_RATIO * scale

    private fun plantRadius(scale: Float): Float =
        windowSize * PLANT_RADIUS_RATIO * (0.9f + scale * 0.1f)

    /** Bounds are expanded by the model extents so cleanup happens only once it is fully hidden. */
    private fun removeOutsideWindowComponent(halfExtents: Vector3): RemoveOutsideWindowComponent {
        val containerHalfWidth =
            windowSize * AQUARIUM_CONTAINER_WIDTH_DP / AQUARIUM_WINDOW_DP / 2f
        val containerHalfHeight =
            windowSize * AQUARIUM_CONTAINER_HEIGHT_DP / AQUARIUM_WINDOW_DP / 2f
        val containerHalfDepth =
            windowSize * AQUARIUM_CONTAINER_DEPTH_DP / AQUARIUM_WINDOW_DP / 2f
        val rootCenterY = windowSize * AquariumConfig.TANK_CENTER_Y
        return RemoveOutsideWindowComponent(
            centerBoundsMin =
                Vector3(
                    -containerHalfWidth - halfExtents.x,
                    -containerHalfHeight - rootCenterY - halfExtents.y,
                    -containerHalfDepth - halfExtents.z,
                ),
            centerBoundsMax =
                Vector3(
                    containerHalfWidth + halfExtents.x,
                    containerHalfHeight - rootCenterY + halfExtents.y,
                    containerHalfDepth + halfExtents.z,
                ),
        )
    }

    private fun restoreAfterDrag(entity: Entity, momentum: Vector3 = Vector3.ZERO) {
        val movable = entity.components[MovableComponent::class.java]
        val transform = entity.components[TransformComponent::class.java]
        if (movable != null && transform != null) {
            transform.setPosition(
                Vector3(
                    transform.position.x.coerceIn(movable.boundsMin.x, movable.boundsMax.x),
                    transform.position.y.coerceIn(movable.boundsMin.y, movable.boundsMax.y),
                    transform.position.z.coerceIn(movable.boundsMin.z, movable.boundsMax.z),
                )
            )
            movable.isDragging = false
        }
        val limitedMomentum = limitReleaseVelocity(momentum)
        val rigidBody = entity.components[RigidBodyComponent::class.java]
        if (rigidBody != null) {
            rigidBody.rigidBodyMode = RigidBodyMode.DYNAMIC
            rigidBody.isAffectedByGravity = true
            entity.components[PhysicsVelocityComponent::class.java] =
                PhysicsVelocityComponent(limitedMomentum * uniformScale, Vector3.ZERO)
        } else {
            entity.components[SinkComponent::class.java]?.velocity = limitedMomentum
        }
        entity.components[BoidComponent::class.java]?.endDrag()
    }

    private fun recordDragVelocity(session: MovableDrag, delta: Vector3) {
        val now = System.nanoTime()
        val seconds = ((now - session.lastSampleNanos) / 1_000_000_000f).coerceIn(1f / 240f, 0.08f)
        session.lastSampleNanos = now
        val sample = limitReleaseVelocity(delta * (1f / seconds))
        session.releaseVelocity = session.releaseVelocity * 0.58f + sample * 0.42f
    }

    private fun limitReleaseVelocity(velocity: Vector3): Vector3 {
        val speed = velocity.length()
        val maximum = windowSize * MAX_RELEASE_SPEED
        return if (speed > maximum && speed > 0f) velocity * (maximum / speed) else velocity
    }

    private fun updateTrashLidForActiveDrags() {
        val openAmount =
            dragSessions.values
                .filterIsInstance<MovableDrag>()
                .filter { session -> session.entity.valid }
                .mapNotNull { session ->
                    session.entity.components[TransformComponent::class.java]?.position
                }
                .filter(::isInsideTrash)
                .maxOfOrNull { position ->
                    val xRatio =
                        abs(position.x - CATALOG_CENTER_X * windowSize) /
                            (windowSize * TRASH_DELETE_HALF_WIDTH)
                    val yRatio =
                        abs(position.y - TRASH_CENTER_Y * windowSize) /
                            (windowSize * TRASH_DELETE_HALF_HEIGHT)
                    (1f - maxOf(xRatio, yRatio)).coerceIn(TRASH_LID_MIN_OPEN, 1f)
                } ?: 0f
        setTrashLidOpen(openAmount)
    }

    private fun setTrashLidOpen(amount: Float) {
        trashLidPivot?.components?.get(TransformComponent::class.java)?.setEulerAngles(
            EulerAngles(-TRASH_LID_OPEN_DEGREES * amount.coerceIn(0f, 1f), 0f, 0f)
        )
    }

    private fun isInsideTrash(entity: Entity): Boolean {
        val position = entity.components[TransformComponent::class.java]?.position ?: return false
        return isInsideTrash(position)
    }

    private fun isInsideTrash(position: Vector3): Boolean =
        abs(position.x - CATALOG_CENTER_X * windowSize) <=
            windowSize * TRASH_DELETE_HALF_WIDTH &&
            abs(position.y - TRASH_CENTER_Y * windowSize) <=
                windowSize * TRASH_DELETE_HALF_HEIGHT

    private fun deleteSceneElement(entity: Entity) {
        if (!entity.valid) return
        dragSessions.remove(entity)
        statsAttachment?.takeIf { it.getParent() === entity }?.removeFromParent()
        if (selectedFish === entity) {
            clearFishSelection()
        }
        fishEntities.remove(entity)
        poopEntities.remove(entity)
        entity.removeFromParent()
        entity.destroy(true)
    }

    private fun clearFishSelection() {
        selectedFish = null
        selectedStatsRemaining = 0f
        statsEditing = false
        statsAnchor?.components?.get(FishStatsFollowComponent::class.java)?.target = null
    }

    private fun collectPoop(poop: Entity) {
        if (!poop.valid) return
        val collectible = poop.components[PoopComponent::class.java] ?: return
        if (!startPopAnimation(poop)) return
        coins += collectible.coinValue
        poopEntities.remove(poop)
        emitUiState()
    }

    private fun popBubble(bubble: Entity) {
        if (!bubble.valid) return
        startPopAnimation(bubble)
    }

    private fun startPopAnimation(entity: Entity): Boolean {
        if (!entity.valid) return false
        if (entity.components[PopAnimationComponent::class.java] != null) return false
        val transform = entity.components[TransformComponent::class.java] ?: return false
        entity.components[PopAnimationComponent::class.java] =
            PopAnimationComponent(transform.scaleVector)
        return true
    }

    private fun emitUiState() {
        val selected = selectedFish
        val stats =
            if (selected != null && selected.valid && selected in fishEntities) {
                val life = selected.components[FishLifeComponent::class.java]
                val instance = selected.components[SceneElementComponent::class.java]
                if (life != null && instance != null) {
                    FishStatsUi(
                        instanceId = instance.instanceId,
                        name = life.displayName,
                        hungerPercent = life.hunger.toInt().coerceIn(0, 100),
                        secondsUntilPoop =
                            if (life.digestion > 0) life.secondsUntilPoop.toInt().coerceAtLeast(0) else -1,
                    )
                } else {
                    null
                }
            } else {
                null
            }
        onUiStateChanged?.invoke(
            AquariumUiState(
                coins = coins,
                fishCount = fishEntities.size,
                selectedFish = stats,
            )
        )
    }

    private fun findMovableRoot(hit: Entity?): Entity? {
        return findAncestor(hit) { entity ->
            entity.components[MovableComponent::class.java] != null
        }
    }

    private fun findDragKey(hit: Entity?): Entity? =
        findCatalogSwipeTarget(hit)?.takeIf(dragSessions::containsKey)
            ?: findCatalogPreviewRoot(hit)?.takeIf(dragSessions::containsKey)
            ?: findMovableRoot(hit)?.takeIf(dragSessions::containsKey)

    private fun findCatalogPreviewRoot(hit: Entity?): Entity? {
        return findAncestor(hit) { entity ->
            entity.components[CatalogPreviewComponent::class.java] != null
        }
    }

    private fun findCatalogSwipeTarget(hit: Entity?): Entity? {
        return findAncestor(hit) { entity ->
            entity.components[CatalogSwipeComponent::class.java] != null
        }
    }

    private fun findCatalogControl(hit: Entity?): Entity? {
        return findAncestor(hit) { entity ->
            entity.components[CatalogControlComponent::class.java] != null
        }
    }

    private fun findAncestorWithFishLife(hit: Entity?): Entity? {
        return findAncestor(hit) { entity ->
            entity.components[FishLifeComponent::class.java] != null
        }
    }

    private fun findAncestorWithPoop(hit: Entity?): Entity? {
        return findAncestor(hit) { entity ->
            entity.components[PoopComponent::class.java] != null
        }
    }

    private fun findAncestorWithBubble(hit: Entity?): Entity? {
        return findAncestor(hit) { entity ->
            entity.components[BubbleComponent::class.java] != null
        }
    }

    private fun findAncestorWithWaterRipple(hit: Entity?): Entity? {
        return findAncestor(hit) { entity ->
            entity.components[WaterRippleComponent::class.java] != null
        }
    }

    private inline fun findAncestor(hit: Entity?, matches: (Entity) -> Boolean): Entity? {
        var current = hit
        while (current != null && current.valid) {
            if (matches(current)) return current
            current = current.getParent()
        }
        return null
    }

    private fun <T : Resource> sceneResource(resource: T): T {
        resource.toGlobal()
        sceneResources += resource
        return resource
    }

    private fun movableBounds(halfExtents: Vector3): Bounds =
        Bounds(
            min = Vector3(
                -halfWidth + frameThickness + halfExtents.x,
                sandTop + halfExtents.y,
                -halfDepth + frameThickness + halfExtents.z,
            ),
            max = Vector3(
                halfWidth - frameThickness - halfExtents.x,
                halfHeight - frameThickness - halfExtents.y,
                halfDepth - frameThickness - halfExtents.z,
            ),
        )

    private fun clamp(position: Vector3, bounds: Bounds): Vector3 =
        Vector3(
            position.x.coerceIn(bounds.min.x, bounds.max.x),
            position.y.coerceIn(bounds.min.y, bounds.max.y),
            position.z.coerceIn(bounds.min.z, bounds.max.z),
        )

    private fun buildBubbles(tank: Entity) {
        val bottom = sandTop + windowSize * 0.01f
        val top = halfHeight - frameThickness - windowSize * 0.02f
        BUBBLES.forEachIndexed { index, seed ->
            val radius = windowSize * seed.size
            val x = windowSize * seed.x
            val z = windowSize * seed.z
            val bubble =
                addMesh(
                    tank,
                    "bubble-$index",
                    sphereMesh,
                    bubbleMaterial,
                    Vector3(x, bottom, z),
                    Vector3(radius),
                )
            bubble.components[BubbleComponent::class.java] =
                BubbleComponent(
                    x = x,
                    z = z,
                    bottomY = bottom,
                    topY = top,
                    speed = seed.speed,
                    phase = seed.phase,
                    wobble = windowSize * 0.006f,
                )
            bubble.components[InteractableComponent::class.java] = InteractableComponent()
            bubble.components[HoverEffectComponent::class.java] = HoverEffectComponent()
            bubble.components[CollisionComponent::class.java] =
                interactionCollision(ShapeResource.createSphere(radius * 1.45f))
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

    private fun interactionCollision(shape: ShapeResource): CollisionComponent =
        CollisionComponent(
            collisionShape = listOf(shape),
            physicsMaterial = physicsMaterial,
            collisionResponseMode = CollisionResponseMode.TRIGGER_LITE,
            collisionFilter = CollisionFilter.COLLISION_FILTER_DEFAULT,
            collisionInfoDetailLevel = CollisionInfoDetailLevel.BRIEF,
        )

    private fun physicsCollision(shape: ShapeResource): CollisionComponent =
        CollisionComponent(
            collisionShape = listOf(shape),
            physicsMaterial = rockPhysicsMaterial,
            collisionResponseMode = CollisionResponseMode.COLLIDER_FULL,
            collisionFilter = CollisionFilter.COLLISION_FILTER_DEFAULT,
            collisionInfoDetailLevel = CollisionInfoDetailLevel.BRIEF,
        )

    private fun pbr(
        color: Color4,
        roughness: Float,
        blending: BlendingMode = BlendingMode.OPAQUE,
        opacity: Float = 1f,
    ): PhysicallyBasedMaterial =
        PhysicallyBasedMaterial.create(blending).apply {
            setBaseColor(color)
            setRoughness(roughness)
            setOpacity(opacity)
        }

    private fun speciesName(spec: FishSpec): String =
        spec.id.replace('-', ' ').replaceFirstChar(Char::uppercase)

    private sealed class DragSession(open val key: Entity)

    private data class MovableDrag(
        val entity: Entity,
        var lastSampleNanos: Long = System.nanoTime(),
        var releaseVelocity: Vector3 = Vector3.ZERO,
    ) : DragSession(entity)

    private data class CatalogItemDrag(
        val preview: Entity,
        var accumulated: Vector3 = Vector3.ZERO,
        var isScrolling: Boolean = false,
        var item: CatalogItem? = null,
        var ghost: Entity? = null,
    ) : DragSession(preview)

    private data class CatalogSwipeDrag(val target: Entity) : DragSession(target)

    private data class Bounds(val min: Vector3, val max: Vector3)

    private data class BubbleSeed(
        val x: Float,
        val z: Float,
        val speed: Float,
        val phase: Float,
        val size: Float,
    )

    private companion object {
        const val TWO_PI = 6.2831855f
        const val STATS_VISIBLE_SECONDS = 8f
        const val HUNGER_PER_SECOND = 0.35f
        const val FEEDING_AMOUNT = 32f
        const val FED_POOP_DELAY_SECONDS = 7f
        const val IDLE_POOP_DISPLAY_SECONDS = 30f
        const val MAX_FISH_NAME_LENGTH = 20
        const val CATALOG_VISIBLE_ITEMS = 4
        const val CATALOG_CENTER_X = -0.55f
        const val CATALOG_FRONT_Z = 0.39f
        const val CATALOG_DRAG_OPACITY = 0.60f
        const val CATALOG_FIRST_ITEM_Y = 0.26f
        const val CATALOG_ITEM_SPACING = 0.13f
        const val CATALOG_BACK_WIDTH = 0.18f
        const val CATALOG_BACK_HALF_HEIGHT = 0.34f
        const val CATALOG_BACK_DEPTH = 0.025f
        const val CATALOG_ITEM_TOP_EXTENT = 0.072f
        const val CATALOG_ITEM_BOTTOM_EXTENT = 0.070f
        const val CATALOG_CLIP_GUARD_HEIGHT = 0.035f
        const val CATALOG_CLIP_GUARD_DEPTH = 0.12f
        const val CATALOG_CLIP_GUARD_CENTER_Y =
            CATALOG_BACK_HALF_HEIGHT - CATALOG_CLIP_GUARD_HEIGHT * 0.5f
        const val CATALOG_CLIP_GUARD_CENTER_Z = CATALOG_FRONT_Z + 0.02f
        const val CATALOG_DRAG_INTENT_THRESHOLD = 0.012f
        const val CATALOG_SWIPE_DIRECTION_BIAS = 1.15f
        const val DRAG_PREVIEW_DISTANCE_BIAS = 0.80f
        const val TRASH_CENTER_Y = -0.43f
        const val TRASH_DELETE_HALF_WIDTH = 0.10f
        const val TRASH_DELETE_HALF_HEIGHT = 0.085f
        const val TRASH_LID_MIN_OPEN = 0.35f
        const val TRASH_LID_OPEN_DEGREES = 78f
        const val SINK_SPEED_PER_WEIGHT = 0.07f
        const val MAX_RELEASE_SPEED = 1.25f
        const val MAX_CONCURRENT_DRAGS = 2
        const val ROCK_GRAVITY = 1.65f
        const val ROCK_COLLIDER_RADIUS_RATIO = 1.0f
        const val ROCK_RESTITUTION = 0.68f
        const val ROCK_LINEAR_DAMPING = 2.4f
        const val ROCK_ANGULAR_DAMPING = 2.0f
        const val UNIFORM_SCALE_EPSILON = 0.0001f
        const val WATER_RIPPLE_BUNDLE = "water_ripple.bundle"
        const val WATER_RIPPLE_MATERIAL_PATH = "WaterRipple/Material"
        const val WATER_RIPPLE_STROKE_SPACING_RATIO = 0.04f
        const val ROCK_WEIGHT = 2.4f
        const val PLANT_WEIGHT = 0.65f
        const val POOP_WEIGHT = 1.0f
        const val ROCK_RADIUS_RATIO = 0.045f
        const val PLANT_HEIGHT_RATIO = 0.14f
        const val PLANT_RADIUS_RATIO = 0.016f
        const val PLANT_TILT_CLEARANCE_RATIO = 0.06f
        const val RAD_TO_DEG = 57.29578f

        val BUBBLES =
            listOf(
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
