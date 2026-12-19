package com.lkaesberg.mensaapp

import platform.Foundation.NSLocale
import platform.Foundation.preferredLanguages
import platform.UIKit.UIDevice

class IOSPlatform : Platform {
    override val name: String = UIDevice.currentDevice.systemName() + " " + UIDevice.currentDevice.systemVersion
    override val isIos: Boolean = true
    override val languageTag: String =
        (NSLocale.preferredLanguages.firstOrNull() as? String)?.substringBefore('-') ?: "de"
}

actual fun getPlatform(): Platform = IOSPlatform()