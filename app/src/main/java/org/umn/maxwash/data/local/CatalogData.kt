package org.umn.maxwash.data.local

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Imported once into Room. Screens never read this asset directly. */
class CatalogData(context: Context) {
    private val assets = context.applicationContext.assets

    fun read(): Catalog {
        val root = JSONObject(assets.open("catalog_data.json").bufferedReader().use { it.readText() })
        return Catalog(
            outlets = root.getJSONArray("outlets").objects().map {
                OutletEntity(it.getString("id"), it.getString("name"), it.getString("address"), it.getDouble("distanceKm"), it.getString("openingHours"))
            },
            services = root.getJSONArray("services").objects().map {
                ServiceEntity(it.getString("id"), it.getString("name"), it.getInt("pricePerKg"), it.getInt("turnaroundHours"))
            },
            fragrances = root.getJSONArray("fragrances").let { array -> (0 until array.length()).map { FragranceEntity(array.getString(it), it) } },
            promotions = root.getJSONArray("promotions").objects().map { PromotionEntity(it.getString("id"), it.getString("title"), it.getString("message")) }
        )
    }
}

// Correct only the former catalog values, preserving later edits and receipt snapshots.
internal fun OutletEntity.withCurrentCatalogDetails(): OutletEntity {
    if (id != "OUT-001") return this
    return copy(
        name = if (name == "MAXWASH Bintaro Sektor 7") "MAXWASH Sukamulya" else name,
        address = if (address == "Jl. Kasuari No. 14, Bintaro, Tangerang Selatan")
            "Jl. Sukamulya 4, Kota Tangerang" else address
    )
}

data class Catalog(
    val outlets: List<OutletEntity>, val services: List<ServiceEntity>,
    val fragrances: List<FragranceEntity>, val promotions: List<PromotionEntity>
)

private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }
