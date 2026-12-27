package dev.atvrelay.tv

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class EmbeddedPageTest {
    @Test fun clipUsesViewportRatiosAndRejectsUntrustedGeometry() {
        fun rect() = obj("x" to 8, "y" to 106.5, "w" to 934, "h" to 525.5, "vw" to 960, "vh" to 810)
        val box = requireNotNull(PlayerRect.read(rect()))
        assertEquals(8f/960f, box.left, .001f)
        assertEquals(632f/810f, box.bottom, .001f)
        for ((key,value) in listOf("x" to -200,"y" to 850,"w" to 200,"h" to 8192,"vw" to 0,"vh" to "NaN"))
            assertNull(PlayerRect.read(rect().put(key,value)))
        assertNull(PlayerRect.read(JSONObject()))
    }

    @Test fun absentOrBogusTimeCannotAdvanceTheQueue() {
        assertNull(PageMedia.read(null))
        val media = obj("duration" to 60000, "position" to 3500, "ended" to true, "rate" to 1e30)
        val state = obj("media" to media)
        assertFalse(PageMedia.read(state)!!.ended)
        assertEquals(1f,PageMedia.read(state)!!.rate)
        media.put("position",60000)
        assertTrue(PageMedia.read(state)!!.ended)
        media.put("position",Long.MAX_VALUE)
        assertNull(PageMedia.read(state))
    }
}
