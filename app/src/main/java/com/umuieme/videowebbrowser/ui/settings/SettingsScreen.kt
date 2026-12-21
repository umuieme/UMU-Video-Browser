package com.umuieme.videowebbrowser.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Devices
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.umuieme.videowebbrowser.BuildConfig
import com.umuieme.videowebbrowser.R
import com.umuieme.videowebbrowser.data.BrowserSettings
import com.umuieme.videowebbrowser.data.ClearDataKind
import com.umuieme.videowebbrowser.data.NavigationMode
import com.umuieme.videowebbrowser.data.SearchEngine
import com.umuieme.videowebbrowser.data.ThemeMode
import com.umuieme.videowebbrowser.ui.UiTags
import com.umuieme.videowebbrowser.ui.components.requestFocusWhenReady
import com.umuieme.videowebbrowser.ui.theme.VideoWebBrowserTheme
import com.umuieme.videowebbrowser.update.UpdateStatus

private val SETTINGS_ZOOM_TAGS =
    ZoomTags(UiTags.SETTINGS_ZOOM_OUT, UiTags.SETTINGS_ZOOM_VALUE, UiTags.SETTINGS_ZOOM_IN)

/** Which choice row has its options open; only one at a time. */
private enum class ChoiceRowId { Theme, DefaultMode, SearchEngine }

/**
 * Full-screen, opaque Settings page, in sections: Appearance (theme, force dark), Playback and
 * browsing (default navigation mode, search engine, ad blocking, desktop site, zoom), the
 * "Always allow" list (with confirmed removal), Clear browsing data (confirmed), and About (run
 * setup again, version). Used in two places: as an overlay drawn over the browser (never instead
 * of it, so the WebView, page and video position stay alive underneath; [onBack] returns to the
 * menu), and as the Settings route from Home ([onBack] pops it).
 *
 * As an overlay it relies on the caller having suspended the pointer layer and made the WebView
 * unfocusable.
 *
 * @param themeMode the saved theme, shown on the Theme row.
 * @param forceDarkSupported false when the installed WebView can't darken pages; the row is then disabled.
 * @param clearedData the kinds cleared since this screen opened; their rows say "Cleared".
 * @param updateStatus what is known about a newer version; null hides the update rows.
 * @param allowedDomains domains with "Always allow", shown sorted.
 * @param onRemoveDomain removes a domain from the allowlist (asked to confirm first).
 */
