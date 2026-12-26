package skyfall

import com.google.gson.JsonObject
import com.google.gson.JsonParser

interface PhoneRunner {
    suspend fun check(engine: Engine)

    suspend fun plan(engine: Engine, prompt: String): String
}

/** A fixed CLI invocation. Prompt data is never interpreted by a shell. */
data class AgentCommand(val args: List<String>, val input: String? = null) {
    companion object {
        fun plan(engine: Engine, prompt: String): AgentCommand {
            require(prompt.isNotBlank() && prompt.length <= 30000 && '\u0000' !in prompt)
            return when (engine) {
                Engine.CODEX ->
                    AgentCommand(
                        listOf(
                            "codex",
                            "exec",
                            "--sandbox",
                            "read-only",
                            "--disable",
                            "shell_tool",
                            "--disable",
                            "unified_exec",
                            "--ignore-user-config",
                            "--ephemeral",
                            "--skip-git-repo-check",
                            "--json",
                            "-",
                        ),
                        prompt,
                    )
                Engine.OPENCODE ->
                    AgentCommand(
                        listOf(
                            """OPENCODE_CONFIG_CONTENT={"permission":{"*":"deny"}}""",
                            "opencode",
                            "run",
                            "--format",
                            "json",
                            "--standalone",
                            "--",
                            prompt,
                        )
                    )
                Engine.ANTIGRAVITY ->
                    AgentCommand(
                        listOf(
                            "agy",
                            "-p",
                            prompt,
                            "--disable-slash-commands",
                            "--output-format",
                            "stream-json",
                        )
                    )
                Engine.GROK ->
                    AgentCommand(
                        listOf(
                            "grok",
                            "-p",
                            prompt,
                            "--output-format",
                            "streaming-messages-json",
                            "--tools",
                            "use_tool",
                            "--disable-web-search",
                            "--no-plan",
                            "--no-subagents",
                        )
                    )
                else -> error("No CLI")
            }
        }

        // Ignore tool calls, echoed user messages, progress and terminal diagnostics.
        fun reply(engine: Engine, output: String): String {
            var last: String? = null
            for (line in output.lineSequence()) {
                if (!line.trimStart().startsWith('{')) continue
                val event =
                    try {
                        JsonParser.parseString(line).asJsonObject
                    } catch (_: RuntimeException) {
                        continue
                    }
                when (engine) {
                    Engine.CODEX ->
                        if (event.string("type") == "item.completed") {
                            val item = event.obj("item")
                            if (item?.string("type") == "agent_message") last = item.string("text")
                        }
                    Engine.OPENCODE ->
                        if (event.string("type") == "text") {
                            val part = event.obj("part")
                            if (part?.string("type") == "text") last = part.string("text")
                        }
                    Engine.ANTIGRAVITY ->
                        if (event.string("event") == "result") {
                            val result = event.obj("result")
                            last =
                                if (result?.string("status") == "SUCCESS") result.string("response")
                                else null
                        }
                    Engine.GROK ->
                        if (event.string("type") == "result") {
                            last =
                                if (
                                    event.string("subtype") == "success" &&
                                        event.get("is_error")?.toString() != "true"
                                )
                                    event.string("result")
                                else null
                        }
                    else -> error("No CLI")
                }
            }
            val reply = last?.trim().orEmpty()
            if (reply.isEmpty() || reply.length > 12000)
                throw Notice(
                    "No usable answer from ${engine.title}. Check sign-in and plan limits."
                )
            return Regex("""(?is)^```(?:json)?\s*(.*?)\s*```$""")
                .matchEntire(reply)
                ?.groupValues
                ?.get(1) ?: reply
        }

        private fun JsonObject.obj(key: String) = get(key)?.takeIf { it.isJsonObject }?.asJsonObject

        private fun JsonObject.string(key: String) =
            get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
    }
}
