package skyfall

import java.net.URI

internal data class LoginPage(val url: String, val deviceCode: String?)

/** Only a provider's official HTTPS authorization page may leave Skyfall. */
internal object AgentLogin {
    private val ansi = Regex("""\u001b(?:\[[0-?]*[ -/]*[@-~]|\][^\u0007]*(?:\u0007|\u001b\\))""")
    private val link = Regex("""https://[^\s\u0000-\u001F]+(?=\s)""")
    private val device = Regex("""\b([A-Z0-9]{4,5}-[A-Z0-9]{4,6})\b(?=\s)""")
    private val openCode = Regex("""Enter code:\s*([A-Za-z0-9-]{4,20})(?=\s)""")
    private val codex = Regex("""one-time code[^\n]*\n\s*([A-Z0-9-]{5,16})(?=\s)""")

    fun command(engine: Engine) =
        when (engine) {
            Engine.CODEX -> listOf("codex", "login", "--device-auth")
            Engine.OPENCODE ->
                listOf(
                    "opencode",
                    "auth",
                    "login",
                    "opencode",
                    "--method",
                    "device",
                    "--standalone",
                )
            Engine.GROK -> listOf("grok", "login", "--device-auth")
            Engine.ANTIGRAVITY -> listOf("agy", "login", "--no-browser")
            else -> error("No CLI")
        }

    fun page(engine: Engine, output: String): LoginPage? {
        val plain = ansi.replace(output, "")
        val url =
            link
                .findAll(plain)
                .map { it.value }
                .firstOrNull { value ->
                    val uri =
                        try {
                            URI(value)
                        } catch (_: Exception) {
                            return@firstOrNull false
                        }
                    val host = uri.host ?: return@firstOrNull false
                    if (uri.rawAuthority != host || uri.rawFragment != null)
                        return@firstOrNull false
                    when (engine) {
                        Engine.CODEX -> host == "auth.openai.com" && uri.path == "/codex/device"
                        Engine.OPENCODE ->
                            (host == "opencode.ai" || host.endsWith(".opencode.ai")) &&
                                plain.contains("Authorization started")
                        Engine.ANTIGRAVITY ->
                            host == "accounts.google.com" &&
                                uri.path in setOf("/o/oauth2/auth", "/o/oauth2/v2/auth") &&
                                !uri.query.isNullOrEmpty()
                        Engine.GROK ->
                            host == "accounts.x.ai" && uri.path.startsWith("/oauth2/device")
                        else -> false
                    }
                } ?: return null
        if (engine == Engine.ANTIGRAVITY) return LoginPage(url, null)
        val match =
            when (engine) {
                Engine.OPENCODE -> openCode.find(plain)
                Engine.CODEX -> codex.find(plain) ?: device.find(plain)
                else -> device.find(plain)
            } ?: return null
        return LoginPage(url, match.groupValues[1])
    }
}
