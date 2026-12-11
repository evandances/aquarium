package com.pico.spatial.sample.aquarium.scene

import android.content.Context
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import org.json.JSONArray
import org.json.JSONObject

data class PersistedFishState(
    val spec: FishSpec,
    val displayName: String,
    val hunger: Float,
    val digestion: Int,
    val secondsUntilPoop: Float,
    val velocity: Vector3,
    val boidElapsed: Float,
    val previousYaw: Float,
)

enum class PersistedElementKind {
    ROCK,
    PLANT,
    FISH,
}

data class PersistedSceneElement(
    val instanceId: Long,
    val catalogId: String,
    val kind: PersistedElementKind,
    val scale: Float,
    val position: Vector3,
    val rotation: EulerAngles,
    val fish: PersistedFishState? = null,
)

data class PersistedPoop(
    val position: Vector3,
    val coinValue: Int,
)

data class AquariumSceneSnapshot(
    val coins: Int,
    val nextInstanceId: Long,
    val fishCounter: Int,
    val catalogScrollPosition: Float,
    val catalogExpanded: Boolean,
    val elements: List<PersistedSceneElement>,
    val poop: List<PersistedPoop>,
)

/** Small versioned SharedPreferences store for the user's aquarium scene. */
class AquariumSceneStore(context: Context) {
    private val preferences =
        context.applicationContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    fun load(): AquariumSceneSnapshot? =
        preferences.getString(SNAPSHOT_KEY, null)?.let { encoded ->
            runCatching { decodeSnapshot(JSONObject(encoded)) }.getOrNull()
        }

    fun save(snapshot: AquariumSceneSnapshot) {
        preferences.edit().putString(SNAPSHOT_KEY, encodeSnapshot(snapshot).toString()).apply()
    }

    private fun encodeSnapshot(snapshot: AquariumSceneSnapshot): JSONObject =
        JSONObject()
            .put("version", SCHEMA_VERSION)
            .put("coins", snapshot.coins)
            .put("nextInstanceId", snapshot.nextInstanceId)
            .put("fishCounter", snapshot.fishCounter)
            .put("catalogScrollPosition", snapshot.catalogScrollPosition.toDouble())
            .put("catalogExpanded", snapshot.catalogExpanded)
            .put(
                "elements",
                JSONArray().apply {
                    snapshot.elements.forEach { element -> put(encodeElement(element)) }
                },
            )
            .put(
                "poop",
                JSONArray().apply {
                    snapshot.poop.forEach { item ->
                        put(
                            JSONObject()
                                .put("position", item.position.toJson())
                                .put("coinValue", item.coinValue)
                        )
                    }
                },
            )

    private fun encodeElement(element: PersistedSceneElement): JSONObject =
        JSONObject()
            .put("instanceId", element.instanceId)
            .put("catalogId", element.catalogId)
            .put("kind", element.kind.name)
            .put("scale", element.scale.toDouble())
            .put("position", element.position.toJson())
            .put("rotation", element.rotation.toJson())
            .apply { element.fish?.let { put("fish", encodeFish(it)) } }

    private fun encodeFish(fish: PersistedFishState): JSONObject =
        JSONObject()
            .put("spec", fish.spec.toJson())
            .put("displayName", fish.displayName)
            .put("hunger", fish.hunger.toDouble())
            .put("digestion", fish.digestion)
            .put("secondsUntilPoop", fish.secondsUntilPoop.toDouble())
            .put("velocity", fish.velocity.toJson())
            .put("boidElapsed", fish.boidElapsed.toDouble())
            .put("previousYaw", fish.previousYaw.toDouble())

