package com.umuieme.videowebbrowser.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.darkColorScheme
import androidx.tv.material3.lightColorScheme
import com.umuieme.videowebbrowser.data.ThemeMode

/**
 * App-wide Compose for TV theme. Dark is the default (less glare in a dim room); the user can
 * pick Light, or System to follow the TV's own setting. Many TVs report "not dark", so System
 * often means Light.
 *
 * Every screen takes its colours from [MaterialTheme.colorScheme], so Dark and Light stay in step.
 * The exceptions are fixed on purpose because they are drawn over the page or video: the shared
 * ones live in [OverlayColors] (panel scrim, "Blocked" hint, ask-dialog scrim, video display) and
 * the pointer keeps its own constants in `ui/pointer/PointerOverlay.kt`.
 *
 * This theme is for the app's own UI only. WebView pages are always told "dark preferred" (see
 * `themes.xml` and `WebDarkening`), whatever is chosen here.
 */
@Composable
fun VideoWebBrowserTheme(themeMode: ThemeMode = ThemeMode.Dark, content: @Composable () -> Unit) {
    val dark = when (themeMode) {
        ThemeMode.Dark -> true
        ThemeMode.Light -> false
        ThemeMode.System -> isSystemInDarkTheme()
    }
    MaterialTheme(
        colorScheme = if (dark) darkColorScheme() else lightColorScheme(),
        content = content,
    )
}
