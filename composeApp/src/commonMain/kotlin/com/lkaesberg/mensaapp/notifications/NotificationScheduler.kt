package com.lkaesberg.mensaapp.notifications

/**
 * Settings key of "Rangliste & Wochenbericht": on the photographers'
 * leaderboard and getting the weekly report on one's photos. On by default.
 */
const val PHOTO_STATS_KEY = "photo_stats_on"

/**
 * Schedules + cancels favorite-on-the-plan reminders.
 * Android implementation uses WorkManager + NotificationManagerCompat.
 * iOS/wasmJs are no-op stubs (real iOS push needs APNs + a server, out of scope).
 */
expect class NotificationScheduler() {
    /**
     * Persist the user's preferences and re-arm the periodic check.
     * [hourOfDay] is the local-time hour (0–23) when the daily check fires.
     */
    fun setEnabled(enabled: Boolean, hourOfDay: Int)

    /** Run an immediate one-shot favorite check (used after toggling settings). */
    fun runCheckNow()

    /**
     * Arm or disarm the weekly report: on Sunday evening, how many people saw
     * one's photos that week. Only posted when there were any.
     */
    fun setWeeklyPhotoReport(enabled: Boolean)

    /** Cancel all scheduled work. */
    fun cancelAll()

    /**
     * Post a sample notification right now so the user can confirm push works.
     * Bypasses the favourites check so it works even with no favourites set.
     * Returns true if the notification was actually posted, false if it was
     * skipped (no runtime permission, unsupported platform, or no context).
     */
    fun sendTestNotification(): Boolean

    /**
     * Whether the platform reports notifications as permitted right now.
     * Used by the onboarding screen to decide whether to ask.
     */
    fun isPermitted(): Boolean

    /**
     * Whether this platform actually delivers notifications. iOS / wasmJs are
     * no-op stubs and return false, letting the UI hide notification controls.
     */
    fun isSupported(): Boolean
}
