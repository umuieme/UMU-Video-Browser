package com.umuieme.videowebbrowser.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import com.umuieme.videowebbrowser.R
import com.umuieme.videowebbrowser.ui.UiTags
import com.umuieme.videowebbrowser.ui.components.SidePanel
import com.umuieme.videowebbrowser.ui.settings.ActionRow

/**
 * What can be done with a site: Open, Edit, Move, Delete, in a [SidePanel]. Delete asks first,
 * with Keep focused so a reflex OK is the safe choice. Back closes the confirmation, then the panel.
 */
@Composable
fun SiteOptionsPanel(
    siteName: String,
    onOpen: () -> Unit,
    onEdit: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var confirmingDelete by remember { mutableStateOf(false) }
    val openFocus = remember { FocusRequester() }
    val deleteFocus = remember { FocusRequester() }
    val keepFocus = remember { FocusRequester() }
    var wasConfirming by remember { mutableStateOf(false) }

    LaunchedEffect(confirmingDelete) {
        when {
            confirmingDelete -> keepFocus.requestFocus()
            wasConfirming -> deleteFocus.requestFocus()
            else -> openFocus.requestFocus()
        }
        wasConfirming = confirmingDelete
    }

    // The confirmation's handler is declared last, so it wins: Back first cancels the delete.
    BackHandler(onBack = onDismiss)
    BackHandler(enabled = confirmingDelete) { confirmingDelete = false }

    SidePanel(title = siteName, modifier = modifier, testTag = UiTags.OPTIONS) {
        if (confirmingDelete) {
            Text(
                text = stringResource(R.string.site_options_delete_confirm, siteName),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = { confirmingDelete = false },
                modifier = Modifier.focusRequester(keepFocus).testTag(UiTags.OPTIONS_KEEP),
            ) { Text(stringResource(R.string.site_options_keep)) }
            OutlinedButton(
                onClick = onDelete,
                modifier = Modifier.testTag(UiTags.OPTIONS_DELETE_CONFIRM),
            ) { Text(stringResource(R.string.site_options_delete)) }
        } else {
            ActionRow(
                title = stringResource(R.string.site_options_open),
                onClick = onOpen,
                modifier = Modifier.focusRequester(openFocus).testTag(UiTags.OPTIONS_OPEN),
            )
            ActionRow(
                title = stringResource(R.string.site_options_edit),
                onClick = onEdit,
                modifier = Modifier.testTag(UiTags.OPTIONS_EDIT),
            )
            ActionRow(
                title = stringResource(R.string.site_options_move),
                onClick = onMove,
                modifier = Modifier.testTag(UiTags.OPTIONS_MOVE),
            )
            ActionRow(
                title = stringResource(R.string.site_options_delete),
                onClick = { confirmingDelete = true },
                modifier = Modifier.focusRequester(deleteFocus).testTag(UiTags.OPTIONS_DELETE),
            )
        }
    }
}
