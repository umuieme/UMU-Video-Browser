package com.umuieme.videowebbrowser.browser.spatial

import org.json.JSONException
import org.json.JSONObject
import kotlin.math.max
import kotlin.math.min

/** A rectangle in viewport-relative CSS pixels: [l]eft, [t]op, [r]ight, [b]ottom. */
data class SpatialRect(val l: Float, val t: Float, val r: Float, val b: Float) {
    val width: Float get() = r - l
    val height: Float get() = b - t
    val centreX: Float get() = (l + r) / 2f
    val centreY: Float get() = (t + b) / 2f

    /** The part of this rect inside a [vw] x [vh] viewport, or null if none of it is on screen. */
    fun visiblePart(vw: Float, vh: Float): SpatialRect? {
        val part = SpatialRect(max(l, 0f), max(t, 0f), min(r, vw), min(b, vh))
        return if (part.width > 0f && part.height > 0f) part else null
    }

    /** Area shared with [other]; 0 when they only touch or are apart. */
    fun overlapArea(other: SpatialRect): Float {
        val w = min(r, other.r) - max(l, other.l)
        val h = min(b, other.b) - max(t, other.t)
        return if (w > 0f && h > 0f) w * h else 0f
    }
}

/** A point in the viewport as fractions (0..1) of its width and height, like scroll mode's targets. */
data class ViewportPoint(val fx: Float, val fy: Float)

/** Where native wheel events should go to scroll further; see [SpatialSnapshot.scroll]. */
typealias ScrollPoint = ViewportPoint

/**
 * What spatial-nav.js reports about the page for one arrow press.
 *
 * @property vw viewport width in CSS px.
 * @property vh viewport height in CSS px.
 * @property scope whether a site popup is open and limits the candidates to itself.
 * @property current the highlighted element, which may be off-screen; null if there is none.
 * @property candidates every other clickable thing on screen, in document order. The index in
 *   this list is the id sent back to the script.
 * @property scroll where to scroll when nothing in the pressed direction can be highlighted, or
 *   null if nothing in scope can scroll that way.
 */
data class SpatialSnapshot(
    val vw: Float,
    val vh: Float,
    val scope: Scope,
    val current: SpatialRect?,
    val candidates: List<SpatialRect>,
    val scroll: ScrollPoint?,
) {
    enum class Scope { Page, Modal }

    companion object {
        /**
         * Parses the JSON that evaluateJavascript returns. Anything unexpected (script error,
         * `null`, NaN numbers, inverted rects, a missing viewport size or candidate list) gives
         * null, the same tolerance as ScrollTarget.parse.
         */
        fun parse(json: String?): SpatialSnapshot? {
            if (json.isNullOrBlank() || json == "null") return null
            return try {
                read(JSONObject(json))
            } catch (_: JSONException) {
                null
            }
        }

        private fun read(obj: JSONObject): SpatialSnapshot? {
            val vw = obj.getDouble("vw").toFloat()
            val vh = obj.getDouble("vh").toFloat()
            if (!vw.isFinite() || !vh.isFinite() || vw <= 0f || vh <= 0f) return null
            val scope = when (obj.optString("scope")) {
                "page" -> Scope.Page
                "modal" -> Scope.Modal
                else -> return null
            }
            val current = obj.optJSONObject("current")?.let { readRect(it) ?: return null }
            val array = obj.getJSONArray("candidates")
            val candidates = ArrayList<SpatialRect>(array.length())
            for (i in 0 until array.length()) candidates += readRect(array.getJSONObject(i)) ?: return null
            val scroll = obj.optJSONObject("scroll")?.let { readPoint(it) ?: return null }
            return SpatialSnapshot(vw, vh, scope, current, candidates, scroll)
        }
    }
}

/**
 * The highlighted element as spatial-nav.js reports it for OK and for the hold-OK switch to the
 * pointer, and what `vwbSpatialFocus` returns for the element it just highlighted.
 *
 * @property player true for a video or iframe player that covers a large part of the screen: OK
 *   and Left/Right then control the video instead of tapping or moving.
 */
data class SpatialCurrent(val rect: SpatialRect, val vw: Float, val vh: Float, val player: Boolean = false) {

    /** Centre of the part on screen, as fractions of the viewport; null if none of it is on screen. */
    fun visibleCentre(): ViewportPoint? =
        rect.visiblePart(vw, vh)?.let { ViewportPoint(it.centreX / vw, it.centreY / vh) }

    companion object {
        /** Parses `{l,t,r,b,vw,vh,player}` (`player` optional, default false); `null`, garbage or NaN gives null. */
        fun parse(json: String?): SpatialCurrent? {
            if (json.isNullOrBlank() || json == "null") return null
            return try {
                val obj = JSONObject(json)
                val vw = obj.getDouble("vw").toFloat()
                val vh = obj.getDouble("vh").toFloat()
                if (!vw.isFinite() || !vh.isFinite() || vw <= 0f || vh <= 0f) return null
                SpatialCurrent(readRect(obj) ?: return null, vw, vh, player = obj.optBoolean("player", false))
            } catch (_: JSONException) {
                null
            }
        }
    }
}

private fun readRect(obj: JSONObject): SpatialRect? {
    val rect = SpatialRect(
        obj.getDouble("l").toFloat(),
        obj.getDouble("t").toFloat(),
        obj.getDouble("r").toFloat(),
        obj.getDouble("b").toFloat(),
    )
    val finite = listOf(rect.l, rect.t, rect.r, rect.b).all { it.isFinite() }
    return rect.takeIf { finite && it.r >= it.l && it.b >= it.t }
}

private fun readPoint(obj: JSONObject): ViewportPoint? {
    val fx = obj.getDouble("fx").toFloat()
    val fy = obj.getDouble("fy").toFloat()
    if (!fx.isFinite() || !fy.isFinite()) return null
    return ViewportPoint(fx.coerceIn(0f, 1f), fy.coerceIn(0f, 1f))
}
