package skyfall

import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SessionTest {
    private class Fixture(scope: CoroutineScope) : Device, Screen, Brain {
        val views = mutableListOf<ViewState>()
        val engine = Session(scope, this, this, Options()) { views += it }
        override val keys = setOf("back", "enter", "tab")
        override var canMove = false
        var armed = 0

        override fun arm() {
            armed++
        }

        val steps = ArrayDeque<Step>()
        var changeWhilePlanning = false
        var hidden = false
        var intervals = 0

        override suspend fun <T> withScreen(action: suspend (Screen) -> T): T {
            check(!hidden)
            hidden = true
            intervals++
            return try {
                action(this)
            } finally {
                hidden = false
            }
        }

        var takes = 0
        var links = 0
        var target = "app"
        val actions = mutableListOf<Step>()
        val tasks = mutableListOf<Request>()
        val tap = Step("tap", 200, 350, impact = Impact.IRREVERSIBLE, control = "Send")
        var repeat = false
        var changed = true

        override suspend fun connect(options: Options): Boolean {
            links++
            return true
        }

        val interpretations = mutableListOf<String>()
        var route = LocalPlan(forward = true)

        override suspend fun interpret(options: Options, task: String): LocalPlan {
            interpretations += task
            return route
        }

        override suspend fun plan(request: Request): Plan {
            tasks += request
            if (changeWhilePlanning) target = "other"
            if (steps.isNotEmpty())
                return Plan("Use the current control.", step = steps.removeFirst())
            return if (request.mode == Mode.ACT && (repeat || actions.isEmpty()))
                Plan("Send", step = tap)
            else Plan("Verified")
        }

        override suspend fun observe(): Frame {
            check(hidden)
            takes++
            return Frame(target, byteArrayOf(1), intArrayOf(if (changed) actions.size else 0))
        }

        override suspend fun perform(action: Step, expectedTarget: String, pace: Pace) {
            check(hidden)
            actions += action
        }

        override fun silence() = Unit

        override fun speak(text: String) = Unit
    }

    private fun TestScope.ready(mode: Mode = Mode.ACT): Fixture {
        val f = Fixture(this)
        f.engine.connect()
        runCurrent()
        f.engine.mode(mode)
        f.engine.submit("My task")
        runCurrent()
        return f
    }

    @Test
    fun offlineAllowlistNeverObservesOrConnects() = runTest {
        val f = Fixture(this)
        f.engine.submit("@ff demo")
        assertEquals(4, f.engine.state.marks.size)
        f.engine.submit("@ff clear")
        assertTrue(f.engine.state.marks.isEmpty())
        f.engine.submit("@ff exec something")
        assertTrue(f.engine.state.message.contains("Local actions"))
        advanceUntilIdle()
        assertEquals(0, f.takes + f.links + f.tasks.size + f.actions.size)
    }

    @Test
    fun modesSeparateTextFromGuidance() = runTest {
        val text = ready(Mode.CHAT)
        val screen = ready(Mode.GUIDE)
        assertNull(text.tasks.single().frame)
        assertEquals(0, text.takes)
        assertEquals(1, screen.takes)
        assertNotNull(screen.tasks.single().frame)
        assertTrue(screen.actions.isEmpty())
    }

    @Test
    fun irreversibleActionRequiresOneTimeApprovalAndChecksBeforeAndAfter() = runTest {
        val f = ready()
        assertEquals(f.tap, f.engine.state.confirm)
        assertTrue(f.actions.isEmpty())
        f.engine.confirm()
        f.engine.confirm()
        advanceUntilIdle()
        assertEquals(listOf(f.tap), f.actions)
        assertEquals(3, f.takes)
        assertEquals(3, f.intervals)
        assertFalse(f.hidden)
        assertEquals(listOf(f.tap), f.tasks.last().completed)
        assertEquals("Verified", f.engine.state.message)
    }

    @Test
    fun staleScreenAndExpiredApprovalAreRejected() = runTest {
        val stale = ready()
        stale.target = "other"
        stale.engine.confirm()
        advanceUntilIdle()
        assertTrue(stale.actions.isEmpty())
        assertTrue(stale.engine.state.message.contains("changed"))
        val expired = ready()
        advanceTimeBy(46_000)
        expired.engine.confirm()
        assertTrue(expired.actions.isEmpty())
        assertTrue(expired.engine.state.message.contains("expired"))
    }

    @Test
    fun escapeTwiceStopsEvenAfterApproval() = runTest {
        val f = ready()
        f.engine.confirm()
        f.engine.escape(200)
        f.engine.escape(1300)
        assertTrue(f.engine.state.busy)
        f.engine.escape(2250)
        advanceUntilIdle()
        assertTrue(f.actions.isEmpty())
        assertFalse(f.engine.state.active)
    }

    @Test
    fun newInputInvalidatesOlderProposal() = runTest {
        val f = ready()
        f.engine.submit("Instead, do something else")
        f.engine.confirm()
        runCurrent()
        assertEquals("Instead, do something else", f.tasks.last().task)
        f.engine.stop()
        advanceUntilIdle()
        assertTrue(f.actions.isEmpty())
    }

    @Test
    fun unchangedScreenDoesNotLeadToRepeatedInputs() = runTest {
        val f = ready()
        f.changed = false
        f.engine.confirm()
        advanceUntilIdle()
        assertEquals(1, f.tasks.size)
        assertTrue(f.engine.state.message.contains("No visible change"))
    }

    @Test
    fun loopIsBoundedEvenWithMoreApprovals() = runTest {
        val f = ready()
        f.repeat = true
        repeat(6) {
            f.engine.confirm()
            advanceTimeBy(2_000)
        }
        assertEquals(5, f.actions.size)
        assertTrue(f.engine.state.message.contains("Five steps"))
    }

    @Test
    fun localActionOnlyFeedsBackWhenExplicitlyAsked() = runTest {
        val f = Fixture(this)
        f.engine.connect()
        runCurrent()
        f.engine.submit("@ff time")
        val result = f.engine.state.message
        check(result.isNotEmpty() && f.tasks.isEmpty())
        f.engine.submit("@ff time What day is tomorrow?")
        runCurrent()
        check(f.tasks.single().task.startsWith("Local date and time "))
        check(f.tasks.single().task.endsWith("What day is tomorrow?"))
        assertEquals(0, f.takes)
    }

    @Test
    fun offlineNaturalRequestsAndConnectionCommandsUseNoScreen() = runTest {
        val f = Fixture(this)
        f.engine.submit("Switch to Act mode")
        assertEquals(Mode.ACT, f.engine.state.mode)
        f.engine.submit(
            "Hey Skyfall, could you draw a box in the middle and point to the top right, please?"
        )
        assertEquals(listOf("box", "arrow"), f.engine.state.marks.map { it.kind })
        assertEquals(850, f.engine.state.marks.last().x2)
        f.engine.submit("Clear the ink")
        assertTrue(f.engine.state.marks.isEmpty())
        f.engine.submit("What day is it and what time is it right now?")
        assertEquals(2, f.engine.state.message.lines().size)
        f.engine.submit("Are you connected?")
        assertTrue(f.engine.state.message.contains("Offline"))
        f.engine.submit("Please connect to Ollama.")
        runCurrent()
        f.engine.submit("Which model are you using?")
        assertTrue(f.engine.state.message.contains("Connected · gemma3:12b"))
        f.engine.submit("Disconnect")
        assertFalse(f.engine.state.connected)
        assertEquals(1, f.links)
        assertEquals(0, f.takes + f.tasks.size + f.interpretations.size + f.actions.size)
    }

    @Test
    fun modelCanResolveLocalRequestsOrPassFactsToOriginalTaskOnce() = runTest {
        val f = Fixture(this)
        f.engine.connect()
        runCurrent()
        f.engine.mode(Mode.GUIDE)
        val note = Mark("label", 100, 150, text = "Start")
        f.route = LocalPlan(listOf(LocalAction.STATUS), listOf(note))
        f.engine.submit("Are we hooked up yet? Mark the top left with Start.")
        runCurrent()
        assertEquals(listOf(note), f.engine.state.marks)
        assertTrue(f.engine.state.message.contains("Connected"))
        assertEquals(0, f.takes + f.tasks.size)
        f.route = LocalPlan(listOf(LocalAction.TIME), forward = true)
        val task = "How long until the appointment shown?"
        f.engine.submit(task)
        runCurrent()
        assertEquals(task, f.interpretations.last())
        assertTrue(f.tasks.single().task.startsWith("Local facts from Skyfall"))
        assertTrue(f.tasks.single().task.endsWith(task))
        assertEquals(1, f.takes)
    }

    @Test
    fun automaticDraftPausesOnlyWhenTheNextActionSendsIt() = runTest {
        val f = Fixture(this)
        f.engine.connect()
        runCurrent()
        f.engine.mode(Mode.ACT)
        val open = Step("tap", 300, 500, control = "New message")
        val type = Step("type", value = "Please send the files", control = "Draft")
        val send = Step("tap", 50, 100, control = "Send message") // model missed the effect
        f.steps.addAll(listOf(open, type, send))
        f.engine.submit("Write and send a message asking for the files")
        advanceTimeBy(2000)
        assertEquals(listOf(open, type), f.actions)
        assertEquals(listOf(send), f.views.mapNotNull { it.confirm })
        assertEquals(3, f.armed)
        assertEquals(1, f.interpretations.size)
        f.engine.confirm()
        advanceUntilIdle()
        assertEquals(listOf(open, type, send), f.actions)
        assertEquals("Verified", f.engine.state.message)
    }

    @Test
    fun routineScreenControlsRunImmediatelyAndStillRejectAStaleTarget() = runTest {
        for (changed in listOf(true, false)) {
            val f = Fixture(this)
            f.engine.connect()
            runCurrent()
            f.engine.mode(Mode.ACT)
            val click = Step("tap", 450, 320, control = "Search")
            f.steps.add(click)
            f.changeWhilePlanning = changed
            f.engine.submit("Click on Search")
            advanceUntilIdle()
            assertEquals(if (changed) emptyList() else listOf(click), f.actions)
            assertTrue(f.views.all { it.confirm == null })
            assertTrue(f.interpretations.isEmpty())
            if (changed) assertTrue(f.engine.state.message.contains("changed"))
        }
    }

    @Test
    fun directInputIsAutomaticOnlyInActAndNeverIssuesABlindEnterOrTap() = runTest {
        val f = Fixture(this)
        f.canMove = true
        for (mode in listOf(Mode.CHAT, Mode.GUIDE)) {
            f.engine.mode(mode)
            f.engine.submit("Scroll down")
            advanceUntilIdle()
            assertTrue(f.engine.state.message.contains("Select Act"))
        }
        f.engine.mode(Mode.ACT)
        for (task in listOf("Tap the center", "Press Enter")) {
            f.engine.submit(task)
            advanceUntilIdle()
            assertTrue(f.engine.state.message.contains("vision model"))
        }
        assertEquals(0, f.takes + f.actions.size)
        for (task in
            listOf(
                "Move the mouse to the bottom left",
                "Scroll down",
                "Type “Send  this!”",
                "Press Tab",
            )) {
            f.engine.submit(task)
            advanceUntilIdle()
        }
        assertEquals(
            listOf(
                Step("move", 150, 850),
                Step("scroll", 500, 500, "down"),
                Step("type", value = "Send  this!"),
                Step("key", value = "tab"),
            ),
            f.actions,
        )
        assertEquals(0, f.interpretations.size + f.tasks.size + f.links)
        assertTrue(f.views.all { it.confirm == null })
    }

    @Test
    fun automaticInputStopsOnInterruptionAndAfterFiveSteps() = runTest {
        val f = Fixture(this)
        f.engine.connect()
        runCurrent()
        f.engine.mode(Mode.ACT)
        val step = Step("scroll", 500, 500, "down")
        repeat(8) { f.steps.add(step) }
        f.engine.submit("Find my note")
        runCurrent()
        f.engine.submit("Please cancel this task")
        advanceUntilIdle()
        assertEquals(1, f.actions.size)
        assertEquals("Stopped", f.engine.state.message)
        f.engine.submit("Find my note")
        advanceUntilIdle()
        assertEquals(6, f.actions.size)
        assertTrue(f.engine.state.message.contains("Five steps"))
        assertTrue(f.views.all { it.confirm == null })
    }
}
