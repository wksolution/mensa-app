package com.lkaesberg.mensaapp.sync

import com.lkaesberg.mensaapp.FavoritesManager
import com.russhwolf.settings.Settings
import io.github.jan.supabase.postgrest.Postgrest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlin.time.Duration.Companion.seconds

/** A code another device can enter, and until when (ISO time from the server). */
@Serializable
data class LinkCode(val code: String, @SerialName("expires_at") val expiresAt: String)

sealed interface LinkResult {
    /** Connected: this device now uses [deviceId]. */
    data class Linked(val deviceId: String) : LinkResult
    data object WrongCode : LinkResult
    data object TooManyAttempts : LinkResult
    data object Offline : LinkResult
}

@Serializable
private data class ServerFavorites(
    val meals: List<String> = emptyList(),
    val sides: List<String> = emptyList(),
    @SerialName("updated_at") val updatedAt: String,
)

@Serializable
data class ServerRating(@SerialName("meal_id") val mealId: String, val stars: Int)

/**
 * Connecting devices with a code (supabase/migrations/20261224_device_link.sql)
 * and keeping the favourites of connected devices in step.
 *
 * There is no account: an install is its random device id. One device shows
 * a code ([createCode]), the other enters it ([redeem]) and from then on uses
 * the first one's id, so photos, likes, ratings and the photographer name are
 * the same on both; the server moves over what the second one had.
 *
 * Favourites live on the device, so for connected devices they are also kept
 * on the server: every change is sent ([favoritesChanged]), and each start or
 * return to the app takes the server's lists when they changed elsewhere
 * ([pull]). The last change wins.
 */
class DeviceSync(
    private val postgrest: Postgrest,
    private val settings: Settings,
    private val favorites: FavoritesManager,
    private val deviceId: () -> String,
) {
    private val _linked = MutableStateFlow(settings.getBoolean(LINKED_KEY, false))
    /** Whether this device showed or entered a code: its favourites are synced. */
    val linked: StateFlow<Boolean> = _linked.asStateFlow()

    private val mutex = Mutex()
    private var pushJob: Job? = null

    /** A fresh code for another device; null without an answer. Starts syncing the favourites. */
    suspend fun createCode(): LinkCode? = try {
        // The other device's favourites are added to these, so the server needs them first.
        push()
        val code = postgrest.rpc("create_link_code", buildJsonObject { put("p_device_id", deviceId()) })
            .decodeList<LinkCode>().firstOrNull()
        if (code != null) setLinked()
        code
    } catch (e: Throwable) {
        println("Error creating link code: ${e.message}")
        null
    }

    /**
     * Enters another device's code. On success the server has moved this
     * device's photos, likes, ratings and favourites over to the other id,
     * which [onLinked] then makes this device's own.
     */
    suspend fun redeem(code: String, onLinked: suspend (String) -> Unit): LinkResult {
        val answer = try {
            push()
            postgrest.rpc(
                "redeem_link_code",
                buildJsonObject {
                    put("p_code", code)
                    put("p_device_id", deviceId())
                },
            ).decodeAs<JsonElement>()
        } catch (e: Throwable) {
            println("Error entering link code: ${e.message}")
            return if (e.message?.contains("too many attempts") == true) LinkResult.TooManyAttempts else LinkResult.Offline
        }
        val shared = (answer as? JsonPrimitive)?.takeIf { it !is JsonNull && it.isString }?.content
            ?: return LinkResult.WrongCode
        setLinked()
        onLinked(shared)
        // The merged lists, whatever this device had.
        settings.remove(SYNCED_AT_KEY)
        pull()
        return LinkResult.Linked(shared)
    }

    /** A favourite was starred or unstarred here: sent a moment later, several changes at once. */
    fun favoritesChanged(scope: CoroutineScope) {
        if (!_linked.value) return
        settings.putBoolean(DIRTY_KEY, true)
        pushJob?.cancel()
        pushJob = scope.launch {
            delay(PUSH_DELAY)
            runCatching { push() }.onFailure { println("Favourites not synced yet: ${it.message}") }
        }
    }

    /**
     * Brings the favourites in step: an unsent change here goes up, otherwise
     * a newer list from the server replaces the one here.
     */
    suspend fun pull() {
        if (!_linked.value) return
        try {
            if (settings.getBoolean(DIRTY_KEY, false)) {
                push()
                return
            }
            val server = postgrest.rpc("get_favorites", buildJsonObject { put("p_device_id", deviceId()) })
                .decodeList<ServerFavorites>().firstOrNull()
            if (server == null) {
                push()
                return
            }
            mutex.withLock {
                if (settings.getBoolean(DIRTY_KEY, false)) return
                if (server.updatedAt != settings.getStringOrNull(SYNCED_AT_KEY)) {
                    favorites.replaceAll(server.meals.toSet(), server.sides.toSet())
                    settings.putString(SYNCED_AT_KEY, server.updatedAt)
                }
            }
        } catch (e: Throwable) {
            println("Error syncing favourites: ${e.message}")
        }
    }

    /** This device's ratings as the server has them, after connecting; null without an answer. */
    suspend fun myRatings(): List<ServerRating>? = try {
        postgrest.rpc("my_ratings", buildJsonObject { put("p_device_id", deviceId()) }).decodeList<ServerRating>()
    } catch (e: Throwable) {
        println("Error fetching own ratings: ${e.message}")
        null
    }

    /** Sends both favourite lists. Throws when it didn't go through. */
    private suspend fun push() = mutex.withLock {
        val meals = favorites.favorites.value
        val sides = favorites.sideFavorites.value
        val at = postgrest.rpc(
            "set_favorites",
            buildJsonObject {
                put("p_device_id", deviceId())
                putJsonArray("p_meals") { meals.forEach { add(JsonPrimitive(it)) } }
                putJsonArray("p_sides") { sides.forEach { add(JsonPrimitive(it)) } }
            },
        ).decodeAs<String>()
        settings.putString(SYNCED_AT_KEY, at)
        // Unchanged while it was on its way: in step now.
        if (favorites.favorites.value == meals && favorites.sideFavorites.value == sides) {
            settings.putBoolean(DIRTY_KEY, false)
        }
    }

    private fun setLinked() {
        settings.putBoolean(LINKED_KEY, true)
        _linked.value = true
    }

    private companion object {
        const val LINKED_KEY = "sync_linked"
        /** The server's time of the favourite lists this device has. */
        const val SYNCED_AT_KEY = "sync_favorites_at"
        /** A change here not yet on the server. */
        const val DIRTY_KEY = "sync_favorites_dirty"
        val PUSH_DELAY = 2.seconds
    }
}