@Composable
fun SettingsScreen(
    settings: BrowserSettings,
    themeMode: ThemeMode,
    forceDarkSupported: Boolean,
    clearedData: Set<ClearDataKind>,
    updateStatus: UpdateStatus?,
    allowedDomains: Set<String>,
    actions: SettingsActions,
    onRemoveDomain: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val firstFocus = remember { FocusRequester() }
    var expandedRow by remember { mutableStateOf<ChoiceRowId?>(null) }
    // Back from the Update screen returns to the row that opened it. The list keeps its scroll
    // position as a route, so the first row may not even be composed then.
    val updateFocus = remember { FocusRequester() }
    var returnToUpdate by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (returnToUpdate) {
            returnToUpdate = false
            updateFocus.requestFocusWhenReady()
        } else {
            firstFocus.requestFocus()
        }
    }

    // Declared before the rows' own handlers (an open choice, a pending confirm), so those win
    // and Back closes the innermost thing first.
    BackHandler(onBack = onBack)

    Surface(modifier = modifier.fillMaxSize().testTag(UiTags.SETTINGS)) {
        LazyColumn(
            // Overscan-safe margins. LazyColumn scrolls the focused row into view.
            contentPadding = PaddingValues(horizontal = 58.dp, vertical = 27.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxSize().testTag(UiTags.SETTINGS_LIST),
        ) {
            item {
                Text(
                    text = stringResource(R.string.settings_title),
                    style = MaterialTheme.typography.displaySmall,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }

            item { SectionHeader(R.string.settings_section_appearance) }
            item {
                ChoiceRow(
                    title = stringResource(R.string.settings_theme),
                    options = ThemeMode.entries,
                    selected = themeMode,
                    label = { stringResource(themeLabel(it)) },
                    optionSummary = {
                        if (it == ThemeMode.System) stringResource(R.string.onboarding_theme_system_summary) else null
                    },
                    expanded = expandedRow == ChoiceRowId.Theme,
                    onExpand = { expandedRow = ChoiceRowId.Theme },
                    onCollapse = { expandedRow = null },
                    onSelect = actions.onThemeMode,
                    testTag = UiTags.SETTINGS_THEME,
                    optionTag = UiTags::settingsTheme,
                    rowFocus = firstFocus,
                )
            }
            item {
                ToggleRow(
                    title = stringResource(R.string.settings_force_dark),
                    subtitle = stringResource(
                        if (forceDarkSupported) R.string.settings_force_dark_summary else R.string.settings_force_dark_unsupported,
                    ),
                    checked = settings.forceDark && forceDarkSupported,
                    onToggle = actions.onForceDark,
                    enabled = forceDarkSupported,
                    modifier = Modifier.testTag(UiTags.SETTINGS_FORCE_DARK),
                )
            }

            item { SectionHeader(R.string.settings_section_browsing) }
            item {
                ChoiceRow(
                    title = stringResource(R.string.settings_default_mode),
                    summary = stringResource(R.string.settings_default_mode_summary),
                    options = NavigationMode.entries,
                    selected = settings.defaultNavigationMode,
                    label = { stringResource(modeLabel(it)) },
                    expanded = expandedRow == ChoiceRowId.DefaultMode,
                    onExpand = { expandedRow = ChoiceRowId.DefaultMode },
                    onCollapse = { expandedRow = null },
                    onSelect = actions.onDefaultNavigationMode,
                    testTag = UiTags.SETTINGS_DEFAULT_MODE,
                    optionTag = UiTags::settingsMode,
                )
            }
            item {
                ChoiceRow(
                    title = stringResource(R.string.settings_search_engine),
                    options = SearchEngine.entries,
                    selected = settings.searchEngine,
                    label = { it.label },
                    expanded = expandedRow == ChoiceRowId.SearchEngine,
                    onExpand = { expandedRow = ChoiceRowId.SearchEngine },
                    onCollapse = { expandedRow = null },
                    onSelect = actions.onSearchEngine,
                    testTag = UiTags.SETTINGS_SEARCH_ENGINE,
                    optionTag = UiTags::settingsEngine,
                )
            }
            item {
                ToggleRow(
                    title = stringResource(R.string.settings_ad_blocking),
                    subtitle = stringResource(R.string.settings_ad_blocking_summary),
                    checked = settings.adBlocking,
                    onToggle = actions.onAdBlocking,
                    modifier = Modifier.testTag(UiTags.SETTINGS_AD_BLOCKING),
                )
            }
            item {
                ToggleRow(
                    title = stringResource(R.string.menu_desktop_site),
                    subtitle = stringResource(R.string.menu_desktop_site_summary),
                    checked = settings.desktopMode,
                    onToggle = actions.onDesktopMode,
                    modifier = Modifier.testTag(UiTags.SETTINGS_DESKTOP),
                )
            }
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                ) {
                    Text(stringResource(R.string.menu_zoom), style = MaterialTheme.typography.bodyLarge)
                    ZoomRow(percent = settings.zoomPercent, actions = actions, tags = SETTINGS_ZOOM_TAGS)
                }
            }

            item { SectionHeader(R.string.settings_section_allowed) }
            if (allowedDomains.isEmpty()) {
                item {
                    Text(
                        text = stringResource(R.string.settings_no_sites),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).testTag(UiTags.SETTINGS_NO_SITES),
                    )
                }
            } else {
                items(allowedDomains.sorted(), key = { it }) { domain ->
                    ConfirmActionRow(
                        title = domain,
                        subtitle = null,
                        confirmMessage = stringResource(R.string.settings_remove_confirm, domain),
                        confirmLabel = stringResource(R.string.settings_remove),
                        keepLabel = stringResource(R.string.settings_keep),
                        onConfirm = {
                            // Focus first: the row (and its buttons) is about to disappear.
                            firstFocus.requestFocus()
                            onRemoveDomain(domain)
                        },
                        tags = ConfirmTags(UiTags.settingsDomain(domain), UiTags.SETTINGS_REMOVE, UiTags.SETTINGS_KEEP),
                        refocusAfterConfirm = false,
                    )
                }
            }

            item { SectionHeader(R.string.settings_section_clear) }
            item {
                ClearRow(
                    kind = ClearDataKind.History,
                    title = R.string.settings_clear_history,
                    summary = R.string.settings_clear_history_summary,
                    confirm = R.string.settings_clear_history_confirm,
                    rowTag = UiTags.SETTINGS_CLEAR_HISTORY,
                    cleared = ClearDataKind.History in clearedData,
                    onClear = actions.onClearData,
                )
            }
            item {
                ClearRow(
                    kind = ClearDataKind.CookiesAndSiteData,
                    title = R.string.settings_clear_cookies,
                    summary = R.string.settings_clear_cookies_summary,
                    confirm = R.string.settings_clear_cookies_confirm,
                    rowTag = UiTags.SETTINGS_CLEAR_COOKIES,
                    cleared = ClearDataKind.CookiesAndSiteData in clearedData,
                    onClear = actions.onClearData,
                )
            }
            item {
                ClearRow(
                    kind = ClearDataKind.Cache,
                    title = R.string.settings_clear_cache,
                    summary = R.string.settings_clear_cache_summary,
                    confirm = R.string.settings_clear_cache_confirm,
                    rowTag = UiTags.SETTINGS_CLEAR_CACHE,
                    cleared = ClearDataKind.Cache in clearedData,
                    onClear = actions.onClearData,
                )
            }

            item { SectionHeader(R.string.settings_section_about) }
            if (updateStatus != null) {
                item {
                    ActionRow(
                        title = stringResource(R.string.settings_check_updates),
                        subtitle = updateSummary(updateStatus),
                        onClick = {
                            if (updateStatus is UpdateStatus.Found) {
                                returnToUpdate = true
                                actions.onOpenUpdate()
                            } else {
                                actions.onCheckForUpdates()
                            }
                        },
                        modifier = Modifier.focusRequester(updateFocus).testTag(UiTags.SETTINGS_CHECK_UPDATES),
                    )
                }
                item {
                    ToggleRow(
                        title = stringResource(R.string.settings_auto_update),
                        subtitle = stringResource(R.string.settings_auto_update_summary),
                        checked = settings.autoUpdateCheck,
                        onToggle = actions.onAutoUpdateCheck,
                        modifier = Modifier.testTag(UiTags.SETTINGS_AUTO_UPDATE),
                    )
                }
            }
            item {
                ActionRow(
                    title = stringResource(R.string.settings_replay_onboarding),
                    subtitle = stringResource(R.string.settings_replay_onboarding_summary),
                    onClick = actions.onReplayOnboarding,
                    modifier = Modifier.testTag(UiTags.SETTINGS_REPLAY_ONBOARDING),
                )
            }
            item {
                // Focusable (OK does nothing) so the D-pad can scroll down to it.
                ListItem(
                    selected = false,
                    onClick = {},
                    headlineContent = { Text(stringResource(R.string.settings_version, BuildConfig.VERSION_NAME)) },
                    supportingContent = { Text(stringResource(R.string.settings_about_controls)) },
                )
            }
        }
    }
}

