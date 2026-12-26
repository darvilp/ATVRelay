package dev.atvrelay.protocol

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ReleaseTest {
    private val dev = Channel.DEVELOPMENT
    private val stable = Channel.STABLE
    private fun release(code: Int, preview: Boolean = true): JSONObject {
        val tag = "v0.1.$code" + if (preview) "-dev" else ""
        val assets = JSONArray()
        for (role in listOf("Phone", "TV")) {
            val name = "ATVRelay-$role.apk"
            assets.put(JSONObject().put("name", name).put("state", "uploaded").put("size", 400)
                .put("browser_download_url", "https://github.com/darvilp/ATVRelay/releases/download/$tag/$name")
                .put("digest", "sha256:" + "a".repeat(64)))
        }
        return JSONObject().put("assets", assets).put("tag_name", tag).put("draft", false)
            .put("prerelease", preview).put("body", "Release notes\r\n<!-- atvrelay-version-code: $code -->")
    }
    @Test fun channelChoiceOverridesBuildDefault() {
        assertEquals(dev, Channel.selected(null, "0.1.3-dev"))
        assertEquals(stable, Channel.selected(null, "0.1.3"))
        assertEquals(stable, Channel.selected("STABLE", "0.1.3-dev"))
        assertEquals(dev, Channel.selected("DEVELOPMENT", "0.1.3"))
        assertTrue(stable.url.endsWith("/latest"))
        assertTrue(dev.url.contains("/releases?"))
    }
    @Test fun highestEligibleCodeWinsRegardlessOfOrder() {
        val list = JSONArray().put(release(5, false)).put(release(7).put("draft", true)).put(release(6))
        assertEquals(5L, selectUpdate(list, stable, true, 4)!!.code)
        val preview = selectUpdate(list, dev, false, 4)!!
        assertEquals(6L, preview.code)
        assertEquals("Release notes", preview.notes)
        assertTrue(preview.url.endsWith("v0.1.6-dev/ATVRelay-Phone.apk"))
        assertNull(selectUpdate(list, stable, true, 6))
        assertNull(selectUpdate(list, dev, true, 6))
        assertTrue(selectUpdate(list.put(release(8, false)), dev, true, 6)!!.url.endsWith("v0.1.8/ATVRelay-TV.apk"))
    }
    @Test fun ignoreOldDraftOrMislabeledPreviews() {
        val list = JSONArray().put(release(0).put("body","")).put(release(1).put("body",""))
            .put(release(5).put("prerelease",false)).put(release(6).put("draft",true))
        assertNull(selectUpdate(list, stable, false, 2))
        assertNull(selectUpdate(list, dev, true, 2))
    }
    @Test fun rejectIncompleteOrMisdirectedAssets() {
        fun rejected(edit: (JSONObject, JSONArray, JSONObject) -> Unit) {
            val r = release(5)
            val a = r.getJSONArray("assets")
            edit(r, a, a.getJSONObject(1))
            assertTrue(runCatching { selectUpdate(JSONArray().put(r), dev, true, 4) }.isFailure)
        }
        rejected { r,_,_ -> r.put("body","No metadata") }
        rejected { _,a,_ -> a.remove(1) }
        rejected { _,a,t -> a.put(t) }
        rejected { _,_,t -> t.put("state","starter") }
        rejected { _,_,t -> t.put("size",300000001) }
        rejected { _,_,t -> t.remove("digest") }
        rejected { _,_,t -> t.put("browser_download_url","https://github.com/darvilp/ATVRelay/releases/download/v0.1.4-dev/ATVRelay-TV.apk") }
    }
}
