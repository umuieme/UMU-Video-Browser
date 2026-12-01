package com.umuieme.videowebbrowser.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.umuieme.videowebbrowser.ui.theme.OverlayColors

/**
 * The panel on the right edge that the page menu, the site options and the history and bookmark
 * options all share: a light scrim over the page, a 380 dp panel in the theme's surface colour
 * with a title, drawn inside the window (no Compose Dialog, which opens a second window and
 * brings the system bars back).
 *
 * Focus can't leave the panel: Left, Up and Down from the edge rows stay put. Back is not handled
 * here; each panel declares its own BackHandler, because what Back does (close, cancel a
 * confirmation) differs.
 *
 * @param title the panel's heading, at most two lines.
 * @param testTag tag for the whole panel (scrim included), or null.
 * @param content the rows, in a scrolling column.
 */
@Composable
fun SidePanel(
    title: String,
    modifier: Modifier = Modifier,
    testTag: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(OverlayColors.PanelScrim)
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier),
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
                .verticalScroll(rememberScrollState())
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
            content()
        }
    }
}
