package com.umuieme.videowebbrowser.browser

import android.content.res.AssetManager
import com.umuieme.videowebbrowser.input.Direction
import com.umuieme.videowebbrowser.input.InputTuning
import org.json.JSONObject

/**
 * Builds the on-demand scripts we run with `WebView.evaluateJavascript` (as opposed to the media
 * agent, which is installed once at document start). Each call is assembled as
 *
 * ```
 * (function () { <modals.js> <entry script> return entry(<args as JSON>); })();
 * ```
 *
 * - The wrapper function keeps every helper private to this one call: nothing is added to the
 *   page's globals, so a site can't see or break our helpers between calls.
 * - The arguments are a JSON object literal (JSON is valid JavaScript), so values are always
 *   properly quoted; nothing user- or page-controlled is spliced into the code as text.
 * - evaluateJavascript hands back the wrapper's return value JSON-encoded, which the parsers
 *   ([com.umuieme.videowebbrowser.browser.scroll.ScrollTarget],
 *   [com.umuieme.videowebbrowser.browser.back.CloseModalResult],
 *   [com.umuieme.videowebbrowser.browser.spatial.SpatialSnapshot]) read.
 *
 * Assets are read on first use and cached (a few KB). App-wide; lives in AppContainer.
 */
class PageScripts(private val readAsset: (path: String) -> String) {

    constructor(assets: AssetManager) : this({ path -> assets.open(path).bufferedReader().use { it.readText() } })


    private val modals by lazy { read("js/modals.js") }
    private val scrollLocator by lazy { read("js/scroll-locator.js") }
    private val closeModal by lazy { read("js/close-modal.js") }
    private val zoom by lazy { read("js/zoom.js") }
    private val spatialNav by lazy { read("js/spatial-nav.js") }

    /** click-shield.js as it is, installed at document start by [ClickShield]; it needs no wrapper. */
    val clickShield by lazy { read("js/click-shield.js") }

    /**
     * scroll-locator.js for a pointer at ([fx], [fy]) (fractions of the viewport) and a gesture
     * direction per axis ([dx], [dy] in -1..1, positive = right/down).
     */
    fun scrollLocator(fx: Float, fy: Float, dx: Int, dy: Int): String = wrap(
        modals,
        scrollLocator,
        entry = "vwbLocateScrollTarget",
        args = JSONObject().put("fx", fx.toDouble()).put("fy", fy.toDouble()).put("dx", dx).put("dy", dy),
    )

    /** close-modal.js; [stuckKey] is the popup tried less than the stuck window ago, if any. */
    fun closeModal(stuckKey: String?): String = wrap(
        modals,
        closeModal,
        entry = "vwbCloseTopModal",
        args = JSONObject().put("stuckKey", stuckKey ?: JSONObject.NULL),
    )

    /**
     * spatial-nav.js: everything clickable on screen, and where to scroll if [direction] has
     * nothing. [skipPlayers] leaves large video/iframe players out (the ring is on a player's
     * own buttons).
     */
    fun spatialQuery(direction: Direction, skipPlayers: Boolean = false): String = spatial(
        "vwbSpatialQuery",
        JSONObject().put("dir", direction.name.lowercase()).put("skipPlayers", skipPlayers),
    )

    /** spatial-nav.js: highlight candidate [index] of the last query; [reveal] scrolls it into view. */
    fun spatialFocus(index: Int, reveal: Boolean): String = spatial(
        "vwbSpatialFocus",
        JSONObject()
            .put("i", index)
            .put("reveal", reveal)
            // Via the string: a Float widened to Double would print as 0.10000000149011612.
            .put("marginFraction", InputTuning.SPATIAL_REVEAL_MARGIN_FRACTION.toString().toDouble()),
    )

    /** spatial-nav.js: the highlighted element's rect; [flash] also pulses the ring. */
    fun spatialCurrent(flash: Boolean): String = spatial("vwbSpatialCurrent", JSONObject().put("flash", flash))

    /** spatial-nav.js: remove the ring and forget the highlighted element. */
    fun spatialClear(): String = spatial("vwbSpatialClear", JSONObject())

    /** spatial-nav.js: whether a video or iframe player fills most of the page (true/false). */
    fun pagePlayer(): String = spatial("vwbPagePlayer", JSONObject())

    private fun spatial(entry: String, args: JSONObject): String = wrap(modals, spatialNav, entry, args)

    /**
     * zoom.js for page zoom of [percent] (100 = normal). Also used as the document-start script
     * (see [PageZoom]), so it must work before the document element exists.
     */
    fun zoom(percent: Int): String = wrap(
        helpers = "",
        script = zoom,
        entry = "vwbApplyZoom",
        args = JSONObject().put("factor", percent / 100.0),
    )

    private fun read(path: String): String = readAsset(path)

    companion object {
        /** Pure string assembly, separate so it can be unit-tested without assets. */
        fun wrap(helpers: String, script: String, entry: String, args: JSONObject): String =
            "(function () {\n$helpers\n$script\nreturn $entry($args);\n})();"
    }
}
