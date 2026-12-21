package com.umuieme.videowebbrowser.update

/** A `MAJOR.MINOR.PATCH` version, compared number by number (1.10.0 is newer than 1.9.0). */
data class AppVersion(val major: Int, val minor: Int, val patch: Int) : Comparable<AppVersion> {

    override fun compareTo(other: AppVersion): Int =
        compareValuesBy(this, other, AppVersion::major, AppVersion::minor, AppVersion::patch)

    override fun toString(): String = "$major.$minor.$patch"

    companion object {
        private val FORMAT = Regex("""v?(\d{1,6})\.(\d{1,6})\.(\d{1,6})(?:[-+].*)?""")

        /** Reads a release tag (`v1.2.3`) or a versionName (`1.2.3`, `1.2.3-debug`); null if it is neither. */
        fun parse(text: String): AppVersion? {
            val (major, minor, patch) = FORMAT.matchEntire(text.trim())?.destructured ?: return null
            return AppVersion(major.toInt(), minor.toInt(), patch.toInt())
        }
    }
}
