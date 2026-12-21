package com.lkaesberg.mensaapp.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.lkaesberg.mensaapp.SupabaseProvider
import com.lkaesberg.mensaapp.community.CommunityRepository
import com.lkaesberg.mensaapp.community.deviceIdFrom
import com.lkaesberg.mensaapp.data.Locale
import com.lkaesberg.mensaapp.data.PhotographerNames
import com.lkaesberg.mensaapp.i18n.stringsFor
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import java.util.concurrent.TimeUnit
import kotlin.time.Clock
import kotlin.time.Instant

/**
 * The weekly report on one's photos: every Sunday around 18:00, how many
 * people saw them in the last 7 days. A weekly periodic work request; a few
 * hours late is fine for this, unlike the favourite reminders' alarms.
 */
internal object WeeklyPhotoReport {
    private const val WORK = "mensa-weekly-photo-report"
    const val CHANNEL_ID = "photo_report_channel"
    const val NOTIFICATION_ID = 2_001
    private const val HOUR = 18

    /** Keeps an armed report as it is, so app starts don't push it back. */
    fun arm(ctx: Context) {
        val delay = nextSundayAt(HOUR, Clock.System.now(), TimeZone.currentSystemDefault()) -
            Clock.System.now().toEpochMilliseconds()
        val req = PeriodicWorkRequestBuilder<WeeklyPhotoReportWorker>(7, TimeUnit.DAYS)
            .setInitialDelay(delay.coerceAtLeast(0), TimeUnit.MILLISECONDS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, req)
    }

    fun disarm(ctx: Context) {
        WorkManager.getInstance(ctx).cancelUniqueWork(WORK)
    }

    /** Epoch millis of the next Sunday [hour]:00 local time after [now]. */
    internal fun nextSundayAt(hour: Int, now: Instant, tz: TimeZone): Long {
        val today = now.toLocalDateTime(tz).date
        val daysToSunday = (DayOfWeek.SUNDAY.isoDayNumber - today.dayOfWeek.isoDayNumber + 7) % 7
        var target = LocalDateTime(today.plus(daysToSunday, DateTimeUnit.DAY), LocalTime(hour, 0)).toInstant(tz)
        if (target <= now) {
            target = LocalDateTime(today.plus(daysToSunday + 7, DateTimeUnit.DAY), LocalTime(hour, 0)).toInstant(tz)
        }
        return target.toEpochMilliseconds()
    }

    fun ensureChannel(ctx: Context, name: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                nm.createNotificationChannel(NotificationChannel(CHANNEL_ID, name, NotificationManager.IMPORTANCE_DEFAULT))
            }
        }
    }
}

class WeeklyPhotoReportWorker(appContext: Context, params: WorkerParameters) :
    CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val ctx = applicationContext
        val settings = FavoriteAlarms.prefs(ctx)
        if (!settings.getBoolean(PHOTO_STATS_KEY, true)) return@withContext Result.success()
        if (!NotificationScheduler.canPost(ctx)) return@withContext Result.success()
        val locale = Locale.fromTag(if (settings.hasKey("locale")) settings.getString("locale", "") else null)
        val strings = stringsFor(locale)

        val community = CommunityRepository(SupabaseProvider.client().postgrest, deviceIdFrom(settings))
        val stats = community.myStats()
            ?: return@withContext if (runAttemptCount < 3) Result.retry() else Result.success()
        // Nothing to report for those without photos, or a week nobody looked.
        if (stats.photos == 0 || stats.viewsWeek == 0) return@withContext Result.success()

        WeeklyPhotoReport.ensureChannel(ctx, strings.community.photoWeekChannel)
        val notification = NotificationCompat.Builder(ctx, WeeklyPhotoReport.CHANNEL_ID)
            .setSmallIcon(com.lkaesberg.mensaapp.R.drawable.ic_stat_photo)
            .setColor(NotificationScheduler.ACCENT)
            .setContentTitle(strings.community.photoWeekTitle(stats.viewsWeek))
            .setContentText(strings.community.photoWeekText(PhotographerNames.name(stats.photographer, locale), stats.views))
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText(strings.community.photoWeekText(PhotographerNames.name(stats.photographer, locale), stats.views)),
            )
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(NotificationScheduler.openAppIntent(ctx, WeeklyPhotoReport.NOTIFICATION_ID))
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(ctx).notify(WeeklyPhotoReport.NOTIFICATION_ID, notification)
        } catch (e: SecurityException) {
            // Permission taken away meanwhile: next week then.
        }
        Result.success()
    }
}
