package com.umuieme.videowebbrowser.ui

/** Compose test tags, so UI tests find elements without depending on translated text. */
object UiTags {
    const val MENU = "menu"
    const val MENU_RELOAD = "menu_reload"
    const val MENU_START_PAGE = "menu_start_page"
    const val MENU_ALL_SITES = "menu_all_sites"
    const val MENU_ZOOM_OUT = "menu_zoom_out"
    const val MENU_ZOOM_VALUE = "menu_zoom_value"
    const val MENU_ZOOM_IN = "menu_zoom_in"
    const val MENU_DESKTOP = "menu_desktop"
    const val MENU_DPAD = "menu_dpad"
    const val MENU_SETTINGS = "menu_settings"

    const val SETTINGS = "settings"
    const val SETTINGS_DESKTOP = "settings_desktop"
    const val SETTINGS_DPAD = "settings_dpad"
    const val SETTINGS_ZOOM_OUT = "settings_zoom_out"
    const val SETTINGS_ZOOM_VALUE = "settings_zoom_value"
    const val SETTINGS_ZOOM_IN = "settings_zoom_in"
    const val SETTINGS_NO_SITES = "settings_no_sites"
    const val SETTINGS_REMOVE = "settings_remove"
    const val SETTINGS_KEEP = "settings_keep"

    /** Row of an always-allowed domain. */
    fun settingsDomain(domain: String) = "settings_domain_$domain"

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

    const val HOME = "home"
    const val HOME_ADD = "home_add"
    const val HOME_SETTINGS = "home_settings"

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
}
