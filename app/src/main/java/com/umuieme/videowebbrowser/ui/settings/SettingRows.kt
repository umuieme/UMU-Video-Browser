package com.umuieme.videowebbrowser.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.tooling.preview.Devices
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Surface
import androidx.tv.material3.Switch
import androidx.tv.material3.Text
import com.umuieme.videowebbrowser.R
import com.umuieme.videowebbrowser.data.SearchEngine
import com.umuieme.videowebbrowser.data.ThemeMode
import com.umuieme.videowebbrowser.data.ZoomLevels
import com.umuieme.videowebbrowser.ui.theme.VideoWebBrowserTheme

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

/** A row with an on/off switch; OK anywhere on the row toggles it. A disabled row stays focusable but ignores OK. */
@Composable
fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    ListItem(
        selected = false,
        onClick = { onToggle(!checked) },
        enabled = enabled,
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

/**
 * A row that picks one of a few [options]. The row shows the current value; OK expands the options
 * as indented rows right below it, OK on an option saves it and collapses, Back collapses without
 * changing anything.
 *
 * Focus: expanding moves focus to the selected option (so OK then Back is harmless and the arrows
 * start at the current value); collapsing, by choosing or by Back, returns focus to the row.
 * [expanded] is hoisted so the screen can keep one row open at a time.
 *
 * @param label the visible name of an option, also used for the current value.
 * @param summary an optional second line under the current value.
 * @param optionSummary an optional extra line for an option.
 * @param optionTag the test tag of an option's row; [testTag] is the collapsed row's.
 * @param rowFocus focus target of the row itself, so the screen can focus it first.
 */
@Composable
fun <T> ChoiceRow(
    title: String,
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    expanded: Boolean,
    onExpand: () -> Unit,
    onCollapse: () -> Unit,
    onSelect: (T) -> Unit,
    testTag: String,
    optionTag: (T) -> String,
    modifier: Modifier = Modifier,
    summary: String? = null,
    optionSummary: @Composable (T) -> String? = { null },
    enabled: Boolean = true,
    rowFocus: FocusRequester = remember { FocusRequester() },
) {
    val selectedFocus = remember { FocusRequester() }
    var wasExpanded by remember { mutableStateOf(false) }
    LaunchedEffect(expanded) {
        if (expanded) selectedFocus.requestFocus() else if (wasExpanded) rowFocus.requestFocus()
        wasExpanded = expanded
    }
    // Declared after the screen's own handler, so Back closes the options first.
    BackHandler(enabled = expanded, onBack = onCollapse)

    Column(modifier = modifier) {
        ListItem(
            selected = false,
            onClick = onExpand,
            enabled = enabled,
            headlineContent = { Text(title) },
            supportingContent = {
                Column {
                    Text(label(selected))
                    summary?.let { Text(it) }
                }
            },
            modifier = Modifier.focusRequester(rowFocus).testTag(testTag),
        )
        if (expanded) {
            Column(modifier = Modifier.padding(start = 32.dp).focusGroup()) {
                options.forEach { option ->
                    val isSelected = option == selected
                    val extra = optionSummary(option)
                    ListItem(
                        selected = false,
                        onClick = {
                            onSelect(option)
                            onCollapse()
                        },
                        headlineContent = { Text(label(option)) },
                        supportingContent = if (isSelected || extra != null) {
                            {
                                Column {
                                    if (isSelected) {
                                        Text(
                                            text = stringResource(R.string.settings_selected),
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                    extra?.let { Text(it) }
                                }
                            }
                        } else {
                            null
                        },
                        modifier = Modifier
                            .then(if (isSelected) Modifier.focusRequester(selectedFocus) else Modifier)
                            .testTag(optionTag(option)),
                    )
                }
            }
        }
    }
}

/** Test tags for a [ConfirmActionRow]: the collapsed row and its two confirm buttons. */
class ConfirmTags(val row: String, val confirm: String, val keep: String)

/**
 * A row that needs a second OK. OK turns the row into "message  [confirmLabel]  [keepLabel]" with
 * Keep focused first, so a reflex OK is the safe choice. Keep (or Back) returns to the row with
 * focus on it; so does confirming, unless [refocusAfterConfirm] is false because the caller
 * focuses something else (the row is about to disappear).
 *
 * @param subtitle shown under the title while collapsed; null for none.
 * @param onConfirm runs after the user chose [confirmLabel].
 */
@Composable
fun ConfirmActionRow(
    title: String,
    subtitle: String?,
    confirmMessage: String,
    confirmLabel: String,
    keepLabel: String,
    onConfirm: () -> Unit,
    tags: ConfirmTags,
    modifier: Modifier = Modifier,
    refocusAfterConfirm: Boolean = true,
) {
    val rowFocus = remember { FocusRequester() }
    val keepFocus = remember { FocusRequester() }
    var confirming by remember { mutableStateOf(false) }
    var returnFocus by remember { mutableStateOf(false) }
    LaunchedEffect(confirming) {
        if (confirming) {
            keepFocus.requestFocus()
        } else if (returnFocus) {
            returnFocus = false
            rowFocus.requestFocus()
        }
    }
    // Declared after the screen's own handler, so Back first cancels the question.
    BackHandler(enabled = confirming) {
        confirming = false
        returnFocus = true
    }

    if (confirming) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            modifier = modifier.padding(horizontal = 16.dp, vertical = 4.dp).focusGroup(),
        ) {
            Text(text = confirmMessage, style = MaterialTheme.typography.bodyLarge)
            OutlinedButton(
                onClick = {
                    confirming = false
                    returnFocus = refocusAfterConfirm
                    onConfirm()
                },
                modifier = Modifier.testTag(tags.confirm),
            ) { Text(confirmLabel) }
            Button(
                onClick = {
                    confirming = false
                    returnFocus = true
                },
                modifier = Modifier.focusRequester(keepFocus).testTag(tags.keep),
            ) { Text(keepLabel) }
        }
    } else {
        ActionRow(
            title = title,
            subtitle = subtitle,
            onClick = { confirming = true },
            modifier = modifier.focusRequester(rowFocus).testTag(tags.row),
        )
    }
}

@Composable
private fun RowsPreview(theme: ThemeMode, expanded: Boolean) {
    VideoWebBrowserTheme(theme) {
        Surface {
            Column(modifier = Modifier.padding(24.dp)) {
                ChoiceRow(
                    title = "Search engine",
                    options = SearchEngine.entries,
                    selected = SearchEngine.DuckDuckGo,
                    label = { it.label },
                    expanded = expanded,
                    onExpand = {},
                    onCollapse = {},
                    onSelect = {},
                    testTag = "choice",
                    optionTag = { it.name },
                )
                ConfirmActionRow(
                    title = "Clear history",
                    subtitle = "Removes the list of pages you visited",
                    confirmMessage = "Clear all history?",
                    confirmLabel = "Clear",
                    keepLabel = "Keep",
                    onConfirm = {},
                    tags = ConfirmTags("row", "confirm", "keep"),
                )
            }
        }
    }
}

@Preview(device = Devices.TV_1080p)
@Composable
private fun RowsCollapsedDarkPreview() = RowsPreview(ThemeMode.Dark, expanded = false)

@Preview(device = Devices.TV_1080p)
@Composable
private fun RowsExpandedDarkPreview() = RowsPreview(ThemeMode.Dark, expanded = true)

@Preview(device = Devices.TV_1080p)
@Composable
private fun RowsCollapsedLightPreview() = RowsPreview(ThemeMode.Light, expanded = false)

@Preview(device = Devices.TV_1080p)
@Composable
private fun RowsExpandedLightPreview() = RowsPreview(ThemeMode.Light, expanded = true)
