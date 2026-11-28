package com.umuieme.videowebbrowser.ui.settings

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.ListItem
import androidx.tv.material3.Switch
import androidx.tv.material3.Text
import com.umuieme.videowebbrowser.R
import com.umuieme.videowebbrowser.data.ZoomLevels

/*
 * Rows shared by the menu and the Settings screen. They are ordinary focusable tv-material
 * components, so the D-pad needs no key handling of its own: Up/Down move between rows,
 * Left/Right inside the zoom row, OK presses.
 */

/**
 * A row that does something when OK is pressed. A disabled row stays focusable but ignores OK
 * (tv-material's behaviour), so focus can pass over it and the list doesn't jump.
 */
@Composable
fun ActionRow(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    enabled: Boolean = true,
) {
    ListItem(
        selected = false,
        onClick = onClick,
        enabled = enabled,
        headlineContent = { Text(title) },
        supportingContent = subtitle?.let { { Text(it) } },
        modifier = modifier,
    )
}

/** A row with an on/off switch; OK anywhere on the row toggles it. */
@Composable
fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    ListItem(
        selected = false,
        onClick = { onToggle(!checked) },
        headlineContent = { Text(title) },
        supportingContent = { Text(subtitle) },
        // No callback: the switch only shows the state; the row is the one focus target.
        trailingContent = { Switch(checked = checked, onCheckedChange = null) },
        modifier = modifier.semantics { toggleableState = ToggleableState(checked) },
    )
}

/**
 * "−  110 %  +": the value button resets to 100 %. − and + are disabled at the ends; in
 * tv-material a disabled button stays focusable but ignores OK, so focus can stay on it.
 */
@Composable
fun ZoomRow(
    percent: Int,
    actions: SettingsActions,
    tags: ZoomTags,
    modifier: Modifier = Modifier,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        // One focus unit: entering from above or below lands on one button, Left/Right move within.
        modifier = modifier.focusGroup(),
    ) {
        Button(
            onClick = actions.onZoomOut,
            enabled = ZoomLevels.canZoomOut(percent),
            modifier = Modifier.testTag(tags.zoomOut),
        ) { Text(stringResource(R.string.zoom_out_glyph)) }
        Button(
            onClick = actions.onZoomReset,
            modifier = Modifier.testTag(tags.value),
        ) { Text(stringResource(R.string.menu_zoom_value, percent)) }
        Button(
            onClick = actions.onZoomIn,
            enabled = ZoomLevels.canZoomIn(percent),
            modifier = Modifier.testTag(tags.zoomIn),
        ) { Text(stringResource(R.string.zoom_in_glyph)) }
    }
}

/** Test tags for the three buttons of a [ZoomRow] (the menu and Settings each have one). */
class ZoomTags(val zoomOut: String, val value: String, val zoomIn: String)
