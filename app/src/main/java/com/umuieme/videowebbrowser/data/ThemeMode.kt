package com.umuieme.videowebbrowser.data

/** Which colour scheme the app UI uses. [System] follows the TV's own dark/light setting. */
enum class ThemeMode {
    Dark,
    Light,
    System;

    companion object {
        /** Parses the stored name; null or an unknown value reads as [Dark], the original look. */
        fun fromStored(value: String?): ThemeMode = entries.firstOrNull { it.name == value } ?: Dark
    }
}
