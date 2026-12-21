package com.lkaesberg.mensaapp.notifications

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.lkaesberg.mensaapp.APP_PREFS_NAME
import com.lkaesberg.mensaapp.FavoritesManager
import com.lkaesberg.mensaapp.MealsRepository
import com.lkaesberg.mensaapp.SupabaseProvider
import com.lkaesberg.mensaapp.data.Locale
import com.lkaesberg.mensaapp.i18n.Strings
import com.lkaesberg.mensaapp.i18n.stringsFor
import com.russhwolf.settings.Settings
import com.russhwolf.settings.SharedPreferencesSettings
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlinx.datetime.todayIn
import java.util.concurrent.TimeUnit

/**
 * Android implementation: AlarmManager for the time of day, WorkManager for
 * the check, NotificationManagerCompat to post.
 *
 * Setup: [AndroidNotificationContext.attach] must be called from the
 * Application/MainActivity before the first NotificationScheduler is used.
 * Compose Multiplatform's no-arg expect constructor means we can't pass the
 * Context through the type system, so we cache it process-wide.
 *
 * This replaced a 1-day PeriodicWorkRequest, which is why reminders were
 * "sometimes late, sometimes missing": its next run was "last finish + 24 h",
 * so every Doze / standby / retry delay accumulated, DST shifted it for good,
 * and an hour changed in Settings after the first run never took effect; and
 * a failed network request read as "no favourites today" and was never
 * retried. See [FavoriteAlarms] and [FavoriteCheckWorker].
 */
actual class NotificationScheduler actual constructor() {

    actual fun setEnabled(enabled: Boolean, hourOfDay: Int) {
        val ctx = AndroidNotificationContext.contextOrNull() ?: return
        ensureChannel(ctx)
        FavoriteAlarms.cancelLegacyPeriodicWork(ctx)
        if (enabled) FavoriteAlarms.arm(ctx, hourOfDay.coerceIn(0, 23))
        else FavoriteAlarms.disarm(ctx)
    }

    actual fun runCheckNow() {
        val ctx = AndroidNotificationContext.contextOrNull() ?: return
        ensureChannel(ctx)
        FavoriteAlarms.enqueueCheck(ctx)
    }

    actual fun setWeeklyPhotoReport(enabled: Boolean) {
        val ctx = AndroidNotificationContext.contextOrNull() ?: return
        if (enabled) WeeklyPhotoReport.arm(ctx) else WeeklyPhotoReport.disarm(ctx)
    }

    actual fun cancelAll() {
        val ctx = AndroidNotificationContext.contextOrNull() ?: return
        FavoriteAlarms.disarm(ctx)
    }

    actual fun sendTestNotification(): Boolean {
        val ctx = AndroidNotificationContext.contextOrNull() ?: return false
        ensureChannel(ctx)
        if (!canPost(ctx)) return false
        val strings = stringsFor(Locale.fromTag(FavoriteAlarms.prefs(ctx).getStringOrNull("locale")))
        val sample = sampleFavoriteNotification(strings, Clock.System.todayIn(TimeZone.currentSystemDefault()))
        val notif = favoriteBuilder(ctx, TEST_NOTIFICATION_ID)
            .setContentTitle(sample.title)
            .setContentText(sample.text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(sample.body))
            .build()
        NotificationManagerCompat.from(ctx).notify(TEST_NOTIFICATION_ID, notif)
        return true
    }

    actual fun isPermitted(): Boolean {
        val ctx = AndroidNotificationContext.contextOrNull() ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            NotificationManagerCompat.from(ctx).areNotificationsEnabled()
        }
    }

    actual fun isSupported(): Boolean = true

    companion object {
        const val CHANNEL_ID = "favorites_channel"
        const val SYNC_CHANNEL_ID = "favorites_sync_channel"
        const val TEST_NOTIFICATION_ID = 1_999
        const val SYNC_NOTIFICATION_ID = 1_998
        /** The app's forest green: tints the icon and app name of our notifications. */
        const val ACCENT = 0xFF2F5D4A.toInt()

        /**
         * Created, or renamed to the app's language (Android keeps the user's
         * importance and sound when an existing channel is created again).
         */
        fun ensureChannel(ctx: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                val strings = stringsFor(Locale.fromTag(FavoriteAlarms.prefs(ctx).getStringOrNull("locale")))
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    strings.notification.channelName,
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    description = strings.notification.channelDescription
                }
                nm.createNotificationChannel(channel)
            }
        }

        /** Look shared by the reminder and its test: star icon, app green, opens the app. */
        fun favoriteBuilder(ctx: Context, id: Int): NotificationCompat.Builder =
            NotificationCompat.Builder(ctx, CHANNEL_ID)
                .setSmallIcon(com.lkaesberg.mensaapp.R.drawable.ic_stat_favorite)
                .setColor(ACCENT)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(openAppIntent(ctx, id))
                .setAutoCancel(true)

        /** Silent channel for the brief "checking" notice expedited work needs before Android 12. */
        fun ensureSyncChannel(ctx: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                if (nm.getNotificationChannel(SYNC_CHANNEL_ID) == null) {
                    nm.createNotificationChannel(
                        NotificationChannel(SYNC_CHANNEL_ID, "Speiseplan-Abgleich", NotificationManager.IMPORTANCE_MIN),
                    )
                }
            }
        }

        fun canPost(ctx: Context): Boolean {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) return false
            return NotificationManagerCompat.from(ctx).areNotificationsEnabled()
        }

        /** Tapping a reminder opens the app. */
        fun openAppIntent(ctx: Context, requestCode: Int): PendingIntent? {
            val launch = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName) ?: return null
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            return PendingIntent.getActivity(
                ctx,
                requestCode,
                launch,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
    }
}

