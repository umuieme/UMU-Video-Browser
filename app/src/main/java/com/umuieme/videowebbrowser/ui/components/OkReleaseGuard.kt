package com.umuieme.videowebbrowser.ui.components

import android.view.KeyEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import com.umuieme.videowebbrowser.input.KeyHandler
import com.umuieme.videowebbrowser.input.KeyMap
import com.umuieme.videowebbrowser.input.KeyRouter
import com.umuieme.videowebbrowser.input.RemoteKey

/**
 * While [active], swallows OK until it is released, then calls [onReleased].
 *
 * Why: holding OK on a tile opens the options panel while the key is still down, and focus moves
 * into the panel. The key UP would then land on the panel's first row and press it. Taking the OK
 * events here (through the [KeyRouter], before Compose focus sees them) means the release
 * does nothing.
 */
@Composable
fun OkReleaseGuard(active: Boolean, keyRouter: KeyRouter, onReleased: () -> Unit) {
    val currentOnReleased by rememberUpdatedState(onReleased)
    DisposableEffect(active, keyRouter) {
        if (!active) return@DisposableEffect onDispose {}
        val handler = KeyHandler { event ->
            if (KeyMap.fromKeyCode(event.keyCode) != RemoteKey.Ok) return@KeyHandler false
            if (event.action == KeyEvent.ACTION_UP) currentOnReleased()
            true
        }
        keyRouter.register(handler)
        onDispose { keyRouter.unregister(handler) }
    }
}
