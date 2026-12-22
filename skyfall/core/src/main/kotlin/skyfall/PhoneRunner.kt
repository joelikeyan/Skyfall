package skyfall

import com.google.gson.Gson
import com.google.gson.JsonParser
import java.io.IOException
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URI
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.*

interface PhoneRunner {
    suspend fun check(engine: Engine)

    suspend fun plan(engine: Engine, prompt: String): String
}

// Only outbound requests to a paired runner on this device. Neither the pairing key nor
// screenshots are sent. The response must authenticate against this request's nonce.
class LoopbackRunner(private val port: Int = 31947, private val pairingKey: () -> String) :
    PhoneRunner {
    override suspend fun check(engine: Engine) {
        exchange(engine, null)
    }

    override suspend fun plan(engine: Engine, prompt: String) = exchange(engine, prompt)

    companion object {
        fun validPairing(value: String) =
            Regex("[A-Za-z0-9_-]{43}").matches(value) &&
                Base64.getUrlEncoder()
                    .withoutPadding()
                    .encodeToString(Base64.getUrlDecoder().decode(value)) == value
    }

    private suspend fun exchange(engine: Engine, prompt: String?): String =
        withContext(Dispatchers.IO) {
            val cli = requireNotNull(engine.cli)
            val token = pairingKey()
            if (!validPairing(token))
                throw Notice("Enter the phone runner pairing key in Settings.")
            if (prompt?.contains(token) == true)
                throw Notice("Close the pairing screen before using a phone agent.")
            val key = SecretKeySpec(Base64.getUrlDecoder().decode(token), "AES")
            val nonce = ByteArray(12).also { SecureRandom().nextBytes(it) }
            val body =
                Gson()
                    .toJson(
                        mapOf(
                            "cli" to cli,
                            "prompt" to prompt,
                            "time" to System.currentTimeMillis(),
                        )
                    )
            val request =
                Cipher.getInstance("AES/GCM/NoPadding").run {
                    init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, nonce))
                    updateAAD("skyfall-request-v1".toByteArray())
                    nonce + doFinal(body.toByteArray())
                }
            val http =
                URI("http://127.0.0.1:$port/v1/plan").toURL().openConnection(Proxy.NO_PROXY)
                    as HttpURLConnection
            http.apply {
                instanceFollowRedirects = false
                connectTimeout = 3000
                readTimeout = if (prompt == null) 6000 else 125000
                useCaches = false
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/octet-stream")
                setFixedLengthStreamingMode(request.size)
            }
            suspendCancellableCoroutine { cont ->
                cont.invokeOnCancellation {
                    Dispatchers.IO.dispatch(cont.context) { http.disconnect() }
                }
                try {
                    if (!cont.isActive) return@suspendCancellableCoroutine
                    http.outputStream.use { it.write(request) }
                    if (http.responseCode != 200)
                        throw Notice("Check the pairing key and restart the phone runner.")
                    val bytes =
                        http.inputStream.use { input ->
                            val buf = ByteArray(32769)
                            var count = 0
                            while (count < buf.size) {
                                val size = input.read(buf, count, buf.size - count)
                                if (size < 0) break
                                count += size
                            }
                            require(count in 29..32768)
                            buf.copyOf(count)
                        }
                    val json =
                        Cipher.getInstance("AES/GCM/NoPadding").run {
                            init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, bytes, 0, 12))
                            updateAAD("skyfall-response-v1".toByteArray() + nonce)
                            doFinal(bytes, 12, bytes.size - 12).decodeToString()
                        }
                    val response = JsonParser.parseString(json).asJsonObject
                    if (response.has("error"))
                        throw Notice(
                            when (response["error"].asString) {
                                "missing" ->
                                    "Install and sign in to ${engine.title} in the phone terminal."
                                "busy" -> "The phone runner is still busy. Stop the previous task."
                                "timeout" -> "${engine.title} timed out. Check the terminal."
                                else ->
                                    "Check ${engine.title} sign-in and model access in the terminal."
                            }
                        )
                    val result = response["result"].asString
                    if (prompt == null) require(result == "ready:$cli")
                    cont.resume(result)
                } catch (e: Exception) {
                    cont.resumeWithException(
                        when (e) {
                            is Notice -> e
                            is IOException ->
                                Notice("Start the Skyfall runner on this phone and connect again.")
                            is GeneralSecurityException ->
                                Notice("Phone runner authentication failed.")
                            else -> Notice("Invalid phone runner response.")
                        }
                    )
                } finally {
                    http.disconnect()
                }
            }
        }
}