@Composable
private fun SectionHeader(titleRes: Int) {
    Text(
        text = stringResource(titleRes),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
    )
}

/** One of the three "Clear ..." rows: confirm first, then "Cleared" replaces the summary. */
@Composable
private fun ClearRow(
    kind: ClearDataKind,
    title: Int,
    summary: Int,
    confirm: Int,
    rowTag: String,
    cleared: Boolean,
    onClear: (ClearDataKind) -> Unit,
) {
    ConfirmActionRow(
        title = stringResource(title),
        subtitle = stringResource(if (cleared) R.string.settings_cleared else summary),
        confirmMessage = stringResource(confirm),
        confirmLabel = stringResource(R.string.settings_clear_action),
        keepLabel = stringResource(R.string.settings_keep),
        onConfirm = { onClear(kind) },
        tags = ConfirmTags(rowTag, UiTags.SETTINGS_CLEAR_CONFIRM, UiTags.SETTINGS_CLEAR_KEEP),
    )
}

/** The second line of the "Check for updates" row. */
@Composable
private fun updateSummary(status: UpdateStatus): String = when (status) {
    UpdateStatus.Unknown -> stringResource(R.string.settings_check_updates_summary)
    UpdateStatus.Checking -> stringResource(R.string.settings_update_checking)
    UpdateStatus.UpToDate -> stringResource(R.string.settings_update_latest)
    UpdateStatus.CheckFailed -> stringResource(R.string.settings_update_check_failed)
    is UpdateStatus.Found -> stringResource(R.string.settings_update_found, status.update.version.toString())
}

private fun themeLabel(mode: ThemeMode): Int = when (mode) {
    ThemeMode.Dark -> R.string.settings_theme_dark
    ThemeMode.Light -> R.string.settings_theme_light
    ThemeMode.System -> R.string.settings_theme_system
}

private fun modeLabel(mode: NavigationMode): Int = when (mode) {
    NavigationMode.Pointer -> R.string.settings_mode_pointer
    NavigationMode.DPad -> R.string.settings_mode_dpad
}

@Composable
private fun SettingsPreview(theme: ThemeMode) {
    VideoWebBrowserTheme(theme) {
        SettingsScreen(
            settings = BrowserSettings(),
            themeMode = theme,
            forceDarkSupported = true,
            clearedData = setOf(ClearDataKind.History),
            updateStatus = UpdateStatus.UpToDate,
            allowedDomains = setOf("example.org"),
            actions = SettingsActions.None,
            onRemoveDomain = {},
            onBack = {},
        )
    }
}

@Preview(device = Devices.TV_1080p)
@Composable
private fun SettingsDarkPreview() = SettingsPreview(ThemeMode.Dark)

@Preview(device = Devices.TV_1080p)
@Composable
private fun SettingsLightPreview() = SettingsPreview(ThemeMode.Light)
