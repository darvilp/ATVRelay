package dev.atvrelay.tv.player

import dev.atvrelay.protocol.Event
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PlaylistTest {
    private val a = Episode("A", "Episode A", url = "https://example.org/a.mp4")
    private val b = Episode("B", "Episode B", path = "/data/private/b")
    private val c = Episode("C", "Episode C", url = "https://example.org/c.m3u8")
    private val relay = Relay("https://192.168.1.10:8846/opaque/video", "sha256/PRIVATE", "PRIVATE")
    private val paired = a.copy(relay = relay)

    @Test fun startupTimeoutIgnoresPausesAndNeverInterruptsEstablishedPlayback() {
        val guard = StartupGuard()
        assertFalse(guard.expired(0,true,false))
        assertFalse(guard.expired(15_000,true,false))
        assertFalse(guard.expired(25_000,false,false))
        assertFalse(guard.expired(30_000,true,false))
        assertTrue(guard.expired(55_000,true,false))
        assertFalse(guard.expired(90_000,true,false))
        val healthy = StartupGuard()
        assertFalse(healthy.expired(0,false,true))
        assertFalse(healthy.expired(35_000,true,false))
        assertFalse(healthy.expired(110_000,true,false))
    }

    @Test fun rejectedAutomaticPlaylistOpensOneEmbeddedSessionOnly() {
        val watched = c.copy(page = "https://watch.example/test?episode=secret", relay = relay)
        fun step(e: Episode, kind: Failure, phone: Boolean = false, engine: String = "exo") =
            recover(e, engine, phone, kind, switched = false)
        assertEquals(Recovery.SWITCH_ROUTE, step(watched, Failure.MANIFEST_INVALID))
        assertEquals(Recovery.SWITCH_ROUTE, step(watched, Failure.STALLED))
        assertEquals(Recovery.SWITCH_ROUTE, step(watched, Failure.MANIFEST_REJECTED))
        assertEquals(Recovery.SWITCH_EMBEDDED, step(watched, Failure.STALLED, true))
        assertEquals(Recovery.SWITCH_EMBEDDED, step(watched, Failure.MANIFEST_REJECTED, true))
        assertEquals(Recovery.SWITCH_EMBEDDED, step(watched, Failure.MANIFEST_INVALID, true))
        assertEquals(Recovery.SWITCH_EMBEDDED, step(watched.copy(relay = null), Failure.MANIFEST_INVALID))
        assertEquals(Recovery.STOP, step(watched, Failure.UNSUPPORTED, engine = "embedded"))
        assertEquals(Recovery.STOP, step(watched, Failure.ACCESS))
        assertEquals(Recovery.STOP, step(watched, exoFailure(6003, 403, true).first))
        assertEquals(Recovery.ASK, step(watched.copy(route = "ask"), Failure.SOURCE))
        assertEquals(Recovery.STOP, step(watched.copy(player = "exo"), Failure.MANIFEST_REJECTED, true))
        for (forced in listOf("phone", "direct", "ask"))
            assertEquals(Recovery.STOP, step(watched.copy(route = forced), Failure.MANIFEST_REJECTED, true))
        val progressive = paired.copy(page = watched.page)
        assertEquals(Recovery.SWITCH_PLAYER, step(progressive, Failure.DECODER))
        assertEquals(Recovery.SWITCH_EMBEDDED, step(progressive, Failure.DECODER, engine = "mpv"))
        assertEquals(Recovery.RECONNECT, step(progressive, Failure.NETWORK, true))
    }

    @Test fun pickerSwitchesOneQueueItemAndForgetsItsPageOnRestore() {
        val original = paired.copy(page = "https://watch.example/show?episode=secret", position = 321)
        val list = Playlist().apply { start(original); add(b, false) }
        for (method in listOf("embedded","phone/mpv","direct/exo","auto")) {
            val e = list.requireTarget(original.id).withMethod(method)
            assertEquals(method.substringBefore('/'), e.route)
            assertEquals(method.substringAfter('/',"auto"), e.player)
            list.update(e)
            assertEquals(listOf(b), list.upcoming)
            assertEquals(321, e.position)
        }
        val saved = list.stored().toString()
        assertFalse(saved.contains("secret"))
        assertFalse(saved.contains("watch.example"))
        assertFalse(Playlist.restore(saved).current!!.canEmbed)
        assertThrows(IllegalArgumentException::class.java) { c.withMethod("direct/mpv") }
        assertThrows(IllegalArgumentException::class.java) { c.withMethod("phone/exo") }
        assertThrows(IllegalArgumentException::class.java) { c.withMethod("embedded") }
        assertThrows(IllegalArgumentException::class.java) { c.withMethod("direct/external") }
    }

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

    @Test fun malformedManifestCanUseAnApprovedPhoneOnce() {
        for (url in listOf("https://example.org/master.m3u8", "https://example.org/main.mpd")) {
            val item = paired.copy(url = url, player = "exo")
            val (kind, message) = exoFailure(3002, null, item.adaptive)
            assertEquals(Event.MANIFEST_INVALID, kind.event)
            assertTrue(message.contains("playlist") && message.contains("3002"))
            fun after(entry: Episode, viaPhone: Boolean = false) = recover(entry, "exo", viaPhone, kind, false)
            assertEquals(Recovery.SWITCH_ROUTE, after(item))
            assertEquals(Recovery.ASK, after(item.copy(route = "ask")))
            assertEquals(Recovery.STOP, after(item.copy(route = "direct")))
            assertEquals(Recovery.STOP, after(item.copy(relay = null)))
            assertEquals(Recovery.STOP, after(item, viaPhone = true))
            assertEquals(Recovery.STOP, after(item.copy(route = "phone"), viaPhone = true))
            val unsupported = exoFailure(3004, null, item.adaptive).first
            assertEquals(Failure.UNSUPPORTED, unsupported)
            assertEquals(Recovery.STOP, recover(item, "exo", false, unsupported, false))
        }
    }

    @Test fun rejectedMediaStopsRetriesButTransportErrorsStillReconnect() {
        val item = c.copy(relay = relay)
        for (status in listOf(415, 422)) {
            assertTrue(mediaRejected(status))
            val (kind, message) = exoFailure(2004, status, item.adaptive)
            assertEquals(Event.MANIFEST_REJECTED, kind.event)
            assertTrue(message.contains(status.toString()))
            assertEquals(Recovery.STOP, recover(item, "exo", true, kind, false))
            assertEquals(Recovery.STOP, recover(item, "exo", false, kind, false))
            assertEquals(Failure.UNSUPPORTED, sourceFailure(status))
        }
        for (status in listOf(null, 503)) {
            assertFalse(mediaRejected(status))
            val kind = exoFailure(if (status == null) 2002 else 2004, status, item.adaptive).first
            assertEquals(Recovery.RECONNECT, recover(item, "exo", true, kind, false))
        }
        assertEquals(Failure.SOURCE, exoFailure(2004, 403, item.adaptive).first)
        assertEquals(Failure.DECODER, exoFailure(3003, null, a.adaptive).first)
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
