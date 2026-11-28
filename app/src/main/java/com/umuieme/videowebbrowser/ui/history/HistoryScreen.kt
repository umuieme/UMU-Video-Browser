package com.umuieme.videowebbrowser.ui.history

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Devices
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.umuieme.videowebbrowser.R
import com.umuieme.videowebbrowser.data.ThemeMode
import com.umuieme.videowebbrowser.data.history.DayLabelKind
import com.umuieme.videowebbrowser.data.history.HistoryEntry
import com.umuieme.videowebbrowser.data.history.HistoryGrouping
import com.umuieme.videowebbrowser.data.history.HistoryRow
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
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.launch

/**
 * The History page: the visited pages, newest first, under a header for each day. OK opens a page;
 * holding OK opens its options (Open, Remove from history). "Clear history" asks first, with Keep
 * focused so a reflex OK is the safe choice.
 *
 * Used as an overlay over a page (Back returns to the menu) and as the History route from Home.
 *
 * @param entries newest first; null while they are still loading (nothing but the header shows).
 * @param keyRouter for [OkReleaseGuard]: the release of a held OK must not press the options panel.
 * @param onOpen OK on an entry.
 * @param onRemove removes one entry.
 * @param onClear removes them all (after the confirmation).
 * @param onBack Back.
 */
@Composable
fun HistoryScreen(
    entries: List<HistoryEntry>?,
    keyRouter: KeyRouter,
    onOpen: (url: String) -> Unit,
    onRemove: (id: Long) -> Unit,
    onClear: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var confirmingClear by remember { mutableStateOf(false) }
    var optionsId by rememberSaveable { mutableStateOf<Long?>(null) }
    // True from a long press until OK is released again (see OkReleaseGuard).
    var okHeld by remember { mutableStateOf(false) }
    val clearFocus = remember { FocusRequester() }
    val keepFocus = remember { FocusRequester() }
    val rowFocus = remember { KeyedFocusRequesters<Long>() }
    val scope = rememberCoroutineScope()

    val rows = remember(entries) { HistoryGrouping.group(entries.orEmpty(), System.currentTimeMillis(), ZoneId.systemDefault()) }

    LaunchedEffect(confirmingClear) {
        if (confirmingClear) keepFocus.requestFocus() else clearFocus.requestFocusWhenReady()
    }

    // The confirmation's handler is declared last, so it wins: Back first cancels the clearing.
    BackHandler(onBack = onBack)
    BackHandler(enabled = confirmingClear) { confirmingClear = false }
    OkReleaseGuard(active = okHeld, keyRouter = keyRouter, onReleased = { okHeld = false })

    Surface(modifier = modifier.fillMaxSize().testTag(UiTags.HISTORY)) {
        Box(Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize().padding(horizontal = 58.dp, vertical = 27.dp)) {
                Header(
                    confirmingClear = confirmingClear,
                    hasEntries = !entries.isNullOrEmpty(),
                    onAskClear = { confirmingClear = true },
                    onKeep = { confirmingClear = false },
                    onClear = {
                        confirmingClear = false
                        onClear()
                    },
                    clearFocus = clearFocus,
                    keepFocus = keepFocus,
                )
                if (entries == null) {
                    // Still loading: show nothing rather than a flash of "No history yet".
                } else if (entries.isEmpty()) {
                    Text(
                        text = stringResource(R.string.history_empty),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 24.dp).testTag(UiTags.HISTORY_EMPTY),
                    )
                } else {
                    EntryList(
                        rows = rows,
                        rowFocus = rowFocus,
                        onOpen = onOpen,
                        onLongClick = { id ->
                            okHeld = true
                            optionsId = id
                        },
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = stringResource(R.string.history_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }

            val optionsEntry = optionsId?.let { id -> entries?.firstOrNull { it.id == id } }
            if (optionsEntry != null) {
                PageOptionsPanel(
                    title = optionsEntry.title ?: optionsEntry.url,
                    labels = PageOptionsLabels(
                        open = stringResource(R.string.history_options_open),
                        remove = stringResource(R.string.history_options_remove),
                        keep = stringResource(R.string.history_keep),
                        confirmMessage = null,
                    ),
                    tags = PageOptionsTags(open = UiTags.HISTORY_OPTIONS_OPEN, remove = UiTags.HISTORY_OPTIONS_REMOVE),
                    onOpen = {
                        optionsId = null
                        onOpen(optionsEntry.url)
                    },
                    onRemove = {
                        optionsId = null
                        // Focus first: the row is about to disappear.
                        scope.launch { clearFocus.requestFocusWhenReady() }
                        onRemove(optionsEntry.id)
                    },
                    onDismiss = {
                        optionsId = null
                        scope.launch { rowFocus[optionsEntry.id].requestFocusWhenReady() }
                    },
                )
            }
        }
    }
}

@Composable
private fun Header(
    confirmingClear: Boolean,
    hasEntries: Boolean,
    onAskClear: () -> Unit,
    onKeep: () -> Unit,
    onClear: () -> Unit,
    clearFocus: FocusRequester,
    keepFocus: FocusRequester,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(text = stringResource(R.string.history_title), style = MaterialTheme.typography.displaySmall)
        // A Row, so Left/Right moves between the buttons with the D-pad.
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            if (confirmingClear) {
                Text(stringResource(R.string.history_clear_confirm), style = MaterialTheme.typography.bodyLarge)
                Button(onClick = onKeep, modifier = Modifier.focusRequester(keepFocus).testTag(UiTags.HISTORY_KEEP)) {
                    Text(stringResource(R.string.history_keep))
                }
                OutlinedButton(onClick = onClear, modifier = Modifier.testTag(UiTags.HISTORY_CLEAR_CONFIRM)) {
                    Text(stringResource(R.string.history_clear_confirm_action))
                }
            } else {
                Button(
                    onClick = onAskClear,
                    enabled = hasEntries,
                    modifier = Modifier.focusRequester(clearFocus).testTag(UiTags.HISTORY_CLEAR),
                ) { Text(stringResource(R.string.history_clear)) }
            }
        }
    }
}

