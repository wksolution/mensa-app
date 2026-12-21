package com.lkaesberg.mensaapp.community

import com.lkaesberg.mensaapp.SideDish
import com.lkaesberg.mensaapp.SupabaseConfig
import com.russhwolf.settings.Settings
import io.github.jan.supabase.postgrest.Postgrest
import io.ktor.client.HttpClient
import io.ktor.client.request.delete
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.ByteArrayContent
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.put
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * Guest photos and ratings. There is no sign-in: each install keeps a random
 * id ([deviceId]) that dedupes its ratings and rate-limits its uploads.
 */
class CommunityRepository(
    private val postgrest: Postgrest,
    val deviceId: String,
) {
    /** The dish's new average and count after rating, or null on failure. */
    suspend fun rate(mealId: String, stars: Int): RatingAggregate? = try {
        postgrest.rpc(
            "rate_meal",
            buildJsonObject {
                put("p_meal_id", mealId)
                put("p_device_id", deviceId)
                put("p_stars", stars)
            },
        ).decodeList<RatingAggregate>().firstOrNull()
    } catch (e: Throwable) {
        println("Error rating meal $mealId: ${e.message}")
        null
    }

    /**
     * Reports a guest photo (report_photo). True when it's down for everyone,
     * false when it's still up for others, null when the report didn't go through.
     */
    suspend fun reportPhoto(path: String, reason: String): Boolean? = try {
        postgrest.rpc(
            "report_photo",
            buildJsonObject {
                put("p_path", path)
                put("p_device_id", deviceId)
                put("p_reason", reason)
            },
        ).decodeAs<Boolean>()
    } catch (e: Throwable) {
        println("Error reporting photo $path: ${e.message}")
        null
    }

    /** Paths of the guest photos this install uploaded that are still up, newest first; null without an answer. */
    suspend fun myPhotoPaths(): List<String>? = try {
        postgrest.rpc("my_photo_paths", buildJsonObject { put("p_device_id", deviceId) }).decodeAs<List<String>>()
    } catch (e: Throwable) {
        println("Error fetching own photos: ${e.message}")
        null
    }

    /** Deletes a photo this install uploaded, for everyone (meal-photo-upload, DELETE). True when it's gone. */
    suspend fun deleteOwnPhoto(path: String): Boolean = try {
        val response = http.delete("${SupabaseConfig.SUPABASE_URL}/functions/v1/meal-photo-upload") {
            parameter("path", path)
            parameter("device_id", deviceId)
            header(HttpHeaders.Authorization, "Bearer ${SupabaseConfig.SUPABASE_ANON_KEY}")
            header("apikey", SupabaseConfig.SUPABASE_ANON_KEY)
        }
        val ok = response.status == HttpStatusCode.OK
        if (!ok) println("Deleting photo $path failed: HTTP ${response.status.value}")
        ok
    } catch (e: Throwable) {
        println("Deleting photo $path failed: ${e.message}")
        false
    }

    /** Who took these photos, and for this install's own how often they were seen (photo_info). Null on failure. */
    suspend fun photoInfo(paths: Collection<String>): List<PhotoInfo>? = try {
        paths.distinct().chunked(100).flatMap { chunk ->
            postgrest.rpc(
                "photo_info",
                buildJsonObject {
                    putJsonArray("p_paths") { chunk.forEach { add(JsonPrimitive(it)) } }
                    put("p_device_id", deviceId)
                },
            ).decodeList<PhotoInfo>()
        }
    } catch (e: Throwable) {
        println("Error fetching photo info: ${e.message}")
        null
    }

    /** Counts one view of each of these photos (record_photo_views); false when it didn't go through. */
    suspend fun recordViews(paths: Collection<String>): Boolean = try {
        paths.distinct().chunked(100).forEach { chunk ->
            postgrest.rpc(
                "record_photo_views",
                buildJsonObject {
                    putJsonArray("p_paths") { chunk.forEach { add(JsonPrimitive(it)) } }
                    put("p_device_id", deviceId)
                },
            )
        }
        true
    } catch (e: Throwable) {
        println("Error recording photo views: ${e.message}")
        false
    }

    /** The photographers' leaderboard, all time or for the last [days] days, by views or [byLikes]. Null on failure. */
    suspend fun leaderboard(days: Int?, byLikes: Boolean = false): List<LeaderboardRow>? = try {
        postgrest.rpc(
            "photo_leaderboard",
            buildJsonObject {
                put("p_device_id", deviceId)
                put("p_days", days)
                // Only when needed: the default ranks by views, also on a server without p_by.
                if (byLikes) put("p_by", "likes")
            },
        ).decodeList<LeaderboardRow>()
    } catch (e: Throwable) {
        println("Error fetching leaderboard: ${e.message}")
        null
    }

    /** Likes someone else's photo, or takes the like back. The photo's likes, or null when it didn't go through. */
    suspend fun setPhotoLike(path: String, liked: Boolean): Int? = try {
        postgrest.rpc(
            "set_photo_like",
            buildJsonObject {
                put("p_path", path)
                put("p_device_id", deviceId)
                put("p_liked", liked)
            },
        ).decodeAs<Int>()
    } catch (e: Throwable) {
        println("Error liking photo: ${e.message}")
        null
    }

    /** This install's photo numbers (my_photo_stats). Null on failure. */
    suspend fun myStats(): PhotoStats? = try {
        postgrest.rpc("my_photo_stats", buildJsonObject { put("p_device_id", deviceId) })
            .decodeList<PhotoStats>().firstOrNull()
    } catch (e: Throwable) {
        println("Error fetching photo stats: ${e.message}")
        null
    }

    /** Takes this install off the leaderboard or puts it back; false when it didn't go through. */
    suspend fun setLeaderboardHidden(hidden: Boolean): Boolean = try {
        postgrest.rpc(
            "set_leaderboard_hidden",
            buildJsonObject {
                put("p_device_id", deviceId)
                put("p_hidden", hidden)
            },
        )
        true
    } catch (e: Throwable) {
        println("Error changing leaderboard setting: ${e.message}")
        false
    }

    /** Guest photos of these sides and desserts (by [com.lkaesberg.mensaapp.data.MenuStructure.sideKey]), newest first. */
    suspend fun sidePhotos(keys: Collection<String>): Map<String, List<String>> = try {
        // Keys are [a-z0-9_] slugs, so the in-filter needs no quoting; chunked to keep URLs short.
        keys.distinct().chunked(80).flatMap { chunk ->
            postgrest["side_dishes"].select {
                filter { isIn("key", chunk) }
            }.decodeList<SideDish>()
        }.filter { it.photoPaths.isNotEmpty() }.associate { it.key to it.photoPaths }
    } catch (e: Throwable) {
        println("Error fetching side photos: ${e.message}")
        emptyMap()
    }

    /** A photo of a dish (its meal_dates row tells the server which serving it was). */
    suspend fun uploadMealPhoto(mealId: String, mealDateId: String, jpeg: ByteArray): UploadResult =
        upload(mapOf("meal_id" to mealId, "meal_date_id" to mealDateId), jpeg)

    /** A photo of a side dish or dessert, by its German name as on the menu. */
    suspend fun uploadSidePhoto(name: String, jpeg: ByteArray): UploadResult =
        upload(mapOf("side" to name), jpeg)

    /**
     * Sends a JPEG to the meal-photo-upload edge function, which checks it
     * (OpenAI Decisions) and publishes it if it passes.
     */
    private suspend fun upload(subject: Map<String, String>, jpeg: ByteArray): UploadResult = try {
        val response = http.post("${SupabaseConfig.SUPABASE_URL}/functions/v1/meal-photo-upload") {
            subject.forEach { (k, v) -> parameter(k, v) }
            parameter("device_id", deviceId)
            header(HttpHeaders.Authorization, "Bearer ${SupabaseConfig.SUPABASE_ANON_KEY}")
            header("apikey", SupabaseConfig.SUPABASE_ANON_KEY)
            setBody(ByteArrayContent(jpeg, ContentType.Image.JPEG))
        }
        val body = runCatching { json.decodeFromString<UploadResponse>(response.bodyAsText()) }.getOrNull()
        when {
            response.status == HttpStatusCode.TooManyRequests -> UploadResult.RateLimited
            body?.status == "approved" && body.photoPath != null -> UploadResult.Approved(body.photoPath)
            body?.status == "rejected" -> UploadResult.Rejected(body.reason ?: "unsure")
            else -> {
                println("Photo upload failed: HTTP ${response.status.value} ${body?.error}")
                UploadResult.Failed
            }
        }
    } catch (e: Throwable) {
        println("Photo upload failed: ${e.message}")
        UploadResult.Failed
    }

    private companion object {
        val json = Json { ignoreUnknownKeys = true }
        // Engine comes from the platform dependency (OkHttp / Darwin / JS).
        val http by lazy { HttpClient() }
    }
}

