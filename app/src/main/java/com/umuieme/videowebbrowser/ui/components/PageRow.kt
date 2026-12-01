package com.umuieme.videowebbrowser.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.tv.material3.ListItem
import androidx.tv.material3.Text
import com.umuieme.videowebbrowser.browser.address.SuggestionRanker

/**
 * A row for a web page: its letter badge, the title (or the address when it has none) and the
 * address without scheme and `www.`. Used by the address bar, History and Bookmarks.
 *
 * @param onLongClick called when OK is held; null for rows that have no options.
 * @param trailing small text at the end of the row, e.g. a "Bookmark" label.
 */
@Composable
fun PageRow(
    title: String?,
    url: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    trailing: String? = null,
) {
    val address = SuggestionRanker.displayAddress(url)
    ListItem(
        selected = false,
        onClick = onClick,
        onLongClick = onLongClick,
        headlineContent = { Text(title ?: address, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = if (title != null) {
            { Text(address, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        } else {
            null
        },
        leadingContent = { LetterBadge(title, url) },
        trailingContent = trailing?.let { { Text(it) } },
        modifier = modifier,
    )
}
