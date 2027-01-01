package skyfall

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.IOException
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URI
import java.util.Base64
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

interface Brain {
    suspend fun connect(options: Options): Boolean

    suspend fun interpret(options: Options, task: String): LocalPlan

    suspend fun plan(request: Request): Plan
}

class Notice(override val message: String) : Exception(message)

// Skyfall never fetches weights. A phone can reach this same loopback address via adb reverse.
class Ollama(private val port: Int = 11434) : Brain {
    private val gson = Gson()

    override suspend fun connect(options: Options): Boolean {
        options.validate()
        val data = post(options, "show", mapOf("model" to options.model))
        if (
            data.has("remote_host") ||
                data.has("remote_model") ||
                data.getAsJsonObject("model_info")?.size() == null ||
                data.getAsJsonObject("model_info").size() == 0
        )
            throw Notice("Select a downloaded local model.")
        return data.getAsJsonArray("capabilities")?.any { it.asString == "vision" } == true
    }

    override suspend fun interpret(options: Options, task: String): LocalPlan =
        withContext(Dispatchers.Default) {
            options.validate()
            val user =
                JsonObject().apply {
                    addProperty("role", "user")
                    addProperty("content", task)
                }
            chat(
                options,
                user,
                Protocol.localInstructions,
                Protocol.localSchema(),
                Protocol::parseLocal,
            )
        }

    override suspend fun plan(request: Request): Plan =
        withContext(Dispatchers.Default) {
            request.options.validate()
            require((request.mode == Mode.CHAT) == (request.frame == null))
            val user =
                JsonObject().apply {
                    addProperty("role", "user")
                    val history = request.completed.joinToString("\n") { it.preview() }
                    addProperty(
                        "content",
                        if (history.isEmpty()) request.task
                        else
                            "Task: ${request.task}\nInputs already issued (verify in the new image):\n$history",
                    )
                    request.frame?.let {
                        add(
                            "images",
                            gson.toJsonTree(listOf(Base64.getEncoder().encodeToString(it.jpeg))),
                        )
                    }
                }
            chat(request.options, user, Protocol.instructions(request), Protocol.schema(request)) {
                Protocol.parse(it, request.mode, request.keys, request.canMove)
            }
        }

    private suspend fun <T> chat(
        options: Options,
        user: JsonObject,
        instructions: String,
        schema: Map<String, Any>,
        parse: (String) -> T,
    ): T {
        val data =
            post(
                options,
                "chat",
                mapOf(
                    "model" to options.model,
                    "stream" to false,
                    "format" to schema,
                    "messages" to
                        listOf(mapOf("role" to "system", "content" to instructions), user),
                    "options" to mapOf("temperature" to 0, "num_predict" to 768),
                ),
            )
        return try {
            parse(data["message"].asJsonObject["content"].asString)
        } catch (_: RuntimeException) {
            throw Notice("The model returned an invalid plan. Nothing was run.")
        }
    }

    suspend fun reply(options: Options, past: List<Exchange>, prompt: String, progress: (String) -> Unit): String {
        val data = Dialogue.payload(options, past, prompt)
        connect(options) // Reject remote aliases before sending any user content.
        return post(options, "chat", data, progress).get("answer").asString
    }

    private suspend fun post(options: Options, path: String, body: Any, stream: ((String) -> Unit)? = null): JsonObject =
        withContext(Dispatchers.IO) {
            val host = if (options.windowsOllama) "172.18.112.1" else "127.0.0.1"
            val http =
                URI("http://$host:$port/api/$path").toURL().openConnection(Proxy.NO_PROXY)
                    as HttpURLConnection
            http.apply {
                instanceFollowRedirects = false
                connectTimeout = 4000
                readTimeout = if (path == "show") 12000 else 120000
                requestMethod = "POST"
                doOutput = true
                useCaches = false
                setRequestProperty("Content-Type", "application/json")
            }
            suspendCancellableCoroutine { cont ->
                cont.invokeOnCancellation {
                    Dispatchers.IO.dispatch(cont.context) { http.disconnect() }
                }
                try {
                    val bytes = gson.toJson(body).toByteArray()
                    if (!cont.isActive) return@suspendCancellableCoroutine
                    http.setFixedLengthStreamingMode(bytes.size)
                    http.outputStream.use { if (cont.isActive) it.write(bytes) }
                    when (val code = http.responseCode) {
                        200 -> Unit
                        404 -> throw Notice("Model missing. Pull the selected model in Ollama.")
                        else -> throw Notice("Local Ollama returned HTTP $code.")
                    }
                    if (stream != null) {
                        val result = http.inputStream.bufferedReader().use { input ->
                            Dialogue.read(input) { if (cont.isActive) stream(it) }
                        }
                        cont.resume(result)
                        return@suspendCancellableCoroutine
                    }
                    val response =
                        http.inputStream.bufferedReader().use { input ->
                            val buf = CharArray(4096)
                            buildString {
                                while (true) {
                                    val n = input.read(buf)
                                    if (n < 0) break
                                    if (length + n > 2_000_000)
                                        throw Notice("Model response too large.")
                                    append(buf, 0, n)
                                }
                            }
                        }
                    cont.resume(JsonParser.parseString(response).asJsonObject)
                } catch (_: IOException) {
                    cont.resumeWithException(
                        Notice(if (options.windowsOllama) "Cannot reach Windows Ollama at 172.18.112.1:11434. Check your WSA connection."
                               else "Cannot reach local Ollama at 127.0.0.1:11434. Check the server.")
                    )
                } catch (e: Exception) {
                    cont.resumeWithException(e)
                } finally {
                    http.disconnect()
                }
            }
        }
}