/** Process-wide context holder. Initialized from the Activity. */
object AndroidNotificationContext {
    @Volatile private var ctx: Context? = null
    fun attach(context: Context) { ctx = context.applicationContext }
    fun contextOrNull(): Context? = ctx
    fun requireContext(): Context =
        ctx ?: error("AndroidNotificationContext.attach() not called — wire it from MainActivity.onCreate")
}

/**
 * Daily trigger. An alarm at the chosen local hour starts the check and arms
 * the next day's alarm, each aimed at the wall-clock hour afresh — no drift,
 * DST-safe, and a changed hour applies from the next alarm. Exact when the
 * user allows exact alarms (default up to Android 13); otherwise
 * setAndAllowWhileIdle, which still fires in Doze, at most a few minutes late.
 */
internal object FavoriteAlarms {
    private const val CHECK_WORK = "mensa-favorite-check-run"
    /** The old PeriodicWorkRequest; cancelled wherever we (re-)arm. */
    private const val LEGACY_PERIODIC_WORK = "mensa-favorite-check"
    const val ACTION_ALARM = "com.lkaesberg.mensaapp.action.FAVORITE_CHECK"

    fun prefs(ctx: Context): Settings =
        SharedPreferencesSettings(ctx.getSharedPreferences(APP_PREFS_NAME, Context.MODE_PRIVATE))

    /** Re-arm from saved settings: app start, boot, app update, clock or time-zone change. */
    fun rearmFromSettings(ctx: Context) {
        cancelLegacyPeriodicWork(ctx)
        val settings = prefs(ctx)
        if (settings.getBoolean("notif_favorites", false)) {
            arm(ctx, settings.getInt("notif_time_hour", 9).coerceIn(0, 23))
        }
    }

    fun arm(ctx: Context, hourOfDay: Int) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        val at = nextTriggerAt(hourOfDay, Clock.System.now(), TimeZone.currentSystemDefault())
        val pi = alarmIntent(ctx)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        } else {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }

    fun disarm(ctx: Context) {
        ctx.getSystemService(AlarmManager::class.java)?.cancel(alarmIntent(ctx))
        WorkManager.getInstance(ctx).cancelUniqueWork(CHECK_WORK)
        cancelLegacyPeriodicWork(ctx)
    }

    fun cancelLegacyPeriodicWork(ctx: Context) {
        WorkManager.getInstance(ctx).cancelUniqueWork(LEGACY_PERIODIC_WORK)
    }

    /**
     * Run the check now. Expedited so it starts inside the alarm's Doze
     * exemption; needs a network, and a failed fetch retries with backoff.
     */
    fun enqueueCheck(ctx: Context) {
        val req = OneTimeWorkRequestBuilder<FavoriteCheckWorker>()
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(ctx).enqueueUniqueWork(CHECK_WORK, ExistingWorkPolicy.REPLACE, req)
    }

    private fun alarmIntent(ctx: Context): PendingIntent = PendingIntent.getBroadcast(
        ctx,
        0,
        Intent(ctx, FavoriteAlarmReceiver::class.java).setAction(ACTION_ALARM),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /**
     * Epoch millis of the next [hourOfDay]:00 local time strictly after [now].
     * Built as a local date-time — "midnight + N minutes" is an hour off on
     * the 23 h / 25 h days when daylight saving starts or ends.
     */
    internal fun nextTriggerAt(hourOfDay: Int, now: Instant, tz: TimeZone): Long {
        val today = now.toLocalDateTime(tz).date
        val todayAt = LocalDateTime(today, LocalTime(hourOfDay, 0)).toInstant(tz)
        val target = if (todayAt > now) todayAt
        else LocalDateTime(today.plus(1, DateTimeUnit.DAY), LocalTime(hourOfDay, 0)).toInstant(tz)
        return target.toEpochMilliseconds()
    }
}

