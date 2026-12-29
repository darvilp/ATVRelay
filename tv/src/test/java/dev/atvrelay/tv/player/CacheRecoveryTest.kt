package dev.atvrelay.tv.player

import dev.atvrelay.protocol.CACHE_BEGIN
import dev.atvrelay.protocol.CACHE_FINISH
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class CacheRecoveryTest {
    private val base = "https://192.168.0.8:8846"
    private val path = "/media/00000000-0000-0000-0000-000000000000/index.m3u8"
    private val relay = Relay("$base/media/live.m3u8", "pin", "grant", cachePath = path)
    private val item = Episode("test", "Sample", url = "https://cdn.example/master.m3u8",
        page = "https://example.org/watch", relay = relay)

    @Test fun automaticExhaustsTheNativeOptionsWithoutResubmittingAnItem() {
        fun step(phone: Boolean, stage: CacheStage) =
            recover(item, "exo", phone, Failure.MANIFEST_INVALID, false, stage)
        assertEquals(Recovery.SWITCH_ROUTE, step(false, CacheStage.NONE))
        assertEquals(Recovery.START_CACHE, step(true, CacheStage.NONE))
        assertEquals(Recovery.FINISH_CACHE, step(true, CacheStage.PROGRESSIVE))
        assertEquals(Recovery.SWITCH_EMBEDDED, step(true, CacheStage.COMPLETE))
        assertEquals(Recovery.STOP, recover(item.copy(page = ""), "exo", true, Failure.STALLED, false, CacheStage.COMPLETE))
        assertEquals(Recovery.STOP, recover(item, "embedded", false, Failure.SOURCE, false))
        assertEquals(Recovery.RECONNECT, recover(item, "exo", true, Failure.NETWORK, false))
        assertEquals(Recovery.START_CACHE, recover(item, "exo", true, Failure.NETWORK, false, retriesExhausted = true))
        assertEquals(Recovery.FINISH_CACHE, recover(item, "exo", true, Failure.NETWORK, false, CacheStage.PROGRESSIVE, true))
    }

    @Test fun forcedModesLegacyPeersProtectionAndCodecFailuresCannotStartDownloads() {
        for (entry in listOf(item.copy(route = "direct"), item.copy(route = "phone"), item.copy(route = "ask"),
            item.copy(player = "exo"), item.copy(player = "mpv"), item.copy(relay = null),
            item.copy(relay = relay.copy(cachePath = "")), item.copy(relay = relay.copy(cached = true)))) {
            assertFalse(entry.automaticCache)
            assertNotEquals(Recovery.START_CACHE, recover(entry,"exo",true,Failure.SOURCE,false))
        }
        for (failure in listOf(Failure.ACCESS, Failure.PROTECTED))
            for (stage in CacheStage.entries)
                assertEquals(Recovery.STOP, recover(item,"exo",true,failure,false,stage))
        assertEquals(Recovery.SWITCH_PLAYER, recover(item.copy(url="https://cdn.example/movie.mp4"),
            "exo", true, Failure.DECODER, false))
        assertEquals(Recovery.SWITCH_EMBEDDED, recover(item, "exo", true, Failure.DECODER, false))
    }

    @Test fun rejectedMp4CanUseThePhoneEvenWithoutAWatchPage() {
        val mp4 = item.copy(page = "", url = "https://cdn.example/movie.mp4",
            relay = relay.copy(cachePath = path.replace("index.m3u8", "video.mp4")))
        assertEquals(Recovery.SWITCH_ROUTE, recover(mp4, "exo", false, sourceFailure(415), false))
        assertEquals(Recovery.START_CACHE, recover(mp4, "exo", true, sourceFailure(415), false))
        assertEquals(Recovery.STOP, recover(mp4, "exo", true, Failure.SOURCE, false, CacheStage.COMPLETE))
    }

    @Test fun cachePathStaysPinnedAndIsNeverStored() {
        val cached = relay.forCache()
        assertEquals("$base$path",cached.url)
        assertEquals(relay.token,cached.token)
        assertEquals(relay.pin,cached.pin)
        assertTrue(cached.cached)
        assertFalse(item.stored().toString().contains(path))
        for (bad in listOf("//other.example/$path","https://evil.example", "$path?extra", "/cache/prepare",
            path.replace("index.m3u8","../video.mp4"),"$path/")) {
            assertThrows(IllegalArgumentException::class.java) { relay.copy(cachePath = bad).forCache() }
        }
    }

    @Test fun statusCodesDistinguishPendingReadyCompleteAndRefused() = runBlocking {
        val requests = mutableListOf<String>()
        val stages = listOf(202, 200, 204).iterator()
        suspend fun respond(path: String): Int { requests.add(path); return stages.next() }
        assertEquals(CacheStage.PROGRESSIVE, pollCache(false, ::respond))
        assertEquals(CacheStage.COMPLETE, pollCache(true, ::respond))
        assertEquals(listOf(CACHE_BEGIN, CACHE_BEGIN, CACHE_FINISH), requests)
        assertEquals(CacheStage.FAILED, pollCache(true) { 200 })
        assertEquals(CacheStage.FAILED, pollCache(false) { 422 })
        assertEquals(CacheStage.WAITING, pollCache(false) { 503 })
        assertEquals(CacheStage.FAILED, pollCache(true) { 503 })
    }
}
