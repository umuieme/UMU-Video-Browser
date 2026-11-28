package com.umuieme.videowebbrowser.ui.menu

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.umuieme.videowebbrowser.R
import com.umuieme.videowebbrowser.data.BrowserSettings
import com.umuieme.videowebbrowser.ui.UiTags
import com.umuieme.videowebbrowser.ui.settings.ActionRow
import com.umuieme.videowebbrowser.ui.settings.SettingsActions
import com.umuieme.videowebbrowser.ui.settings.ToggleRow
import com.umuieme.videowebbrowser.ui.settings.ZoomRow
import com.umuieme.videowebbrowser.ui.settings.ZoomTags

private val MENU_ZOOM_TAGS = ZoomTags(UiTags.MENU_ZOOM_OUT, UiTags.MENU_ZOOM_VALUE, UiTags.MENU_ZOOM_IN)

/**
 * The quick menu: a panel on the right edge over a light scrim, drawn inside the Activity's
 * window (not a Compose Dialog, which opens a second window and brings the system bars back).
 * The page stays visible and running on the left, so zoom and the toggles can be judged live.
 *
 * Remote navigation is plain Compose focus: the panel is a focus group that Left/Up/Down can't
 * leave, and the caller has already removed the pointer layer and made the WebView unfocusable
 * (see BrowserScreen). Back runs [onBack] through a BackHandler, which, being the newest
 * OnBackPressedCallback, wins over the page's Back chain.
 *
 * @param dpadMode whether this site uses D-pad navigation (its own mode, not the global default).
 * @param onDPadMode the user flipped the toggle; the caller stores it for this site.
 * @param onStartPage loads the site's start page.
 * @param onAllSites leaves the site for the Home grid.
 * @param focusSettingsFirst focus "Settings" instead of "Reload" on open (coming back from Settings).
 */
// FocusProperties.exit is still marked experimental, but is the supported way to trap D-pad focus.
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun AppMenu(
    settings: BrowserSettings,
    actions: SettingsActions,
    dpadMode: Boolean,
    onDPadMode: (Boolean) -> Unit,
    onReload: () -> Unit,
    onStartPage: () -> Unit,
    onAllSites: () -> Unit,
    onOpenSettings: () -> Unit,
    onBack: () -> Unit,
    focusSettingsFirst: Boolean,
    modifier: Modifier = Modifier,
) {
    val reloadFocus = remember { FocusRequester() }
    val settingsFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { (if (focusSettingsFirst) settingsFocus else reloadFocus).requestFocus() }
    BackHandler(onBack = onBack)

    Box(
        modifier = modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.25f)).testTag(UiTags.MENU),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier
                .width(380.dp)
                .fillMaxHeight()
                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.95f))
                // Overscan-safe margins.
                .padding(horizontal = 24.dp, vertical = 27.dp)
                .verticalScroll(rememberScrollState())
                // Focus can't leave the panel: Left from a row stays, Up from the first stays.
                .focusProperties { exit = { FocusRequester.Cancel } }
                .focusGroup(),
        ) {
            Text(
                text = stringResource(R.string.menu_title),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(8.dp))
            ActionRow(
                title = stringResource(R.string.menu_reload),
                onClick = onReload,
                modifier = Modifier.focusRequester(reloadFocus).testTag(UiTags.MENU_RELOAD),
            )
            ActionRow(
                title = stringResource(R.string.menu_start_page),
                onClick = onStartPage,
                modifier = Modifier.testTag(UiTags.MENU_START_PAGE),
            )
            ActionRow(
                title = stringResource(R.string.menu_all_sites),
                onClick = onAllSites,
                modifier = Modifier.testTag(UiTags.MENU_ALL_SITES),
            )
            Text(
                text = stringResource(R.string.menu_zoom),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, top = 8.dp),
            )
            ZoomRow(
                percent = settings.zoomPercent,
                actions = actions,
                tags = MENU_ZOOM_TAGS,
                modifier = Modifier.padding(start = 16.dp, bottom = 8.dp),
            )
            ToggleRow(
                title = stringResource(R.string.menu_desktop_site),
                subtitle = stringResource(R.string.menu_desktop_site_summary),
                checked = settings.desktopMode,
                onToggle = actions.onDesktopMode,
                modifier = Modifier.testTag(UiTags.MENU_DESKTOP),
            )
            ToggleRow(
                title = stringResource(R.string.menu_dpad_mode),
                subtitle = stringResource(R.string.menu_dpad_mode_summary),
                checked = dpadMode,
                onToggle = onDPadMode,
                modifier = Modifier.testTag(UiTags.MENU_DPAD),
            )
            ActionRow(
                title = stringResource(R.string.menu_settings),
                onClick = onOpenSettings,
                modifier = Modifier.focusRequester(settingsFocus).testTag(UiTags.MENU_SETTINGS),
            )
        }
    }
}