/** Fires the daily check and re-arms after boot, app updates and clock changes. */
class FavoriteAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == FavoriteAlarms.ACTION_ALARM) {
            FavoriteAlarms.enqueueCheck(context)
        }
        // Alarms are one-shot and cleared on reboot: always arm the next one.
        FavoriteAlarms.rearmFromSettings(context)
    }
}

class FavoriteCheckWorker(appContext: Context, params: WorkerParameters) :
    CoroutineWorker(appContext, params) {

    // Expedited work runs as a foreground service before Android 12 and must show a notice.
    override suspend fun getForegroundInfo(): ForegroundInfo {
        NotificationScheduler.ensureSyncChannel(applicationContext)
        val notification = NotificationCompat.Builder(applicationContext, NotificationScheduler.SYNC_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("Speiseplan wird geprüft")
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setSilent(true)
            .build()
        return ForegroundInfo(NotificationScheduler.SYNC_NOTIFICATION_ID, notification)
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val ctx = applicationContext
        NotificationScheduler.ensureChannel(ctx)
        val settings = FavoriteAlarms.prefs(ctx)
        val favorites = FavoritesManager(settings).favorites.value
        if (favorites.isEmpty()) return@withContext Result.success()

        val strings = stringsFor(Locale.fromTag(settings.getStringOrNull("locale")))
        val tz = TimeZone.currentSystemDefault()
        val today: LocalDate = Clock.System.todayIn(tz)

        val reminders = try {
            findFavoriteReminders(MealsRepository(SupabaseProvider.client().postgrest), settings, favorites, today)
        } catch (t: Throwable) {
            // Offline / server unreachable: retry rather than conclude "no favourites today".
            println("FavoriteCheckWorker: fetch failed (attempt $runAttemptCount): ${t.message}")
            return@withContext if (runAttemptCount < MAX_ATTEMPTS) Result.retry() else Result.success()
        }
        post(ctx, settings, strings, today, reminders)
        Result.success()
    }

    /**
     * One notification for today's favourites, at the chosen hour: the dish
     * with canteen and price, or a list when there are several. Sent dishes
     * are remembered, so a retry or "Push jetzt prüfen" doesn't repeat it;
     * a favourite that turns up later in the day posts the list again.
     */
    private fun post(ctx: Context, settings: Settings, strings: Strings, today: LocalDate, reminders: List<FavoriteReminder>) {
        if (!NotificationScheduler.canPost(ctx)) return // not remembered: posts once permission is back
        val sent = settings.getStringOrNull(SENT_KEY).orEmpty().split("\n")
            .filter { entry -> runCatching { LocalDate.parse(entry.substringBefore('|')) >= today }.getOrDefault(false) }
            .toMutableSet()
        val todays = reminders.filter { it.date == today }
        if (todays.isEmpty() || todays.all { reminderKey(it) in sent }) return
        val content = favoriteNotification(strings, todays)
        val id = "favorites|$today".hashCode()
        val style = if (todays.size == 1) {
            NotificationCompat.BigTextStyle().bigText(content.body)
        } else {
            NotificationCompat.InboxStyle().also { inbox -> content.lines.forEach(inbox::addLine) }
        }
        val notification = NotificationScheduler.favoriteBuilder(ctx, id)
            .setContentTitle(content.title)
            .setContentText(content.text)
            .setStyle(style)
            .setNumber(todays.size)
            .build()
        try {
            NotificationManagerCompat.from(ctx).notify(id, notification)
            sent += todays.map(::reminderKey)
        } catch (e: SecurityException) {
            return // permission revoked mid-run
        }
        settings.putString(SENT_KEY, sent.joinToString("\n"))
    }

    private companion object {
        /** About 1 + 2 + … + 64 min of backoff — gives up within ~2 h, the next alarm tries again. */
        const val MAX_ATTEMPTS = 7
        const val SENT_KEY = SENT_REMINDERS_KEY
    }
}

internal fun Settings.getStringOrNull(key: String): String? =
    if (hasKey(key)) getString(key, "") else null
