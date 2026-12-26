package skyfall

import java.io.InputStream
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.ReceiveChannel

internal data class Exit(val status: Int, val output: String)

/** Drain both pipes while the caller can still stop a running agent. Never log CLI output. */
internal object GuestProcess {
    suspend fun run(
        command: ProcessBuilder,
        seconds: Int,
        input: String? = null,
        codes: ReceiveChannel<String>? = null,
        progress: ((String) -> Unit)? = null,
    ): Exit =
        withContext(Dispatchers.IO) {
            withTimeoutOrNull(seconds * 1000L) {
                coroutineScope {
                    val process = command.redirectErrorStream(progress != null).start()
                    try {
                        val output = async { process.inputStream.readOutput(progress) }
                        val errors = launch {
                            process.errorStream.use { stream ->
                                val buffer = ByteArray(8192)
                                while (stream.read(buffer) != -1) ensureActive()
                            }
                        }
                        val writer = launch {
                            process.outputStream.use { stream ->
                                if (input != null) stream.write(input.toByteArray())
                                // Some device flows cancel on EOF while waiting for browser
                                // approval.
                                if (progress != null && codes == null) awaitCancellation()
                                if (codes != null) {
                                    val code = codes.receive()
                                    stream.write((code + "\n").toByteArray())
                                    stream.flush()
                                }
                            }
                        }
                        while (process.isAlive) delay(100)
                        if (progress != null || codes != null) writer.cancel() else writer.join()
                        errors.join()
                        Exit(process.exitValue(), output.await())
                    } finally {
                        // PRoot's --kill-on-exit cleans up its guest processes on SIGTERM.
                        if (process.isAlive) {
                            process.destroy()
                            if (!process.waitFor(1200, TimeUnit.MILLISECONDS))
                                process.destroyForcibly()
                        }
                        runCatching { process.inputStream.close() }
                        runCatching { process.errorStream.close() }
                        runCatching { process.outputStream.close() }
                    }
                }
            } ?: throw Notice("The command timed out. Check the connection and try again.")
        }

    private fun InputStream.readOutput(progress: ((String) -> Unit)?): String {
        val output = StringBuilder()
        val buffer = CharArray(4096)
        bufferedReader().use { stream ->
            while (true) {
                val count = stream.read(buffer)
                if (count < 0) break
                output.append(buffer, 0, count)
                if (output.length > 2_000_000) throw Notice("The CLI produced too much output.")
                if (progress != null) progress(output.takeLast(32768).toString())
            }
        }
        return output.toString()
    }
}
