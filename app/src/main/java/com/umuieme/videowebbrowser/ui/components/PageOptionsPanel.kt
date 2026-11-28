package com.umuieme.videowebbrowser.ui.components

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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import com.umuieme.videowebbrowser.ui.settings.ActionRow

/** Test tags of a [PageOptionsPanel]'s rows. [confirmRemove] and [keep] belong to the confirmation, if there is one. */
class PageOptionsTags(
    val open: String,
    val remove: String,
    val confirmRemove: String? = null,
    val keep: String? = null,
)

/** The words of a [PageOptionsPanel]. [confirmMessage] null means removing needs no confirmation. */
class PageOptionsLabels(
    val open: String,
    val remove: String,
    val keep: String,
    val confirmMessage: String?,
)

/**
 * What can be done with a history entry or bookmark: Open, and remove (Remove from history,
 * Delete). A panel on the right edge over a light scrim, styled like the site options and drawn
 * inside the window (no Compose Dialog). Focus can't leave the panel. When [PageOptionsLabels.confirmMessage]
 * is set, removing asks first with Keep focused, so a reflex OK is the safe choice. Back closes the
 * confirmation, then the panel.
 */
@Composable
fun PageOptionsPanel(
    title: String,
    labels: PageOptionsLabels,
    tags: PageOptionsTags,
    onOpen: () -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var confirming by remember { mutableStateOf(false) }
    val openFocus = remember { FocusRequester() }
    val removeFocus = remember { FocusRequester() }
    val keepFocus = remember { FocusRequester() }
    var wasConfirming by remember { mutableStateOf(false) }

    LaunchedEffect(confirming) {
        when {
            confirming -> keepFocus.requestFocus()
            wasConfirming -> removeFocus.requestFocus()
            else -> openFocus.requestFocus()
        }
        wasConfirming = confirming
    }

    // The confirmation's handler is declared last, so it wins: Back first cancels the removal.
    BackHandler(onBack = onDismiss)
    BackHandler(enabled = confirming) { confirming = false }

    Box(
        modifier = modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.25f)),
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
                .focusProperties { onExit = { cancelFocusChange() } }
                .focusGroup(),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
            )
            Spacer(Modifier.height(8.dp))
            if (confirming && labels.confirmMessage != null) {
                Text(
                    text = labels.confirmMessage,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = { confirming = false },
                    modifier = Modifier.focusRequester(keepFocus).optionalTestTag(tags.keep),
                ) { Text(labels.keep) }
                OutlinedButton(
                    onClick = onRemove,
                    modifier = Modifier.optionalTestTag(tags.confirmRemove),
                ) { Text(labels.remove) }
            } else {
                ActionRow(
                    title = labels.open,
                    onClick = onOpen,
                    modifier = Modifier.focusRequester(openFocus).testTag(tags.open),
                )
                ActionRow(
                    title = labels.remove,
                    onClick = if (labels.confirmMessage != null) ({ confirming = true }) else onRemove,
                    modifier = Modifier.focusRequester(removeFocus).testTag(tags.remove),
                )
            }
        }
    }
}

private fun Modifier.optionalTestTag(tag: String?): Modifier = if (tag == null) this else testTag(tag)
