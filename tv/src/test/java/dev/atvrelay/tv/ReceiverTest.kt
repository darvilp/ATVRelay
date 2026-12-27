package dev.atvrelay.tv

import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.ByteArrayInputStream

class ReceiverTest {
    @get:Rule val folder=TemporaryFolder()
    private val guest=Client("alice","Browser",false,0)
    private val other=Client("bob","Browser",false,0)
    private val noDispatch:(Entry,org.json.JSONObject)->Unit = { _,_->error("Unexpected dispatch") }
    private fun body()=obj("title" to "Example","text" to "hello","kind" to "text","action" to "send","operationId" to uuid())
    private fun problem(status:Int,run:()->Unit) { assertEquals(status,(runCatching { run() }.exceptionOrNull() as? Problem)?.status) }

    @Test fun embeddedPagesAreTrustedTransientAndIdempotent() {
        val phone = Client("paired", "Phone", true, 0)
        val inbox = Inbox(folder.root)
        val watch = "https://watch.example.test/show?private=fixture"
        val item = obj("kind" to "page", "action" to "queue", "player" to "auto",
            "route" to "embedded", "page" to watch, "operationId" to uuid())
        problem(403) { inbox.submit(guest, item, "", noDispatch) }
        problem(400) { inbox.submit(phone, item.put("page","https://localhost/video"), "", noDispatch) }
        item.put("page",watch)
        var count = 0
        repeat(2) {
            val receipt = inbox.submit(phone,item,"") { _, data ->
                count++
                assertEquals(watch, data.getString("page"))
                assertFalse(data.has("url"))
            }
            assertFalse(receipt.data.toString().contains("private"))
        }
        assertEquals(1,count)
        val automatic = item.put("route","auto").put("kind","url")
            .put("url","https://cdn.example.test/master.m3u8").put("operationId",uuid())
        problem(403) { inbox.submit(guest,automatic,"",noDispatch) }
        inbox.submit(phone,automatic,"") { _, data -> assertEquals(watch,data.getString("page")) }
        assertFalse(folder.root.walk().filter { it.isFile }.any { it.readText().contains("private") })
        assertThrows(IllegalArgumentException::class.java) {
            inbox.submit(phone,automatic.put("route","direct").put("operationId",uuid()),"",noDispatch)
        }
    }

    @Test fun durableOperationsAreScopedToTheirClient() {
        val data=body()
        val path=folder.root
        val a=Inbox(path).submit(guest,data,"",noDispatch)
        val inbox=Inbox(path)
        assertEquals(a.id,inbox.submit(guest,data,"",noDispatch).id)
        assertNotEquals(a.id,inbox.submit(guest,body(),"",noDispatch).id)
        assertNotEquals(a.id,inbox.submit(other,data,"",noDispatch).id)
        problem(404) { inbox.owned(a.id,other) }
        problem(409) { inbox.submit(guest,data.put("text","changed"),"",noDispatch) }
        assertEquals(3,inbox.entries.size)
    }

    @Test fun oneClickOneGrant() {
        var now=0L
        val access=Access(emptyMap(),{}, { now })
        val code=access.invite
        val r=body().put("invite",code)
        val token=access.join(r,false,"source","pin").getString("token")
        assertEquals(token,access.join(r,false,"source","pin").getString("token"))
        problem(403) { access.join(body().put("invite",code),false,"other","pin") }
        problem(401) { access.auth(token,true,true) }
        now=7199999
        access.auth(token,false,false)
        now++
        problem(401) { access.auth(token,false,true) }
        access.allow(true)
        assertTrue(access.join(body(),false,"source","").has("token"))
        assertTrue(access.join(body(),false,"source","").has("pending"))
        now+=120000
        access.expire()
        assertTrue(access.pending.isEmpty())
    }

    @Test fun trustedPhoneSurvivesRestartButCannotPairOthers() {
        var saved=emptyMap<String,String>()
        val access=Access(saved,{ saved=it })
        val request=body()
        val pending=access.join(request,true,"source","pin").getString("pending")
        assertEquals(pending,access.join(request,true,"source","pin").getString("pending"))
        val id=access.pending.single().id
        problem(403) { access.decide(id,true,false) }
        access.decide(id,true,true)
        problem(409) { access.decide(id,true,true) }
        val token=access.poll(pending,true,"source").getString("token")
        assertEquals(token,access.join(request,true,"source","pin").getString("token"))
        assertTrue(access.pending.isEmpty())
        val fresh=Access(saved,{})
        val user=fresh.auth(token,true,false)
        fresh.forget(user.id)
        problem(401) { fresh.auth(token,true,false) }
    }

    @Test fun onePlaybackAndNoLocalPathInjection() {
        var count=0
        val inbox=Inbox(folder.root)
        val b=body().put("kind","url").put("url","https://video.example/clip.mp4")
            .put("action","play").put("path","unexpected")
        repeat(3) {
            inbox.submit(guest,b,"") { e,item ->
                assertFalse(item.has("path"))
                count++
                inbox.update(e,"playing")
            }
        }
        assertEquals(1,count)
        problem(403) { inbox.submit(guest,b.put("operationId",uuid()).put("relay",obj()),"",noDispatch) }
    }

    @Test fun interruptedFileSafeRetryAndDelete() {
        val inbox=Inbox(folder.root)
        val e=inbox.submit(guest,body().put("kind","file").put("title","../unsafe.part").put("size",3),"",noDispatch)
        inbox.begin(e,true)
        val error=runCatching { inbox.copy(e,ByteArrayInputStream(byteArrayOf(1)),3) }.exceptionOrNull()
        inbox.complete(e,error)
        assertNotNull(error)
        assertFalse(e.visible)
        assertFalse(e.file!!.exists())
        inbox.begin(e,true)
        val input=byteArrayOf(1,2,3)
        inbox.copy(e,ByteArrayInputStream(input),3)
        inbox.complete(e,null)
        assertEquals(File(folder.root,"inbox"),e.file!!.canonicalFile.parentFile)
        assertArrayEquals(input,e.file!!.readBytes())
        assertTrue(Inbox(folder.root).entries[e.id]!!.file!!.exists())
        assertTrue(inbox.delete(e))
    }
}
