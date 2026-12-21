package com.lkaesberg.mensaapp

import com.lkaesberg.mensaapp.community.CommunityRepository
import com.lkaesberg.mensaapp.community.LeaderboardRow
import com.lkaesberg.mensaapp.community.PhotoInfo
import com.lkaesberg.mensaapp.community.PhotoStats
import com.lkaesberg.mensaapp.community.UploadResult
import com.lkaesberg.mensaapp.community.adoptDeviceId
import com.lkaesberg.mensaapp.community.deviceIdFrom
import com.lkaesberg.mensaapp.sync.DeviceSync
import com.lkaesberg.mensaapp.sync.LinkCode
import com.lkaesberg.mensaapp.sync.LinkResult
import com.lkaesberg.mensaapp.data.CanteenInfo
import com.lkaesberg.mensaapp.data.CanteenStaticData
import com.lkaesberg.mensaapp.data.Locale
import com.lkaesberg.mensaapp.data.MenuStructure
import com.lkaesberg.mensaapp.data.Occupancy
import com.lkaesberg.mensaapp.data.OccupancySlot
import com.lkaesberg.mensaapp.data.UserRole
import com.lkaesberg.mensaapp.notifications.NotificationScheduler
import com.lkaesberg.mensaapp.notifications.PHOTO_STATS_KEY
import com.russhwolf.settings.Settings
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.toLocalDateTime
import kotlinx.datetime.todayIn
import kotlinx.serialization.builtins.ListSerializer

/**
 * Shared, conversation-scoped state for the redesign — meals/canteens/prices
 * caches that screens read via [StateFlow]s. Lives for the lifetime of the
 * Compose tree (not a true ViewModel; KMP-friendly plain class).
 */
