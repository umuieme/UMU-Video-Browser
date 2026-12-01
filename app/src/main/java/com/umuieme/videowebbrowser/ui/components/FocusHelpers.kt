package com.umuieme.videowebbrowser.ui.components

import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusRequester

/** One [FocusRequester] per key, created on first use, so list rows can be focused by id. */
class KeyedFocusRequesters<K> {
    private val requesters = mutableMapOf<K, FocusRequester>()

    operator fun get(key: K): FocusRequester = requesters.getOrPut(key) { FocusRequester() }
}

/**
 * Asks for focus, retrying for a few frames: a row of a lazy list isn't composed (so it has no
 * node to focus) until the list has laid it out. Gives up quietly after [attempts] frames.
 */
suspend fun FocusRequester.requestFocusWhenReady(attempts: Int = 10) {
    repeat(attempts) {
        val focused = try {
            requestFocus()
        } catch (_: IllegalStateException) {
            false
        }
        if (focused) return
        withFrameNanos {}
    }
}
