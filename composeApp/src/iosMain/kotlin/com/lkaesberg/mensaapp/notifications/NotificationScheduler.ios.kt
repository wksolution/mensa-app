package com.lkaesberg.mensaapp.notifications

/**
 * iOS: local notifications planned ahead, see [IosNotifications]. The
 * settings screen has already saved the preferences when these are called.
 */
actual class NotificationScheduler actual constructor() {
    actual fun setEnabled(enabled: Boolean, hourOfDay: Int) {
        if (enabled) IosNotifications.rescheduleInBackground() else IosNotifications.cancelFavorites()
    }

    actual fun runCheckNow() {
        IosNotifications.rescheduleInBackground(sendNow = true)
    }

    // The report is sent from a background refresh; this only (re)asks for one.
    actual fun setWeeklyPhotoReport(enabled: Boolean) {
        IosNotifications.rescheduleInBackground(force = false)
    }

    actual fun cancelAll() {
        IosNotifications.cancelFavorites()
    }

    actual fun sendTestNotification(): Boolean = IosNotifications.sendTest()

    actual fun isPermitted(): Boolean = IosNotifications.permitted

    actual fun isSupported(): Boolean = true
}