    private fun decodeSnapshot(json: JSONObject): AquariumSceneSnapshot {
        check(json.getInt("version") == SCHEMA_VERSION)
        val elements = json.getJSONArray("elements")
        val poop = json.getJSONArray("poop")
        return AquariumSceneSnapshot(
            coins = json.getInt("coins"),
            nextInstanceId = json.getLong("nextInstanceId"),
            fishCounter = json.getInt("fishCounter"),
            catalogScrollPosition = json.getDouble("catalogScrollPosition").toFloat(),
            catalogExpanded = json.getBoolean("catalogExpanded"),
            elements = List(elements.length()) { index -> decodeElement(elements.getJSONObject(index)) },
            poop =
                List(poop.length()) { index ->
                    val item = poop.getJSONObject(index)
                    PersistedPoop(
                        position = item.getJSONObject("position").toVector3(),
                        coinValue = item.getInt("coinValue"),
                    )
                },
        )
    }

    private fun decodeElement(json: JSONObject): PersistedSceneElement =
        PersistedSceneElement(
            instanceId = json.getLong("instanceId"),
            catalogId = json.getString("catalogId"),
            kind = PersistedElementKind.valueOf(json.getString("kind")),
            scale = json.getDouble("scale").toFloat(),
            position = json.getJSONObject("position").toVector3(),
            rotation = json.getJSONObject("rotation").toEulerAngles(),
            fish = json.optJSONObject("fish")?.let(::decodeFish),
        )

    private fun decodeFish(json: JSONObject): PersistedFishState =
        PersistedFishState(
            spec = json.getJSONObject("spec").toFishSpec(),
            displayName = json.getString("displayName"),
            hunger = json.getDouble("hunger").toFloat(),
            digestion = json.getInt("digestion"),
            secondsUntilPoop = json.getDouble("secondsUntilPoop").toFloat(),
            velocity = json.getJSONObject("velocity").toVector3(),
            boidElapsed = json.getDouble("boidElapsed").toFloat(),
            previousYaw = json.getDouble("previousYaw").toFloat(),
        )

    private fun Vector3.toJson(): JSONObject =
        JSONObject().put("x", x.toDouble()).put("y", y.toDouble()).put("z", z.toDouble())

    private fun JSONObject.toVector3(): Vector3 =
        Vector3(getDouble("x").toFloat(), getDouble("y").toFloat(), getDouble("z").toFloat())

    private fun EulerAngles.toJson(): JSONObject =
        JSONObject()
            .put("pitch", pitch.toDouble())
            .put("yaw", yaw.toDouble())
            .put("roll", roll.toDouble())

    private fun JSONObject.toEulerAngles(): EulerAngles =
        EulerAngles(
            getDouble("pitch").toFloat(),
            getDouble("yaw").toFloat(),
            getDouble("roll").toFloat(),
        )

    private fun FishSpec.toJson(): JSONObject =
        JSONObject()
            .put("id", id)
            .put("bodyColor", bodyColor.toJson())
            .put("finColor", finColor.toJson())
            .put("size", size.toDouble())
            .put("speed", speed.toDouble())
            .put("wanderPhase", wanderPhase.toDouble())
            .put("verticalPhase", verticalPhase.toDouble())

    private fun JSONObject.toFishSpec(): FishSpec =
        FishSpec(
            id = getString("id"),
            bodyColor = getJSONObject("bodyColor").toColor4(),
            finColor = getJSONObject("finColor").toColor4(),
            size = getDouble("size").toFloat(),
            speed = getDouble("speed").toFloat(),
            wanderPhase = getDouble("wanderPhase").toFloat(),
            verticalPhase = getDouble("verticalPhase").toFloat(),
        )

    private fun Color4.toJson(): JSONObject =
        JSONObject()
            .put("red", red.toDouble())
            .put("green", green.toDouble())
            .put("blue", blue.toDouble())
            .put("alpha", alpha.toDouble())

    private fun JSONObject.toColor4(): Color4 =
        Color4(
            getDouble("red").toFloat(),
            getDouble("green").toFloat(),
            getDouble("blue").toFloat(),
            getDouble("alpha").toFloat(),
        )

    private companion object {
        const val PREFERENCES_NAME = "aquarium_scene"
        const val SNAPSHOT_KEY = "snapshot"
        const val SCHEMA_VERSION = 1
    }
}
