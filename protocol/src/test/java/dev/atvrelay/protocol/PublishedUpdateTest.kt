package dev.atvrelay.protocol

import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** The workflow fetches exactly the anonymous Development feed after publishing. */
class PublishedUpdateTest {
    @Test fun publishedReleaseIsSelectableForBothApps() {
        val path = System.getenv("ATV_RELEASE_FEED")
        assumeTrue("Run after publication with a release feed", path != null)
        val expected = requireNotNull(System.getenv("ATV_EXPECTED_VERSION"))
        val code = requireNotNull(System.getenv("ATV_EXPECTED_CODE")).toLong()
        val feed = File(requireNotNull(path))
        require(feed.length() in 1L until 1_048_576L)
        val releases = JSONArray(feed.readText())
        for (tv in listOf(false, true)) {
            val role = if (tv) "TV" else "Phone"
            val update = requireNotNull(selectUpdate(releases, Channel.DEVELOPMENT, tv, code - 1))
            assertEquals(expected, update.version)
            assertEquals(code, update.code)
            assertTrue(update.url.endsWith("/v$expected/ATVRelay-$role.apk"))
            assertNull(selectUpdate(releases, Channel.DEVELOPMENT, tv, code))
            val stable = selectUpdate(releases, Channel.STABLE, tv, code - 1)
            if (expected.endsWith("-dev")) assertNull(stable) else assertEquals(update, stable)
        }
    }
}
