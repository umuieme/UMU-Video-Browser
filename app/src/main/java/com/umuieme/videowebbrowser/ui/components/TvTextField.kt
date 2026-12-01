package com.umuieme.videowebbrowser.ui.components

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.umuieme.videowebbrowser.R
import com.umuieme.videowebbrowser.input.KeyHandler
import com.umuieme.videowebbrowser.input.LocalKeyRouter

/**
 * A labelled text field that behaves well with a D-pad.
 *
 * Two focus targets: an outer "container" the remote moves between, and the real text field
 * inside, which is only focusable while editing. So moving focus onto the field never opens the
 * keyboard on its own (the remote can't get trapped); OK opens it; the IME action calls
 * [onImeAction].
 *
 * @param label small caption above the field.
 * @param placeholder shown while the field is empty and not focused; when focused it says
 *   "Press OK to type" instead.
 * @param focusRequester focuses the container, e.g. to focus the first field when a screen opens.
 * @param keyboardType [KeyboardType.Uri] for a field that only takes URLs (no space bar on most
 *   TV keyboards), [KeyboardType.Text] for names and the address bar (which also takes searches).
 * @param imeAction the keyboard's action key: [ImeAction.Next] or [ImeAction.Go]. Some TV
 *   keyboards show "Done" regardless; [onImeAction] fires for whichever action key is pressed.
 * @param onImeAction called after the keyboard closes because its action key was pressed.
 * @param testTag tag on the real text field (the node that carries the text semantics).
 * @param startEditing opens the keyboard as soon as the field appears, instead of waiting for OK.
 *   Opt-in, for a screen whose only purpose is typing (the address bar). Because the user chose
 *   to type, Back with the keyboard closed then leaves the screen rather than just the field
 *   (Down still leaves the field for the list below).
 */
@Composable
fun TvTextField(
    state: TextFieldState,
    label: String,
    placeholder: String,
    focusRequester: FocusRequester,
    onImeAction: () -> Unit,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Next,
    testTag: String? = null,
    startEditing: Boolean = false,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val textFocus = remember { FocusRequester() }
    var editing by remember { mutableStateOf(startEditing) }
    var containerFocused by remember { mutableStateOf(false) }
    // Ignores the "unfocused" callback the text field gets before it was ever focused.
    var textHadFocus by remember { mutableStateOf(false) }
    var textFocused by remember { mutableStateOf(false) }

    fun stopEditing() {
        keyboard?.hide()
        editing = false
        focusRequester.requestFocus()
    }

    // OK on the container: let the text field take focus, then open the keyboard.
    LaunchedEffect(editing) {
        if (editing) {
            textFocus.requestFocus()
            keyboard?.show()
        }
    }

    // Remote keys go through MainActivity.dispatchKeyEvent and the KeyRouter (a CLAUDE.md rule), so
    // the field registers a handler only while its text has focus. Keys typed on the on-screen
    // keyboard never reach it: the IME gets them first, and MainActivity skips virtual-keyboard
    // events. With the keyboard closed:
    // - OK reopens it (down and up both consumed, so the up doesn't click anything else).
    // - Up/Down leave the field instead of being swallowed by the text input.
    // - Left/Right aren't handled, so they still move the text cursor.
    val keyRouter = LocalKeyRouter.current
    val currentKeyboard by rememberUpdatedState(keyboard)
    DisposableEffect(keyRouter, textFocused, focusManager) {
        if (keyRouter == null || !textFocused) return@DisposableEffect onDispose {}
        val handler = KeyHandler { event ->
            val down = event.action == KeyEvent.ACTION_DOWN
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_CENTER -> {
                    if (down) currentKeyboard?.show()
                    true
                }
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    if (down) focusManager.moveFocus(FocusDirection.Down)
                    true
                }
                KeyEvent.KEYCODE_DPAD_UP -> {
                    if (down) focusManager.moveFocus(FocusDirection.Up)
                    true
                }
                else -> false
            }
        }
        keyRouter.register(handler)
        onDispose { keyRouter.unregister(handler) }
    }

    // While editing with the keyboard closed, Back leaves the field instead of leaving the screen.
    // (While the keyboard is open, the IME consumes Back itself to close.)
    BackHandler(enabled = editing && !startEditing) { stopEditing() }

    val highlighted = containerFocused || editing
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(12.dp)

    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = colors.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focusRequester)
                .onFocusChanged { containerFocused = it.isFocused }
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null, // The border below is the focus indication.
                ) { editing = true }
                .background(if (highlighted) colors.surfaceVariant else colors.surface, shape)
                .border(
                    width = if (highlighted) 3.dp else 1.dp,
                    color = if (highlighted) colors.primary else colors.border,
                    shape = shape,
                )
                .padding(horizontal = 20.dp, vertical = 16.dp),
        ) {
            BasicTextField(
                state = state,
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(textFocus)
                    .focusProperties { canFocus = editing }
                    .onFocusChanged {
                        textFocused = it.isFocused
                        if (it.isFocused) {
                            textHadFocus = true
                        } else if (textHadFocus) {
                            // Focus left the field (e.g. Down to the next one): stop editing.
                            textHadFocus = false
                            editing = false
                        }
                    }
                    .then(if (testTag != null) Modifier.testTag(testTag) else Modifier),
                lineLimits = TextFieldLineLimits.SingleLine,
                textStyle = MaterialTheme.typography.titleLarge.copy(color = colors.onSurface),
                cursorBrush = SolidColor(colors.primary),
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    // Uri: no spaces, quick "/" and ".com" keys on most TV IMEs.
                    keyboardType = keyboardType,
                    imeAction = imeAction,
                ),
                onKeyboardAction = {
                    stopEditing()
                    onImeAction()
                },
                decorator = { innerTextField ->
                    Box {
                        if (state.text.isEmpty()) {
                            Text(
                                text = if (containerFocused) stringResource(R.string.field_press_ok_to_type) else placeholder,
                                style = MaterialTheme.typography.titleLarge,
                                color = colors.onSurfaceVariant,
                            )
                        }
                        innerTextField()
                    }
                },
            )
        }
    }
}
