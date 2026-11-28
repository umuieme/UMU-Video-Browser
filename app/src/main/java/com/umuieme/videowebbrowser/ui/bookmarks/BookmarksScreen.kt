package com.umuieme.videowebbrowser.ui.bookmarks

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Devices
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.umuieme.videowebbrowser.R
import com.umuieme.videowebbrowser.data.ThemeMode
import com.umuieme.videowebbrowser.data.bookmarks.Bookmark
import com.umuieme.videowebbrowser.input.KeyRouter
import com.umuieme.videowebbrowser.ui.UiTags
import com.umuieme.videowebbrowser.ui.components.KeyedFocusRequesters
import com.umuieme.videowebbrowser.ui.components.OkReleaseGuard
import com.umuieme.videowebbrowser.ui.components.PageOptionsLabels
import com.umuieme.videowebbrowser.ui.components.PageOptionsPanel
import com.umuieme.videowebbrowser.ui.components.PageOptionsTags
import com.umuieme.videowebbrowser.ui.components.PageRow
import com.umuieme.videowebbrowser.ui.components.requestFocusWhenReady
import com.umuieme.videowebbrowser.ui.theme.VideoWebBrowserTheme
import kotlinx.coroutines.launch

/**
 * The Bookmarks page: saved pages, newest first. OK opens one; holding OK opens its options (Open,
 * Delete). Delete asks first, with Keep focused so a reflex OK is the safe choice.
 *
 * Used as an overlay over a page (Back returns to the menu) and as the Bookmarks route from Home.
 *
 * @param bookmarks newest first.
 * @param keyRouter for [OkReleaseGuard]: the release of a held OK must not press the options panel.
 * @param onOpen OK on a bookmark.
 * @param onDelete deletes one bookmark (after the confirmation).
 * @param onBack Back.
 */
@Composable
fun BookmarksScreen(
    bookmarks: List<Bookmark>,
    keyRouter: KeyRouter,
    onOpen: (url: String) -> Unit,
    onDelete: (id: Long) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var optionsId by rememberSaveable { mutableStateOf<Long?>(null) }
    // True from a long press until OK is released again (see OkReleaseGuard).
    var okHeld by remember { mutableStateOf(false) }
    val rowFocus = remember { KeyedFocusRequesters<Long>() }
    val scope = rememberCoroutineScope()

    // Focus the first bookmark; with none there is nothing to focus and Back leaves.
    LaunchedEffect(Unit) { bookmarks.firstOrNull()?.let { rowFocus[it.id].requestFocusWhenReady() } }

    BackHandler(onBack = onBack)
    OkReleaseGuard(active = okHeld, keyRouter = keyRouter, onReleased = { okHeld = false })

    Surface(modifier = modifier.fillMaxSize().testTag(UiTags.BOOKMARKS)) {
        Box(Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize().padding(horizontal = 58.dp, vertical = 27.dp)) {
                Text(text = stringResource(R.string.bookmarks_title), style = MaterialTheme.typography.displaySmall)
                if (bookmarks.isEmpty()) {
                    Text(
                        text = stringResource(R.string.bookmarks_empty),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 24.dp).testTag(UiTags.BOOKMARKS_EMPTY),
                    )
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.weight(1f).fillMaxWidth().padding(top = 16.dp),
                    ) {
                        items(bookmarks, key = { it.id }) { bookmark ->
                            PageRow(
                                title = bookmark.title,
                                url = bookmark.url,
                                onClick = { onOpen(bookmark.url) },
                                onLongClick = {
                                    okHeld = true
                                    optionsId = bookmark.id
                                },
                                modifier = Modifier
                                    .focusRequester(rowFocus[bookmark.id])
                                    .testTag(UiTags.bookmark(bookmark.id)),
                            )
                        }
                    }
                    Text(
                        text = stringResource(R.string.bookmarks_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }

            val optionsBookmark = optionsId?.let { id -> bookmarks.firstOrNull { it.id == id } }
            if (optionsBookmark != null) {
                PageOptionsPanel(
                    title = optionsBookmark.title,
                    labels = PageOptionsLabels(
                        open = stringResource(R.string.bookmarks_options_open),
                        remove = stringResource(R.string.bookmarks_options_delete),
                        keep = stringResource(R.string.bookmarks_keep),
                        confirmMessage = stringResource(R.string.bookmarks_delete_confirm),
                    ),
                    tags = PageOptionsTags(
                        open = UiTags.BOOKMARK_OPTIONS_OPEN,
                        remove = UiTags.BOOKMARK_OPTIONS_DELETE,
                        confirmRemove = UiTags.BOOKMARK_DELETE_CONFIRM,
                        keep = UiTags.BOOKMARK_KEEP,
                    ),
                    onOpen = {
                        optionsId = null
                        onOpen(optionsBookmark.url)
                    },
                    onRemove = {
                        optionsId = null
                        // Focus a neighbour first: the deleted row is about to disappear.
                        val index = bookmarks.indexOfFirst { it.id == optionsBookmark.id }
                        val neighbour = bookmarks.getOrNull(index + 1) ?: bookmarks.getOrNull(index - 1)
                        neighbour?.let { scope.launch { rowFocus[it.id].requestFocusWhenReady() } }
                        onDelete(optionsBookmark.id)
                    },
                    onDismiss = {
                        optionsId = null
                        scope.launch { rowFocus[optionsBookmark.id].requestFocusWhenReady() }
                    },
                )
            }
        }
    }
}

@Composable
private fun BookmarksPreview(theme: ThemeMode) {
    VideoWebBrowserTheme(theme) {
        BookmarksScreen(
            bookmarks = listOf(
                Bookmark(1, "https://example.com/watch/1", "Cat video", 2),
                Bookmark(2, "https://example.org/", "https://example.org/", 1),
            ),
            keyRouter = KeyRouter(),
            onOpen = {},
            onDelete = {},
            onBack = {},
        )
    }
}

@Preview(device = Devices.TV_1080p)
@Composable
private fun BookmarksScreenDarkPreview() = BookmarksPreview(ThemeMode.Dark)

@Preview(device = Devices.TV_1080p)
@Composable
private fun BookmarksScreenLightPreview() = BookmarksPreview(ThemeMode.Light)
