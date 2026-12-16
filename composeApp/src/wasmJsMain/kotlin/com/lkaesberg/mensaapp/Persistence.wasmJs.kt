package com.lkaesberg.mensaapp

import com.russhwolf.settings.Settings
import com.russhwolf.settings.StorageSettings

actual fun createAppSettings(): Settings = StorageSettings()

/** The browser has one store per site; the cache's keys carry their own prefix. */
actual fun createCacheSettings(): Settings = StorageSettings()
