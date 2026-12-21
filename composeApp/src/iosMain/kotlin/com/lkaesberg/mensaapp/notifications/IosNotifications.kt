@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package com.lkaesberg.mensaapp.notifications

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.lkaesberg.mensaapp.FavoritesManager
import com.lkaesberg.mensaapp.MealsRepository
import com.lkaesberg.mensaapp.SupabaseProvider
import com.lkaesberg.mensaapp.community.CommunityRepository
import com.lkaesberg.mensaapp.community.deviceIdFrom
import com.lkaesberg.mensaapp.createAppSettings
import com.lkaesberg.mensaapp.data.Locale
import com.lkaesberg.mensaapp.data.PhotographerNames
import com.lkaesberg.mensaapp.i18n.stringsFor
import com.russhwolf.settings.Settings
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.number
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import platform.BackgroundTasks.BGAppRefreshTaskRequest
import platform.BackgroundTasks.BGTask
import platform.BackgroundTasks.BGTaskScheduler
import platform.Foundation.NSDate
import platform.Foundation.NSDateComponents
import platform.Foundation.NSError
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationDidBecomeActiveNotification
import platform.UIKit.UIApplicationDidEnterBackgroundNotification
import platform.UIKit.UIBackgroundTaskInvalid
import platform.UserNotifications.UNAuthorizationOptionAlert
import platform.UserNotifications.UNAuthorizationOptionBadge
import platform.UserNotifications.UNAuthorizationOptionSound
import platform.UserNotifications.UNAuthorizationStatusAuthorized
import platform.UserNotifications.UNAuthorizationStatusEphemeral
import platform.UserNotifications.UNAuthorizationStatusProvisional
import platform.UserNotifications.UNCalendarNotificationTrigger
import platform.UserNotifications.UNMutableNotificationContent
import platform.UserNotifications.UNNotification
import platform.UserNotifications.UNNotificationPresentationOptionBanner
import platform.UserNotifications.UNNotificationPresentationOptionList
import platform.UserNotifications.UNNotificationPresentationOptionSound
import platform.UserNotifications.UNNotificationPresentationOptions
import platform.UserNotifications.UNNotificationRequest
import platform.UserNotifications.UNNotificationSound
import platform.UserNotifications.UNUserNotificationCenter
import platform.UserNotifications.UNUserNotificationCenterDelegateProtocol
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import kotlin.time.Clock

/**
 * Notifications on iOS, without a server. iOS doesn't let an app wake up at a
 * set time to look at the menu, so instead of Android's daily check the
 * favourite reminders are worked out ahead and handed to iOS as scheduled
 * local notifications: whenever the app opens or goes to the background, when
 * the settings change, and when iOS grants a background refresh. The menu is
 * out several days ahead, so each day with a starred dish gets its reminder
 * at the chosen hour even if the app isn't opened again.
 *
 * The weekly photo report needs that week's numbers, so it can only be sent
 * from a background refresh on Sunday evening (or by Monday noon), which iOS
 * grants when it sees fit: best effort.
 */
object IosNotifications {
    /** Also listed under BGTaskSchedulerPermittedIdentifiers in iosApp/Info.plist. */
    const val REFRESH_TASK = "com.lkaesberg.mensaapp.refresh"
    private const val FAVORITE_PREFIX = "fav|"
    private const val TEST_ID = "test"
    private const val REPORT_ID = "photo-report"
    /** iOS keeps at most 64 pending notifications per app; one per day is far below. */
    private const val MAX_PENDING = 60
    /** Reminders handed to iOS, "key=epochSeconds" per line; past ones count as sent. */
    private const val PLANNED_KEY = "ios_notif_planned"
    /** The Sunday whose report was sent last. */
    private const val REPORT_WEEK_KEY = "ios_photo_report_week"
    private const val REPORT_HOUR = 18

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val center get() = UNUserNotificationCenter.currentNotificationCenter()
    private val rescheduling = Mutex()
    private var started = false
    /** What the last plan was made from, and when: coming back to the app re-plans only when it changed or an hour passed. */
    private var lastPlan: Pair<String, Long>? = null

    /**
     * Whether the user allowed notifications, as of the last look (iOS only
     * answers asynchronously). Compose state, so the settings screen's
     * "turned off in Settings" hint goes away once it's allowed.
     */
    var permitted: Boolean by mutableStateOf(false)
        private set

    // Kept here: the notification centre holds its delegate weakly.
    private val delegate = ForegroundPresenter()

