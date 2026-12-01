package com.umuieme.videowebbrowser.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * Colours that stay the same in the Dark and Light themes, on purpose.
 *
 * Everything here is drawn over the page or over playing video, whose colours are unknown: white
 * text on a translucent black plate stays readable on any frame, whatever theme the app UI uses.
 * Panels and screens that have their own background use `MaterialTheme.colorScheme` instead. The
 * pointer keeps its own constants in `ui/pointer/PointerOverlay.kt` for the same reason.
 */
object OverlayColors {

    /** Dims the page behind a side panel (menu, site and page options). */
    val PanelScrim = Color.Black.copy(alpha = 0.25f)

    /** Dims the page behind the "wants to open" dialog. */
    val AskScrim = Color.Black.copy(alpha = 0.6f)

    /** Plate behind the "Blocked" hint. */
    val HintPlate = Color.Black.copy(alpha = 0.7f)

    /** Plate behind the video display (play, pause, seek, time). */
    val OsdPlate = Color.Black.copy(alpha = 0.6f)

    /** Text on [HintPlate] and [OsdPlate]. */
    val OnPlate = Color.White

    /** Secondary text (the time) on [OsdPlate]. */
    val OnPlateMuted = Color.White.copy(alpha = 0.85f)
}
