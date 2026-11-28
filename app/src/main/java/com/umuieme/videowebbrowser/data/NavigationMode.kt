package com.umuieme.videowebbrowser.data

/** How the remote moves around a page: with an on-screen pointer, or by jumping between items. */
enum class NavigationMode {
    Pointer,
    DPad;

    companion object {
        /** Parses a stored name; null or an unknown value gives null ("not chosen for this site"). */
        fun fromStored(value: String?): NavigationMode? = entries.firstOrNull { it.name == value }

        /**
         * The mode a site uses: its own saved [siteMode], or when it has none the global default
         * ([defaultDPad] = the "D-pad by default" setting).
         */
        fun effective(siteMode: NavigationMode?, defaultDPad: Boolean): NavigationMode =
            siteMode ?: if (defaultDPad) DPad else Pointer
    }
}
