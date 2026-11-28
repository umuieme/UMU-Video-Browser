package com.umuieme.videowebbrowser.ui.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Devices
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.umuieme.videowebbrowser.R
import com.umuieme.videowebbrowser.data.NavigationMode
import com.umuieme.videowebbrowser.data.ThemeMode
import com.umuieme.videowebbrowser.data.sites.SiteInputError
import com.umuieme.videowebbrowser.ui.UiTags
import com.umuieme.videowebbrowser.ui.components.TvTextField
import com.umuieme.videowebbrowser.ui.sites.messageRes
import com.umuieme.videowebbrowser.ui.theme.VideoWebBrowserTheme
import kotlinx.coroutines.flow.drop

/**
 * First-run setup in three steps: how the remote works, the theme, and the first site. Each
 * choice is saved as it is made, so a killed app restarts with the earlier choices preselected.
 * Fully usable with arrows, OK and Back: Back goes to the previous step. On the first step it is
 * left to the caller: on first run nothing handles it and the app closes; when [replay] is true
 * (Run setup again, with Home underneath) it reaches the navigation handler and returns Home.
 *
 * @param navigationMode the saved default navigation mode, preselected on step 1.
 * @param themeMode the saved theme, preselected on step 2 and already applied to this screen.
 * @param error why the last "Open" was rejected, shown on step 3.
 * @param replay true when run again from Settings: step 3 is optional ("Add a site", with a Done button).
 * @param onChooseMode saves the navigation mode.
 * @param onChooseTheme saves the theme.
 * @param onFinish called with the raw name and address of the site to add and open.
 * @param onDone leaves a replay without adding a site.
 * @param onInputChanged called when a field changes, so a stale error can be cleared.
 */
@Composable
fun OnboardingScreen(
    navigationMode: NavigationMode,
    themeMode: ThemeMode,
    error: SiteInputError?,
    replay: Boolean,
    onChooseMode: (NavigationMode) -> Unit,
    onChooseTheme: (ThemeMode) -> Unit,
    onFinish: (name: String, url: String) -> Unit,
    onDone: () -> Unit,
    onInputChanged: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var step by rememberSaveable { mutableStateOf(OnboardingFlow.first) }

    // Declared before the screens' own handlers (the text fields), so those win while editing.
    // Disabled on the first step: nothing handles Back there and the app closes.
    BackHandler(enabled = OnboardingFlow.back(step) != null) {
        OnboardingFlow.back(step)?.let { step = it }
    }

    Surface(modifier = modifier.fillMaxSize().testTag(UiTags.ONBOARDING)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                // TV overscan-safe margins.
                .padding(horizontal = 58.dp, vertical = 28.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(modifier = Modifier.widthIn(max = 900.dp)) {
                Text(
                    text = stringResource(R.string.onboarding_step, OnboardingFlow.position(step), OnboardingFlow.count),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag(UiTags.ONBOARDING_STEP),
                )
                Spacer(Modifier.height(8.dp))
                when (step) {
                    OnboardingStep.Mode -> ModeStep(
                        navigationMode = navigationMode,
                        onChoose = { mode ->
                            onChooseMode(mode)
                            OnboardingFlow.next(step)?.let { step = it }
                        },
                    )
                    OnboardingStep.Theme -> ThemeStep(
                        themeMode = themeMode,
                        onChoose = onChooseTheme,
                        onContinue = { OnboardingFlow.next(step)?.let { step = it } },
                    )
                    OnboardingStep.Site -> SiteStep(
                        replay = replay,
                        error = error,
                        onFinish = onFinish,
                        onDone = onDone,
                        onInputChanged = onInputChanged,
                    )
                }
            }
        }
    }
}

@Composable
private fun ModeStep(navigationMode: NavigationMode, onChoose: (NavigationMode) -> Unit) {
    val selectedFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { selectedFocus.requestFocus() }
    StepTitle(R.string.onboarding_mode_title)
    Row(
        horizontalArrangement = Arrangement.spacedBy(24.dp),
        // Cards in a row share the tallest one's height.
        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max),
    ) {
        ChoiceCard(
            title = stringResource(R.string.onboarding_mode_pointer),
            summary = stringResource(R.string.onboarding_mode_pointer_summary),
            selected = navigationMode == NavigationMode.Pointer,
            onClick = { onChoose(NavigationMode.Pointer) },
            modifier = Modifier.width(CHOICE_WIDTH).fillMaxHeight()
                .then(if (navigationMode == NavigationMode.Pointer) Modifier.focusRequester(selectedFocus) else Modifier)
                .testTag(UiTags.ONBOARDING_POINTER),
        )
        ChoiceCard(
            title = stringResource(R.string.onboarding_mode_dpad),
            summary = stringResource(R.string.onboarding_mode_dpad_summary),
            selected = navigationMode == NavigationMode.DPad,
            onClick = { onChoose(NavigationMode.DPad) },
            modifier = Modifier.width(CHOICE_WIDTH).fillMaxHeight()
                .then(if (navigationMode == NavigationMode.DPad) Modifier.focusRequester(selectedFocus) else Modifier)
                .testTag(UiTags.ONBOARDING_DPAD),
        )
    }
}

