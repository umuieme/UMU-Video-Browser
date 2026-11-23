package com.umuieme.videowebbrowser.ui

/** Compose test tags, so UI tests find elements without depending on translated text. */
object UiTags {
    const val MENU = "menu"
    const val MENU_RELOAD = "menu_reload"
    const val MENU_HOME = "menu_home"
    const val MENU_ZOOM_OUT = "menu_zoom_out"
    const val MENU_ZOOM_VALUE = "menu_zoom_value"
    const val MENU_ZOOM_IN = "menu_zoom_in"
    const val MENU_DESKTOP = "menu_desktop"
    const val MENU_DPAD = "menu_dpad"
    const val MENU_SETTINGS = "menu_settings"

    const val SETTINGS = "settings"
    const val SETTINGS_CHANGE_SITE = "settings_change_site"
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
}