class MealsAppState(
    val settings: Settings,
    val favoritesManager: FavoritesManager,
    val notificationScheduler: NotificationScheduler,
    cacheStore: Settings = createCacheSettings(),
) {
    val repository = MealsRepository(SupabaseProvider.client().postgrest)

    // ─── what's kept, and for how long it counts as current ───

    /** The last downloads, kept on the device for the next start. */
    private val cache = OfflineCache(cacheStore)

    /** When each kind of data last came from the server (for a copy from the device: when it did back then). */
    private val fetchedAt = mutableMapOf<String, Instant>()
    private val fetching = mutableMapOf<String, Job>()

    private fun isFresh(key: String, shelfLife: Duration): Boolean =
        fetchedAt[key]?.let { Clock.System.now() - it < shelfLife } == true

    /**
     * Runs [fetch] unless [key] is still inside its [shelfLife]; [force] skips
     * the age check. [fetch] says whether the server answered, and only then
     * does [key] count as fresh. Returns the request to wait for, also when it
     * was already on its way; null when there is nothing to fetch.
     *
     * [fetch] starts right here, up to its first wait, so what it sets before
     * that (a "loading" flag) is set when this returns.
     */
    private fun refresh(
        scope: CoroutineScope,
        key: String,
        shelfLife: Duration,
        force: Boolean = false,
        fetch: suspend CoroutineScope.() -> Boolean,
    ): Job? {
        fetching[key]?.let { return it }
        if (!force && isFresh(key, shelfLife)) return null
        val job = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            if (fetch()) fetchedAt[key] = Clock.System.now()
        }
        // Still running after its first stretch: it is waiting for an answer.
        if (job.isActive) {
            fetching[key] = job
            job.invokeOnCompletion { if (fetching[key] === job) fetching.remove(key) }
        }
        return job
    }

    private val _canteens = MutableStateFlow<List<Canteen>>(emptyList())
    val canteens: StateFlow<List<Canteen>> = _canteens.asStateFlow()

    private val _selectedCanteen = MutableStateFlow<Canteen?>(null)
    val selectedCanteen: StateFlow<Canteen?> = _selectedCanteen.asStateFlow()

    private val _mealsByDate = MutableStateFlow<Map<LocalDate, List<MealDate>>>(emptyMap())
    val mealsByDate: StateFlow<Map<LocalDate, List<MealDate>>> = _mealsByDate.asStateFlow()

    private val _canteenPrices = MutableStateFlow<List<CanteenPrice>>(emptyList())
    val canteenPrices: StateFlow<List<CanteenPrice>> = _canteenPrices.asStateFlow()

    private val _history = MutableStateFlow<List<MealDate>>(emptyList())
    val history: StateFlow<List<MealDate>> = _history.asStateFlow()

    /** A menu is being fetched (also quietly, behind one that's already on screen). */
    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()
    private var plansLoading = 0

    /** The user pulled the menu down and the reload is still running. */
    private val _reloading = MutableStateFlow(false)
    val reloading: StateFlow<Boolean> = _reloading.asStateFlow()

    /**
     * The last canteen or menu fetch failed (offline, server unreachable).
     * Lets the feed offer a reload instead of claiming nothing is planned.
     * Cleared by the next successful menu load.
     */
    private val _loadFailed = MutableStateFlow(false)
    val loadFailed: StateFlow<Boolean> = _loadFailed.asStateFlow()

    /** Canteen the current [mealsByDate] belongs to — a failed reload keeps it only for that canteen. */
    private var mealsCanteenId: String? = null

    private val _userRole = MutableStateFlow(UserRole.fromKey(settings.getStringOrNull(UserRole.SETTINGS_KEY)))
    val userRole: StateFlow<UserRole> = _userRole.asStateFlow()

    fun setUserRole(role: UserRole) {
        _userRole.value = role
        settings.putString(UserRole.SETTINGS_KEY, role.key)
    }

    // Someone who has used the app before keeps German unless they chose
    // otherwise; a new install starts in the phone's language.
    private val _locale = MutableStateFlow(
        settings.getStringOrNull(LOCALE_KEY)?.let(Locale::fromTag)
            ?: if (settings.getBoolean("onboarded", false)) Locale.De
            else Locale.forDevice(getPlatform().languageTag).also { settings.putString(LOCALE_KEY, it.tag) },
    )
    val locale: StateFlow<Locale> = _locale.asStateFlow()

    fun setLocale(locale: Locale) {
        _locale.value = locale
        settings.putString(LOCALE_KEY, locale.tag)
    }

    /**
     * Weekly hours pattern keyed by canteen id (Map<canteenId, List<CanteenHours>>).
     * Loaded once at launch via [refreshHoursAndOccupancy].
     */
    private val _canteenHours = MutableStateFlow<Map<String, List<CanteenHours>>>(emptyMap())
    val canteenHours: StateFlow<Map<String, List<CanteenHours>>> = _canteenHours.asStateFlow()

    /** Each canteen's occupancy snapshots of the last [OCCUPANCY_LOOKBACK], oldest first. */
    private val _occupancy = MutableStateFlow<Map<String, List<CanteenOccupancy>>>(emptyMap())
    val occupancy: StateFlow<Map<String, List<CanteenOccupancy>>> = _occupancy.asStateFlow()

    /** Each canteen's usual day by quarter hour ([com.lkaesberg.mensaapp.data.Occupancy.dayCurve]). */
    private val _occupancyProfile = MutableStateFlow<Map<String, List<OccupancySlot>>>(emptyMap())
    val occupancyProfile: StateFlow<Map<String, List<OccupancySlot>>> = _occupancyProfile.asStateFlow()

    fun refreshHoursAndOccupancy(scope: CoroutineScope, force: Boolean = false): List<Job> = listOfNotNull(
        refresh(scope, OfflineCache.HOURS, ShelfLife.basics, force) {
            val rows = answer("canteen hours") { repository.fetchCanteenHours() } ?: return@refresh false
            // Hours for no canteen at all is not a timetable to replace the known one with.
            if (rows.isNotEmpty()) {
                _canteenHours.value = rows.groupBy { it.canteenId }
                cache.write(OfflineCache.HOURS, ListSerializer(CanteenHours.serializer()), rows)
            }
            true
        },
        refresh(scope, OCCUPANCY, ShelfLife.occupancy, force) {
            // Empty outside opening hours (or while the sync is down): that is an answer too.
            val since = Clock.System.now() - OCCUPANCY_LOOKBACK
            val rows = answer("occupancy") { repository.fetchOccupancyRecent(since) } ?: return@refresh false
            _occupancy.value = rows.groupBy { it.canteenId }
            true
        },
        refresh(scope, OfflineCache.OCCUPANCY_PROFILE, ShelfLife.basics, force) {
            val rows = answer("occupancy profile") { repository.fetchOccupancyProfile() } ?: return@refresh false
            if (rows.isNotEmpty()) {
                _occupancyProfile.value = rows.groupBy { it.canteenId }
                cache.write(OfflineCache.OCCUPANCY_PROFILE, ListSerializer(OccupancySlot.serializer()), rows)
            }
            true
        },
    )

    /** How busy [canteenId] is right now against its usual day; null when that can't be told. */
    fun liveOccupancy(
        canteenId: String,
        recent: Map<String, List<CanteenOccupancy>>,
        profile: Map<String, List<OccupancySlot>>,
    ): Occupancy.Live? {
        val now = nowDt()
        return Occupancy.live(
            recent = recent[canteenId].orEmpty(),
            slots = profile[canteenId].orEmpty(),
            now = Clock.System.now(),
            dayOfWeek = now.dayOfWeek.isoDayNumber,
            minuteOfDay = now.hour * 60 + now.minute,
        )
    }

    /** The server's answer, or null when there was none (no network, an error): what's known then stays. */
    private suspend fun <T> answer(what: String, ask: suspend () -> T): T? = try {
        ask()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        println("Error fetching $what: ${e.message}")
        null
    }

    /** Canteen IDs the user has hidden from picker / upcoming-favourite lists. */
    private val _disabledCanteenIds = MutableStateFlow(loadDisabledCanteens())
    val disabledCanteenIds: StateFlow<Set<String>> = _disabledCanteenIds.asStateFlow()

    private fun loadDisabledCanteens(): Set<String> {
        val raw = settings.getStringOrNull(DISABLED_CANTEENS_KEY)?.takeIf { it.isNotBlank() }
            ?: return emptySet()
        return raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    }

    fun setCanteenEnabled(canteenId: String, enabled: Boolean) {
        val updated = if (enabled) _disabledCanteenIds.value - canteenId
            else _disabledCanteenIds.value + canteenId
        _disabledCanteenIds.value = updated
        settings.putString(DISABLED_CANTEENS_KEY, updated.joinToString(","))
    }

    private companion object {
        const val DISABLED_CANTEENS_KEY = "disabled_canteens"
        const val LOCALE_KEY = "locale"
        const val MY_RATINGS_KEY = "my_ratings"
        /** Guest photos kept per dish or side, as the server does (latest_photo_paths). */
        const val MAX_PHOTOS = 10
        const val PHOTO_TERMS_KEY = "photo_terms_accepted_v1"
        const val HIDDEN_PHOTOS_KEY = "hidden_photos"
        const val MAX_HIDDEN_PHOTOS = 200
        const val MY_PHOTOS_KEY = "my_photos"
        const val MAX_MY_PHOTOS = 200
        const val SEEN_PHOTOS_KEY = "seen_photos"
        /** Photos remembered as counted; an older one seen again counts once more. */
        const val MAX_SEEN_PHOTOS = 1500
        /** Views are sent in batches, this long after the first unsent one. */
        val VIEWS_FLUSH_DELAY = 4.seconds
        /** Own photos' view counts are asked for again after this long. */
        val PHOTO_INFO_REFRESH = 1.minutes
        /** Whether the server already knows the last change of [PHOTO_STATS_KEY]. */
        const val PHOTO_STATS_SYNCED_KEY = "photo_stats_synced"
        val RELOAD_SHOWN_AT_LEAST = 600.milliseconds
        const val OCCUPANCY = "occupancy"
        /** A little more than three snapshots, for [Occupancy.live]. */
        val OCCUPANCY_LOOKBACK = 20.minutes
        const val UPCOMING = "upcoming"
        /** Plans of other canteens kept from earlier in the session. */
        const val SEEN_PLANS = 3
        fun planKey(canteenId: String) = "plan_$canteenId"
    }

    /**
     * (canteen, date) → list of meals served — fetched lazily across all
     * canteens so the FavoritesScreen can surface "next occurrence at any
     * mensa". Loaded by [loadUpcomingAcrossCanteens].
     */
    private val _upcomingAcrossCanteens =
        MutableStateFlow<Map<Pair<Canteen, LocalDate>, List<MealDate>>>(emptyMap())
    val upcomingAcrossCanteens: StateFlow<Map<Pair<Canteen, LocalDate>, List<MealDate>>> =
        _upcomingAcrossCanteens.asStateFlow()

    fun selectedInfo(): CanteenInfo? = selectedCanteen.value?.let { CanteenStaticData.matchFor(it.name) }

    // ─── community photos & ratings ───

    /** Replaced when this device connects to another one and takes over its id. */
    var community = CommunityRepository(SupabaseProvider.client().postgrest, deviceIdFrom(settings))
        private set

    /** Connecting devices with a code, and the favourites of connected devices. */
    val deviceSync = DeviceSync(SupabaseProvider.client().postgrest, settings, favoritesManager) { community.deviceId }

    init {
        favoritesManager.onLocalChange = { deviceSync.favoritesChanged(background) }
    }

    /** A code for another device to enter; null without an answer. */
    suspend fun createLinkCode(): LinkCode? = deviceSync.createCode()

    /**
     * Enters another device's code. On success this device uses that one's id:
     * its photos, likes, ratings and favourites are the same here from now on.
     */
    suspend fun linkWithCode(code: String): LinkResult = deviceSync.redeem(code) { shared ->
        adoptDeviceId(settings, shared)
        community = CommunityRepository(SupabaseProvider.client().postgrest, shared)
        // What was known about photos and the leaderboard was for the old id.
        _photoInfo.value = emptyMap()
        photoInfoAsked.clear()
        _leaderboard.value = emptyMap()
        _myPhotoStats.value = null
        refreshFromOtherDevices()
    }

    /** Own photos and ratings as the server has them, which includes the other connected devices'. */
    private suspend fun refreshFromOtherDevices() {
        community.myPhotoPaths()?.let { saveMyPhotos(it.reversed().toSet()) }
        deviceSync.myRatings()?.let { rated -> saveMyRatings(rated.associate { it.mealId to it.stars }) }
    }

    /** Stars this install gave, by meal id. Only kept locally, to show your own rating. */
    private val _myRatings = MutableStateFlow(loadMyRatings())
    val myRatings: StateFlow<Map<String, Int>> = _myRatings.asStateFlow()

    private fun loadMyRatings(): Map<String, Int> =
        settings.getStringOrNull(MY_RATINGS_KEY).orEmpty().split(",").mapNotNull { entry ->
            val (id, stars) = entry.split(":").takeIf { it.size == 2 } ?: return@mapNotNull null
            stars.toIntOrNull()?.takeIf { it in 1..5 }?.let { id to it }
        }.toMap()

    private fun saveMyRatings(map: Map<String, Int>) {
        _myRatings.value = map
        settings.putString(MY_RATINGS_KEY, map.entries.joinToString(",") { "${it.key}:${it.value}" })
    }

    /** Rates a dish; shows the stars at once and rolls back if the server refuses. */
    suspend fun rateMeal(mealId: String, stars: Int): Boolean {
        val before = _myRatings.value
        saveMyRatings(before + (mealId to stars))
        val agg = community.rate(mealId, stars)
        if (agg == null) {
            saveMyRatings(before)
            return false
        }
        patchMeal(mealId) { it.copy(communityRatingAvg = agg.average, communityRatingCount = agg.count) }
        return true
    }

    suspend fun uploadPhoto(mealDate: MealDate, jpeg: ByteArray): UploadResult {
        val result = community.uploadMealPhoto(mealDate.mealId, mealDate.id, jpeg)
        if (result is UploadResult.Approved) {
            saveMyPhotos(_myPhotos.value + result.photoPath)
            loadPhotoInfo(listOf(result.photoPath))
            patchMeal(mealDate.mealId) { it.copy(photoPaths = (listOf(result.photoPath) + it.photoPaths).take(MAX_PHOTOS)) }
        }
        return result
    }

    /** Guest photos of the sides and desserts on the loaded plan, by side key, newest first. */
    private val _sidePhotos = MutableStateFlow<Map<String, List<String>>>(emptyMap())
    val sidePhotos: StateFlow<Map<String, List<String>>> = _sidePhotos.asStateFlow()

    /** Loads them for [plan] and returns the plan's share, for the copy on the device. */
    private suspend fun loadSidePhotos(plan: Map<LocalDate, List<MealDate>>): Map<String, List<String>> {
        val keys = plan.values.flatMap { MenuStructure.sideAndDessertNames(it) }.mapTo(HashSet()) { MenuStructure.sideKey(it) }
        if (keys.isEmpty()) return emptyMap()
        val hidden = hiddenPhotos.value
        val loaded = community.sidePhotos(keys).mapValues { (_, paths) -> paths.filterNot { it in hidden } }
        // A side's pictures go by its name, whichever canteen serves it, so they add
        // up. Nothing back is also what a failed request looks like: keep what's there.
        if (loaded.isNotEmpty()) _sidePhotos.value = _sidePhotos.value - keys + loaded
        return _sidePhotos.value.filterKeys { it in keys }
    }

    /** Whether this install accepted the photo rules (shown before the first upload). */
    private val _photoTermsAccepted = MutableStateFlow(settings.getBoolean(PHOTO_TERMS_KEY, false))
    val photoTermsAccepted: StateFlow<Boolean> = _photoTermsAccepted.asStateFlow()

    fun acceptPhotoTerms() {
        settings.putBoolean(PHOTO_TERMS_KEY, true)
        _photoTermsAccepted.value = true
    }

    /** Guest photos this install reported: never shown here again, whatever the server says. */
    private val _hiddenPhotos = MutableStateFlow(
        settings.getStringOrNull(HIDDEN_PHOTOS_KEY).orEmpty().split(",").filter { it.isNotBlank() }.toSet(),
    )
    val hiddenPhotos: StateFlow<Set<String>> = _hiddenPhotos.asStateFlow()

    /** Reports a guest photo and hides it here; false when the report didn't reach the server. */
    suspend fun reportPhoto(path: String, reason: String): Boolean {
        if (community.reportPhoto(path, reason) == null) return false
        // Newest last; old entries can go, their photos are long out of the galleries.
        val hidden = (_hiddenPhotos.value - path + path).toList().takeLast(MAX_HIDDEN_PHOTOS).toSet()
        _hiddenPhotos.value = hidden
        settings.putString(HIDDEN_PHOTOS_KEY, hidden.joinToString(","))
        patchMeals { meal -> if (path in meal.photoPaths) meal.copy(photoPaths = meal.photoPaths - path) else meal }
        _sidePhotos.value = _sidePhotos.value.mapValues { (_, paths) -> paths - path }
        return true
    }

    /**
     * Guest photos this install uploaded and can delete. Kept on the device and
     * matched with the server once per start ([refreshMyPhotos]), which also
     * knows the ones uploaded before the app kept this list.
     */
    private val _myPhotos = MutableStateFlow(
        settings.getStringOrNull(MY_PHOTOS_KEY).orEmpty().split(",").filter { it.isNotBlank() }.toSet(),
    )
    val myPhotos: StateFlow<Set<String>> = _myPhotos.asStateFlow()
    private var myPhotosChecked = false

    private fun saveMyPhotos(paths: Set<String>) {
        val kept = paths.toList().takeLast(MAX_MY_PHOTOS).toSet()
        _myPhotos.value = kept
        settings.putString(MY_PHOTOS_KEY, kept.joinToString(","))
    }

    /** Asks the server which photos are this install's. Only installs that accepted the photo rules can have any. */
    private fun refreshMyPhotos(scope: CoroutineScope) {
        if (myPhotosChecked || !_photoTermsAccepted.value) return
        myPhotosChecked = true
        scope.launch {
            val paths = community.myPhotoPaths()
            if (paths == null) myPhotosChecked = false else saveMyPhotos(paths.reversed().toSet())
        }
    }

    /** Deletes a photo this install uploaded, for everyone; false when the server didn't confirm it. */
    suspend fun deleteOwnPhoto(path: String): Boolean {
        if (!community.deleteOwnPhoto(path)) return false
        saveMyPhotos(_myPhotos.value - path)
        // Copies of the menu on the device may still list it until their next reload.
        val hidden = (_hiddenPhotos.value - path + path).toList().takeLast(MAX_HIDDEN_PHOTOS).toSet()
        _hiddenPhotos.value = hidden
        settings.putString(HIDDEN_PHOTOS_KEY, hidden.joinToString(","))
        patchMeals { meal -> if (path in meal.photoPaths) meal.copy(photoPaths = meal.photoPaths - path) else meal }
        _sidePhotos.value = _sidePhotos.value.mapValues { (_, paths) -> paths - path }
        return true
    }

    /** Drops photos this install reported from freshly loaded menus. */
    private fun List<MealDate>.withoutHiddenPhotos(): List<MealDate> {
        val hidden = _hiddenPhotos.value
        if (hidden.isEmpty()) return this
        return map { md ->
            val meal = md.meals
            if (meal != null && meal.photoPaths.any { it in hidden }) {
                md.copy(meals = meal.copy(photoPaths = meal.photoPaths.filterNot { it in hidden }))
            } else md
        }
    }

    suspend fun uploadSidePhoto(name: String, jpeg: ByteArray): UploadResult {
        val result = community.uploadSidePhoto(name, jpeg)
        if (result is UploadResult.Approved) {
            saveMyPhotos(_myPhotos.value + result.photoPath)
            loadPhotoInfo(listOf(result.photoPath))
            val key = MenuStructure.sideKey(name)
            _sidePhotos.value += key to (listOf(result.photoPath) + _sidePhotos.value[key].orEmpty()).take(MAX_PHOTOS)
        }
        return result
    }

    // ─── who took a photo, how often it was seen, the leaderboard ───

    /** For updates that outlive the screen that started them (view counts, photo info). */
    private val background = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private val _photoInfo = MutableStateFlow<Map<String, PhotoInfo>>(emptyMap())
    /** Photographer (and for own photos the views) by photo path, for the photos shown so far. */
    val photoInfo: StateFlow<Map<String, PhotoInfo>> = _photoInfo.asStateFlow()
    private val photoInfoAsked = mutableMapOf<String, Instant>()

    /** Looks up who took these photos. Own ones are asked again after a minute, for a fresh view count. */
    fun loadPhotoInfo(paths: Collection<String>) {
        val now = Clock.System.now()
        val wanted = paths.distinct().filter { path ->
            val asked = photoInfoAsked[path] ?: return@filter true
            val mine = path in _myPhotos.value || _photoInfo.value[path]?.mine == true
            mine && now - asked > PHOTO_INFO_REFRESH
        }
        if (wanted.isEmpty()) return
        wanted.forEach { photoInfoAsked[it] = now }
        background.launch {
            val info = community.photoInfo(wanted)
            if (info == null) {
                wanted.forEach { photoInfoAsked.remove(it) }
                return@launch
            }
            _photoInfo.value += info.associateBy { it.path }
            // Uploaded on another install of the same person isn't possible, but
            // a photo the server says is ours belongs on the list to delete from.
            val mine = info.filter { it.mine }.map { it.path }
            if (mine.any { it !in _myPhotos.value }) saveMyPhotos(_myPhotos.value + mine)
        }
    }

    /** This install's photographer number, once the server has told us (see [com.lkaesberg.mensaapp.data.PhotographerNames]). */
    fun myPhotographer(): Int? =
        _myPhotoStats.value?.photographer ?: _photoInfo.value.values.firstOrNull { it.mine }?.photographer

    /** Guest photos this install already counted as seen; kept so a photo counts once per person. */
    private val seenPhotos = LinkedHashSet(
        settings.getStringOrNull(SEEN_PHOTOS_KEY).orEmpty().split(",").filter { it.isNotBlank() },
    )
    private val pendingViews = LinkedHashSet<String>()
    private var viewsFlush: Job? = null

    /**
     * A guest photo was on screen. Counted once per install, never for one's
     * own photos, and sent in batches a few seconds later. Offline, the views
     * are sent again the next time a guest photo shows.
     */
    fun notePhotoSeen(path: String) {
        if (path in seenPhotos || path in _myPhotos.value) return
        // Already waiting after a failed send: this view tries again.
        pendingViews += path
        if (viewsFlush?.isActive == true) return
        viewsFlush = background.launch {
            delay(VIEWS_FLUSH_DELAY)
            val batch = pendingViews.toList()
            if (batch.isEmpty() || !community.recordViews(batch)) return@launch
            pendingViews.removeAll(batch.toSet())
            seenPhotos.addAll(batch)
            while (seenPhotos.size > MAX_SEEN_PHOTOS) seenPhotos.remove(seenPhotos.first())
            settings.putString(SEEN_PHOTOS_KEY, seenPhotos.joinToString(","))
        }
    }

    private val likesInFlight = mutableSetOf<String>()

    /**
     * Likes someone else's photo, or takes the like back. Shows at once and is
     * put back if the server says no. The dish's photo order follows on the
     * next refresh, not while the gallery is open.
     */
    fun togglePhotoLike(path: String) {
        val before = _photoInfo.value[path] ?: return
        if (before.mine || path in _myPhotos.value || path in likesInFlight) return
        val liked = !before.liked
        likesInFlight += path
        _photoInfo.value += path to before.copy(
            liked = liked,
            likes = (before.likes + if (liked) 1 else -1).coerceAtLeast(0),
        )
        background.launch {
            val likes = community.setPhotoLike(path, liked)
            likesInFlight -= path
            val now = _photoInfo.value[path] ?: return@launch
            _photoInfo.value += path to
                if (likes == null) now.copy(liked = before.liked, likes = before.likes) else now.copy(likes = likes)
        }
    }

    private val _leaderboard = MutableStateFlow<Map<LeaderboardKey, List<LeaderboardRow>>>(emptyMap())
    /** The photographers' leaderboard by period (the last 7 days, or all time) and by what it ranks. */
    val leaderboard: StateFlow<Map<LeaderboardKey, List<LeaderboardRow>>> = _leaderboard.asStateFlow()
    private val _myPhotoStats = MutableStateFlow<PhotoStats?>(null)
    val myPhotoStats: StateFlow<PhotoStats?> = _myPhotoStats.asStateFlow()

    /** Loads one leaderboard and this install's numbers; false without an answer. */
    suspend fun loadLeaderboard(key: LeaderboardKey): Boolean {
        val rows = community.leaderboard(key.days, key.byLikes)
        community.myStats()?.let { _myPhotoStats.value = it }
        if (rows == null) return false
        _leaderboard.value += key to rows
        return true
    }

    private val _photoStatsOn = MutableStateFlow(settings.getBoolean(PHOTO_STATS_KEY, true))
    /** On the leaderboard and getting the weekly report: one setting for both. */
    val photoStatsOn: StateFlow<Boolean> = _photoStatsOn.asStateFlow()

    fun setPhotoStatsOn(on: Boolean) {
        settings.putBoolean(PHOTO_STATS_KEY, on)
        settings.putBoolean(PHOTO_STATS_SYNCED_KEY, false)
        _photoStatsOn.value = on
        notificationScheduler.setWeeklyPhotoReport(on)
        _leaderboard.value = emptyMap()
        syncPhotoStatsSetting(background)
    }

    /** Tells the server about a changed leaderboard setting, and arms or disarms the weekly report. */
    private fun syncPhotoStatsSetting(scope: CoroutineScope) {
        notificationScheduler.setWeeklyPhotoReport(_photoStatsOn.value)
        if (settings.getBoolean(PHOTO_STATS_SYNCED_KEY, true)) return
        scope.launch {
            if (community.setLeaderboardHidden(!_photoStatsOn.value)) {
                settings.putBoolean(PHOTO_STATS_SYNCED_KEY, true)
                community.myStats()?.let { _myPhotoStats.value = it }
            }
        }
    }

    /** Applies a change to one dish everywhere it's cached, so screens update without a reload. */
    private fun patchMeal(mealId: String, change: (Meal) -> Meal) =
        patchMeals { meal -> if (meal.id == mealId) change(meal) else meal }

    private fun patchMeals(change: (Meal) -> Meal) {
        fun List<MealDate>.patched() = map { md ->
            val meal = md.meals ?: return@map md
            val changed = change(meal)
            if (changed !== meal) md.copy(meals = changed) else md
        }
        _mealsByDate.value = _mealsByDate.value.mapValues { it.value.patched() }
        _history.value = _history.value.patched()
        _upcomingAcrossCanteens.value = _upcomingAcrossCanteens.value.mapValues { it.value.patched() }
    }

    // ─── loading: the device's copy first, the server for what has got old ───

    private var startJob: Job? = null
    private var restored = false

    /**
     * Start-up and every return to the app: what the device kept from the last
     * run goes up first, then whatever has passed its [ShelfLife] is fetched
     * again. [force] fetches all of it, whatever its age.
     */
    fun loadCanteens(scope: CoroutineScope, force: Boolean = false): Job {
        startJob?.takeIf { it.isActive && !force }?.let { return it }
        return scope.launch {
            restoreFromDevice()
            val requests = mutableListOf<Job?>()
            requests += refreshHoursAndOccupancy(this, force)
            refreshMyPhotos(this)
            syncPhotoStatsSetting(this)
            if (deviceSync.linked.value) launch {
                deviceSync.pull()
                refreshFromOtherDevices()
            }
            // A canteen from the last run: its menu doesn't wait for the canteen list.
            if (_selectedCanteen.value != null) {
                requests += loadMealsForSelected(this, force)
                requests += loadPricesForSelected(this, force)
            }
            refresh(this, OfflineCache.CANTEENS, ShelfLife.basics, force) {
                // Only the Mensen: the repository leaves out the cafés.
                val list = try {
                    repository.fetchCanteens()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    println("Error fetching canteens: ${e.message}")
                    // Without a list from an earlier run there is nothing to show.
                    if (_canteens.value.isEmpty()) _loadFailed.value = true
                    return@refresh false
                }
                _canteens.value = list
                cache.write(OfflineCache.CANTEENS, ListSerializer(Canteen.serializer()), list)
                true
            }?.join()
            // First start, or the selected canteen is gone from the list.
            val list = _canteens.value
            if (list.isNotEmpty() && list.none { it.id == _selectedCanteen.value?.id }) {
                pickCanteen(list)?.let { selectCanteen(this, it) }
            }
            // Done when the answers are in, also those someone else had asked for before.
            requests.filterNotNull().joinAll()
        }.also { startJob = it }
    }

    /** The canteen picked last, else Zentralmensa, else the first one. */
    private fun pickCanteen(list: List<Canteen>): Canteen? {
        val rememberedSlug = settings.getStringOrNull("selected_canteen_slug")
        return list.firstOrNull {
            rememberedSlug != null && CanteenStaticData.matchFor(it.name)?.slug == rememberedSlug
        } ?: list.firstOrNull { CanteenStaticData.matchFor(it.name)?.slug == "zentral" }
            ?: list.firstOrNull()
    }

    /** Once per start: canteens, opening hours and the last menu as the device kept them. */
    private suspend fun restoreFromDevice() {
        if (restored) return
        restored = true
        cache.read(OfflineCache.CANTEENS, ListSerializer(Canteen.serializer()))?.let { saved ->
            if (_canteens.value.isEmpty() && saved.value.isNotEmpty()) {
                _canteens.value = saved.value
                fetchedAt[OfflineCache.CANTEENS] = saved.at
            }
        }
        cache.read(OfflineCache.HOURS, ListSerializer(CanteenHours.serializer()))?.let { saved ->
            if (_canteenHours.value.isEmpty() && saved.value.isNotEmpty()) {
                _canteenHours.value = saved.value.groupBy { it.canteenId }
                fetchedAt[OfflineCache.HOURS] = saved.at
            }
        }
        cache.read(OfflineCache.OCCUPANCY_PROFILE, ListSerializer(OccupancySlot.serializer()))?.let { saved ->
            if (_occupancyProfile.value.isEmpty() && saved.value.isNotEmpty()) {
                _occupancyProfile.value = saved.value.groupBy { it.canteenId }
                fetchedAt[OfflineCache.OCCUPANCY_PROFILE] = saved.at
            }
        }
        val canteen = _selectedCanteen.value
            ?: pickCanteen(_canteens.value)?.also { _selectedCanteen.value = it }
            ?: return
        val saved = cache.read(OfflineCache.PLAN, SavedPlan.serializer())?.takeIf { it.value.canteenId == canteen.id } ?: return
        val today = Clock.System.todayIn(TimeZone.currentSystemDefault())
        val plan = planFromSaved(saved.value.rows, today).mapValues { it.value.withoutHiddenPhotos() }
        // Still that canteen, and nothing newer has come in meanwhile.
        if (plan.isEmpty() || _selectedCanteen.value?.id != canteen.id || mealsCanteenId != null) return
        _mealsByDate.value = plan
        mealsCanteenId = canteen.id
        val hidden = hiddenPhotos.value
        _sidePhotos.value = saved.value.sidePhotos.mapValues { (_, paths) -> paths.filterNot { it in hidden } } + _sidePhotos.value
        fetchedAt[planKey(canteen.id)] = saved.at
    }

    fun selectCanteen(scope: CoroutineScope, canteen: Canteen) {
        _selectedCanteen.value = canteen
        CanteenStaticData.matchFor(canteen.name)?.let {
            settings.putString("selected_canteen_slug", it.slug)
        }
        loadMealsForSelected(scope)
        loadPricesForSelected(scope)
    }

    /** Plans of the canteens looked at this session, newest last, so switching back is instant. */
    private val seenPlans = LinkedHashMap<String, Map<LocalDate, List<MealDate>>>()

    private fun rememberPlan(canteenId: String, plan: Map<LocalDate, List<MealDate>>) {
        seenPlans.remove(canteenId)
        seenPlans[canteenId] = plan
        while (seenPlans.size > SEEN_PLANS) seenPlans.remove(seenPlans.keys.first())
    }

    /**
     * Another canteen's plan is on screen: keep it for later and put up the
     * selected one's from earlier this session. Nothing rather than the wrong
     * canteen's menu when it hasn't been seen yet.
     */
    private fun showRememberedPlan(canteen: Canteen) {
        mealsCanteenId?.let { shown -> if (_mealsByDate.value.isNotEmpty()) rememberPlan(shown, _mealsByDate.value) }
        val plan = seenPlans[canteen.id]?.mapValues { it.value.withoutHiddenPhotos() }
        _mealsByDate.value = plan.orEmpty()
        mealsCanteenId = canteen.id.takeIf { plan != null }
        _loadFailed.value = false
    }

    /**
     * The selected canteen's menu: what's known of it at once, then from the
     * server when that is older than its shelf life (minutes while lunch is
     * served, see [ShelfLife.plan]) or [force]d.
     */
    fun loadMealsForSelected(scope: CoroutineScope, force: Boolean = false): Job? {
        val canteen = _selectedCanteen.value ?: return null
        if (mealsCanteenId != canteen.id) showRememberedPlan(canteen)
        val now = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())
        return refresh(scope, planKey(canteen.id), ShelfLife.plan(now), force) {
            plansLoading++
            _refreshing.value = true
            val plan = try {
                val fetched = repository.fetchMealsForCanteen(canteen.id, pastDays = FEED_PAST_DAYS)
                    .mapValues { it.value.withoutHiddenPhotos() }
                // The user may have moved on to another canteen while this one loaded.
                if (_selectedCanteen.value?.id == canteen.id) {
                    _mealsByDate.value = fetched
                    mealsCanteenId = canteen.id
                    _loadFailed.value = false
                } else {
                    rememberPlan(canteen.id, fetched)
                }
                fetched
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                println("Error fetching meals for canteen ${canteen.id}: ${e.message}")
                // What's on screen stays: this canteen's last known plan, or nothing.
                if (_selectedCanteen.value?.id == canteen.id) _loadFailed.value = true
                null
            } finally {
                if (--plansLoading == 0) _refreshing.value = false
            }
            if (plan == null) return@refresh false
            val sidePhotos = loadSidePhotos(plan)
            // The copy for the next start is the menu of the canteen picked last.
            if (_selectedCanteen.value?.id == canteen.id) {
                cache.write(OfflineCache.PLAN, SavedPlan.serializer(), SavedPlan(canteen.id, plan.values.flatten(), sidePhotos))
            }
            true
        }
    }

    /** Price lists by canteen, as loaded or read back this session. */
    private val seenPrices = mutableMapOf<String, List<CanteenPrice>>()

    private fun showPrices(canteen: Canteen, prices: List<CanteenPrice>) {
        seenPrices[canteen.id] = prices
        if (_selectedCanteen.value?.id == canteen.id) _canteenPrices.value = prices
    }

    fun loadPricesForSelected(scope: CoroutineScope, force: Boolean = false): Job? {
        val canteen = _selectedCanteen.value ?: return null
        // Never another canteen's price list under this one's dishes.
        _canteenPrices.value = seenPrices[canteen.id].orEmpty()
        val key = OfflineCache.prices(canteen.id)
        return refresh(scope, key, ShelfLife.basics, force) {
            if (canteen.id !in seenPrices) {
                cache.read(key, ListSerializer(CanteenPrice.serializer()))?.let { saved ->
                    showPrices(canteen, saved.value)
                    fetchedAt[key] = saved.at
                    if (!force && isFresh(key, ShelfLife.basics)) return@refresh false
                }
            }
            // No list is an answer too: the dishes carry their own prices.
            val prices = answer("prices") { repository.fetchCanteenPrices(canteen.id) } ?: return@refresh false
            showPrices(canteen, prices)
            cache.write(key, ListSerializer(CanteenPrice.serializer()), prices)
            true
        }
    }

    /** Whose past servings [history] holds, and how many days back. */
    private var historyOf: Pair<String, Int>? = null

    fun loadHistoryForSelected(scope: CoroutineScope, sinceDays: Int = 90) {
        val canteen = _selectedCanteen.value ?: return
        val wanted = canteen.id to sinceDays
        val key = "history_${canteen.id}_$sinceDays"
        if (historyOf != wanted) {
            // Another canteen's servings say nothing about this one's dishes.
            if (historyOf?.first != canteen.id) _history.value = emptyList()
            fetchedAt.remove(key)
        }
        // Every dish's page asks for this; inside its shelf life the loaded one does.
        refresh(scope, key, ShelfLife.history) {
            val rows = answer("history") { repository.fetchMealsHistory(canteen.id, sinceDays) } ?: return@refresh false
            if (_selectedCanteen.value?.id != canteen.id) return@refresh false
            _history.value = rows.withoutHiddenPhotos()
            historyOf = wanted
            true
        }
    }

    /** The offline screen's button: everything again, whatever its age. */
    fun refreshAll(scope: CoroutineScope) {
        loadCanteens(scope, force = true)
    }

    /** Pulling the menu down: as [refreshAll], with [reloading] on until the answers are in. */
    fun reload(scope: CoroutineScope) {
        if (_reloading.value) return
        _reloading.value = true
        scope.launch {
            try {
                val started = Clock.System.now()
                loadCanteens(this, force = true).join()
                // An answer that is there at once (no network) still gets the
                // indicator a moment on screen, so the pull visibly did something.
                delay(RELOAD_SHOWN_AT_LEAST - (Clock.System.now() - started))
            } finally {
                _reloading.value = false
            }
        }
    }

    // ─── canteen status (DB hours first, fall back to CanteenStaticData) ───

    private fun nowDt(): LocalDateTime =
        Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())

    private fun parseDbTime(s: String?): LocalTime? {
        if (s.isNullOrBlank()) return null
        val parts = s.split(":")
        return runCatching {
            LocalTime(parts[0].toInt(), parts[1].toInt())
        }.getOrNull()
    }

    private sealed class TodayHours {
        data class Open(val open: LocalTime, val close: LocalTime) : TodayHours()
        object ClosedToday : TodayHours()
        object Unknown : TodayHours()
    }

    private fun dbHoursForToday(canteen: Canteen, dow: DayOfWeek): TodayHours {
        val rows = _canteenHours.value[canteen.id] ?: return TodayHours.Unknown
        val row = rows.firstOrNull { it.dayOfWeek == dow.isoDayNumber }
            ?: return TodayHours.Unknown
        val open = parseDbTime(row.openTime)
        val close = parseDbTime(row.closeTime)
        // NULL open/close on an existing row = "closed today" per the schema.
        // Distinct from Unknown (no row at all), where we fall back to static.
        return if (open != null && close != null) TodayHours.Open(open, close)
        else TodayHours.ClosedToday
    }

    fun openNow(canteen: Canteen): Boolean {
        val now = nowDt()
        return when (val r = dbHoursForToday(canteen, now.date.dayOfWeek)) {
            is TodayHours.Open -> now.time >= r.open && now.time < r.close
            TodayHours.ClosedToday -> false
            TodayHours.Unknown -> CanteenStaticData.matchFor(canteen.name)
                ?.let { CanteenStaticData.openNow(it, now) } ?: false
        }
    }

    fun pastClosingTime(canteen: Canteen): Boolean {
        val now = nowDt()
        return when (val r = dbHoursForToday(canteen, now.date.dayOfWeek)) {
            is TodayHours.Open -> now.time >= r.close
            TodayHours.ClosedToday -> true   // closed all day → effectively past closing
            TodayHours.Unknown -> CanteenStaticData.matchFor(canteen.name)
                ?.let { CanteenStaticData.pastClosingTime(it, now) } ?: true
        }
    }

    fun closesAt(canteen: Canteen): String? {
        val now = nowDt()
        return when (val r = dbHoursForToday(canteen, now.date.dayOfWeek)) {
            is TodayHours.Open -> "${r.close.hour.toString().padStart(2, '0')}:${r.close.minute.toString().padStart(2, '0')}"
            TodayHours.ClosedToday -> null
            TodayHours.Unknown -> CanteenStaticData.matchFor(canteen.name)
                ?.let { CanteenStaticData.closesAt(it, now) }
        }
    }

    /**
     * Open/close times for a canteen on a specific date, DB-first with the
     * legacy static fallback. Returns null when the canteen is closed that
     * day (or hours aren't known). Used by the feed to derive Mittag /
     * Nachmittag time ranges instead of hardcoding them.
     */
    fun openCloseFor(canteen: Canteen, date: LocalDate): Pair<LocalTime, LocalTime>? {
        val isoDow = date.dayOfWeek.isoDayNumber
        val rows = _canteenHours.value[canteen.id]
        if (rows != null) {
            val row = rows.firstOrNull { it.dayOfWeek == isoDow }
            val open = parseDbTime(row?.openTime)
            val close = parseDbTime(row?.closeTime)
            return if (open != null && close != null) open to close else null
        }
        // Static fallback when canteen_hours hasn't synced yet.
        val info = CanteenStaticData.matchFor(canteen.name) ?: return null
        val entry = info.hours.firstOrNull { date.dayOfWeek in it.days } ?: return null
        val open = entry.openTime ?: return null
        val close = entry.closeTime ?: return null
        return open to close
    }

    /**
     * `true` if it's currently before the canteen's opening time today.
     * Used to suppress the deactivated-meal "greyed out" styling in the
     * feed: meals that the scraper has marked deactivated for today should
     * still render at full opacity until the canteen has actually opened —
     * up to that point the menu is mutable upstream.
     */
    fun beforeOpeningToday(canteen: Canteen): Boolean {
        val now = nowDt()
        return when (val r = dbHoursForToday(canteen, now.date.dayOfWeek)) {
            is TodayHours.Open -> now.time < r.open
            TodayHours.ClosedToday -> false
            TodayHours.Unknown -> CanteenStaticData.matchFor(canteen.name)
                ?.let { ci ->
                    val entry = ci.hours.firstOrNull { now.date.dayOfWeek in it.days }
                    val open = entry?.openTime
                    open != null && now.time < open
                } ?: false
        }
    }

    /**
     * Full weekly schedule for a canteen, DB-first with static fallback when
     * `mensa-hours-sync` hasn't populated `canteen_hours` yet. Uses [labels]
     * (locale-aware short weekday names) for the "Mo–Do" labels.
     */
    fun hoursLinesFor(
        canteen: Canteen,
        labels: List<String>,
        closedLabel: String,
    ): List<com.lkaesberg.mensaapp.data.HoursLine> {
        val rows = _canteenHours.value[canteen.id]
        if (!rows.isNullOrEmpty()) {
            return com.lkaesberg.mensaapp.data.HoursDisplay.groupAll(rows, labels, closedLabel)
        }
        val info = CanteenStaticData.matchFor(canteen.name) ?: return emptyList()
        return com.lkaesberg.mensaapp.data.HoursDisplay.fromStatic(info.hours)
    }

    /** One-line view for today; used in the picker for non-active canteens. */
    fun todayHoursLineFor(
        canteen: Canteen,
        labels: List<String>,
        closedLabel: String,
    ): com.lkaesberg.mensaapp.data.HoursLine? {
        val today = nowDt().date.dayOfWeek
        val rows = _canteenHours.value[canteen.id]
        if (!rows.isNullOrEmpty()) {
            return com.lkaesberg.mensaapp.data.HoursDisplay.lineForToday(
                rows = rows,
                today = today,
                weekdayShortLabels = labels,
                closedLabel = closedLabel,
            )
        }
        // Static fallback: pick the entry whose `days` set covers today.
        val info = CanteenStaticData.matchFor(canteen.name) ?: return null
        val match = info.hours.firstOrNull { today in it.days } ?: return null
        return com.lkaesberg.mensaapp.data.HoursLine(
            daysLabel = labels[today.ordinal],
            timeLabel = match.time,
            days = setOf(today),
        )
    }

    /**
     * Fetch the upcoming few days for *every* canteen so the FavoritesScreen
     * can show "next: heute · Zentralmensa" even when the user is browsing a
     * different mensa, and so the notification preview matches the worker's
     * cross-canteen scan.
     */
    fun loadUpcomingAcrossCanteens(scope: CoroutineScope) {
        // Every canteen's plan: asked for by three screens, fetched once per shelf life.
        refresh(scope, UPCOMING, ShelfLife.plan) {
            val list = canteens.value.ifEmpty { repository.getCanteens().also { _canteens.value = it } }
            val combined = mutableMapOf<Pair<Canteen, LocalDate>, List<MealDate>>()
            for (canteen in list) {
                val perDate = repository.getMealsForCanteen(canteen.id)
                for ((date, meals) in perDate) {
                    combined[canteen to date] = meals
                }
            }
            // Nothing at all is what being offline looks like: keep what's there.
            if (combined.isEmpty()) return@refresh false
            _upcomingAcrossCanteens.value = combined.mapValues { it.value.withoutHiddenPhotos() }
            true
        }
    }
}

private fun Settings.getStringOrNull(key: String): String? =
    if (hasKey(key)) getString(key, "") else null

/** One leaderboard: the last [days] days (null: all time), ranked by views or by likes. */
data class LeaderboardKey(val days: Int?, val byLikes: Boolean)
