package skyfall

import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SessionTest {
    private class Fixture(scope: CoroutineScope) : Device, Brain {
        val engine = Session(scope, this, this, Options()) {}
        override val keys = setOf("back")
        var takes = 0
        var links = 0
        var target = "app"
        val actions = mutableListOf<Step>()
        val tasks = mutableListOf<Request>()
        val tap = Step("tap", 200, 350)
        var repeat = false
        var changed = true

        override suspend fun connect(options: Options): Boolean {
            links++
            return true
        }

        override suspend fun plan(request: Request): Plan {
            tasks += request
            return if (request.mode == Mode.ACT && (repeat || actions.isEmpty()))
                Plan("Send", step = tap)
            else Plan("Verified")
        }

        override suspend fun observe(): Frame {
            takes++
            return Frame(target, byteArrayOf(1), intArrayOf(if (changed) actions.size else 0))
        }

        override suspend fun perform(action: Step, target: String, pace: Pace) {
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
    fun requiresOneTimeApprovalAndChecksBeforeAndAfter() = runTest {
        val f = ready()
        assertEquals(f.tap, f.engine.state.confirm)
        assertTrue(f.actions.isEmpty())
        f.engine.confirm()
        f.engine.confirm()
        advanceUntilIdle()
        assertEquals(listOf(f.tap), f.actions)
        assertEquals(3, f.takes)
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
}
