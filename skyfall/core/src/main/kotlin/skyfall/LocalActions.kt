package skyfall

import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

// Only these readouts and ink can be selected by the text-only model pass.
enum class LocalAction {
    TIME,
    DATE,
    STATUS,
    HELP,
    DEMO,
    CLEAR,
    STOP,
}

data class LocalPlan(
    val actions: List<LocalAction> = emptyList(),
    val marks: List<Mark> = emptyList(),
    val forward: Boolean = false,
) {
    init {
        require(actions.size <= 4 && actions.distinct().size == actions.size)
        require(marks.size <= 6)
        require(forward || actions.isNotEmpty() || marks.isNotEmpty())
        if (forward) require(marks.isEmpty())
        if (actions.any { it in setOf(LocalAction.DEMO, LocalAction.CLEAR, LocalAction.STOP) }) {
            require(!forward && marks.isEmpty() && actions.size == 1)
        }
    }

    fun result(state: ViewState, options: Options, now: ZonedDateTime): Plan {
        val lines =
            actions.map { action ->
                when (action) {
                    LocalAction.TIME -> now.format(DateTimeFormatter.ofPattern("h:mm a z"))
                    LocalAction.DATE ->
                        now.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL))
                    LocalAction.STATUS -> {
                        val link = if (state.connected) "Connected" else "Offline"
                        "$link · ${options.displayName} · ${state.mode.title} mode"
                    }
                    LocalAction.HELP ->
                        "Local actions · Try “What time is it?”, “Are you connected?”, " +
                            "“Show the ink demo”, “Draw a box in the center”, “Clear the ink” or “Stop”. " +
                            "In Act, “Scroll down” runs immediately."
                    LocalAction.DEMO -> "Offline ink · Touch passes through"
                    LocalAction.CLEAR -> ""
                    LocalAction.STOP -> "Stopped"
                }
            }
        val ink = if (LocalAction.DEMO in actions) demo else marks
        return Plan(
            if (lines.isEmpty()) "Ink · Touch passes through" else lines.joinToString("\n"),
            ink,
        )
    }
}

// Connection, mode changes and direct device input require a standalone user request.
// They are deliberately absent from the model's local-action schema.
internal sealed interface Command {
    data class Local(val plan: LocalPlan) : Command

    data class ClockFollowUp(val task: String) : Command

    data class Link(val connect: Boolean) : Command

    data class Select(val mode: Mode) : Command

    data class Input(val step: Step) : Command

    // An activation needs the screen to tell a harmless click from a final commit.
    data object Activate : Command

    data class Clarify(val message: String) : Command
}

