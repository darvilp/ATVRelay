package dev.atvrelay.tv.player

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PlaylistTest {
    private val a = Episode("A", "Episode A", url = "https://example.org/a.mp4")
    private val b = Episode("B", "Episode B", path = "/data/private/b")
    private val c = Episode("C", "Episode C", url = "https://example.org/c.m3u8")
    private val relay = Relay("https://192.168.1.10:8846/opaque/video", "sha256/PRIVATE", "PRIVATE")
    private val paired = a.copy(relay = relay)

    @Test fun queueNextAndPlayNowKeepTheIntendedOrder() {
        fun original() = Playlist().apply { start(a); saveProgress(123); add(c, false) }
        val queuing = original().apply { add(b, false) }
        assertEquals("A", queuing.current?.id)
        assertEquals(listOf(c, b), queuing.upcoming)
        assertEquals(listOf(b, c), original().apply { add(b, true) }.upcoming)
        val replacement = original().apply { start(b) }
        assertEquals(b, replacement.current)
        assertEquals(listOf(c), replacement.upcoming)
        assertEquals(123L, replacement.previous?.position)
    }

    @Test fun noAutoplayOnRestoreAndNoImplicitNextOnStop() {
        val list = Playlist().apply {
            start(a)
            saveProgress(1234)
            add(b, false)
            add(c, false)
        }
        val saved = Playlist.restore(list.stored().toString())
        assertEquals(a.copy(position = 1234), saved.current)
        assertEquals(listOf(b, c), saved.upcoming)
        // Current is data only. Activity startup never calls the launch method.
        assertEquals(emptyList<Episode>(), Playlist.restore("corrupt").upcoming)
    }

    @Test fun resumeUsesStableOpaqueKeyAndDifferentPathsStayIndependent() {
        assertEquals(b.resumeKey, b.copy(id = "fresh").resumeKey)
        assertNotEquals(b.resumeKey, b.copy(path = "/data/private/c").resumeKey)
        assertFalse(b.resumeKey.contains("/data"))
        assertEquals(a.resumeKey, a.copy(id = "different").resumeKey)
        assertNotEquals(a.resumeKey, a.copy(url = a.url + "?key=secret").resumeKey)
        assertEquals("position.".length + 64, b.resumeKey.length)
    }

    @Test fun staleNextAfterNaturalEndCannotSkipAnEpisode() {
        val list = Playlist().apply { start(a); add(b, false); add(c, false) }
        val stale = list.revision
        list.advance(natural = true)
        assertThrows(IllegalArgumentException::class.java) { list.requireTarget("A") }
        assertThrows(IllegalArgumentException::class.java) { list.requireRevision(stale) }
        assertEquals(b, list.current)
        assertEquals(listOf(c), list.upcoming)
        list.advance(natural = true)
        list.advance(natural = true)
        assertNull(list.current)
        assertTrue(list.upcoming.isEmpty())
    }

    @Test fun duplicateContentGetsDistinctEntryIds() {
        val list = Playlist().apply { add(a, false); add(a, false) }
        assertNull(list.current)
        assertNotEquals(list.upcoming[0].id, list.upcoming[1].id)
        val second = list.upcoming[1]
        list.edit("start", second.id, 0)
        assertEquals(second, list.current)
        assertEquals(listOf(a), list.upcoming)
    }

    @Test fun moveUndoAndClearTargetExactIdsAndNeverStopCurrent() {
        val list = Playlist().apply { start(a); add(b, false); add(c, false) }
        list.edit("first", c.id, 1)
        list.edit("remove", c.id, 2)
        assertThrows(IllegalArgumentException::class.java) { list.edit("up", c.id, 3) }
        assertEquals(listOf(b), list.upcoming)
        list.edit("undo", c.id, 4)
        assertEquals(listOf(c, b), list.upcoming)
        list.edit("remove", c.id, 5)
        assertThrows(IllegalArgumentException::class.java) { list.edit("undo", c.id, 10006) }
        list.edit("clear", "", 10007)
        assertTrue(list.upcoming.isEmpty())
        assertEquals(a, list.current)
    }

    @Test fun receiptQueueAndDiskNeverIncludeTransientUrlsOrCredentials() {
        val sensitive = paired.copy(url = "https://example.org/signed.mp4?token=PRIVATE",
            subtitle = "https://example.org/PRIVATE?signature=secret")
        val list = Playlist().apply {
            start(sensitive)
            add(paired.copy(id = "other", route = "phone"), false)
        }
        assertFalse(list.stored().toString().contains("PRIVATE"))
        assertFalse(list.stored().toString().contains("192.168."))
        assertFalse(sensitive.publicInfo().toString().contains("https"))
        assertFalse(b.publicInfo().toString().contains("/data"))
        assertEquals("Video", Episode.from(JSONObject().put("title", sensitive.url).put("id", "1")).title)
        val restored = Playlist.restore(list.stored().toString())
        assertEquals("", restored.current?.url)
        assertNull(restored.current?.relay)
        assertTrue(restored.upcoming.single().needsPhone)
        assertFalse(sensitive.canLaunch)
        assertTrue(a.canLaunch)
        assertTrue(b.canLaunch)
        assertFalse(c.canLaunch)
    }

    @Test fun routeAndEngineFailuresHaveSeparateRecoveryLimits() {
        fun fail(entry: Episode, error: Failure, viaPhone: Boolean = false, switched: Boolean = false) =
            recover(entry, "exo", viaPhone, error, switched)
        assertEquals(Recovery.SWITCH_PLAYER, fail(paired, Failure.DECODER))
        assertEquals(Recovery.STOP, fail(paired, Failure.DECODER, switched = true))
        assertEquals(Recovery.STOP, fail(c, Failure.DECODER))
        assertEquals(Recovery.STOP, fail(paired.copy(player = "exo"), Failure.DECODER))
        assertEquals(Recovery.SWITCH_ROUTE, fail(paired, Failure.SOURCE))
        assertEquals(Recovery.ASK, fail(paired.copy(route = "ask"), Failure.SOURCE))
        assertEquals(Recovery.STOP, fail(paired.copy(route = "direct"), Failure.NETWORK))
        assertEquals(Recovery.STOP, fail(paired, Failure.SOURCE, viaPhone = true))
        assertEquals(Recovery.STOP, fail(paired, Failure.ACCESS))
        assertEquals(Recovery.STOP, fail(paired, Failure.UNSUPPORTED))
        assertEquals(Recovery.STOP, fail(b, Failure.NETWORK))
        assertEquals(Recovery.RECONNECT, fail(paired, Failure.NETWORK, viaPhone = true))
    }

    @Test fun twoTracksWithTheSameLanguageRemainIndividuallySelectable() {
        val tracks = distinguish(listOf(
            Track("audio:1", "audio", "English", true, "eng"),
            Track("audio:2", "audio", "English", false, "eng"),
            Track("cc:1", "captions", "English", true, "eng")
        ))
        assertEquals(listOf("English · 1", "English · 2", "English"), tracks.map { it.label })
        assertEquals(listOf("audio:1", "audio:2", "cc:1"), tracks.map { it.id })
        assertEquals("eng", tracks[1].preference)
    }

    @Test fun phoneOnlyAlwaysNeedsPhoneAndCannotHandoff() {
        val phone = paired.copy(route = "phone")
        assertTrue(phone.needsPhone)
        assertFalse(phone.canLaunch)
        assertFalse(paired.copy(route = "ask").localRelayOverride)
        assertFalse(paired.copy(route = "direct").localRelayOverride)
        assertFalse(paired.copy(route = "ask", url = "").needsPhone)
    }

    @Test fun playlistsAndUnknownBytesFailClosedInNativeFilePlayer() {
        assertEquals("mov", container("abcdftypisom".toByteArray()))
        assertEquals("matroska", container(byteArrayOf(26, 69, -33, -93) + ByteArray(8)))
        assertNull(container("#EXTM3U\nsubfolder/episode.mp4".toByteArray()))
        assertNull(container("<MPD><Period>example".toByteArray()))
        assertNull(container(ByteArray(11)))
        assertEquals("application/dash+xml", manifestMime("", "https://example.org/manifest.MPD?a"))
        assertEquals("application/x-mpegURL", manifestMime("application/vnd.apple.mpegurl", "opaque"))
        assertEquals("1:00:01", clock(3601000))
    }
}
