package com.pico.spatial.sample.aquarium.scene

/** The supported procedural scene element families. */
enum class CatalogItemKind {
    ROCK,
    PLANT,
    FISH,
}

/**
 * Store-ready catalog data. [priceCoins] and [initiallyUnlocked] are intentionally kept separate
 * from rendering so a real wallet/inventory service can replace the current unlock policy later.
 */
data class CatalogItem(
    val id: String,
    val displayName: String,
    val symbol: String,
    val kind: CatalogItemKind,
    val priceCoins: Int,
    val initiallyUnlocked: Boolean = true,
    val scale: Float = 1f,
    val fishSpec: FishSpec? = null,
)

object AquariumCatalog {
    val items: List<CatalogItem> =
        listOf(
            CatalogItem("rock-round", "Round rock", "●", CatalogItemKind.ROCK, priceCoins = 4),
            CatalogItem(
                "rock-small",
                "Small rock",
                "•",
                CatalogItemKind.ROCK,
                priceCoins = 3,
                scale = 0.72f,
            ),
            CatalogItem("plant-tall", "Tall tree", "♠", CatalogItemKind.PLANT, priceCoins = 7),
            CatalogItem(
                "plant-short",
                "Short tree",
                "♣",
                CatalogItemKind.PLANT,
                priceCoins = 5,
                scale = 0.72f,
            ),
        ) +
            AquariumConfig.FISH.mapIndexed { index, fish ->
                CatalogItem(
                    id = "fish-${fish.id}",
                    displayName = fish.id.replace('-', ' ').replaceFirstChar(Char::uppercase),
                    symbol = "🐟",
                    kind = CatalogItemKind.FISH,
                    priceCoins = 10 + index * 2,
                    fishSpec = fish,
                )
            }

    fun find(id: String): CatalogItem? = items.firstOrNull { it.id == id }
}
