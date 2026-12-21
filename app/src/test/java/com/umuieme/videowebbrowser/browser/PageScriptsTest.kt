package com.umuieme.videowebbrowser.browser

import com.umuieme.videowebbrowser.input.Direction
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PageScriptsTest {

    private val scripts = PageScripts { path -> "/* $path */" }

    @Test
    fun `wrap calls the entry with JSON args inside a private function`() {
        val script = PageScripts.wrap("var h = 1;", "function f(a) {}", "f", JSONObject().put("x", 1))
        assertTrue(script.startsWith("(function () {"))
        assertTrue(script.contains("return f({\"x\":1});"))
    }

    @Test
    fun `zoom passes the percent as a fraction`() {
        assertTrue(scripts.zoom(125).contains("vwbApplyZoom({\"factor\":1.25})"))
        assertTrue(scripts.zoom(100).contains("vwbApplyZoom({\"factor\":1})"))
        assertTrue(scripts.zoom(125).contains("/* js/zoom.js */"))
    }

    @Test
    fun `spatial entries pass their arguments and put the helpers first`() {
        // Key order of the JVM's org.json isn't insertion order, so check the parts.
        val query = scripts.spatialQuery(Direction.Down)
        assertTrue(query.contains("return vwbSpatialQuery({"))
        listOf("\"dir\":\"down\"", "\"skipPlayers\":false").forEach { assertTrue(it, query.contains(it)) }
        assertTrue(scripts.spatialQuery(Direction.Up, skipPlayers = true).contains("\"skipPlayers\":true"))
        assertTrue(query.indexOf("/* js/modals.js */") < query.indexOf("/* js/spatial-nav.js */"))
        assertTrue(scripts.pagePlayer().contains("vwbPagePlayer({})"))
        val focus = scripts.spatialFocus(3, true)
        assertTrue(focus.contains("return vwbSpatialFocus({"))
        listOf("\"i\":3", "\"reveal\":true", "\"marginFraction\":0.1").forEach { assertTrue(it, focus.contains(it)) }
        assertTrue(scripts.spatialCurrent(true).contains("vwbSpatialCurrent({\"flash\":true})"))
        assertTrue(scripts.spatialClear().contains("vwbSpatialClear({})"))
    }

    @Test
    fun `click shield is the raw asset`() {
        assertEquals("/* js/click-shield.js */", scripts.clickShield)
    }
}
