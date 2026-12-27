package dev.atvrelay.tv

import dev.atvrelay.protocol.DpadKey
import dev.atvrelay.protocol.Identity
import dev.atvrelay.protocol.localServer
import kotlinx.coroutines.Dispatchers
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.*
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.TimeUnit
import java.net.HttpURLConnection
import java.net.URL

/** The same Ktor routes, web assets and on-disk receipts used by Android.
 * Only the Android player, installer and D-pad approval are simulated. */
class WebTest {
    @get:Rule val root=TemporaryFolder()
    private class Host(path:File):Receiver {
        override val inbox=Inbox(path)
        override val access=Access(emptyMap(),{})
        override val name="Living Room TV"
        override val active=true
        override val dispatcher=Dispatchers.IO.limitedParallelism(1)
        private val state=obj("current" to "","queue" to JSONArray(),"busy" to false,"busyDefault" to "queue",
            "player" to "exo","route" to "direct","duration" to 50000,"volume" to 32,"position" to 1200)
        var siteOpens=0
        override fun openSite(url:okhttp3.HttpUrl) { siteOpens++ }
        var plays=0
        var methods=0
        var installs=0
        val navigation=mutableListOf<DpadKey>()
        override fun navigate(key:DpadKey) { navigation.add(key) }
        override fun snapshot()=JSONObject(state.toString())
        override fun control(command:JSONObject) {
            if (command.getString("command")=="method") methods++
            state.put("playing",command.getString("command")=="play")
        }
        override fun dispatch(e:Entry,item:JSONObject) {
            if(e.action=="play") {
                plays++
                state.put("title",e.title).put("current",e.id).put("busy",true).put("playing",true)
                inbox.update(e,"playing")
            } else {
                state.getJSONArray("queue").put(obj("id" to e.id,"title" to e.title))
                inbox.update(e,"queued")
            }
        }
        var approvals=0
        // Simulate the TV owner selecting Trust once. The API must still send
        // a pending response and require polling with the original credential.
        override fun changed() {
            access.pending.singleOrNull { it.native }?.let {
                approvals++
                access.decide(it.id,true,true)
            }
        }
        override fun uploaded(e:Entry) {
            if(e.action=="install") {
                installs++
                inbox.update(e,"waiting","Waiting for Android confirmation")
            }
        }
        override fun asset(name:String)=File("src/main/assets",name).readBytes()
    }
    @Test fun integratedReceiver() {
        val host=Host(root.root)
        val address="127.0.0.1"
        val identity=Identity.temporary()
        val api=Api(host,address,identity.pin)
        val server=localServer(address,8845,identity,true) { api.install(this) }
        try {
            server.start(wait=false)
            val url="http://$address:8844"
            fun probe(path:String, expected:Int, header:Boolean=false): String {
                val conn=URL(url+path).openConnection() as HttpURLConnection
                try {
                    conn.setRequestProperty("Connection","close")
                    if(header) conn.setRequestProperty("X-ATVRelay","1")
                    assertEquals(expected,conn.responseCode)
                    val stream=if(expected==200) conn.inputStream else conn.errorStream
                    return stream.bufferedReader().use { it.readText() }
                } finally {
                    conn.disconnect()
                }
            }
            assertTrue(probe("/",200).contains("Link or text"))
            assertTrue(probe("/v1/state",403).contains("error"))
            assertTrue(probe("/v1/state",401,true).contains("error"))
            if(System.getenv("ATV_BROWSER_TEST")=="1") {
                val p=ProcessBuilder("python3","../tools/browser-test.py",url,host.access.invite,identity.pin)
                    .redirectErrorStream(true).start()
                if(!p.waitFor(140,TimeUnit.SECONDS)) p.destroyForcibly()
                assertEquals(p.inputStream.bufferedReader().readText(),0,p.exitValue())
                assertEquals(1,host.approvals)
                assertEquals(1,host.siteOpens)
                assertEquals(DpadKey.entries.toList(),host.navigation)
                assertEquals(2,host.plays)
                assertEquals(1,host.methods)
                assertEquals(1,host.installs)
                val saved=host.inbox.entries.values.filter { it.visible }
                assertEquals(2,saved.count { it.kind=="text" })
                val signed=File("../phone/build/outputs/apk/debug/phone-debug.apk")
                val uploads=saved.filter { it.kind=="file" }
                val fixtures=uploads.filter { it.title!=signed.name }
                assertEquals(3,fixtures.size)
                assertTrue(fixtures.all { it.file!!.readBytes().contentEquals(ByteArray(65538) { (it%251).toByte() }) })
                if (signed.isFile) {
                    val uploaded=uploads.single { it.title==signed.name }
                    assertEquals("send",uploaded.action)
                    assertArrayEquals(signed.readBytes(),uploaded.file!!.readBytes())
                }
            }
        } finally { server.stop(500,3500) }
    }
}