internal object LocalActions {
    private val spaces = Regex("\\s+")
    private val prefix =
        Regex(
            """^(?:(?:hey |ok |okay )?skyfall[,! ]+|(?:could|can|would|will) you (?:just )?|please[, ]+|i(?:'d like| want| need) you to ){1,5}""",
            RegexOption.IGNORE_CASE,
        )
    private val suffix =
        Regex(
            """(?:,? (?:please|thanks|thank you|for me|(?<!right )now))?[.!?]*$""",
            RegexOption.IGNORE_CASE,
        )
    private val join = Regex("""\s+(?:and then|and|then|also)\s+|\s*;\s*""")
    private val control =
        Regex("""(?:switch to|use|enter|set (?:the )?mode to) (text|chat|guide|act)(?: mode)?""")
    private val ink =
        Regex(
            """(?:draw|add|put|show|place|make) (?:me )?(?:an? )?(box|rectangle|arrow|underline)(?: (.+))?"""
        )
    private val tap = Regex("""(?:click|tap)(?: on)? (.+)""")
    private val move =
        Regex("""(?:move|position) (?:the |my )?(?:mouse|cursor|pointer|mouse pointer) (.+)""")
    private val scroll = Regex("""scroll(?: the (?:page|screen))? (up|down)(?: (?:at|in) (.+))?""")
    private val key = Regex("""(?:press|hit) (?:the )?(.+?)(?: key)?""")
    private val type =
        Regex(
            """(?:type|enter|insert) (?:the (?:text|words) )?["“]([^"”]+)["”]""",
            RegexOption.IGNORE_CASE,
        )
    private val dictation = Regex("""type the (?:words|text) ([^"“”]+)""", RegexOption.IGNORE_CASE)
    private val arrowPath = Regex("""from (.+?) to (.+)""")
    private val label =
        Regex(
            """(?:draw|add|put|show|place) (?:a )?(?:label|note)(?: (?:saying|reading))? ["“]([^"”]+)["”](?: (.+))?""",
            RegexOption.IGNORE_CASE,
        )
    private val percent =
        Regex("""(\d{1,3})\s*(?:%|percent)\s*(?:,|by|and)?\s*(\d{1,3})\s*(?:%|percent)""")
    private val locationPrefix =
        Regex("""^(?:(?:pointing )?(?:at|on|in|near|to|around|towards?) |the ){1,5}""")
    private val locationSuffix =
        Regex("""(?: (?:corner|side|of (?:the |my )?screen|of (?:the |my )?display)){1,3}$""")
    private val clockFollowUp =
        Regex("""@ff\s+time\s+(.+)""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))

    private val patterns =
        listOf(
                LocalAction.STOP to
                    """(?:stop|cancel|abort)(?: (?:it|that|everything|(?:the |this |current )?(?:task|action|request)))?(?: right now)?|never ?mind""",
                LocalAction.CLEAR to
                    """(?:clear|erase|remove|hide|dismiss|get rid of) (?:(?:all|the|my|your|that|these|those|skyfall|screen) ){0,5}(?:ink|marks|annotations|drawings|highlights|arrows|boxes|overlay)(?: (?:from|on|off) (?:my |the )?screen)?""",
                LocalAction.DEMO to
                    """(?:(?:show|start|run|test|try|give|draw|display)(?: me)? )?(?:(?:a|the|an|some|your|offline|sample|test) ){0,5}(?:ink(?: demo| test| overlay| example)?|demo ink|demo|sample marks)""",
                LocalAction.STATUS to
                    """(?:check|show|tell)(?: me)? (?:my |the |your |skyfall )?(?:connection |model )?status|(?:what|which) (?:model|mode)(?: (?:are (?:we|you)|am i) (?:in|using|running|connected to)| is (?:selected|active|running))?|(?:are (?:we|you)|am i) (?:connected|online|offline)(?: to (?:ollama|the model))?|(?:what is|what's) (?:my |the |your )?(?:connection |model )?status|status|connection status""",
                LocalAction.TIME to
                    """(?:tell me what time it is|what time is it|(?:what(?:'s| is) |tell me |give me |show me |check )?(?:the )?(?:current |local )?time)(?: (?:here|right now|locally))?""",
                LocalAction.DATE to
                    """(?:what(?:'s| is) |tell me |show me |give me )?(?:the )?(?:what |current |local |today'?s )?(?:date|day(?: of the week)?)(?: is (?:it|today))?(?: today)?""",
                LocalAction.HELP to
                    """help(?: me)?|what can (?:you|skyfall) do(?: offline| locally)?|(?:list|show)(?: me)? (?:the |your |available ){0,3}(?:local )?(?:actions|commands)|how (?:do|can) i use skyfall""",
            )
            .map { (action, pattern) -> action to Regex(pattern) }

    fun normalize(s: String) =
        s.replace('’', '\'')
            .replace(spaces, " ")
            .trim()
            .replaceFirst(prefix, "")
            .replace(suffix, "")
            .trim()

    private fun action(s: String) = patterns.firstOrNull { it.second.matches(s) }?.first

    fun parse(raw: String, keys: Set<String>): Command? {
        if (raw.startsWith("@")) {
            clockFollowUp.matchEntire(raw)?.let {
                return Command.ClockFollowUp(it.groupValues[1].trim())
            }
            val name = raw.lowercase().replace(spaces, " ")
            if (name == "@ff time")
                return Command.Local(LocalPlan(listOf(LocalAction.DATE, LocalAction.TIME)))
            val exact = LocalAction.entries.find { name == "@ff ${it.name.lowercase()}" }
            return Command.Local(LocalPlan(listOf(exact ?: LocalAction.HELP)))
        }
        // Preserve literal casing, spaces and punctuation. Quoted text is data, never a command.
        val request = raw.replaceFirst(prefix, "")
        val literal = request.replace(suffix, "")
        // For speech without quotation marks, the full remainder is literal, even "and send".
        val capture = type.matchEntire(literal) ?: dictation.matchEntire(request)
        if (capture != null) {
            val text = capture.groupValues[1]
            if (!Protocol.validInputText(text))
                return Command.Clarify("Type one visible line of up to 300 characters.")
            return Command.Input(Step("type", value = text))
        }
        label.matchEntire(literal)?.let {
            val caption = it.groupValues[1]
            if (caption.length > 60 || !Protocol.validInputText(caption))
                return Command.Clarify("Keep the label to one line of up to 60 characters.")
            val (x, y) = point(it.groupValues[2].lowercase().ifBlank { "center" }) ?: return null
            return Command.Local(LocalPlan(marks = listOf(Mark("label", x, y, text = caption))))
        }
        val text = normalize(raw).lowercase()
        when (text) {
            "connect",
            "connect to ollama",
            "connect to the model" -> return Command.Link(true)
            "disconnect",
            "disconnect from ollama",
            "disconnect from the model" -> return Command.Link(false)
            "go home",
            "go to the home screen" -> if ("home" in keys) return shortcut("home", keys)
            "show recent apps",
            "show recents" -> if ("recents" in keys) return shortcut("recents", keys)
            "go back",
            "navigate back" -> return shortcut("back", keys)
        }
        control.matchEntire(text)?.let {
            return Command.Select(
                when (it.groupValues[1]) {
                    "guide" -> Mode.GUIDE
                    "act" -> Mode.ACT
                    else -> Mode.CHAT
                }
            )
        }
        key.matchEntire(text)?.let {
            val keyName = it.groupValues[1].replace("control ", "ctrl+").replace("ctrl ", "ctrl+")
            val value =
                when (keyName) {
                    "esc" -> "escape"
                    "return" -> "enter"
                    else -> keyName
                }
            if (
                value in keys ||
                    value in setOf("tab", "enter", "escape", "back", "ctrl+f", "ctrl+a", "ctrl+z")
            )
                return shortcut(value, keys)
        }
        scroll.matchEntire(text)?.let {
            val pos = it.groupValues[2].ifEmpty { "center" }
            return input("scroll", pos, it.groupValues[1])
        }
        move.matchEntire(text)?.let {
            return input("move", it.groupValues[1])
        }
        if (tap.matches(text)) return Command.Activate

        val actions = mutableListOf<LocalAction>()
        val marks = mutableListOf<Mark>()
        for (part in join.split(text, limit = 5)) {
            val clause = normalize(part.trimEnd(','))
            val op = action(clause)
            if (op != null) actions += op
            else {
                val mark = drawing(clause) ?: return null
                marks += mark
            }
        }
        val plan =
            try {
                LocalPlan(actions.distinct(), marks)
            } catch (_: IllegalArgumentException) {
                return Command.Clarify("Ask for the demo, clearing ink or stopping on its own.")
            }
        return Command.Local(plan)
    }

    private fun shortcut(value: String, keys: Set<String>) =
        when {
            value !in keys -> Command.Clarify("That shortcut isn’t available on this device.")
            value == "enter" -> Command.Activate
            else -> Command.Input(Step("key", value = value))
        }

    private fun input(kind: String, where: String, value: String = ""): Command? {
        val point =
            point(where)
                ?: return if ('%' in where || "percent" in where)
                    Command.Clarify("Give two percentages from 0 to 100, horizontal first.")
                else null
        return Command.Input(Step(kind, point.first, point.second, value))
    }

    private fun point(where: String): Pair<Int, Int>? {
        val s =
            where
                .replace(locationPrefix, "")
                .replace(locationSuffix, "")
                .replace('-', ' ')
                .replace("upper", "top")
                .replace("lower", "bottom")
                .replace("middle", "center")
                .replace("centre", "center")
        percent.matchEntire(s)?.let {
            val (x, y) = it.destructured
            return if (x.toInt() <= 100 && y.toInt() <= 100) x.toInt() * 10 to y.toInt() * 10
            else null
        }
        return when (s) {
            "top left" -> 150 to 150
            "top",
            "top center" -> 500 to 150
            "top right" -> 850 to 150
            "left",
            "center left" -> 150 to 500
            "center" -> 500 to 500
            "right",
            "center right" -> 850 to 500
            "bottom left" -> 150 to 850
            "bottom",
            "bottom center" -> 500 to 850
            "bottom right" -> 850 to 850
            else -> null
        }
    }

    private fun drawing(s: String): Mark? {
        val (kind, where) =
            when {
                s.startsWith("point to ") || s.startsWith("point at ") ->
                    "arrow" to s.removePrefix("point ")
                else ->
                    ink.matchEntire(s)?.let { it.groupValues[1] to it.groupValues[2] }
                        ?: return null
            }
        if (kind == "arrow")
            arrowPath.matchEntire(where)?.let {
                val start = point(it.groupValues[1]) ?: return null
                val end = point(it.groupValues[2]) ?: return null
                if (start == end) return null
                return Mark("arrow", start.first, start.second, end.first, end.second)
            }
        val (x, y) = point(where.ifBlank { "center" }) ?: return null
        val left = (x - 110).coerceAtLeast(0)
        val right = (x + 110).coerceAtMost(1000)
        return when (kind) {
            "arrow" ->
                Mark(
                    "arrow",
                    if (x > 500) x - 150 else x + 150,
                    if (y > 500) y - 110 else y + 110,
                    x,
                    y,
                )
            "underline" -> Mark("underline", left, y, right, y)
            else -> Mark("box", left, (y - 75).coerceAtLeast(0), right, (y + 75).coerceAtMost(1000))
        }
    }
}