@Composable
private fun EntryList(
    rows: List<HistoryRow>,
    rowFocus: KeyedFocusRequesters<Long>,
    onOpen: (url: String) -> Unit,
    onLongClick: (id: Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier.fillMaxWidth().padding(top = 16.dp),
    ) {
        items(
            rows,
            key = { row ->
                when (row) {
                    is HistoryRow.Header -> "day-${row.day}"
                    is HistoryRow.Entry -> row.entry.id
                }
            },
        ) { row ->
            when (row) {
                is HistoryRow.Header -> DayHeader(row)
                is HistoryRow.Entry -> PageRow(
                    title = row.entry.title,
                    url = row.entry.url,
                    onClick = { onOpen(row.entry.url) },
                    onLongClick = { onLongClick(row.entry.id) },
                    modifier = Modifier
                        .focusRequester(rowFocus[row.entry.id])
                        .testTag(UiTags.historyEntry(row.entry.id)),
                )
            }
        }
    }
}

@Composable
private fun DayHeader(header: HistoryRow.Header) {
    Text(
        text = dayLabel(header.kind, header.day),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp),
    )
}

@Composable
private fun dayLabel(kind: DayLabelKind, day: LocalDate): String = when (kind) {
    DayLabelKind.Today -> stringResource(R.string.history_today)
    DayLabelKind.Yesterday -> stringResource(R.string.history_yesterday)
    DayLabelKind.Date -> day.format(DateTimeFormatter.ofPattern("EEE d MMM", LocalConfiguration.current.locales[0]))
}

@Composable
private fun HistoryPreview(theme: ThemeMode) {
    val now = System.currentTimeMillis()
    VideoWebBrowserTheme(theme) {
        HistoryScreen(
            entries = listOf(
                HistoryEntry(1, "https://example.com/watch/1", "Cat video", now, 3),
                HistoryEntry(2, "https://example.org/", null, now - 26 * 60 * 60 * 1000, 1),
            ),
            keyRouter = KeyRouter(),
            onOpen = {},
            onRemove = {},
            onClear = {},
            onBack = {},
        )
    }
}

@Preview(device = Devices.TV_1080p)
@Composable
private fun HistoryScreenDarkPreview() = HistoryPreview(ThemeMode.Dark)

@Preview(device = Devices.TV_1080p)
@Composable
private fun HistoryScreenLightPreview() = HistoryPreview(ThemeMode.Light)
