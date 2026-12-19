package com.lkaesberg.mensaapp

class WasmPlatform : Platform {
    override val name: String = "Web with Kotlin/Wasm"
    override val isWeb: Boolean = true
    override val languageTag: String = navigatorLanguage().substringBefore('-')
}

private fun navigatorLanguage(): String = js("navigator.language || 'de'")

actual fun getPlatform(): Platform = WasmPlatform()