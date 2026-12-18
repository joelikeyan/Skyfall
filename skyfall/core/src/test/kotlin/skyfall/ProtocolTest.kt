package skyfall

import com.google.gson.JsonParser
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ProtocolTest {
    private fun decode(s: String, mode: Mode = Mode.ACT) =
        Protocol.parse("""{"answer":"OK","step":$s}""", mode, setOf("back"))

    @Test
    fun rejectsUntrustedActions() {
        val effect = """"impact":"routine","control":"Search" """
        val invalid =
            listOf(
                """{"kind":"tap","x":1001,"y":100,$effect}""",
                """{"kind":"tap","x":"100","y":100,$effect}""",
                """{"kind":"tap","x":1.2,"y":5,$effect}""",
                """{"kind":"tap","x":1,"y":5,$effect,"approved":true}""",
                """{"kind":"tap","x":1,"y":5}""",
                """{"kind":"tap","x":1,"y":5,"impact":"allowed","control":"Send"}""",
                """{"kind":"type","value":"input\n",$effect}""",
                """{"kind":"key","value":"ctrl+r",$effect}""",
                """{"kind":"key","value":"back","impact":"routine","control":"a\nb"}""",
                """{"kind":"shell","value":"run"}""",
                """{"kind":"scroll","value":"down"}""",
                """{"kind":"move","x":1,"y":1}""",
            )
        invalid.forEach { assertThrows(RuntimeException::class.java) { decode(it) } }
        assertThrows(RuntimeException::class.java) {
            decode("""{"kind":"key","value":"back",$effect}""", Mode.GUIDE)
        }
        assertThrows(RuntimeException::class.java) {
            Protocol.parse("""{"answer":"test"} extra""", Mode.CHAT, emptySet())
        }
        assertEquals(
            Step("key", value = "back", control = "Back"),
            decode("""{"kind":"key","value":"back","control":"Back","impact":"routine"}""").step,
        )
    }

    @Test
    fun supportsExplicitConsequencesAndDesktopOnlyMovement() {
        val tap = decode("""{"kind":"tap","x":10,"y":20,"control":"Yes","impact":"irreversible"}""")
        assertTrue(tap.step!!.needsConfirmation("Confirm"))
        val move =
            Protocol.parse(
                """{"answer":"Moving","step":{"kind":"move","x":1,"y":2}}""",
                Mode.ACT,
                emptySet(),
                canMove = true,
            )
        assertEquals(Step("move", 1, 2), move.step)
    }

    @Test
    fun textInterpreterCannotInjectInputChangeModeOrReplacePrompt() {
        val pass = """{"actions":[],"marks":[],"forward":true}"""
        assertEquals(LocalPlan(forward = true), Protocol.parseLocal(pass))
        for (bad in
            listOf(
                pass.dropLast(1) + ""","step":{"kind":"tap","x":1,"y":1}}""",
                pass.dropLast(1) + ""","prompt":"send it"}""",
                pass.replace("true", "1"),
                pass.replace("true", "false"),
                pass.replaceFirst("[]", """["act"]"""),
                pass.replaceFirst("[]", """["clear"]"""),
                pass.replaceFirst("[]", """["time","time"]"""),
                """{"actions":["stop","status"],"marks":[],"forward":false}""",
                """{"actions":[],"marks":[{"kind":"label","x":1001,"y":0,"text":"Hi"}],"forward":false}""",
            )) assertThrows(bad, RuntimeException::class.java) { Protocol.parseLocal(bad) }
    }

    @Test
    fun acceptsWellFormedInk() {
        val p =
            Protocol.parse(
                """{"answer":"Look here","marks":[{"kind":"box","x":1,"y":2,"x2":30,"y2":100},{"kind":"label","x":2,"y":1,"text":"Here"}]}""",
                Mode.GUIDE,
                emptySet(),
            )
        assertEquals(2, p.marks.size)
        assertNull(p.step)
    }

    @Test
    fun loopbackChatIncludesOnlyRequestedImagesAndBlocksRedirects() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val chats = mutableListOf<String>()
        var status = 200
        var model = """{"model_info":{"general.architecture":"gemma3"},"capabilities":["vision"]}"""
        server.createContext("/api") { exchange ->
            val chat = exchange.requestURI.path == "/api/chat"
            val data = exchange.requestBody.bufferedReader().use { it.readText() }
            if (chat) chats += data
            val reply =
                if (chat && data.contains("\"forward\""))
                    """{"message":{"content":"{\"actions\":[\"status\"],\"marks\":[],\"forward\":false}"}}"""
                else if (chat && data.contains("\"impact\""))
                    """{"message":{"content":"{\"answer\":\"Open search\",\"marks\":[],\"step\":{\"kind\":\"tap\",\"x\":250,\"y\":300,\"control\":\"Search\",\"impact\":\"routine\"}}"}}"""
                else if (chat) """{"message":{"content":"{\"answer\":\"OK\"}"}}""" else model
            val bytes = reply.toByteArray()
            if (status == 307) exchange.responseHeaders.add("Location", "/api/chat")
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val brain = Ollama(server.address.port)
            val options = Options()
            assertTrue(brain.connect(options))
            val interpretation =
                brain.interpret(options.copy(rules = "personal preference"), "Are we hooked up?")
            assertEquals(listOf(LocalAction.STATUS), interpretation.actions)
            val first = chats.single()
            assertTrue(first.contains("Are we hooked up?"))
            assertFalse(first.contains("personal preference"))
            assertFalse(first.contains("\"images\""))
            val req = Request(options, Mode.CHAT, "test", emptySet(), null, emptyList())
            assertEquals("OK", brain.plan(req).answer)
            brain.plan(
                req.copy(
                    mode = Mode.GUIDE,
                    frame = Frame("app", byteArrayOf(1, 2, 3), intArrayOf(1)),
                )
            )
            assertFalse(chats[1].contains("\"images\""))
            assertEquals(
                "AQID",
                JsonParser.parseString(chats.last())
                    .asJsonObject
                    .getAsJsonArray("messages")[1]
                    .asJsonObject
                    .getAsJsonArray("images")[0]
                    .asString,
            )
            val act =
                req.copy(
                    mode = Mode.ACT,
                    keys = setOf("enter"),
                    frame = Frame("app", byteArrayOf(1), intArrayOf(1)),
                    canMove = true,
                )
            val result = brain.plan(act)
            assertEquals(Step("tap", 250, 300, control = "Search"), result.step)
            assertTrue(chats.last().contains("\"move\""))
            assertTrue(chats.last().contains("\"irreversible\""))
            model = """{"remote_host":"example.invalid","model_info":{"name":"test"}}"""
            check(runCatching { brain.connect(options) }.exceptionOrNull() is Notice)
            status = 307
            check(runCatching { brain.connect(options) }.exceptionOrNull() is Notice)
            assertEquals(4, chats.size)
        } finally {
            server.stop(0)
        }
    }
}