    /** From the app's start (iOSApp.init): before launch ends, as BGTaskScheduler requires. */
    fun start() {
        if (started) return
        started = true
        center.delegate = delegate
        BGTaskScheduler.sharedScheduler.registerForTaskWithIdentifier(REFRESH_TASK, usingQueue = null) { task ->
            if (task != null) onBackgroundRefresh(task)
        }
        val notifications = NSNotificationCenter.defaultCenter
        notifications.addObserverForName(UIApplicationDidBecomeActiveNotification, null, NSOperationQueue.mainQueue) { _ ->
            refreshPermission { if (it) rescheduleInBackground(force = false) }
        }
        // Favourites starred during this visit: plan them before iOS suspends the app.
        notifications.addObserverForName(UIApplicationDidEnterBackgroundNotification, null, NSOperationQueue.mainQueue) { _ ->
            val app = UIApplication.sharedApplication
            var taskId = UIBackgroundTaskInvalid
            taskId = app.beginBackgroundTaskWithExpirationHandler { app.endBackgroundTask(taskId) }
            scope.launch {
                runCatching { reschedule(force = false) }
                submitRefresh()
                dispatch_async(dispatch_get_main_queue()) { app.endBackgroundTask(taskId) }
            }
        }
        refreshPermission { }
    }

    fun refreshPermission(then: (Boolean) -> Unit) {
        center.getNotificationSettingsWithCompletionHandler { settings ->
            val status = settings?.authorizationStatus
            val allowed = status == UNAuthorizationStatusAuthorized ||
                status == UNAuthorizationStatusProvisional ||
                status == UNAuthorizationStatusEphemeral
            onMain {
                permitted = allowed
                then(allowed)
            }
        }
    }

    /** Asks once (iOS shows its dialog only the first time); [onResult] on the main thread. */
    fun requestPermission(onResult: (Boolean) -> Unit) {
        val options = UNAuthorizationOptionAlert or UNAuthorizationOptionSound or UNAuthorizationOptionBadge
        center.requestAuthorizationWithOptions(options) { granted, error ->
            if (error != null) println("[ios] notification permission: ${error.localizedDescription}")
            onMain {
                permitted = granted
                if (granted) rescheduleInBackground()
                onResult(granted)
            }
        }
    }

    /** [sendNow]: today's reminder right away ("Push jetzt prüfen") instead of at the chosen hour. */
    fun rescheduleInBackground(force: Boolean = true, sendNow: Boolean = false): Job = scope.launch {
        runCatching { reschedule(force, sendNow) }.onFailure { println("[ios] reminders not planned: ${it.message}") }
        submitRefresh()
    }