@Serializable
data class RatingAggregate(
    @SerialName("community_rating_avg") val average: Float? = null,
    @SerialName("community_rating_count") val count: Int = 0,
)

/** A guest photo's photographer (as the number [com.lkaesberg.mensaapp.data.PhotographerNames] names), and for one's own its views. */
@Serializable
data class PhotoInfo(
    val path: String,
    val photographer: Int,
    val mine: Boolean = false,
    val views: Int? = null,
    /** All approved photos of this photographer (their level); null when they're hidden. */
    @SerialName("total_photos") val totalPhotos: Int? = null,
    /** Their photos were seen most in the last 7 days. */
    val crown: Boolean = false,
    /** How many people liked it; everyone sees this. */
    val likes: Int = 0,
    /** This install liked it. */
    val liked: Boolean = false,
)

@Serializable
data class LeaderboardRow(
    val rank: Int,
    val photographer: Int,
    val photos: Int,
    val views: Int,
    val mine: Boolean = false,
    /** All approved photos (their level); [photos] is this week's in the week view. */
    @SerialName("total_photos") val totalPhotos: Int? = null,
    val crown: Boolean = false,
    /** Likes their photos got, in the same period as [views]. */
    val likes: Int = 0,
)

@Serializable
data class PhotoStats(
    val photographer: Int,
    val photos: Int = 0,
    val views: Int = 0,
    @SerialName("photos_week") val photosWeek: Int = 0,
    @SerialName("views_week") val viewsWeek: Int = 0,
    val hidden: Boolean = false,
    val crown: Boolean = false,
    val likes: Int = 0,
    @SerialName("likes_week") val likesWeek: Int = 0,
)

@Serializable
private data class UploadResponse(
    val status: String,
    val reason: String? = null,
    @SerialName("photo_path") val photoPath: String? = null,
    val error: String? = null,
)

sealed interface UploadResult {
    data class Approved(val photoPath: String) : UploadResult
    /** [reason] is the server's code: not_food, unsure, people, … (see Strings.photoRejected). */
    data class Rejected(val reason: String) : UploadResult
    data object RateLimited : UploadResult
    data object Failed : UploadResult
}

/** This install's random id, created on first use. Not tied to the person or the device hardware. */
@OptIn(ExperimentalUuidApi::class)
fun deviceIdFrom(settings: Settings): String {
    settings.getStringOrNull(DEVICE_ID_KEY)?.takeIf { it.length == 36 }?.let { return it }
    val id = Uuid.random().toString()
    settings.putString(DEVICE_ID_KEY, id)
    return id
}

/** After connecting to another device: this install uses that one's id from now on. */
fun adoptDeviceId(settings: Settings, id: String) {
    settings.putString(DEVICE_ID_KEY, id.lowercase())
}

private const val DEVICE_ID_KEY = "device_id"
