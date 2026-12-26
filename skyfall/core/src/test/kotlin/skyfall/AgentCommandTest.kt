package skyfall

import org.junit.Test

class AgentCommandTest {
    @Test
    fun promptIsOneLiteralArgumentOrStdin() {
        val prompt = "-n '\$(echo example)'\n🌠"
        for (engine in Engine.entries.filter { it.cli != null }) {
            val cmd = AgentCommand.plan(engine, prompt)
            check("sh" !in cmd.args && "bash" !in cmd.args)
            if (engine == Engine.CODEX) check(cmd.input == prompt && prompt !in cmd.args)
            else check(cmd.input == null && cmd.args.count { it == prompt } == 1)
            if (engine == Engine.OPENCODE)
                check("--standalone" in cmd.args && cmd.args.takeLast(2) == listOf("--", prompt))
        }
    }

    @Test
    fun acceptsOnlyFinalAssistantTextForEachProtocol() {
        val messages =
            mapOf(
                Engine.CODEX to
                    """{"type":"item.completed","item":{"type":"agent_message","text":"hello"}}""",
                Engine.OPENCODE to """{"type":"text","part":{"type":"text","text":"hello"}}""",
                Engine.GROK to
                    """{"type":"result","subtype":"success","is_error":false,"result":"hello"}""",
                Engine.ANTIGRAVITY to
                    """{"event":"result","result":{"status":"SUCCESS","response":"hello"}}""",
            )
        val noise =
            """{"type":"item.completed","item":{"type":"command_execution","text":"bad"}}
            {"type":"user","text":"bad"}
            {"type":"text","part":{"type":"tool","text":"bad"}}
            {"event":"step_update","result":{"response":"bad"}}
        """
        for ((engine, message) in messages) {
            check(AgentCommand.reply(engine, "$noise\n$message\n$noise") == "hello")
            check(runCatching { AgentCommand.reply(engine, noise) }.exceptionOrNull() is Notice)
            val giant = message.replace("hello", "x".repeat(12001))
            check(runCatching { AgentCommand.reply(engine, giant) }.exceptionOrNull() is Notice)
        }
    }
}
