package com.lkaesberg.mensaapp

interface Platform {
    val name: String
    val isWeb: Boolean get() = false
    val isIos: Boolean get() = false

    /** The device's language as an ISO 639 code ("de", "en", …). */
    val languageTag: String get() = "de"
}

expect fun getPlatform(): Platform