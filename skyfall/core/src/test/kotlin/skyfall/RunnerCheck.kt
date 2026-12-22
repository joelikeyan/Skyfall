package skyfall

import kotlinx.coroutines.runBlocking

// Optional integration check on a Linux host with Node. No external accounts or credentials.
object RunnerCheck {
    @JvmStatic
    fun main(args: Array<String>) = runBlocking {
        val process =
            ProcessBuilder("node", "../phone/check-runner.mjs")
                .redirectError(ProcessBuilder.Redirect.INHERIT)
                .start()
        try {
            val (port, key) = process.inputStream.bufferedReader().readLine().split(" ")
            val runner = LoopbackRunner(port.toInt()) { key }
            val wrong = LoopbackRunner(port.toInt()) { "A".repeat(43) }
            check(runCatching { wrong.check(Engine.CODEX) }.exceptionOrNull() is Notice)
            check(
                runCatching { runner.plan(Engine.CODEX, key) }
                    .exceptionOrNull()
                    ?.message
                    ?.contains("pairing screen") == true
            )
            for (engine in Engine.entries.filter { it.cli != null }) {
                val brain = PhoneBrain(runner)
                val settings = Options(engine = engine)
                check(brain.connect(settings))
                val screen =
                    Frame(
                        "test",
                        byteArrayOf(),
                        intArrayOf(1),
                        listOf(Control("Search", Mark("box", 10, 30, 40, 60), tap = true)),
                    )
                val answer =
                    brain.plan(
                        Request(
                            settings,
                            Mode.ACT,
                            "Find Search",
                            setOf("back"),
                            screen,
                            emptyList(),
                        )
                    )
                check(answer.step?.node == 1 && answer.step?.control == "Search")
                println("${engine.title} fixture passed")
            }
        } finally {
            process.outputStream.close()
            if (!process.waitFor(5, java.util.concurrent.TimeUnit.SECONDS))
                process.destroyForcibly()
        }
    }
}
