package skyfall

import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class PhoneTest {
    private val box = Mark("box", 100, 160, 400, 220)
    private val controls =
        listOf(
            Control("Inbox", box),
            Control("Search", box, tap = true, hold = true),
            Control("Compose", box, editable = true, focused = true),
            Control("Send", box, tap = true),
        )
    private val frame = Frame("app", byteArrayOf(98), intArrayOf(0), controls)
    private val opts = Options(engine = Engine.PHONE)
    private val request =
        Request(
            opts,
            Mode.ACT,
            "Read the screen",
            setOf("back", "home", "recents"),
            frame,
            emptyList(),
        )

    private fun offline(task: String, items: List<Control> = controls, mode: Mode = Mode.ACT) =
        PhonePlans.offline(request.copy(task = task, mode = mode), items)

    @Test
    fun offlineScreenControlsAndAmbiguity() {
        assertTrue(offline("What’s on my screen?").answer.contains("2. Search [tap]"))
        assertEquals(listOf(box), offline("Where is the Search button?", mode = Mode.GUIDE).marks)
        assertEquals(2, offline("Please tap the Search button.").step!!.node)
        assertEquals("hold", offline("Long press Search").step!!.kind)
        assertTrue(offline("Tap Send").step!!.needsConfirmation("Tap"))
        assertNull(offline("Tap Inbox").step)
        assertNull(offline("Tap Save", listOf(Control("Save and send", box, tap = true))).step)
        assertEquals(listOf(box), offline("Find Sea").marks)
        assertEquals(Step("launch", value = "calculator"), offline("Open Calculator").step)
        assertNull(offline("Launch Calculator", mode = Mode.GUIDE).step)
        val spoken =
            request.copy(
                task = "Tap Search then type the words stop then tap send",
                completed = listOf(Step("tap")),
            )
        assertEquals("stop then tap send", PhonePlans.offline(spoken, controls).step!!.value)
        assertNull(offline("Do not tap send").step)
        assertNull(offline("Tap Search", mode = Mode.GUIDE).step)
        val two = controls + Control("Search", box.copy(y = 400, y2 = 450), tap = true)
        assertNull(offline("Tap Search", two).step)
        assertEquals(5, offline("Tap #5", two).step!!.node)
    }

    @Test
    fun compoundRequestUsesNewObservationAndPreservesLiterals() {
        val r = request.copy(task = "Tap Search then type \"Stop then send\"")
        val a = PhonePlans.offline(r, controls).step!!
        val b = PhonePlans.offline(r.copy(completed = listOf(a)), controls).step!!
        assertEquals("Stop then send", b.value)
        assertNull(PhonePlans.offline(r.copy(completed = listOf(a, b)), controls).step)
    }

    private fun wire(action: String, id: Int = 0, value: String = "", impact: String = "routine") =
        """{"answer":"Next step","action":"$action","id":$id,"value":"$value","impact":"$impact"}"""

    @Test
    fun cliCanOnlyUseCurrentLabelsInAct() {
        val send = PhonePlans.decode(wire("tap", 4), request).step!!
        assertEquals("Send", send.control)
        assertTrue(send.needsConfirmation("Next step"))
        assertEquals(250, send.x)
        assertTrue(
            PhonePlans.decode(wire("tap", 2, impact = "irreversible"), request)
                .step!!
                .needsConfirmation("Next")
        )
        assertEquals("Hi", PhonePlans.decode(wire("type", value = "Hi"), request).step!!.value)
        assertEquals(
            listOf(box),
            PhonePlans.decode(wire("point", 1), request.copy(mode = Mode.GUIDE)).marks,
        )
        for (bad in
            listOf(
                wire("tap", 0),
                wire("tap", 5),
                wire("tap", 1),
                wire("hold", 4),
                wire("type", value = "Hi\\n"),
                wire("key", value = "enter"),
                wire("tap", 4, impact = "confirmed"),
                wire("shell"),
                wire("tap", 2).dropLast(1) + ""","approved":true}""",
            )) {
            assertThrows(RuntimeException::class.java) { PhonePlans.decode(bad, request) }
        }
        for (mode in listOf(Mode.GUIDE, Mode.CHAT)) assertThrows(RuntimeException::class.java) {
            PhonePlans.decode(wire("tap", 2), request.copy(mode = mode))
        }
        assertThrows(RuntimeException::class.java) {
            PhonePlans.decode(
                wire("type", value = "Hi"),
                request.copy(frame = frame.copy(controls = controls.take(2))),
            )
        }
        assertFalse(frame.matches(frame.copy(controls = controls.reversed())))
    }

    @Test
    fun eachCliUsesSameValidatedPlanWithoutImageOrTargetIdentity() = runTest {
        for (engine in Engine.entries.filter { it.cli != null }) {
            val runner =
                object : PhoneRunner {
                    override suspend fun check(engine: Engine) = Unit

                    override suspend fun plan(engine: Engine, prompt: String): String {
                        assertTrue(prompt.contains("Search"))
                        assertFalse(prompt.contains("private.window") || prompt.contains("jpeg"))
                        return wire("tap", 2)
                    }
                }
            val r =
                request.copy(
                    options = opts.copy(engine = engine),
                    frame = frame.copy(target = "private.window"),
                )
            val brain = PhoneBrain(runner)
            assertTrue(brain.connect(r.options))
            assertEquals(2, brain.plan(r).step!!.node)
        }
    }

    @Test
    fun disconnectedPhoneWorksAndNeverUsesExternalRunner() = runTest {
        val runner =
            object : PhoneRunner {
                override suspend fun check(engine: Engine) = error("Unexpected connection")

                override suspend fun plan(engine: Engine, prompt: String): String =
                    error("Unexpected transmission")
            }
        val actions = mutableListOf<Step>()
        val device =
            object : Device, Screen {
                override val keys = request.keys

                override fun silence() = Unit

                override fun speak(text: String) = Unit

                override suspend fun <T> withScreen(action: suspend (Screen) -> T) = action(this)

                override suspend fun observe() = frame.copy(sample = intArrayOf(actions.size))

                override suspend fun perform(action: Step, expectedTarget: String, pace: Pace) {
                    actions += action
                }
            }
        val session = Session(this, PhoneBrain(runner), device, opts) {}
        session.mode(Mode.GUIDE)
        session.submit("Read the screen")
        testScheduler.advanceUntilIdle()
        assertTrue(session.state.message.contains("Inbox"))
        session.mode(Mode.ACT)
        session.submit("Tap Search then type \"hello\"")
        testScheduler.advanceUntilIdle()
        assertEquals(listOf("tap", "type"), actions.map { it.kind })
        session.submit("Tap Send")
        testScheduler.runCurrent()
        assertEquals("Send", session.state.confirm?.control)
        session.stop()
        testScheduler.advanceUntilIdle()
        assertEquals(2, actions.size)
        session.configure(opts.copy(engine = Engine.CODEX))
        session.submit("Tap Search")
        testScheduler.advanceUntilIdle()
        assertTrue(session.state.message.contains("Connect"))
    }
}
