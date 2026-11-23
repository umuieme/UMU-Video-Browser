package com.umuieme.videowebbrowser.ui.settings

import androidx.compose.runtime.Immutable

/** What the menu and the Settings screen can change; both screens share these rows and actions. */
@Immutable
class SettingsActions(
    val onDesktopMode: (Boolean) -> Unit,
    val onDPadMode: (Boolean) -> Unit,
    val onZoomIn: () -> Unit,
    val onZoomOut: () -> Unit,
    val onZoomReset: () -> Unit,
)
