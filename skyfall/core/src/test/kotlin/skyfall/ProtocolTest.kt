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
        val invalid =
            listOf(
                """{"kind":"tap","x":1001,"y":100}""",
                """{"kind":"tap","x":"100","y":100}""",
                """{"kind":"tap","x":1.2,"y":5}""",
                """{"kind":"tap","x":1,"y":5,"approved":true}""",
                """{"kind":"type","value":"input\n"}""",
                """{"kind":"key","value":"ctrl+r"}""",
                """{"kind":"shell","value":"run"}""",
                """{"kind":"scroll","value":"down"}""",
            )
        invalid.forEach { assertThrows(RuntimeException::class.java) { decode(it) } }
        assertThrows(RuntimeException::class.java) {
            decode("""{"kind":"key","value":"back"}""", Mode.GUIDE)
        }
        assertThrows(RuntimeException::class.java) {
            Protocol.parse("""{"answer":"test"} extra""", Mode.CHAT, emptySet())
        }
        assertEquals(Step("key", value = "back"), decode("""{"kind":"key","value":"back"}""").step)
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
            val reply = if (chat) """{"message":{"content":"{\"answer\":\"OK\"}"}}""" else model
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
            val req = Request(options, Mode.CHAT, "test", emptySet(), null, emptyList())
            assertEquals("OK", brain.plan(req).answer)
            brain.plan(
                req.copy(
                    mode = Mode.GUIDE,
                    frame = Frame("app", byteArrayOf(1, 2, 3), intArrayOf(1)),
                )
            )
            assertFalse(chats.first().contains("\"images\""))
            assertEquals(
                "AQID",
                JsonParser.parseString(chats.last())
                    .asJsonObject
                    .getAsJsonArray("messages")[1]
                    .asJsonObject
                    .getAsJsonArray("images")[0]
                    .asString,
            )
            model = """{"remote_host":"example.invalid","model_info":{"name":"test"}}"""
            check(runCatching { brain.connect(options) }.exceptionOrNull() is Notice)
            status = 307
            check(runCatching { brain.connect(options) }.exceptionOrNull() is Notice)
            assertEquals(2, chats.size)
        } finally {
            server.stop(0)
        }
    }
}
