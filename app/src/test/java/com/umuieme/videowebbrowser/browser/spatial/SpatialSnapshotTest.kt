package com.umuieme.videowebbrowser.browser.spatial

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SpatialSnapshotTest {

    private fun answer(
        scope: String = "page",
        current: String = "null",
        candidates: String? = """[{"l":0,"t":0,"r":10,"b":10},{"l":20,"t":0,"r":30,"b":10}]""",
        scroll: String = """{"fx":0.5,"fy":0.25}""",
    ) = buildString {
        append("""{"vw":1920,"vh":1080,"scope":"$scope","current":$current,""")
        if (candidates != null) append(""""candidates":$candidates,""")
        append(""""scroll":$scroll}""")
    }

    @Test
    fun `a full answer is read`() {
        val snapshot = SpatialSnapshot.parse(answer(current = """{"l":1,"t":2,"r":3,"b":4}"""))!!
        assertEquals(1920f, snapshot.vw)
        assertEquals(SpatialSnapshot.Scope.Page, snapshot.scope)
        assertEquals(SpatialRect(1f, 2f, 3f, 4f), snapshot.current)
        assertEquals(2, snapshot.candidates.size)
        assertEquals(ViewportPoint(0.5f, 0.25f), snapshot.scroll)
    }

    @Test
    fun `null, blank and garbage give null`() {
        assertNull(SpatialSnapshot.parse("null"))
        assertNull(SpatialSnapshot.parse(" "))
        assertNull(SpatialSnapshot.parse(null))
        assertNull(SpatialSnapshot.parse("{oops"))
    }

    @Test
    fun `missing candidates, bad numbers and unknown scope give null`() {
        assertNull(SpatialSnapshot.parse(answer(candidates = null)))
        assertNull(SpatialSnapshot.parse(answer(candidates = """[{"l":null,"t":0,"r":10,"b":10}]""")))
        assertNull(SpatialSnapshot.parse(answer(candidates = """[{"l":10,"t":0,"r":0,"b":10}]""")))
        assertNull(SpatialSnapshot.parse(answer(scope = "popup")))
    }

    @Test
    fun `scroll null means nothing can scroll`() {
        val snapshot = SpatialSnapshot.parse(answer(scroll = "null"))
        assertNotNull(snapshot)
        assertNull(snapshot!!.scroll)
    }

    @Test
    fun `current parses with its viewport`() {
        val current = SpatialCurrent.parse("""{"l":0,"t":1000,"r":100,"b":1160,"vw":1920,"vh":1080}""")!!
        assertEquals(1160f, current.rect.b)
        assertEquals(ViewportPoint(50f / 1920f, 1040f / 1080f), current.visibleCentre())
        assertNull(SpatialCurrent.parse("null"))
    }

    @Test
    fun `current reports a player, and defaults to not a player`() {
        assertEquals(true, SpatialCurrent.parse("""{"l":0,"t":0,"r":900,"b":500,"vw":960,"vh":540,"player":true}""")!!.player)
        assertEquals(false, SpatialCurrent.parse("""{"l":0,"t":0,"r":90,"b":50,"vw":960,"vh":540}""")!!.player)
    }
}