@Composable
private fun ThemeStep(themeMode: ThemeMode, onChoose: (ThemeMode) -> Unit, onContinue: () -> Unit) {
    val selectedFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { selectedFocus.requestFocus() }
    StepTitle(R.string.onboarding_theme_title)
    Row(
        horizontalArrangement = Arrangement.spacedBy(24.dp),
        // Cards in a row share the tallest one's height.
        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max),
    ) {
        val options = listOf(
            Triple(ThemeMode.Dark, R.string.onboarding_theme_dark, UiTags.ONBOARDING_THEME_DARK),
            Triple(ThemeMode.Light, R.string.onboarding_theme_light, UiTags.ONBOARDING_THEME_LIGHT),
            Triple(ThemeMode.System, R.string.onboarding_theme_system, UiTags.ONBOARDING_THEME_SYSTEM),
        )
        for ((mode, titleRes, tag) in options) {
            ChoiceCard(
                title = stringResource(titleRes),
                summary = if (mode == ThemeMode.System) stringResource(R.string.onboarding_theme_system_summary) else null,
                selected = mode == themeMode,
                onClick = { onChoose(mode) },
                modifier = Modifier.width(CHOICE_WIDTH).fillMaxHeight()
                    .then(if (mode == themeMode) Modifier.focusRequester(selectedFocus) else Modifier)
                    .testTag(tag),
            )
        }
    }
    Spacer(Modifier.height(24.dp))
    Button(onClick = onContinue, modifier = Modifier.testTag(UiTags.ONBOARDING_CONTINUE)) {
        Text(stringResource(R.string.onboarding_continue))
    }
}

@Composable
private fun SiteStep(
    replay: Boolean,
    error: SiteInputError?,
    onFinish: (name: String, url: String) -> Unit,
    onDone: () -> Unit,
    onInputChanged: () -> Unit,
) {
    val urlState = rememberTextFieldState()
    val nameState = rememberTextFieldState()
    val urlFocus = remember { FocusRequester() }
    val nameFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { urlFocus.requestFocus() }
    LaunchedEffect(urlState, nameState) {
        snapshotFlow { urlState.text.toString() to nameState.text.toString() }.drop(1).collect { onInputChanged() }
    }
    fun finish() = onFinish(nameState.text.toString(), urlState.text.toString())

    StepTitle(if (replay) R.string.onboarding_site_title_replay else R.string.onboarding_site_title)
    Text(
        text = stringResource(if (replay) R.string.onboarding_site_explanation_replay else R.string.onboarding_site_explanation),
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(24.dp))
    TvTextField(
        state = urlState,
        label = stringResource(R.string.site_url_label),
        placeholder = stringResource(R.string.site_url_placeholder),
        focusRequester = urlFocus,
        keyboardType = KeyboardType.Uri,
        imeAction = ImeAction.Next,
        onImeAction = { nameFocus.requestFocus() },
        testTag = UiTags.ONBOARDING_URL,
    )
    if (error != null) {
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(error.messageRes()),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.testTag(UiTags.ONBOARDING_ERROR),
        )
    }
    Spacer(Modifier.height(20.dp))
    TvTextField(
        state = nameState,
        label = stringResource(R.string.site_name_label),
        placeholder = stringResource(R.string.site_name_placeholder),
        focusRequester = nameFocus,
        keyboardType = KeyboardType.Text,
        imeAction = ImeAction.Go,
        onImeAction = ::finish,
        testTag = UiTags.ONBOARDING_NAME,
    )
    Spacer(Modifier.height(24.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Button(onClick = ::finish, modifier = Modifier.testTag(UiTags.ONBOARDING_OPEN)) {
            Text(stringResource(R.string.onboarding_open))
        }
        if (replay) {
            OutlinedButton(onClick = onDone, modifier = Modifier.testTag(UiTags.ONBOARDING_DONE)) {
                Text(stringResource(R.string.onboarding_done))
            }
        }
    }
}

@Composable
private fun StepTitle(titleRes: Int) {
    Text(text = stringResource(titleRes), style = MaterialTheme.typography.displaySmall)
    Spacer(Modifier.height(24.dp))
}

private val CHOICE_WIDTH = 260.dp

/**
 * A large choice. The selected one has a primary-colour border and a "Selected" label, and the
 * focused one the usual tv-material focus highlight, so the two can be told apart.
 */
@Composable
private fun ChoiceCard(
    title: String,
    summary: String?,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(12.dp)
    val selectedBorder = Border(BorderStroke(3.dp, MaterialTheme.colorScheme.primary), shape = shape)
    Card(
        onClick = onClick,
        border = CardDefaults.border(
            border = if (selected) selectedBorder else Border.None,
            focusedBorder = Border(BorderStroke(3.dp, MaterialTheme.colorScheme.border), shape = shape),
        ),
        modifier = modifier,
    ) {
        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text = title, style = MaterialTheme.typography.headlineSmall)
            if (summary != null) {
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (selected) {
                Text(
                    text = stringResource(R.string.onboarding_selected),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
private fun OnboardingPreview(theme: ThemeMode, replay: Boolean) {
    VideoWebBrowserTheme(theme) {
        OnboardingScreen(
            navigationMode = NavigationMode.Pointer,
            themeMode = theme,
            error = null,
            replay = replay,
            onChooseMode = {},
            onChooseTheme = {},
            onFinish = { _, _ -> },
            onDone = {},
            onInputChanged = {},
        )
    }
}

@Preview(device = Devices.TV_1080p)
@Composable
private fun OnboardingDarkPreview() = OnboardingPreview(ThemeMode.Dark, replay = false)

@Preview(device = Devices.TV_1080p)
@Composable
private fun OnboardingLightPreview() = OnboardingPreview(ThemeMode.Light, replay = true)
