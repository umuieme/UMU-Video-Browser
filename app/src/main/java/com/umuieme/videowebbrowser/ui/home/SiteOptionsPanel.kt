package com.umuieme.videowebbrowser.ui.home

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
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import com.umuieme.videowebbrowser.R
import com.umuieme.videowebbrowser.ui.UiTags
import com.umuieme.videowebbrowser.ui.settings.ActionRow

/**
 * What can be done with a site: Open, Edit, Move, Delete. A panel on the right edge over a light
 * scrim, styled like the page menu and drawn inside the window (no Compose Dialog). Focus can't
 * leave the panel. Delete asks first, with Keep focused so a reflex OK is the safe choice. Back
 * closes the confirmation, then the panel.
 */
// FocusProperties.exit is still marked experimental, but is the supported way to trap D-pad focus.
@OptIn(ExperimentalComposeUiApi::class)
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

    Box(
        modifier = modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.25f)).testTag(UiTags.OPTIONS),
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
                .focusProperties { exit = { FocusRequester.Cancel } }
                .focusGroup(),
        ) {
            Text(
                text = siteName,
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(8.dp))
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
}
