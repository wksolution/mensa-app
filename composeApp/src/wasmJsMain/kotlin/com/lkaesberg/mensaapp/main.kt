package com.lkaesberg.mensaapp

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.window.ComposeViewport
import kotlinx.browser.document
import mensaapp.composeapp.generated.resources.Res
import mensaapp.composeapp.generated.resources.noto_color_emoji_avatars
import org.jetbrains.compose.resources.ExperimentalResourceApi
import org.jetbrains.compose.resources.preloadFont
import org.w3c.dom.HTMLElement

/** Hides the loading screen in index.html. It stays up until this runs, so the page is never blank. */
private fun notifyAppReady(): Unit = js("window.mensaAppReady && window.mensaAppReady()")

@OptIn(ExperimentalComposeUiApi::class, ExperimentalFoundationApi::class, ExperimentalResourceApi::class)
fun main() {
    document.body?.style?.setProperty("touch-action", "pan-y")
    // Render into #app-container so the optional download banner can sit above the canvas.
    val container = document.getElementById("app-container") as HTMLElement
    ComposeViewport(container) {
        // The canvas has no emoji font of its own: without this the
        // photographers' avatars (and the archive's 🔍) are empty boxes. A
        // cut-down Noto Color Emoji (OFL, ~85 KB) with just those emoji and the crown is
        // loaded as a fallback; text drawn before it arrives updates after.
        val fontFamilyResolver = LocalFontFamilyResolver.current
        val emojiFont = preloadFont(Res.font.noto_color_emoji_avatars).value
        LaunchedEffect(emojiFont) {
            if (emojiFont != null) fontFamilyResolver.preload(FontFamily(emojiFont))
        }
        // The page is one canvas: without this no text can be selected or copied.
        SelectionContainer {
            App()
        }
        LaunchedEffect(Unit) {
            // Two frames: the first one composes, the second one is on the canvas.
            withFrameNanos { }
            withFrameNanos { }
            notifyAppReady()
        }
    }
}
