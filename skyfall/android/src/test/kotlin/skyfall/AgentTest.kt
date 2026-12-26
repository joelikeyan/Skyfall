package skyfall

import java.nio.file.Files
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import org.junit.Test

class AgentTest {
    @Test
    fun signInWaitsForCompleteTrustedLinksAndCodes() {
        val link = "https://auth.openai.com/codex/device"
        val prefix = "Log in\n\u001b[34m$link\u001b[0m\nYour one-time code\n   "
        val prompt = prefix + "ABCD-12345\n"
        for (n in 0 until prompt.length) check(
            AgentLogin.page(Engine.CODEX, prompt.take(n)) == null
        )
        check(AgentLogin.page(Engine.CODEX, prompt) == LoginPage(link, "ABCD-12345"))
        for (bad in
            listOf(
                "http://auth.openai.com/codex/device",
                "https://auth.openai.com@elsewhere.example/codex/device",
                "https://auth.openai.com.fake/codex/device",
                "https://auth.openai.com:444/codex/device",
            )) {
            check(AgentLogin.page(Engine.CODEX, prompt.replace(link, bad)) == null)
        }
        val oc = "https://opencode.ai/device"
        check(
            AgentLogin.page(
                Engine.OPENCODE,
                "Authorization started\nEnter code: QwER-5678\n$oc\n",
            ) == LoginPage(oc, "QwER-5678")
        )
        val grok = "https://accounts.x.ai/oauth2/device?user_code=ABCD-4567"
        check(
            AgentLogin.page(Engine.GROK, "$grok\nCode: ABCD-4567\n") == LoginPage(grok, "ABCD-4567")
        )
        val google = "https://accounts.google.com/o/oauth2/auth?client_id=test&state=fixture"
        check(AgentLogin.page(Engine.ANTIGRAVITY, google) == null)
        check(AgentLogin.page(Engine.ANTIGRAVITY, "$google\r\n") == LoginPage(google, null))
        check(AgentLogin.page(Engine.CODEX, "$google\nABCD-4567\n") == null)
    }

    @Test
    fun cleanupCannotFollowGuestLinks() {
        val tmp = Files.createTempDirectory("skyfall")
        val other = Files.createDirectory(tmp.resolve("other-agent"))
        val guest = Files.createDirectory(tmp.resolve("guest"))
        Files.createSymbolicLink(guest.resolve("link"), other)
        Alpine.discard(guest.toFile())
        check(Files.exists(other))
        Alpine.discard(tmp.toFile())
    }

    @Test
    fun processAcceptsStdinAndDrainsSeparateDiagnostics() = runBlocking {
        org.junit.Assume.assumeTrue(java.io.File("/bin/sh").exists())
        val command = ProcessBuilder("sh", "-c", "head -c 200000 /dev/zero >&2; cat")
        val text = "literal \$(echo example) 🪐"
        check(GuestProcess.run(command, 10, text) == Exit(0, text))
        check(GuestProcess.run(ProcessBuilder("sh", "-c", "exit 42"), 5).status == 42)
        val large =
            runCatching {
                    GuestProcess.run(ProcessBuilder("head", "-c", "2010000", "/dev/zero"), 10)
                }
                .exceptionOrNull()
        check(large is Notice)
    }

    @Test
    fun deviceFlowUsesLiveProcessAndStopsOnCancellation() = runBlocking {
        org.junit.Assume.assumeTrue(java.io.File("/bin/sh").exists())
        check(
            GuestProcess.run(ProcessBuilder("sh", "-c", "echo waiting; exit 0"), 5, progress = {})
                .status == 0
        )
        val codes = Channel<String>(1)
        val login =
            GuestProcess.run(
                ProcessBuilder("sh", "-c", "echo ready >&2; head -c 5"),
                10,
                codes = codes,
                progress = { if ("ready" in it) codes.trySend("1234") },
            )
        check(login.status == 0 && login.output.endsWith("1234\n"))
        val stopped = withTimeoutOrNull(300) { GuestProcess.run(ProcessBuilder("sleep", "30"), 35) }
        check(stopped == null)
    }
}
