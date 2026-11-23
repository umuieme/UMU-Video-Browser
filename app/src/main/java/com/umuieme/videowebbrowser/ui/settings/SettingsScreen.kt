package com.umuieme.videowebbrowser.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusGroup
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.umuieme.videowebbrowser.BuildConfig
import com.umuieme.videowebbrowser.R
import com.umuieme.videowebbrowser.data.BrowserSettings
import com.umuieme.videowebbrowser.ui.UiTags

private val SETTINGS_ZOOM_TAGS =
    ZoomTags(UiTags.SETTINGS_ZOOM_OUT, UiTags.SETTINGS_ZOOM_VALUE, UiTags.SETTINGS_ZOOM_IN)

/**
 * Full-screen, opaque Settings page: the saved site, the same options as the menu, the
 * "Always allow" list (with confirmed removal) and the app version. Drawn over the browser by
 * AppRoot, never instead of it, so the WebView (page, video position) stays alive underneath.
 *
 * Like the menu, it relies on the caller having suspended the pointer layer and made the WebView
 * unfocusable. [onBack] returns to the menu.
 *
 * @param homeUrl the saved site.
 * @param allowedDomains domains with "Always allow", shown sorted.
 * @param onChangeSite opens the setup screen prefilled with [homeUrl].
 * @param onRemoveDomain removes a domain from the allowlist (asked to confirm first).
 */
@Composable
fun SettingsScreen(
    homeUrl: String,
    settings: BrowserSettings,
    allowedDomains: Set<String>,
    actions: SettingsActions,
    onChangeSite: () -> Unit,
    onRemoveDomain: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val firstFocus = remember { FocusRequester() }
    var confirmingDomain by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { firstFocus.requestFocus() }

    // Declared before the confirm's own handler, so Back first cancels a pending removal.
    BackHandler(onBack = onBack)
    BackHandler(enabled = confirmingDomain != null) { confirmingDomain = null }

    Surface(modifier = modifier.fillMaxSize().testTag(UiTags.SETTINGS)) {
        LazyColumn(
            // Overscan-safe margins. LazyColumn scrolls the focused row into view.
            contentPadding = PaddingValues(horizontal = 58.dp, vertical = 27.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item {
                Text(
                    text = stringResource(R.string.settings_title),
                    style = MaterialTheme.typography.displaySmall,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }

            item { SectionHeader(R.string.settings_section_website) }
            item {
                ActionRow(
                    title = stringResource(R.string.settings_change_site),
                    subtitle = homeUrl,
                    onClick = onChangeSite,
                    modifier = Modifier.focusRequester(firstFocus).testTag(UiTags.SETTINGS_CHANGE_SITE),
                )
            }

            item { SectionHeader(R.string.settings_section_browsing) }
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
                ToggleRow(
                    title = stringResource(R.string.menu_dpad_mode),
                    subtitle = stringResource(R.string.menu_dpad_mode_summary),
                    checked = settings.dpadMode,
                    onToggle = actions.onDPadMode,
                    modifier = Modifier.testTag(UiTags.SETTINGS_DPAD),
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
                    DomainRow(
                        domain = domain,
                        confirming = confirmingDomain == domain,
                        onAsk = { confirmingDomain = domain },
                        onRemove = {
                            confirmingDomain = null
                            // Focus first: the row (and its buttons) is about to disappear.
                            firstFocus.requestFocus()
                            onRemoveDomain(domain)
                        },
                        onKeep = { confirmingDomain = null },
                    )
                }
            }

            item { SectionHeader(R.string.settings_section_about) }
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

/**
 * One always-allowed domain. OK turns the row into "Remove / Keep" (Keep focused first, so a
 * reflex OK is the safe choice); Keep returns focus to the row.
 */
@Composable
private fun DomainRow(
    domain: String,
    confirming: Boolean,
    onAsk: () -> Unit,
    onRemove: () -> Unit,
    onKeep: () -> Unit,
) {
    val rowFocus = remember { FocusRequester() }
    val keepFocus = remember { FocusRequester() }
    var wasConfirming by remember { mutableStateOf(false) }
    LaunchedEffect(confirming) {
        if (confirming) keepFocus.requestFocus() else if (wasConfirming) rowFocus.requestFocus()
        wasConfirming = confirming
    }

    if (confirming) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp).focusGroup(),
        ) {
            Text(
                text = stringResource(R.string.settings_remove_confirm, domain),
                style = MaterialTheme.typography.bodyLarge,
            )
            OutlinedButton(onClick = onRemove, modifier = Modifier.testTag(UiTags.SETTINGS_REMOVE)) {
                Text(stringResource(R.string.settings_remove))
            }
            Button(onClick = onKeep, modifier = Modifier.focusRequester(keepFocus).testTag(UiTags.SETTINGS_KEEP)) {
                Text(stringResource(R.string.settings_keep))
            }
        }
    } else {
        ActionRow(
            title = domain,
            onClick = onAsk,
            modifier = Modifier.focusRequester(rowFocus).testTag(UiTags.settingsDomain(domain)),
        )
    }
}
