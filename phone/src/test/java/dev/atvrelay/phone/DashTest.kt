package dev.atvrelay.phone

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.*
import org.junit.Test

class DashTest {
    private val base = "https://media.example.org/show/stream.mpd".toHttpUrl()
    private val sample = """
      <MPD xmlns="urn:mpeg:dash:schema:mpd:2011" type="static">
       <BaseURL>segments/</BaseURL>
       <Period><AdaptationSet>
        <SegmentTemplate initialization="init-@RepresentationID@.mp4"
            media="@RepresentationID@-@Number%05d@-@Time@.m4s?fixture=opaque">
          <SegmentTimeline><S t="0" d="3" r="4"/></SegmentTimeline>
        </SegmentTemplate>
        <Representation id="video" bandwidth="1000000"/>
        <Representation id="audio" bandwidth="10000"/>
       </AdaptationSet></Period>
      </MPD>""".trimIndent().replace('@','$')

    @Test fun mapsSegmentTemplatesForEachRepresentation() {
        val requests = mutableListOf<DashPattern>()
        val output = rewriteDash(sample,base) {
            requests += it
            "https://relay.example.org/${requests.size}/" + it.fields.joinToString("/")
        }
        assertFalse(output.contains("fixture"))
        assertFalse(output.contains("media.example.org"))
        assertTrue(output.contains("SegmentTimeline"))
        assertTrue(output.contains("\$Number%05d\$/\$Time\$"))
        assertEquals(4, requests.size)
        val pattern = requests.single { it.template.startsWith("video-") }
        assertEquals("https://media.example.org/show/segments/video-00003-6.m4s?fixture=opaque",
            pattern.resolve(listOf("00003","6")).toString())
        assertTrue(requests.any { it.template.startsWith("init-audio") })
        for(values in listOf(listOf("../path","6"),listOf("ftp://h","2"),listOf("4"), listOf("%2e","2"))) {
            assertThrows(BadSource::class.java) { pattern.resolve(values) }
        }
    }

    @Test fun simpleBaseURLKeepsRangeMetadata() {
        val input = """<MPD><Period><AdaptationSet><Representation id="mp4">
           <BaseURL>../file.mp4</BaseURL><SegmentBase indexRange="400-1000">
           <Initialization range="0-399"/></SegmentBase>
           </Representation></AdaptationSet></Period></MPD>"""
        val output = rewriteDash(input, base) {
            assertEquals("https://media.example.org/file.mp4",it.resolve(emptyList()).toString())
            "https://relay.example.org/opaque"
        }
        assertTrue(output.contains("https://relay.example.org/opaque"))
        assertTrue(output.contains("400-1000"))
        assertFalse(output.contains("file.mp4"))
    }

    @Test fun refusesDynamicOrProtectedPresentationsAndExternalXml() {
        for(input in listOf("<!DOCTYPE MPD SYSTEM \"data:fixture\">"+sample,
            sample.replace("static","dynamic"),
            sample.replace("<Period>", "<Period><ContentProtection/>"),
            sample.replace("segments/", "file:///local"),
            sample.replace("@".replace('@','$')+"Number%05d","\$Arbitrary"))) {
            assertThrows(BadSource::class.java) { rewriteDash(input,base) { "never" } }
        }
    }
}
