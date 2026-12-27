package dev.atvrelay.phone

import org.junit.Assert.*
import org.junit.Test

class PlaybackChoiceTest {
    private val watch = "https://watch.example/episode?id=1"
    private val video = Video("https://media.example/id/master.m3u8", "Example", "HLS", watch)
    private val automatic = Choice(video, "auto", "auto")

    @Test fun onlySupportedAutomaticOrExplicitPageSharesTheWatchUrl() {
        assertEquals(watch, automatic.pageForTv(true, true).toString())
        assertNull(automatic.pageForTv(false, true))
        assertNull(automatic.pageForTv(true, false))
        assertNull(automatic.copy(player="exo").pageForTv(true,true))
        for (route in listOf("direct","phone","cache","ask"))
            assertNull(automatic.copy(route=route).pageForTv(true,true))
        assertEquals(watch, automatic.copy(route="embedded").pageForTv(true,false).toString())
        for (page in listOf("", video.url, "https://localhost/", "file:///test.mp4"))
            assertNull(automatic.copy(video=video.copy(page=page)).pageForTv(true,true))
    }

    @Test fun pickerListsOnlyAvailableCombinations() {
        assertEquals(listOf("auto","direct/exo","phone/exo","embedded"),
            playbackChoices(direct=true, relay=true, page=true, mpv=false).keys.toList())
        assertEquals(listOf("phone/exo","phone/mpv"),
            playbackChoices(direct=false, relay=true, page=false, mpv=true).keys.toList())
        assertEquals(listOf("embedded"),
            playbackChoices(direct=false, relay=false, page=true, mpv=true).keys.toList())
    }
}
