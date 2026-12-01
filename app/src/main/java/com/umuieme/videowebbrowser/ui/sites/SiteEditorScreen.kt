package com.umuieme.videowebbrowser.ui.sites

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Devices
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.umuieme.videowebbrowser.R
import com.umuieme.videowebbrowser.browser.UrlNormalizer
import com.umuieme.videowebbrowser.browser.UrlResult
import com.umuieme.videowebbrowser.data.ThemeMode
import com.umuieme.videowebbrowser.data.sites.Site
import com.umuieme.videowebbrowser.data.sites.SiteInputError
import com.umuieme.videowebbrowser.data.sites.SiteLabels
import com.umuieme.videowebbrowser.ui.UiTags
import com.umuieme.videowebbrowser.ui.components.TvTextField
import com.umuieme.videowebbrowser.ui.theme.VideoWebBrowserTheme
import kotlinx.coroutines.flow.drop

/**
 * Add a site or edit one. Fully usable with arrows, OK and Back: the address field is focused
 * first, and Save and Cancel sit next to each other below the fields.
 *
 * @param site the site being edited, or null when adding.
 * @param error why the last save was rejected, shown under the address field.
 * @param onSave called with the raw name and address; the ViewModel validates and stores them.
 * @param onInputChanged called when either field changes, so a stale error can be cleared.
 * @param onCancel leaves without saving. Back does the same.
 */
@Composable
fun SiteEditorScreen(
    site: Site?,
    error: SiteInputError?,
    onSave: (name: String, url: String) -> Unit,
    onInputChanged: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val urlState = rememberTextFieldState(initialText = site?.url.orEmpty())
    val nameState = rememberTextFieldState(initialText = site?.name.orEmpty())
    val urlFocus = remember { FocusRequester() }
    val nameFocus = remember { FocusRequester() }

    // Composed before the fields, so their own BackHandler (leave the field while editing) is
    // registered later and wins: Back first stops editing, the next Back leaves the screen.
    BackHandler(onBack = onCancel)

    // Nothing is focused when a screen appears. Focus the address field so OK works immediately.
    LaunchedEffect(Unit) { urlFocus.requestFocus() }

    // Clear the error as soon as the user edits (drop(1) skips the initial value).
    LaunchedEffect(urlState, nameState) {
        snapshotFlow { urlState.text.toString() to nameState.text.toString() }.drop(1).collect { onInputChanged() }
    }

    fun save() = onSave(nameState.text.toString(), urlState.text.toString())

    // The name field's hint shows what an empty name becomes for the address typed so far.
    val typedUrl = urlState.text.toString()
    val namePlaceholder = (UrlNormalizer.normalize(typedUrl) as? UrlResult.Valid)
        ?.let { SiteLabels.defaultName(it.url) }
        ?: stringResource(R.string.site_name_placeholder)

    Surface(modifier = modifier.fillMaxSize().testTag(UiTags.EDITOR)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                // Shift content up when the on-screen keyboard covers the bottom of the screen.
                .imePadding()
                // TV overscan-safe margins.
                .padding(horizontal = 58.dp, vertical = 28.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(modifier = Modifier.widthIn(max = 720.dp), verticalArrangement = Arrangement.Center) {
                Text(
                    text = stringResource(if (site == null) R.string.site_editor_add_title else R.string.site_editor_edit_title),
                    style = MaterialTheme.typography.displaySmall,
                )
                Spacer(Modifier.height(32.dp))
                TvTextField(
                    state = urlState,
                    label = stringResource(R.string.site_url_label),
                    placeholder = stringResource(R.string.site_url_placeholder),
                    focusRequester = urlFocus,
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Next,
                    onImeAction = { nameFocus.requestFocus() },
                    testTag = UiTags.EDITOR_URL,
                )
                if (error != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(error.messageRes()),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.testTag(UiTags.EDITOR_ERROR),
                    )
                }
                Spacer(Modifier.height(20.dp))
                TvTextField(
                    state = nameState,
                    label = stringResource(R.string.site_name_label),
                    placeholder = namePlaceholder,
                    focusRequester = nameFocus,
                    keyboardType = KeyboardType.Text,
                    imeAction = ImeAction.Go,
                    onImeAction = ::save,
                    testTag = UiTags.EDITOR_NAME,
                )
                Spacer(Modifier.height(24.dp))
                // A Row, so Left/Right moves between the buttons with the D-pad.
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Button(onClick = ::save, modifier = Modifier.testTag(UiTags.EDITOR_SAVE)) {
                        Text(stringResource(R.string.site_editor_save))
                    }
                    OutlinedButton(onClick = onCancel, modifier = Modifier.testTag(UiTags.EDITOR_CANCEL)) {
                        Text(stringResource(R.string.site_editor_cancel))
                    }
                }
            }
        }
    }
}

/** The message for a rejected site address; shared with onboarding. */
fun SiteInputError.messageRes(): Int = when (this) {
    SiteInputError.BLANK -> R.string.site_url_error_blank
    SiteInputError.INVALID -> R.string.site_url_error_invalid
    SiteInputError.UNSUPPORTED_SCHEME -> R.string.site_url_error_unsupported_scheme
    SiteInputError.DUPLICATE -> R.string.site_url_error_duplicate
}

@Composable
private fun SiteEditorPreview(theme: ThemeMode) {
    VideoWebBrowserTheme(theme) {
        SiteEditorScreen(site = null, error = SiteInputError.DUPLICATE, onSave = { _, _ -> }, onInputChanged = {}, onCancel = {})
    }
}

@Preview(device = Devices.TV_1080p)
@Composable
private fun SiteEditorScreenDarkPreview() = SiteEditorPreview(ThemeMode.Dark)

@Preview(device = Devices.TV_1080p)
@Composable
private fun SiteEditorScreenLightPreview() = SiteEditorPreview(ThemeMode.Light)
