package skyfall

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.Reader
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets

/** Drafts carry text only. Neither settings nor actions can cross this boundary. */
object Draft {
    const val LIMIT = 6000
    const val BYTE_LIMIT = 24003
    const val MODEL = "skyfall-qwen3vl-iq4:latest"

    @JvmStatic
    fun valid(value: String?) = !value.isNullOrBlank() && value.length <= LIMIT &&
        value.none { it.isISOControl() && it !in "\t\r\n" }

    fun decode(bytes: ByteArray): String {
        require(bytes.size <= BYTE_LIMIT)
        val decoded = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes))
            .toString().removePrefix("\uFEFF")
        require(valid(decoded))
        return decoded
    }
}

data class Exchange(val question: String, val answer: String)

internal object Dialogue {
    fun payload(options: Options, past: List<Exchange>, prompt: String): Map<String, Any> {
        options.validate()
        require(options.engine == Engine.OLLAMA && Draft.valid(prompt))
        val instruction = "You are Skyfall, a local text assistant. Reply naturally and help with code. " +
            "No device, screen, file or shell tools are available. Never claim to have taken action. " +
            "Ask before assuming facts. Keep answers clear and concise."
        val messages = mutableListOf(
            mapOf("role" to "system", "content" to instruction +
                if (options.rules.isBlank()) "" else "\nUser preferences: " + options.rules)
        )
        var remaining = 10000
        for (pair in past.takeLast(8).asReversed()) {
            remaining -= pair.question.length + pair.answer.length
            if (remaining < 0) break
            messages.add(1, mapOf("role" to "assistant", "content" to pair.answer))
            messages.add(1, mapOf("role" to "user", "content" to pair.question))
        }
        messages.add(mapOf("role" to "user", "content" to prompt))
        return mutableMapOf<String, Any>(
            "model" to options.model, "messages" to messages, "stream" to true,
            "keep_alive" to "15m",
            "options" to mapOf("num_ctx" to 8192, "num_predict" to 2048, "temperature" to 0.24)
        ).apply { if ("qwen3" in options.model.lowercase()) put("think", false) }
    }

    /** Bound both partial and completed frames, including a server that never terminates a line. */
    fun read(source: Reader, progress: (String) -> Unit): JsonObject {
        val reply = StringBuilder()
        val line = StringBuilder()
        val buffer = CharArray(4096)
        var count = 0
        var last = 0L
        while (true) {
            val n = source.read(buffer)
            if (n < 0 && line.isEmpty()) break
            count += maxOf(n, 0)
            if (count > 2_000_000) throw Notice("The reply exceeded the session limit.")
            for (i in 0 until maxOf(n, 1)) {
                val c = if (n < 0) '\n' else buffer[i]
                if (c != '\n') {
                    if (line.length >= 65536) throw Notice("Ollama sent an oversized reply chunk.")
                    line.append(c)
                    continue
                }
                val raw = line.toString().trim()
                line.setLength(0)
                if (raw.isEmpty()) continue
                val event = JsonParser.parseString(raw).asJsonObject
                if (event.has("error")) throw Notice("Ollama could not finish that request.")
                val chunk = event.getAsJsonObject("message")?.get("content")?.asString.orEmpty()
                if (reply.length + chunk.length > 24000) throw Notice("Ask for a shorter reply.")
                reply.append(chunk)
                val now = System.nanoTime()
                if (reply.isNotEmpty() && (last == 0L || now - last > 65_000_000L)) {
                    progress(reply.toString())
                    last = now
                }
                if (event["done"]?.asBoolean == true) {
                    if (reply.isBlank()) throw Notice("Ollama sent an empty reply.")
                    if (event["done_reason"]?.asString == "length") throw Notice("Reply incomplete. Try a shorter request.")
                    return JsonObject().apply { addProperty("answer", reply.toString().trim()) }
                }
            }
            if (n < 0) break
        }
        throw Notice("Ollama disconnected before the answer was complete.")
    }
}