    /** A sample reminder right now. */
    fun sendTest(): Boolean {
        if (!permitted) return false
        val strings = stringsFor(Locale.fromTag(createAppSettings().stringOrNull("locale")))
        val sample = sampleFavoriteNotification(strings, Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()).date)
        val content = UNMutableNotificationContent().apply {
            setTitle(sample.title)
            setBody(sample.body)
            setSound(UNNotificationSound.defaultSound)
            setThreadIdentifier("favorites")
        }
        center.addNotificationRequest(UNNotificationRequest.requestWithIdentifier(TEST_ID, content, null), null)
        return true
    }

    fun cancelFavorites() {
        scope.launch {
            rescheduling.withLock {
                removePendingFavorites(keep = emptySet())
                lastPlan = null
            }
        }
    }

    /**
     * Plans the favourite reminders anew: fetches the menu, drops the pending
     * ones and hands iOS the next ones. Offline, the pending ones stay.
     */
    private suspend fun reschedule(force: Boolean = true, sendNow: Boolean = false) = rescheduling.withLock {
        val settings = createAppSettings()
        if (!settings.getBoolean("notif_favorites", false) || !permitted) {
            removePendingFavorites(keep = emptySet())
            lastPlan = null
            return@withLock
        }
        val signature = listOf("notif_time_hour", "user_role", "notif_only_home", "selected_canteen_slug", "disabled_canteens", "locale")
            .joinToString("|") { settings.stringOrNull(it) ?: settings.intOrNull(it)?.toString() ?: settings.boolOrNull(it)?.toString().orEmpty() } +
            "|" + FavoritesManager(settings).favorites.value.sorted().joinToString(",")
        val nowEpoch = Clock.System.now().epochSeconds
        val last = lastPlan
        if (!force && !sendNow && last != null && last.first == signature && nowEpoch - last.second < 3600) return@withLock
        val tz = TimeZone.currentSystemDefault()
        val nowInstant = Clock.System.now()
        val now = nowInstant.toLocalDateTime(tz)
        val today = now.date
        val hour = settings.getInt("notif_time_hour", 9).coerceIn(0, 23)
        val favorites = FavoritesManager(settings).favorites.value

        // Sent: what earlier runs handed to iOS for a time now past, plus Android-style records.
        val nowSeconds = nowInstant.epochSeconds
        val planned = settings.lines(PLANNED_KEY).mapNotNull { line ->
            val key = line.substringBeforeLast('=', "")
            val at = line.substringAfterLast('=').toLongOrNull()
            if (key.isEmpty() || at == null) null else key to at
        }
        val sent = (settings.lines(SENT_REMINDERS_KEY) + planned.filter { it.second <= nowSeconds }.map { it.first })
            .filter { entry -> runCatching { LocalDate.parse(entry.substringBefore('|')) >= today }.getOrDefault(false) }
            .toSet()
        settings.putString(SENT_REMINDERS_KEY, sent.joinToString("\n"))

        if (favorites.isEmpty()) {
            removePendingFavorites(keep = emptySet())
            settings.putString(PLANNED_KEY, "")
            lastPlan = signature to nowEpoch
            return@withLock
        }
        val repo = MealsRepository(SupabaseProvider.client().postgrest)
        // Every day already on the plan gets its reminder now, so it comes even if the app isn't opened again.
        val reminders = findFavoriteReminders(repo, settings, favorites, today, lastDay = PLAN_DAYS)
        val toPlan = planFavoriteDays(reminders, now, hour, sent, sendNow).take(MAX_PENDING)

        val strings = stringsFor(Locale.fromTag(settings.stringOrNull("locale")))
        // Ones no longer due go; the rest are replaced by identifier below.
        removePendingFavorites(keep = toPlan.map { FAVORITE_PREFIX + it.date }.toSet())
        val record = mutableListOf<String>()
        for (p in toPlan) {
            val text = favoriteNotification(strings, p.reminders)
            val content = UNMutableNotificationContent().apply {
                setTitle(text.title)
                // One line each: the dish, where it is and the price (iOS shows about four, the rest when expanded).
                setBody(text.body)
                setSound(UNNotificationSound.defaultSound)
                setThreadIdentifier("favorites")
            }
            val trigger = p.at?.let { at ->
                UNCalendarNotificationTrigger.triggerWithDateMatchingComponents(at.components(), repeats = false)
            }
            center.addNotificationRequest(
                UNNotificationRequest.requestWithIdentifier(FAVORITE_PREFIX + p.date, content, trigger),
                null,
            )
            val firesAt = (p.at?.toInstant(tz) ?: nowInstant).epochSeconds
            p.reminders.forEach { record += "${reminderKey(it)}=$firesAt" }
        }
        settings.putString(PLANNED_KEY, record.joinToString("\n"))
        lastPlan = signature to nowEpoch
    }

    /** Takes back the pending favourite reminders except [keep]; returns once iOS has listed them. */
    private suspend fun removePendingFavorites(keep: Set<String>) {
        val ids = suspendCancellableCoroutine { cont ->
            center.getPendingNotificationRequestsWithCompletionHandler { requests ->
                cont.resume(
                    requests.orEmpty()
                        .mapNotNull { (it as? UNNotificationRequest)?.identifier }
                        .filter { it.startsWith(FAVORITE_PREFIX) && it !in keep },
                )
            }
        }
        if (ids.isNotEmpty()) center.removePendingNotificationRequestsWithIdentifiers(ids)
    }

    private fun onBackgroundRefresh(task: BGTask) {
        val job = scope.launch {
            runCatching { reschedule() }
            runCatching { sendWeeklyReportIfDue() }
            submitRefresh()
            task.setTaskCompletedWithSuccess(true)
        }
        task.expirationHandler = {
            job.cancel()
            task.setTaskCompletedWithSuccess(false)
        }
    }

    /**
     * The weekly report, from Sunday 17:00 until Monday noon, once per week,
     * when the user's photos were seen that week. Same texts as on Android.
     */
    private suspend fun sendWeeklyReportIfDue() {
        val settings = createAppSettings()
        if (!settings.getBoolean(PHOTO_STATS_KEY, true) || !permitted) return
        val now = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())
        val sunday = reportSunday(now) ?: return
        if (settings.stringOrNull(REPORT_WEEK_KEY) == sunday.toString()) return
        val locale = Locale.fromTag(settings.stringOrNull("locale"))
        val strings = stringsFor(locale)
        val stats = CommunityRepository(SupabaseProvider.client().postgrest, deviceIdFrom(settings)).myStats() ?: return
        settings.putString(REPORT_WEEK_KEY, sunday.toString())
        if (stats.photos == 0 || stats.viewsWeek == 0) return
        val content = UNMutableNotificationContent().apply {
            setTitle(strings.community.photoWeekTitle(stats.viewsWeek))
            setBody(strings.community.photoWeekText(PhotographerNames.name(stats.photographer, locale), stats.views))
            setSound(UNNotificationSound.defaultSound)
        }
        center.addNotificationRequest(UNNotificationRequest.requestWithIdentifier(REPORT_ID, content, null), null)
    }

    /**
     * Asks iOS for the next background refresh: an hour before the next
     * reminder time, or Sunday evening for the report if that comes first.
     * iOS decides when it actually runs.
     */
    private fun submitRefresh() {
        val settings = createAppSettings()
        val favoritesOn = settings.getBoolean("notif_favorites", false)
        val reportOn = settings.getBoolean(PHOTO_STATS_KEY, true)
        val scheduler = BGTaskScheduler.sharedScheduler
        if (!favoritesOn && !reportOn) {
            scheduler.cancelTaskRequestWithIdentifier(REFRESH_TASK)
            return
        }
        val tz = TimeZone.currentSystemDefault()
        val now = Clock.System.now().toLocalDateTime(tz)
        val candidates = buildList {
            if (favoritesOn) {
                val hour = (settings.getInt("notif_time_hour", 9) - 1).coerceIn(0, 23)
                add(nextAt(now, hour))
            }
            if (reportOn) add(nextSundayAt(now, REPORT_HOUR))
        }
        val earliest = candidates.minOrNull() ?: return
        val request = BGAppRefreshTaskRequest(identifier = REFRESH_TASK)
        request.earliestBeginDate = NSDate.dateWithTimeIntervalSince1970(earliest.toInstant(tz).epochSeconds.toDouble())
        memScoped {
            val error = alloc<ObjCObjectVar<NSError?>>()
            if (!scheduler.submitTaskRequest(request, error.ptr)) {
                // Simulator, or background refresh turned off in Settings: reminders still go out as planned.
                println("[ios] background refresh not scheduled: ${error.value?.localizedDescription}")
            }
        }
    }

    private const val PLAN_DAYS = 28
}

