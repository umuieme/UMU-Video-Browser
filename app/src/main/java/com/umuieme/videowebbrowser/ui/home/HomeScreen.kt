package com.umuieme.videowebbrowser.ui.home

import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Devices
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.umuieme.videowebbrowser.R
import com.umuieme.videowebbrowser.browser.back.ExitConfirmation
import com.umuieme.videowebbrowser.data.ThemeMode
import com.umuieme.videowebbrowser.data.sites.GridReorder
import com.umuieme.videowebbrowser.data.sites.Site
import com.umuieme.videowebbrowser.input.KeyRouter
import com.umuieme.videowebbrowser.ui.UiTags
import com.umuieme.videowebbrowser.ui.components.OkReleaseGuard
import com.umuieme.videowebbrowser.ui.theme.VideoWebBrowserTheme
import java.io.File
import kotlinx.coroutines.launch

private const val COLUMNS = 5

// Lazy grid key of the Add tile; real site ids are positive.
private const val ADD_KEY = -1L

/**
 * The Home grid: the user's sites as tiles, an "Add site" tile last, and header buttons for the
 * address bar, Bookmarks, History and Settings (Left/Right move between them).
 * Focus starts on the tile of [focusSiteId] (a site just saved), else the last opened site, else
 * the first tile. OK opens a site; holding OK opens its options panel (Open, Edit, Move,
 * Delete). Back twice in a row exits the app.
 *
 * Move mode: the arrows reorder the tile through the [KeyRouter] (see [MoveModeKeys]); OK or Back
 * ends it and the new order is saved with [onReorder].
 *
 * @param faviconFile where a site's icon is stored.
 * @param onFocusHandled called once [focusSiteId] has been applied.
 */
