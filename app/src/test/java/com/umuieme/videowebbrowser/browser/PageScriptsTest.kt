package com.umuieme.videowebbrowser.browser

import org.json.JSONObject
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
}