/** Shows our notifications as banners while the app is open too (iOS hides them otherwise). */
private class ForegroundPresenter : NSObject(), UNUserNotificationCenterDelegateProtocol {
    override fun userNotificationCenter(
        center: UNUserNotificationCenter,
        willPresentNotification: UNNotification,
        withCompletionHandler: (UNNotificationPresentationOptions) -> Unit,
    ) {
        withCompletionHandler(
            UNNotificationPresentationOptionBanner or UNNotificationPresentationOptionList or UNNotificationPresentationOptionSound,
        )
    }
}

/** The Sunday whose report is due at [now]: Sunday from 17:00, or Monday before noon. */
internal fun reportSunday(now: LocalDateTime): LocalDate? = when {
    now.dayOfWeek == DayOfWeek.SUNDAY && now.hour >= 17 -> now.date
    now.dayOfWeek == DayOfWeek.MONDAY && now.hour < 12 -> now.date.minus(1, DateTimeUnit.DAY)
    else -> null
}

private fun nextAt(now: LocalDateTime, hour: Int): LocalDateTime {
    val today = LocalDateTime(now.date, LocalTime(hour, 0))
    return if (today > now) today else LocalDateTime(now.date.plus(1, DateTimeUnit.DAY), LocalTime(hour, 0))
}

private fun nextSundayAt(now: LocalDateTime, hour: Int): LocalDateTime {
    val days = (DayOfWeek.SUNDAY.isoDayNumber - now.dayOfWeek.isoDayNumber + 7) % 7
    val at = LocalDateTime(now.date.plus(days, DateTimeUnit.DAY), LocalTime(hour, 0))
    return if (at > now) at else LocalDateTime(at.date.plus(7, DateTimeUnit.DAY), LocalTime(hour, 0))
}

private fun LocalDateTime.components(): NSDateComponents = NSDateComponents().apply {
    setYear(this@components.year.toLong())
    setMonth(this@components.month.number.toLong())
    setDay(this@components.day.toLong())
    setHour(this@components.hour.toLong())
    setMinute(this@components.minute.toLong())
}

private fun Settings.stringOrNull(key: String): String? = runCatching { getStringOrNull(key) }.getOrNull()
private fun Settings.intOrNull(key: String): Int? = runCatching { getIntOrNull(key) }.getOrNull()
private fun Settings.boolOrNull(key: String): Boolean? = runCatching { getBooleanOrNull(key) }.getOrNull()

private fun Settings.lines(key: String): List<String> =
    stringOrNull(key).orEmpty().split("\n").filter { it.isNotBlank() }

private fun onMain(block: () -> Unit) = dispatch_async(dispatch_get_main_queue()) { block() }

/** Called from Swift (iOSApp.init). */
fun startIosNotifications() = IosNotifications.start()
