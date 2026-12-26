package dev.atvrelay.phone

import org.junit.Assert.*
import org.junit.Test

class RecentPagesTest {
    @Test fun failedPageIsSkippedRegardlessOfCallbackOrderAndCanBeRetried() {
        val nav = HistoryNavigation()
        val url = "https://site.example/watch"
        nav.failed(url)
        nav.started()
        nav.finished("$url#player")
        assertFalse(nav.loaded)
        nav.started()
        nav.finished(url)
        assertTrue(nav.loaded)
        nav.started()
        nav.failed(url)
        nav.finished(url)
        assertFalse(nav.loaded)
        nav.failed(url)
        nav.started()
        nav.finished("https://site.example/other")
        assertTrue(nav.loaded)
    }

    @Test fun recentPagesAreBoundedDistinctAndSurviveRestart() {
        var history = emptyList<RecentPage>()
        for (i in 1..25) history = history.visited(
            requireNotNull(recentPage("https://site.example/watch?episode=$i", "Episode $i"))
        )
        assertEquals(20, history.size)
        assertEquals("Episode 25", history.first().title)
        assertEquals("Episode 6", history.last().title)
        val reopened = requireNotNull(recentPage("https://site.example/watch?episode=7#player", "Updated"))
        val saved = history.visited(reopened)
        assertEquals(reopened, saved.first())
        assertEquals("https://site.example/watch?episode=7", reopened.url)
        assertEquals(20, saved.size)
        assertEquals(1, saved.count { it.url == reopened.url })
        assertEquals(saved, readHistory(saved.encodeHistory()))
        assertEquals(saved.drop(1), readHistory((saved - reopened).encodeHistory()))
        assertTrue(readHistory(emptyList<RecentPage>().encodeHistory()).isEmpty())
    }

    @Test fun onlyReopenablePageAddressesAreStored() {
        val page = requireNotNull(recentPage("https://site.example/show/one?season=2&ep=B-1#secret", "Title"))
        assertEquals("https://site.example/show/one?season=2&ep=B-1", page.url)
        assertEquals("Title", page.title)
        assertEquals("site.example", recentPage("https://site.example/", "")?.title)
        assertEquals("one", recentPage("https://site.example/show/one#secret", "https://site.example/show/one#secret")?.title)
        assertEquals(120, recentPage("https://site.example/", "z".repeat(512))?.title?.length)
        for (bad in listOf("about:blank", "http://site.example/", "file:///file", "content://media",
            "https://user:pass@site.example/", "https://site.example/movie.MP4", "https://site.example/master.m3u8",
            "https://site.example/file.mpd?id=test", "https://site.example/file.apk", "https://site.example/clip.ts",
            "https://site.example/?episode=2&token=secret", "https://site.example/?id=1%26key%3Dsecret",
            "https://site.example/?search=private", "https://site.example/" + "x".repeat(2048))) {
            assertNull(bad, recentPage(bad, "Do not save"))
        }
    }

    @Test fun loadingHistoryRechecksLinksAndToleratesDamagedEntries() {
        assertTrue(readHistory("corrupt").isEmpty())
        val stored = """[null,{},{"url":"file:///a"},{"url":"https://site.example/watch","title":"Good"},
            {"url":"https://site.example/watch","title":"Duplicate"},{"url":"https://site.example/v.m3u8"}]"""
        assertEquals(listOf(RecentPage("Good", "https://site.example/watch")), readHistory(stored))
    }
}
