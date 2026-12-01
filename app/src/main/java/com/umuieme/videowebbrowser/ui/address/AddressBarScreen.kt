package com.umuieme.videowebbrowser.ui.address

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Devices
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.umuieme.videowebbrowser.R
import com.umuieme.videowebbrowser.browser.address.AddressAction
import com.umuieme.videowebbrowser.browser.address.AddressInput
import com.umuieme.videowebbrowser.browser.address.Suggestion
import com.umuieme.videowebbrowser.browser.address.SuggestionRanker
import com.umuieme.videowebbrowser.data.SearchEngine
import com.umuieme.videowebbrowser.data.ThemeMode
import com.umuieme.videowebbrowser.ui.AddressError
import com.umuieme.videowebbrowser.ui.UiTags
import com.umuieme.videowebbrowser.ui.components.PageRow
import com.umuieme.videowebbrowser.ui.components.TvTextField
import com.umuieme.videowebbrowser.ui.theme.VideoWebBrowserTheme

/**
 * The address bar: a full-screen page with a text field on top, the "Go to" or "Search <engine> for" action
 * for the typed text, and below it the suggestions (bookmarks and history that match).
 *
 * The keyboard opens at once. Over a page the field starts with the page's address, all selected
 * so typing replaces it; while the text still is that address, suggestions show as if nothing
 * was typed (see [onQueryChanged]). Back is declared before the field so the field's own handling
 * (closing the keyboard) comes first.
 *
 * @param initialText the page address to start with, or empty.
 * @param searchEngine the engine a search goes to, named on the action row.
 * @param suggestions ranked suggestions for what is typed.
 * @param error why the last Go was refused, shown under the field.
 * @param onQueryChanged the text changed; blank while it still equals [initialText].
 * @param onSubmit Go was pressed (keyboard action, or OK on the action row) with this text.
 * @param onOpen OK on a suggestion.
 * @param onBack Back with the keyboard closed.
 */
@Composable
fun AddressBarScreen(
    initialText: String,
    searchEngine: SearchEngine,
    suggestions: List<Suggestion>,
    error: AddressError?,
    onQueryChanged: (String) -> Unit,
    onSubmit: (String) -> Unit,
    onOpen: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Captured once: the page behind can change its URL (pushState, a redirect) while this is open,
    // and the field keeps its first text, so later values of initialText must not be compared.
    val openedWith = remember { initialText }
    val state = rememberTextFieldState(openedWith, TextRange(0, openedWith.length))
    val fieldFocus = remember { FocusRequester() }
    val currentOnQueryChanged by rememberUpdatedState(onQueryChanged)
    LaunchedEffect(state) {
        snapshotFlow { state.text.toString() }.collect { text ->
            currentOnQueryChanged(if (text == openedWith) "" else text)
        }
    }

    BackHandler(onBack = onBack)

    Surface(modifier = modifier.fillMaxSize().testTag(UiTags.ADDRESS_BAR)) {
        Column(modifier = Modifier.fillMaxSize().padding(horizontal = 58.dp, vertical = 27.dp)) {
            TvTextField(
                state = state,
                label = stringResource(R.string.address_field_label),
                placeholder = stringResource(R.string.address_field_placeholder),
                focusRequester = fieldFocus,
                onImeAction = { onSubmit(state.text.toString()) },
                // Text, not Uri: TV keyboards' URL layout has no space bar, so searches of more
                // than one word couldn't be typed. Addresses type fine on the text layout.
                keyboardType = KeyboardType.Text,
                imeAction = ImeAction.Go,
                testTag = UiTags.ADDRESS_FIELD,
                startEditing = true,
            )
            if (error != null) {
                Text(
                    text = stringResource(R.string.site_url_error_unsupported_scheme),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 8.dp).testTag(UiTags.ADDRESS_ERROR),
                )
            }
            Spacer(Modifier.height(16.dp))
            SuggestionList(state, searchEngine, suggestions, onSubmit, onOpen)
        }
    }
}

@Composable
private fun SuggestionList(
    state: TextFieldState,
    searchEngine: SearchEngine,
    suggestions: List<Suggestion>,
    onSubmit: (String) -> Unit,
    onOpen: (String) -> Unit,
) {
    val text = state.text.toString()
    val action = remember(text) { AddressInput.parse(text) }
    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        if (action != AddressAction.Blank) {
            item(key = "action") {
                ListItem(
                    selected = false,
                    onClick = { onSubmit(text) },
                    headlineContent = { Text(actionLabel(action, text, searchEngine)) },
                    modifier = Modifier.testTag(UiTags.ADDRESS_ACTION),
                )
            }
        }
        itemsIndexed(suggestions, key = { _, suggestion -> suggestion.url }) { index, suggestion ->
            PageRow(
                title = suggestion.title,
                url = suggestion.url,
                onClick = { onOpen(suggestion.url) },
                trailing = if (suggestion.isBookmark) stringResource(R.string.address_bookmark_label) else null,
                modifier = Modifier.testTag(UiTags.addressSuggestion(index)),
            )
        }
    }
}

/** "Go to example.com/x" for an address, "Search DuckDuckGo for “cats”" for a search. */
@Composable
private fun actionLabel(action: AddressAction, text: String, engine: SearchEngine): String = when (action) {
    is AddressAction.Search -> stringResource(R.string.address_action_search, engine.label, action.query)
    is AddressAction.Navigate -> stringResource(R.string.address_action_go, SuggestionRanker.displayAddress(action.url))
    AddressAction.Blank, AddressAction.Unsupported -> stringResource(R.string.address_action_go, text.trim())
}

@Composable
private fun AddressBarPreview(theme: ThemeMode) {
    VideoWebBrowserTheme(theme) {
        AddressBarScreen(
            initialText = "cats",
            searchEngine = SearchEngine.DEFAULT,
            suggestions = listOf(
                Suggestion("https://example.com/b", "Bookmarked cats", isBookmark = true),
                Suggestion("https://example.com/watch/1", "Cat video", isBookmark = false),
            ),
            error = null,
            onQueryChanged = {},
            onSubmit = {},
            onOpen = {},
            onBack = {},
        )
    }
}

@Preview(device = Devices.TV_1080p)
@Composable
private fun AddressBarDarkPreview() = AddressBarPreview(ThemeMode.Dark)

@Preview(device = Devices.TV_1080p)
@Composable
private fun AddressBarLightPreview() = AddressBarPreview(ThemeMode.Light)
