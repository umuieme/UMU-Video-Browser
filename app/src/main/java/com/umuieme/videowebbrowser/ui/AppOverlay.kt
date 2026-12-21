package com.umuieme.videowebbrowser.ui

/**
 * Which layer is drawn over the browser: nothing, the quick menu, or one of the screens the menu
 * opens (Settings, the address bar, Bookmarks, History), or the Update screen opened from Settings. They are overlays, not routes, so the
 * page behind them stays alive.
 */
enum class AppOverlay { None, Menu, Settings, AddressBar, Bookmarks, History, Update }

/**
 * Overlay transitions as pure functions, so the rules are unit-tested without Android.
 * Hold Back toggles the menu; short Back closes one level at a time (a screen, then the menu).
 */
object OverlayNavigator {

    /** Hold Back: opens the menu, closes it, or leaves a screen for the menu. */
    fun onHoldBack(current: AppOverlay): AppOverlay = when (current) {
        AppOverlay.None -> AppOverlay.Menu
        AppOverlay.Menu -> AppOverlay.None
        AppOverlay.Settings, AppOverlay.AddressBar, AppOverlay.Bookmarks, AppOverlay.History, AppOverlay.Update -> AppOverlay.Menu
    }

    /** Short Back while an overlay is open. With none open, Back isn't ours and nothing changes. */
    fun onBack(current: AppOverlay): AppOverlay = when (current) {
        AppOverlay.Settings, AppOverlay.AddressBar, AppOverlay.Bookmarks, AppOverlay.History -> AppOverlay.Menu
        AppOverlay.Update -> AppOverlay.Settings
        AppOverlay.Menu, AppOverlay.None -> AppOverlay.None
    }

    /** Menu -> one of its screens. */
    fun open(target: AppOverlay): AppOverlay = target
}
