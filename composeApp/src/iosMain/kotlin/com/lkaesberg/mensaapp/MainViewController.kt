package com.lkaesberg.mensaapp

import androidx.compose.ui.window.ComposeUIViewController
import com.lkaesberg.mensaapp.notifications.IosNotifications

fun MainViewController() = ComposeUIViewController {
    App(requestNotificationPermission = { onResult -> IosNotifications.requestPermission(onResult) })
}
