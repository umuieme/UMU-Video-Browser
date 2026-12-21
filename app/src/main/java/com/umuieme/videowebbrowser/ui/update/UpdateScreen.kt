package com.umuieme.videowebbrowser.ui.update

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Devices
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.umuieme.videowebbrowser.BuildConfig
import com.umuieme.videowebbrowser.R
import com.umuieme.videowebbrowser.data.ThemeMode
import com.umuieme.videowebbrowser.ui.UiTags
import com.umuieme.videowebbrowser.ui.theme.VideoWebBrowserTheme
import com.umuieme.videowebbrowser.update.AppUpdate
import com.umuieme.videowebbrowser.update.AppVersion
import com.umuieme.videowebbrowser.update.UpdateStatus

/**
 * "Version x is available": the release notes with Update now / Later, then the download's
 * progress, or what went wrong. Opens by itself on Home, or from Settings.
 *
 * Later has the focus at first: the screen can appear while the user is about to press OK on a
 * site, and that press must not start a download.
 *
 * @param onInstall downloads the update and opens Android's installer.
 * @param onClose leaves the screen, which also stops a running download.
 */
@Composable
fun UpdateScreen(
    status: UpdateStatus?,
    onInstall: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val found = status as? UpdateStatus.Found
    val downloading = status is UpdateStatus.Downloading
    val failed = status is UpdateStatus.Failed
    val installFocus = remember { FocusRequester() }
    val closeFocus = remember { FocusRequester() }
    // The buttons change with the state, so the focus is placed again each time it does.
    LaunchedEffect(downloading, failed) { (if (failed) installFocus else closeFocus).requestFocus() }
    BackHandler(onBack = onClose)

    Surface(modifier = modifier.fillMaxSize().testTag(UiTags.UPDATE)) {
        Column(
            verticalArrangement = Arrangement.spacedBy(16.dp),
            // Overscan-safe margins.
            modifier = Modifier.padding(horizontal = 58.dp, vertical = 27.dp).widthIn(max = 720.dp),
        ) {
            Text(
                text = found?.let { stringResource(R.string.update_title, it.update.version.toString()) }
                    ?: stringResource(R.string.settings_check_updates),
                style = MaterialTheme.typography.displaySmall,
            )
            Text(
                text = stringResource(R.string.update_installed, BuildConfig.VERSION_NAME),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (found != null && found.update.notes.isNotEmpty()) {
                Text(stringResource(R.string.update_whats_new), style = MaterialTheme.typography.titleMedium)
                Text(
                    text = found.update.notes,
                    style = MaterialTheme.typography.bodyMedium,
                    // Not scrollable, so long notes are cut and the buttons always stay on screen.
                    maxLines = NOTES_MAX_LINES,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = when (status) {
                    is UpdateStatus.Downloading -> stringResource(R.string.update_downloading, status.percent)
                    is UpdateStatus.Failed -> stringResource(R.string.update_failed)
                    else -> stringResource(R.string.update_explanation)
                },
                style = MaterialTheme.typography.bodyLarge,
                color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.testTag(UiTags.UPDATE_MESSAGE),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                if (found != null && !downloading) {
                    Button(
                        onClick = onInstall,
                        modifier = Modifier.focusRequester(installFocus).testTag(UiTags.UPDATE_INSTALL),
                    ) { Text(stringResource(if (failed) R.string.update_retry else R.string.update_now)) }
                }
                OutlinedButton(
                    onClick = onClose,
                    modifier = Modifier.focusRequester(closeFocus).testTag(UiTags.UPDATE_CLOSE),
                ) { Text(stringResource(if (downloading) R.string.update_cancel else R.string.update_later)) }
            }
        }
    }
}

private const val NOTES_MAX_LINES = 9

private val PreviewUpdate = AppUpdate(
    version = AppVersion(1, 2, 0),
    notes = "• Update the app from the app\n• Fix the D-pad in full-screen video",
    apkUrl = "",
    sizeBytes = 1,
    sha256 = null,
)

@Preview(device = Devices.TV_1080p)
@Composable
private fun UpdateAvailablePreview() = VideoWebBrowserTheme(ThemeMode.Dark) {
    UpdateScreen(UpdateStatus.Available(PreviewUpdate), onInstall = {}, onClose = {})
}

@Preview(device = Devices.TV_1080p)
@Composable
private fun UpdateDownloadingPreview() = VideoWebBrowserTheme(ThemeMode.Light) {
    UpdateScreen(UpdateStatus.Downloading(PreviewUpdate, 42), onInstall = {}, onClose = {})
}