@Composable
fun HomeScreen(
    sites: List<Site>,
    focusSiteId: Long?,
    faviconFile: (siteId: Long) -> File,
    keyRouter: KeyRouter,
    onOpenSite: (siteId: Long) -> Unit,
    onAddSite: () -> Unit,
    onEditSite: (siteId: Long) -> Unit,
    onDeleteSite: (siteId: Long) -> Unit,
    onReorder: (List<Long>) -> Unit,
    onOpenAddressBar: () -> Unit,
    onOpenBookmarks: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenSettings: () -> Unit,
    onFocusHandled: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val gridState = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    val focusRequesters = remember { TileFocusRequesters() }
    var optionsSiteId by rememberSaveable { mutableStateOf<Long?>(null) }
    var movingId by remember { mutableStateOf<Long?>(null) }
    var moveOrder by remember { mutableStateOf<List<Long>>(emptyList()) }
    // True from a long press until OK is released again (see OkReleaseGuard).
    var okHeld by remember { mutableStateOf(false) }
    val moving = movingId != null

    // The tiles in the order shown: the local copy while a tile is being moved.
    val byId = sites.associateBy { it.id }
    val shown = if (moving) moveOrder.mapNotNull(byId::get) else sites
    val keys = shown.map { it.id } + ADD_KEY

    suspend fun focusTile(key: Long) {
        val index = keys.indexOf(key)
        if (index < 0) return
        // An off-screen tile isn't composed, so bring it into the grid before asking for focus.
        if (gridState.layoutInfo.visibleItemsInfo.none { it.key == key }) gridState.scrollToItem(index)
        val requester = focusRequesters[key]
        repeat(FOCUS_ATTEMPTS) {
            if (requester.tryRequestFocus()) return
            withFrameNanos {}
        }
    }

    // Double Back exits. Declared before the options and move handlers, which must win while shown.
    ExitOnDoubleBack()

    // Entering Home: the tile just saved, or else the one opened last, or else the first.
    LaunchedEffect(Unit) {
        if (focusSiteId != null) return@LaunchedEffect
        val lastOpened = sites.filter { it.lastOpenedAt != null }.maxByOrNull { it.lastOpenedAt ?: 0L }
        focusTile((lastOpened ?: sites.firstOrNull())?.id ?: ADD_KEY)
    }
    // A site just saved: wait until the table's update has reached the list, then focus it once.
    LaunchedEffect(focusSiteId, focusSiteId in byId) {
        if (focusSiteId == null || focusSiteId !in byId) return@LaunchedEffect
        focusTile(focusSiteId)
        onFocusHandled()
    }

    OkReleaseGuard(active = okHeld, keyRouter = keyRouter, onReleased = { okHeld = false })
    MoveModeKeys(
        active = moving,
        keyRouter = keyRouter,
        onMove = { key ->
            val id = movingId ?: return@MoveModeKeys
            val (order, _) = GridReorder.move(moveOrder, moveOrder.indexOf(id), key, COLUMNS)
            moveOrder = order
        },
        onFinish = {
            val id = movingId
            onReorder(moveOrder)
            movingId = null
            if (id != null) scope.launch { focusTile(id) }
        },
    )
    BackHandler(enabled = moving) {
        val id = movingId
        onReorder(moveOrder)
        movingId = null
        if (id != null) scope.launch { focusTile(id) }
    }
    // The moved tile keeps focus, so the grid scrolls along with it.
    LaunchedEffect(moveOrder) { movingId?.let { focusTile(it) } }

    Surface(modifier = modifier.fillMaxSize().testTag(UiTags.HOME)) {
        Box(Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize().padding(horizontal = 58.dp, vertical = 27.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(text = stringResource(R.string.home_title), style = MaterialTheme.typography.displaySmall)
                    // A Row, so Left/Right moves between the buttons with the D-pad.
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(onClick = onOpenAddressBar, modifier = Modifier.testTag(UiTags.HOME_ADDRESS_BAR)) {
                            Text(stringResource(R.string.home_address_bar))
                        }
                        Button(onClick = onOpenBookmarks, modifier = Modifier.testTag(UiTags.HOME_BOOKMARKS)) {
                            Text(stringResource(R.string.home_bookmarks))
                        }
                        Button(onClick = onOpenHistory, modifier = Modifier.testTag(UiTags.HOME_HISTORY)) {
                            Text(stringResource(R.string.home_history))
                        }
                        Button(onClick = onOpenSettings, modifier = Modifier.testTag(UiTags.HOME_SETTINGS)) {
                            Text(stringResource(R.string.home_settings))
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                LazyVerticalGrid(
                    columns = GridCells.Fixed(COLUMNS),
                    state = gridState,
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                    // Room for the focus highlight, which scales the tile up.
                    contentPadding = PaddingValues(8.dp),
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                ) {
                    items(shown, key = { it.id }) { site ->
                        SiteTile(
                            site = site,
                            faviconFile = faviconFile(site.id),
                            moving = site.id == movingId,
                            onClick = { onOpenSite(site.id) },
                            onLongClick = {
                                okHeld = true
                                optionsSiteId = site.id
                            },
                            modifier = Modifier
                                .focusRequester(focusRequesters[site.id])
                                .testTag(UiTags.homeTile(site.id)),
                        )
                    }
                    item(key = ADD_KEY) {
                        AddSiteTile(
                            onClick = onAddSite,
                            modifier = Modifier
                                .focusRequester(focusRequesters[ADD_KEY])
                                .testTag(UiTags.HOME_ADD),
                        )
                    }
                }
                Text(
                    text = stringResource(if (moving) R.string.home_move_hint else R.string.home_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }

            val optionsSite = optionsSiteId?.let(byId::get)
            if (optionsSite != null) {
                SiteOptionsPanel(
                    siteName = optionsSite.name,
                    onOpen = {
                        optionsSiteId = null
                        onOpenSite(optionsSite.id)
                    },
                    onEdit = {
                        optionsSiteId = null
                        onEditSite(optionsSite.id)
                    },
                    onMove = {
                        optionsSiteId = null
                        moveOrder = sites.map { it.id }
                        movingId = optionsSite.id
                    },
                    onDelete = {
                        optionsSiteId = null
                        // Focus a neighbour first: the deleted tile is about to disappear.
                        val index = keys.indexOf(optionsSite.id)
                        val neighbour = when {
                            index + 1 < keys.lastIndex -> keys[index + 1] // the next site
                            index > 0 -> keys[index - 1] // the previous site
                            else -> ADD_KEY
                        }
                        scope.launch { focusTile(neighbour) }
                        onDeleteSite(optionsSite.id)
                    },
                    onDismiss = {
                        optionsSiteId = null
                        scope.launch { focusTile(optionsSite.id) }
                    },
                )
            }
        }
    }
}

/** Back on Home: the first press asks, a second within the window closes the app. */
@Composable
private fun ExitOnDoubleBack() {
    val activity = LocalActivity.current
    val context = LocalContext.current
    val exit = remember { ExitConfirmation() }
    BackHandler {
        if (exit.onBack(SystemClock.uptimeMillis())) {
            activity?.finish()
        } else {
            Toast.makeText(context, R.string.back_again_to_exit, Toast.LENGTH_SHORT).show()
        }
    }
}

private const val FOCUS_ATTEMPTS = 10

/** One FocusRequester per tile key, created on first use and kept for the screen's lifetime. */
private class TileFocusRequesters {
    private val requesters = mutableMapOf<Long, FocusRequester>()

    operator fun get(key: Long): FocusRequester = requesters.getOrPut(key) { FocusRequester() }
}

private fun FocusRequester.tryRequestFocus(): Boolean =
    try {
        requestFocus()
    } catch (_: IllegalStateException) {
        // No tile with this requester is in the composition yet.
        false
    }

@Composable
private fun HomePreview(theme: ThemeMode) {
    VideoWebBrowserTheme(theme) {
        HomeScreen(
            sites = listOf(
                Site(id = 1, name = "Example", url = "https://example.com", position = 0, createdAt = 0),
                Site(id = 2, name = "Videos", url = "https://videos.example.org", position = 1, createdAt = 0),
            ),
            focusSiteId = null,
            faviconFile = { File("none-$it.png") },
            keyRouter = KeyRouter(),
            onOpenSite = {},
            onAddSite = {},
            onEditSite = {},
            onDeleteSite = {},
            onReorder = {},
            onOpenAddressBar = {},
            onOpenBookmarks = {},
            onOpenHistory = {},
            onOpenSettings = {},
            onFocusHandled = {},
        )
    }
}

@Preview(device = Devices.TV_1080p)
@Composable
private fun HomeDarkPreview() = HomePreview(ThemeMode.Dark)

@Preview(device = Devices.TV_1080p)
@Composable
private fun HomeLightPreview() = HomePreview(ThemeMode.Light)
