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
 * often means Light. Overlays drawn over video (pointer, video display) keep fixed colours.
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
