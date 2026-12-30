package vn.rentora.app.feature.marketplace.data

import android.content.Context
import androidx.room.*
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.json.*
import vn.rentora.app.data.*
import vn.rentora.app.feature.marketplace.domain.Catalog

@Entity(tableName = "public_search")
internal data class PublicPage(@PrimaryKey val slot: Int = 1, val storedAt: Long, val payload: String)

@Dao
internal interface SearchDao {
    @Query("SELECT * FROM public_search WHERE slot=1 AND storedAt BETWEEN :oldest AND :now")
    suspend fun page(oldest: Long, now: Long): PublicPage?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun replace(row: PublicPage)

    @Query("DELETE FROM public_search WHERE storedAt < :oldest OR storedAt > :now")
    suspend fun expire(oldest: Long, now: Long)
}

@Database(entities = [PublicPage::class], version = 1, exportSchema = false)
internal abstract class MarketDb : RoomDatabase() {
    abstract fun search(): SearchDao
}

internal interface PublicCache {
    suspend fun store(page: JsonArray, catalog: Catalog)
    suspend fun recent(): Pair<JsonArray, Catalog>?
}

/** A single unfiltered public first page. No cursor, signed link, user input or private state. */
@Singleton
internal class RoomPublicCache @Inject constructor(@ApplicationContext context: Context) : PublicCache {
    private val dao by lazy {
        Room.databaseBuilder(context, MarketDb::class.java, context.noBackupFilesDir.resolve("public-search.db").absolutePath)
            .build().search()
    }

    override suspend fun store(page: JsonArray, catalog: Catalog) {
        val content = buildJsonObject {
            put("areas", JsonObject(catalog.areas.mapValues { JsonPrimitive(it.value) }))
            put("amenities", JsonObject(catalog.amenities.mapValues { JsonPrimitive(it.value) }))
            put("items", JsonArray(page.map { row ->
                JsonObject(row.jsonObject.filterKeys { it in publicFields })
            }))
        }
        dao.replace(PublicPage(storedAt = System.currentTimeMillis(), payload = content.toString()))
    }

    override suspend fun recent(): Pair<JsonArray, Catalog>? {
        val now = System.currentTimeMillis()
        dao.expire(now - 300_000, now)
        val row = dao.page(now - 300_000, now) ?: return null
        val data = Json.parseToJsonElement(row.payload).jsonObject
        fun labels(key: String) = data.getValue(key).jsonObject.mapValues { it.value.jsonPrimitive.content }
        return data.getValue("items").jsonArray to Catalog(labels("areas"), labels("amenities"))
    }

    private val publicFields = setOf("id", "title", "area_code", "room_type", "area_m2", "capacity", "rent_vnd",
        "deposit_vnd", "available_from_on", "expires_at", "monthly_known_fixed_vnd", "has_unestimated_monthly_fees",
        "amenity_codes", "photo_asset_ids", "host_verified", "listing_verified")
}
