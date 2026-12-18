package skyfall

import java.io.File
import java.util.Base64
import kotlinx.coroutines.*

// Fixed, local System.Speech programs. No prompts or replies are interpolated into a shell command.
internal class Voice(
    private val scope: CoroutineScope,
    private val status: (String) -> Unit,
    private val onListening: (Boolean) -> Unit,
) {
    var listening = false
        private set(value) {
            field = value
            onListening(value)
        }

    private var running: Process? = null
    private var job: Job? = null
    private val powershell =
        File(System.getenv("SystemRoot"), "System32/WindowsPowerShell/v1.0/powershell.exe")

    fun stop() {
        listening = false
        job?.cancel()
        running?.destroyForcibly()
        running = null
    }

    fun listen(onResult: (String) -> Unit) {
        stop()
        listening = true
        status("Listening on device…")
        run(
            """
            [Console]::OutputEncoding = [Text.Encoding]::UTF8
            ${'$'}r = New-Object System.Speech.Recognition.SpeechRecognitionEngine
            ${'$'}r.LoadGrammar((New-Object System.Speech.Recognition.DictationGrammar))
            ${'$'}r.SetInputToDefaultAudioDevice()
            ${'$'}answer = ${'$'}r.Recognize([TimeSpan]::FromSeconds(10))
            if (${'$'}answer -and ${'$'}answer.Confidence -gt 0.45) { [Console]::WriteLine(${'$'}answer.Text) }
            ${'$'}r.Dispose()
        """
                .trimIndent(),
            null,
            onResult,
        )
    }

    fun read(text: String) {
        stop()
        run(
            """
            ${'$'}v = New-Object System.Speech.Synthesis.SpeechSynthesizer
            ${'$'}text = [Text.Encoding]::UTF8.GetString([Convert]::FromBase64String([Console]::ReadLine()))
            ${'$'}v.Speak(${'$'}text)
            ${'$'}v.Dispose()
        """
                .trimIndent(),
            text,
            null,
        )
    }

    private fun run(script: String, input: String?, answer: ((String) -> Unit)?) {
        job =
            scope.launch {
                try {
                    val process =
                        ProcessBuilder(
                                powershell.absolutePath,
                                "-NoProfile",
                                "-NonInteractive",
                                "-WindowStyle",
                                "Hidden",
                                "-Command",
                                "\$ErrorActionPreference='Stop'; Add-Type -AssemblyName System.Speech;\n" +
                                    script,
                            )
                            .redirectError(ProcessBuilder.Redirect.DISCARD)
                            .start()
                    running = process
                    val output =
                        withContext(Dispatchers.IO) {
                            process.outputStream.bufferedWriter().use {
                                if (input != null)
                                    it.write(
                                        Base64.getEncoder().encodeToString(input.toByteArray()) +
                                            "\n"
                                    )
                            }
                            val line =
                                process.inputStream
                                    .bufferedReader()
                                    .use { it.readLine() }
                                    .orEmpty()
                                    .trim()
                                    .trimStart('\uFEFF')
                            check(process.waitFor() == 0)
                            line
                        }
                    if (answer != null) {
                        listening = false
                        if (output.isBlank()) status("No speech detected.") else answer(output)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    ensureActive()
                    listening = false
                    if (answer != null)
                        status("Check the installed Windows speech language and microphone.")
                }
            }
    }
}
