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
import com.umuieme.videowebbrowser.ui.AppOverlay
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
 * Rows, top to bottom: the browser controls (Back, Forward, Refresh, Home), the screens it opens
 * (Address bar, Bookmark page, Bookmarks, History), Switch mode, Site start page, zoom, Desktop
 * site and Settings. Back and Forward act on the page's own history and are disabled when there is
 * none; a disabled row still takes focus, it just ignores OK.
 *
 * Remote navigation is plain Compose focus: the panel is a focus group that Left/Up/Down can't
 * leave, and the caller has already removed the pointer layer and made the WebView unfocusable
 * (see BrowserScreen). Back runs [onDismiss] through a BackHandler, which, being the newest
 * OnBackPressedCallback, wins over the page's Back chain.
 *
 * @param canGoBack whether the page has an earlier page in its history.
 * @param canGoForward whether the page has a later page in its history.
 * @param isBookmarked whether the current page is bookmarked: the row then says "Remove bookmark".
 * @param canBookmark false when there is no web page to bookmark (e.g. a blank page).
 * @param dpadMode whether this visit uses D-pad navigation: the Switch mode row offers the other mode.
 * @param showStartPage false on an unsaved visit, which has no site start page.
 * @param returnFocus the screen the user just came back from, whose row gets focus; null focuses Refresh.
 * @param onBack loads the page before this one in the page's history.
 * @param onForward loads the page after this one in the page's history.
 * @param onRefresh reloads the page, or retries an error panel.
 * @param onHome leaves the page for the Home grid.
 * @param onSwitchMode switches this visit between pointer and D-pad (the caller closes the menu).
 * @param onStartPage loads the site's start page.
 * @param onOpenOverlay opens Settings, the address bar, Bookmarks or History.
 * @param onDismiss short Back in the menu.
 */
// FocusProperties.exit is still marked experimental, but is the supported way to trap D-pad focus.
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun AppMenu(
    settings: BrowserSettings,
    actions: SettingsActions,
    canGoBack: Boolean,
    canGoForward: Boolean,
    isBookmarked: Boolean,
    canBookmark: Boolean,
    dpadMode: Boolean,
    showStartPage: Boolean,
    returnFocus: AppOverlay?,
    onBack: () -> Unit,
    onForward: () -> Unit,
    onRefresh: () -> Unit,
    onHome: () -> Unit,
    onToggleBookmark: () -> Unit,
    onSwitchMode: () -> Unit,
    onStartPage: () -> Unit,
    onOpenOverlay: (AppOverlay) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val refreshFocus = remember { FocusRequester() }
    val addressFocus = remember { FocusRequester() }
    val bookmarksFocus = remember { FocusRequester() }
    val historyFocus = remember { FocusRequester() }
    val settingsFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        when (returnFocus) {
            AppOverlay.AddressBar -> addressFocus
            AppOverlay.Bookmarks -> bookmarksFocus
            AppOverlay.History -> historyFocus
            AppOverlay.Settings -> settingsFocus
            else -> refreshFocus
        }.requestFocus()
    }
    BackHandler(onBack = onDismiss)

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
                title = stringResource(R.string.menu_back),
                onClick = onBack,
                enabled = canGoBack,
                modifier = Modifier.testTag(UiTags.MENU_BACK),
            )
            ActionRow(
                title = stringResource(R.string.menu_forward),
                onClick = onForward,
                enabled = canGoForward,
                modifier = Modifier.testTag(UiTags.MENU_FORWARD),
            )
            ActionRow(
                title = stringResource(R.string.menu_refresh),
                onClick = onRefresh,
                modifier = Modifier.focusRequester(refreshFocus).testTag(UiTags.MENU_REFRESH),
            )
            ActionRow(
                title = stringResource(R.string.menu_home),
                onClick = onHome,
                modifier = Modifier.testTag(UiTags.MENU_HOME),
            )
            ActionRow(
                title = stringResource(R.string.menu_address_bar),
                onClick = { onOpenOverlay(AppOverlay.AddressBar) },
                modifier = Modifier.focusRequester(addressFocus).testTag(UiTags.MENU_ADDRESS_BAR),
            )
            ActionRow(
                title = stringResource(if (isBookmarked) R.string.menu_remove_bookmark else R.string.menu_bookmark_page),
                onClick = onToggleBookmark,
                enabled = canBookmark,
                modifier = Modifier.testTag(UiTags.MENU_BOOKMARK),
            )
            ActionRow(
                title = stringResource(R.string.menu_bookmarks),
                onClick = { onOpenOverlay(AppOverlay.Bookmarks) },
                modifier = Modifier.focusRequester(bookmarksFocus).testTag(UiTags.MENU_BOOKMARKS),
            )
            ActionRow(
                title = stringResource(R.string.menu_history),
                onClick = { onOpenOverlay(AppOverlay.History) },
                modifier = Modifier.focusRequester(historyFocus).testTag(UiTags.MENU_HISTORY),
            )
            ActionRow(
                title = stringResource(if (dpadMode) R.string.menu_switch_to_pointer else R.string.menu_switch_to_dpad),
                subtitle = stringResource(if (dpadMode) R.string.menu_switch_to_pointer_summary else R.string.menu_switch_to_dpad_summary),
                onClick = onSwitchMode,
                modifier = Modifier.testTag(UiTags.MENU_SWITCH_MODE),
            )
            if (showStartPage) {
                ActionRow(
                    title = stringResource(R.string.menu_start_page),
                    onClick = onStartPage,
                    modifier = Modifier.testTag(UiTags.MENU_START_PAGE),
                )
            }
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
            ActionRow(
                title = stringResource(R.string.menu_settings),
                onClick = { onOpenOverlay(AppOverlay.Settings) },
                modifier = Modifier.focusRequester(settingsFocus).testTag(UiTags.MENU_SETTINGS),
            )
        }
    }
}
