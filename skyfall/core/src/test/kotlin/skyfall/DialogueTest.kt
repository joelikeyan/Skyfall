package skyfall

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import kotlinx.coroutines.runBlocking
import org.junit.Test

class DialogueTest {
    private val options = Options(model = Draft.MODEL)
    private val done = """{"message":{"content":"lake"},"done":true}"""
    private val chunk = """{"message":{"content":"Blue "},"done":false}"""

    @Test fun textOnlyDrafts() {
        val value = "A note from Skyfall\r\nLook at the sky ☄️"
        check(Draft.decode(value.toByteArray()) == value)
        check(Draft.decode(("\uFEFF"+value).toByteArray()) == value)
        check(!Draft.valid(" ") && !Draft.valid(null))
        check(Draft.valid("a".repeat(6000)) && !Draft.valid("b".repeat(6001)))
        check(!Draft.valid("X\u0000Y"))
        check(runCatching { Draft.decode(byteArrayOf(-1,0)) }.isFailure)
        check(runCatching { Draft.decode(ByteArray(24004)) }.isFailure)
    }

    @Test fun streamedText() {
        val seen = mutableListOf<String>()
        val out = Dialogue.read((chunk+"\r\n\n"+done).reader()) { seen.add(it) }
        check(seen.first() == "Blue ")
        check(out["answer"].asString == "Blue lake")
    }

    @Test fun noPartialSuccess() {
        for (value in listOf(
            chunk, """{"error":"miss"}""", """{"done":true}""", "not data",
            """{"message":{"content":"truncated"},"done":true,"done_reason":"length"}""",
            "x".repeat(65537)
        )) check(runCatching { Dialogue.read(value.reader()) {} }.isFailure)
    }

    @Test fun onlyRecentCompletePairs() {
        val turns = (1..15).map { Exchange("q"+it,"a"+it) }
        val data = Dialogue.payload(options,turns,"hello")
        val turnsSent = data["messages"] as List<*>
        check(turnsSent.size == 18)
        check((turnsSent[1] as Map<*,*>)["content"] == "q8")
        check((turnsSent[16] as Map<*,*>)["content"] == "a15")
        check((turnsSent[17] as Map<*,*>)["content"] == "hello")
        check(data["stream"] == true && data["think"] == false)
        check("tools" !in data && "images" !in data)
        check(runCatching { Dialogue.payload(options.copy(model="qwen:cloud"),turns,"go") }.isFailure)
        check(runCatching { Dialogue.payload(options.copy(engine=Engine.OPENCODE),turns,"go") }.isFailure)
    }

    @Test fun localServerReceivesDraftOnlyAfterModelCheck() = runBlocking {
        val stub = HttpServer.create(InetSocketAddress("127.0.0.1",0),0)
        val requests = mutableListOf<String>()
        var local = false
        stub.createContext("/api") { exchange ->
            val show = exchange.requestURI.path == "/api/show"
            val data = exchange.requestBody.bufferedReader().use { it.readText() }
            requests.add(data)
            val output = when {
                !show -> chunk+"\n"+done+"\n"
                local -> """{"model_info":{"general.architecture":"qwen3"},"capabilities":["completion"]}"""
                else -> """{"remote_model":"qwen","model_info":{"general.architecture":"qwen3"}}"""
            }.toByteArray()
            exchange.sendResponseHeaders(200,output.size.toLong())
            exchange.responseBody.use { it.write(output) }
        }
        stub.start()
        try {
            val client = Ollama(stub.address.port)
            check(runCatching { client.reply(options,emptyList(),"Draft-A"){} }.isFailure)
            check(requests.size==1 && !requests.first().contains("Draft-A"))
            local=true
            check(client.reply(options, emptyList(),"Draft-B"){} == "Blue lake")
            check(requests.size==3 && !requests[1].contains("Draft-B") && requests[2].contains("Draft-B"))
        } finally { stub.stop(0) }
    }
}
