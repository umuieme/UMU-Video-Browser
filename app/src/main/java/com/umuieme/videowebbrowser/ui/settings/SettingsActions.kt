package com.umuieme.videowebbrowser.ui.settings

import androidx.compose.runtime.Immutable
import com.umuieme.videowebbrowser.data.ClearDataKind
import com.umuieme.videowebbrowser.data.NavigationMode
import com.umuieme.videowebbrowser.data.SearchEngine
import com.umuieme.videowebbrowser.data.ThemeMode

/** What the menu and the Settings screen can change; both screens share these rows and actions. */
@Immutable
class SettingsActions(
    val onDesktopMode: (Boolean) -> Unit,
    val onZoomIn: () -> Unit,
    val onZoomOut: () -> Unit,
    val onZoomReset: () -> Unit,
    val onThemeMode: (ThemeMode) -> Unit,
    val onDefaultNavigationMode: (NavigationMode) -> Unit,
    val onSearchEngine: (SearchEngine) -> Unit,
    val onForceDark: (Boolean) -> Unit,
    val onAdBlocking: (Boolean) -> Unit,
    val onClearData: (ClearDataKind) -> Unit,
    val onReplayOnboarding: () -> Unit,
    val onCheckForUpdates: () -> Unit,
    val onOpenUpdate: () -> Unit,
    val onAutoUpdateCheck: (Boolean) -> Unit,
) {
    companion object {
        /** Actions that do nothing, for previews. */
        val None = SettingsActions({}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {})
    }
}
