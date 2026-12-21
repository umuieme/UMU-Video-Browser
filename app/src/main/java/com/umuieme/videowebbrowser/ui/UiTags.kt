package com.umuieme.videowebbrowser.ui

import com.umuieme.videowebbrowser.data.NavigationMode
import com.umuieme.videowebbrowser.data.SearchEngine
import com.umuieme.videowebbrowser.data.ThemeMode

/** Compose test tags, so UI tests find elements without depending on translated text. */
object UiTags {
    /** The pointer overlay; its semantics carry a PointerReading. */
    const val POINTER = "pointer"

    /** The "wants to open" dialog and the brief "Blocked: x" hint of the navigation policy. */
    const val LEAVE_SITE_DIALOG = "leave_site_dialog"
    const val POLICY_HINT = "policy_hint"

    const val MENU = "menu"
    const val MENU_BACK = "menu_back"
    const val MENU_FORWARD = "menu_forward"
    const val MENU_REFRESH = "menu_refresh"
    const val MENU_HOME = "menu_home"
    const val MENU_ADDRESS_BAR = "menu_address_bar"
    const val MENU_BOOKMARK = "menu_bookmark"
    const val MENU_BOOKMARKS = "menu_bookmarks"
    const val MENU_HISTORY = "menu_history"
    const val MENU_SWITCH_MODE = "menu_switch_mode"
    const val MENU_START_PAGE = "menu_start_page"
    const val MENU_ZOOM_OUT = "menu_zoom_out"
    const val MENU_ZOOM_VALUE = "menu_zoom_value"
    const val MENU_ZOOM_IN = "menu_zoom_in"
    const val MENU_DESKTOP = "menu_desktop"
    const val MENU_SETTINGS = "menu_settings"

    const val SETTINGS = "settings"
    const val SETTINGS_DESKTOP = "settings_desktop"
    const val SETTINGS_LIST = "settings_list"
    const val SETTINGS_THEME = "settings_theme"
    const val SETTINGS_FORCE_DARK = "settings_force_dark"
    const val SETTINGS_DEFAULT_MODE = "settings_default_mode"
    const val SETTINGS_SEARCH_ENGINE = "settings_search_engine"
    const val SETTINGS_AD_BLOCKING = "settings_ad_blocking"
    const val SETTINGS_CLEAR_HISTORY = "settings_clear_history"
    const val SETTINGS_CLEAR_COOKIES = "settings_clear_cookies"
    const val SETTINGS_CLEAR_CACHE = "settings_clear_cache"
    const val SETTINGS_CLEAR_CONFIRM = "settings_clear_confirm"
    const val SETTINGS_CLEAR_KEEP = "settings_clear_keep"
    const val SETTINGS_REPLAY_ONBOARDING = "settings_replay_onboarding"
    const val SETTINGS_CHECK_UPDATES = "settings_check_updates"
    const val SETTINGS_AUTO_UPDATE = "settings_auto_update"
    const val SETTINGS_ZOOM_OUT = "settings_zoom_out"
    const val SETTINGS_ZOOM_VALUE = "settings_zoom_value"
    const val SETTINGS_ZOOM_IN = "settings_zoom_in"
    const val SETTINGS_NO_SITES = "settings_no_sites"
    const val SETTINGS_REMOVE = "settings_remove"
    const val SETTINGS_KEEP = "settings_keep"

    /** Option [mode] of the Theme row. */
    fun settingsTheme(mode: ThemeMode) = "settings_theme_${mode.name}"

    /** Option [mode] of the Default navigation mode row. */
    fun settingsMode(mode: NavigationMode) = "settings_mode_${mode.name}"

    /** Option [engine] of the Search engine row. */
    fun settingsEngine(engine: SearchEngine) = "settings_engine_${engine.name}"

    /** Row of an always-allowed domain. */
    fun settingsDomain(domain: String) = "settings_domain_$domain"

    const val UPDATE = "update"
    const val UPDATE_MESSAGE = "update_message"
    const val UPDATE_INSTALL = "update_install"
    const val UPDATE_CLOSE = "update_close"

    const val ONBOARDING = "onboarding"
    const val ONBOARDING_STEP = "onboarding_step"
    const val ONBOARDING_POINTER = "onboarding_pointer"
    const val ONBOARDING_DPAD = "onboarding_dpad"
    const val ONBOARDING_THEME_DARK = "onboarding_theme_dark"
    const val ONBOARDING_THEME_LIGHT = "onboarding_theme_light"
    const val ONBOARDING_THEME_SYSTEM = "onboarding_theme_system"
    const val ONBOARDING_CONTINUE = "onboarding_continue"
    const val ONBOARDING_URL = "onboarding_url"
    const val ONBOARDING_NAME = "onboarding_name"
    const val ONBOARDING_ERROR = "onboarding_error"
    const val ONBOARDING_OPEN = "onboarding_open"
    const val ONBOARDING_DONE = "onboarding_done"

    const val HOME = "home"
    const val HOME_ADD = "home_add"
    const val HOME_SETTINGS = "home_settings"
    const val HOME_ADDRESS_BAR = "home_address_bar"
    const val HOME_BOOKMARKS = "home_bookmarks"
    const val HOME_HISTORY = "home_history"

    /** Tile of the site with [id]. */
    fun homeTile(id: Long) = "home_tile_$id"

    const val OPTIONS = "options"
    const val OPTIONS_OPEN = "options_open"
    const val OPTIONS_EDIT = "options_edit"
    const val OPTIONS_MOVE = "options_move"
    const val OPTIONS_DELETE = "options_delete"
    const val OPTIONS_DELETE_CONFIRM = "options_delete_confirm"
    const val OPTIONS_KEEP = "options_keep"

    const val EDITOR = "editor"
    const val EDITOR_URL = "editor_url"
    const val EDITOR_NAME = "editor_name"
    const val EDITOR_ERROR = "editor_error"
    const val EDITOR_SAVE = "editor_save"
    const val EDITOR_CANCEL = "editor_cancel"

    const val ADDRESS_BAR = "address_bar"
    const val ADDRESS_FIELD = "address_field"
    const val ADDRESS_ACTION = "address_action"
    const val ADDRESS_ERROR = "address_error"

    /** Suggestion row number [index] (0 = the first one under the action row). */
    fun addressSuggestion(index: Int) = "address_suggestion_$index"

    const val HISTORY = "history"
    const val HISTORY_CLEAR = "history_clear"
    const val HISTORY_CLEAR_CONFIRM = "history_clear_confirm"
    const val HISTORY_KEEP = "history_keep"
    const val HISTORY_EMPTY = "history_empty"
    const val HISTORY_OPTIONS_OPEN = "history_options_open"
    const val HISTORY_OPTIONS_REMOVE = "history_options_remove"

    /** Row of the history entry with [id]. */
    fun historyEntry(id: Long) = "history_entry_$id"

    const val BOOKMARKS = "bookmarks"
    const val BOOKMARKS_EMPTY = "bookmarks_empty"
    const val BOOKMARK_OPTIONS_OPEN = "bookmark_options_open"
    const val BOOKMARK_OPTIONS_DELETE = "bookmark_options_delete"
    const val BOOKMARK_DELETE_CONFIRM = "bookmark_delete_confirm"
    const val BOOKMARK_KEEP = "bookmark_keep"

    /** Row of the bookmark with [id]. */
    fun bookmark(id: Long) = "bookmark_$id"
}
