package com.umuieme.videowebbrowser.ui.home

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
 * While [active], takes the arrows and OK for moving a tile. Registered on the [KeyRouter], so
 * the keys are claimed in MainActivity.dispatchKeyEvent (see CLAUDE.md > Decisions) and never
 * reach Compose focus. Arrows call [onMove]; OK calls [onFinish]. Other keys are left alone.
 * Back never comes through the router: the caller ends the mode from a BackHandler.
 *
 * OK ends the mode on key UP: the matching DOWN has been consumed here too, so no click reaches
 * the tile underneath.
 */
@Composable
fun MoveModeKeys(
    active: Boolean,
    keyRouter: KeyRouter,
    onMove: (RemoteKey) -> Unit,
    onFinish: () -> Unit,
) {
    val currentOnMove by rememberUpdatedState(onMove)
    val currentOnFinish by rememberUpdatedState(onFinish)
    DisposableEffect(active, keyRouter) {
        if (!active) return@DisposableEffect onDispose {}
        val handler = KeyHandler { event ->
            when (val key = KeyMap.fromKeyCode(event.keyCode)) {
                RemoteKey.Up, RemoteKey.Down, RemoteKey.Left, RemoteKey.Right -> {
                    if (event.action == KeyEvent.ACTION_DOWN) currentOnMove(key)
                    true
                }
                RemoteKey.Ok -> {
                    if (event.action == KeyEvent.ACTION_UP) currentOnFinish()
                    true
                }
                else -> false
            }
        }
        keyRouter.register(handler)
        onDispose { keyRouter.unregister(handler) }
    }
}
