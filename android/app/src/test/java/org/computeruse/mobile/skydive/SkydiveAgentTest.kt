@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package org.computeruse.mobile.skydive

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.computeruse.mobile.auth.str
import org.computeruse.mobile.control.PortalCommand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SkydiveAgentTest {
    private val peer = FakePeer()
    private val agent = SkydiveAgent(peer, currentTimeMillis = { 1_000 })
    private val tap = ready("tap", """"type":"computer.click","button":"left"""")
    private val done = ready("done", """"type":"computer.hangup"""")

    @Test
    fun `post input frame needs both a newer sequence and a newer producer timestamp`() {
        assertTrue(FrameStamp(1, 50, 0, 0).fresh)
        assertFalse(FrameStamp(8, 120, 8, 100).fresh)
        assertFalse(FrameStamp(9, 90, 8, 100).fresh)
        assertFalse(FrameStamp(9, 100, 8, 100).fresh)
        assertTrue(FrameStamp(9, 101, 8, 100).fresh)
    }

    @Test
    fun `replayed IDs and older frames cannot issue a second tap`() =
        runTest {
            val move = ready("move", """"type":"computer.move","x":{"absolute":124},"y":{"relative":-200}""")
            peer.batch(move, tap)
            peer.batch(tap)
            peer.batch(ready("retry", """"type":"computer.click"""", 2_208_988_800_990L))
            peer.batch(done)
            val result = agent.run("Tap one button") {}
            assertEquals(SessionOutcome.COMPLETED, result.outcome)
            assertEquals(listOf("succeeded", "succeeded", "succeeded", "failed", "succeeded"), peer.statuses())
            assertEquals(
                """{"x":248,"y":600}""",
                peer.inputs
                    .single()
                    .params
                    .toString(),
            )
            assertEquals(1, agent.effects)
            assertEquals(1, peer.visuals.size)
            assertTrue(peer.closed)
        }

    @Test
    fun `separate taps without capture timestamps need a post-input frame`() =
        runTest {
            peer.execute = { peer.frameAfterInput = false }
            peer.batch(tap, ready("same-batch", """"type":"computer.click""""))
            peer.batch(ready("next-batch", """"type":"computer.click""""))
            val result = async { agent.run("Tap once") {} }
            runCurrent()
            assertEquals(1, peer.inputs.size)
            assertFalse(result.isCompleted)
            peer.frameAfterInput = true
            peer.batch(done)
            assertEquals(SessionOutcome.COMPLETED, result.await().outcome)
            assertEquals(listOf("succeeded", "failed", "failed", "succeeded"), peer.statuses())
        }

    @Test
    fun `newest request replaces the old peer and its queued taps during a wait`() =
        runTest {
            peer.batch(ready("sleep", """"type":"computer.sleep","ms":50000"""))
            val result = async { agent.run("Calculator") {} }
            runCurrent()
            peer.batch(tap, done)
            agent.sendFollowUp("Discard me")
            agent.sendFollowUp("Storage and battery")
            runCurrent()
            assertEquals(listOf("Calculator", "Storage and battery"), peer.goals)
            assertTrue(peer.inputs.isEmpty())
            peer.batch(tap)
            peer.batch(done)
            assertEquals(SessionOutcome.COMPLETED, result.await().outcome)
            assertEquals(listOf("succeeded", "succeeded"), peer.statuses())
        }

    @Test
    fun `superseded negotiation cannot deliver commands`() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            peer.onConnect = { gate.await() }
            peer.batch(tap, done)
            val result = async { agent.run("Calculator") {} }
            runCurrent()
            agent.sendFollowUp("Battery")
            gate.complete(Unit)
            runCurrent()
            assertEquals(listOf("Calculator", "Battery"), peer.goals)
            assertTrue(peer.inputs.isEmpty())
            peer.batch(done)
            assertEquals(SessionOutcome.COMPLETED, result.await().outcome)
        }

    @Test
    fun `a previous reply and action history cannot complete a new task`() =
        runTest {
            peer.batch(tap)
            peer.batch(ready("reply", """"type":"computer.ink","tool":"text1","text":"Verified 4","points":["40,90"]"""))
            val result = async { agent.run("Calculator") {} }
            runCurrent()
            assertEquals("Verified 4", peer.replies.last())
            val old = peer.events
            agent.sendFollowUp("Storage")
            runCurrent()
            old.trySend("""{"type":"computer.label.updated","text":"Old answer"}""")
            peer.batch(done)
            val ended = result.await()
            assertEquals(null, ended.latestReply)
            assertTrue(ended.steps.isEmpty())
            assertEquals(0, ended.effects)
        }

    @Test
    fun `only the latest pending goal starts before connection`() =
        runTest {
            agent.sendFollowUp("Calendar")
            agent.sendFollowUp("Battery")
            peer.batch(done)
            assertEquals(SessionOutcome.COMPLETED, agent.run("Calculator") {}.outcome)
            assertEquals(listOf("Battery"), peer.goals)
        }

    @Test
    fun `new instruction waits for an accepted tap and skips the rest of its batch`() =
        runTest {
            val dispatched = CompletableDeferred<Unit>()
            peer.execute = { dispatched.await() }
            peer.batch(tap, ready("stale", """"type":"computer.text","text":"old""""))
            val result = async { agent.run("Calculator") {} }
            runCurrent()
            agent.sendFollowUp("Battery")
            runCurrent()
            assertEquals(0, peer.reconnections)
            dispatched.complete(Unit)
            runCurrent()
            assertEquals(listOf("Calculator", "Battery"), peer.goals)
            assertEquals(1, peer.inputs.size)
            peer.batch(tap)
            peer.batch(done)
            assertEquals(1, result.await().effects)
            assertEquals(2, peer.inputs.size)
        }

    @Test
    fun `stop waits for accepted input and skips subsequent inputs`() =
        runTest {
            val writing = CompletableDeferred<Unit>()
            peer.execute = { writing.await() }
            peer.batch(tap, ready("next", """"type":"computer.click""""))
            val result = async { agent.run("Two taps") {} }
            runCurrent()
            assertEquals(1, peer.inputs.size)
            agent.cancel()
            runCurrent()
            assertFalse(peer.closed)
            writing.complete(Unit)
            val ended = result.await()
            assertEquals(SessionOutcome.COMPLETED, ended.outcome)
            assertTrue(peer.closed)
            assertEquals(1, agent.effects)
            assertEquals(1, peer.inputs.size)
        }

    @Test
    fun `safety block stops session and displays stop reason`() =
        runTest {
            peer.event("""{"type":"computer.safety.started"}""")
            peer.batch(tap)
            peer.event("""{"type":"computer.safety.finished","outcome":"blocked","explanation":"private"}""")
            peer.batch(done)
            val result = agent.run("Tap") {}
            assertEquals(SessionOutcome.FAILED, result.outcome)
            assertTrue(peer.closed)
            assertEquals(listOf("Computer-Use stopped. OpenAI blocked an action."), peer.stopReasons)
            assertEquals(emptyList<PortalCommand>(), peer.inputs)
        }

    @Test
    fun `reply labels update both in-app state and overlay reply peek`() =
        runTest {
            peer.batch(ready("reply", """"type":"computer.ink","tool":"text1","text":"Tap the gear icon","points":["40,90"]"""))
            peer.batch(done)
            val replies = mutableListOf<String>()
            val result = agent.run("Where are settings?") { it.latestReply?.let(replies::add) }
            assertEquals(SessionOutcome.COMPLETED, result.outcome)
            assertEquals("Tap the gear icon", replies.last())
            assertEquals(listOf("Tap the gear icon"), peer.replies)
            assertEquals("Tap the gear icon", (peer.drawn.single() as SkydiveInk.Mark).label)
        }

    @Test
    fun `local @ff zoom executes pinch, requires fresh frame, and rejects malformed @ff without typing`() =
        runTest {
            peer.supportsPinch = true
            peer.execute = { peer.frameAfterInput = false }
            peer.batch(
                ready("z1", """"type":"computer.text","text":"@ff zoom in 250,500""""),
                ready("z2", """"type":"computer.text","text":"@ff zoom in""""),
            )
            peer.batch(ready("z3", """"type":"computer.text","text":"@ff zoom out""""))
            val result = async { agent.run("Zoom in on the map") {} }
            runCurrent()
            assertEquals(1, peer.inputs.size)
            assertEquals("pinch", peer.inputs.single().method)
            assertTrue(peer.visuals.single() is InputVisual.Pinch)
            peer.frameAfterInput = true
            peer.batch(ready("bad", """"type":"computer.text","text":"@ff bogus""""))
            peer.batch(done)
            val ended = result.await()
            assertEquals(SessionOutcome.COMPLETED, ended.outcome)
            assertEquals(listOf("succeeded", "failed", "failed", "failed", "succeeded"), peer.statuses())
            assertEquals(1, peer.inputs.size)
            assertEquals("pinch", ended.steps.first().kind)
        }

    @Test
    fun `interrupt abandons pending inputs and queued batches and reopens on a fresh connection`() =
        runTest {
            peer.batch(
                ready("sleep", """"type":"computer.sleep","ms":50000"""),
                ready("skipped", """"type":"computer.click""""),
            )
            val result = async { agent.run("Wait then tap") {} }
            runCurrent()
            val old = peer.events
            peer.batch(tap)
            peer.batch(done)
            agent.sendFollowUp("Stale follow-up")
            agent.interruptCurrentWork()
            agent.sendFollowUp("Fresh request")
            runCurrent()
            assertFalse(result.isCompleted)
            assertEquals(1, peer.reconnections)
            assertTrue(peer.events !== old)
            assertTrue(peer.inputs.isEmpty())
            assertEquals("Fresh request", peer.goals.last())
            peer.batch(tap)
            peer.batch(done)
            assertEquals(SessionOutcome.COMPLETED, result.await().outcome)
            assertEquals(listOf("succeeded", "succeeded"), peer.statuses())
            assertEquals(1, peer.inputs.size)
        }

    @Test
    fun `interrupt while previewing an input prevents dispatch and drops late acknowledgments`() =
        runTest {
            val phases = mutableListOf<SessionPhase>()
            peer.onShowInput = { awaitCancellation() }
            peer.batch(tap)
            val result = async { agent.run("Tap") { phases += it.phase } }
            runCurrent()
            assertEquals(1, peer.visuals.size)
            val old = peer.events
            agent.interruptCurrentWork()
            runCurrent()
            old.trySend("""{"type":"input.accepted","client_event_id":"late"}""")
            old.trySend("""{"type":"computer.label.updated","text":"Stale reply"}""")
            runCurrent()
            assertEquals(SessionPhase.LISTENING, phases.last())
            assertTrue(peer.inputs.isEmpty())
            assertTrue(peer.replies.isEmpty())
            peer.batch(done)
            assertEquals(SessionOutcome.COMPLETED, result.await().outcome)
        }

    @Test
    fun `interrupt discards held modifiers even for a command already dispatched`() =
        runTest {
            val accepted = CompletableDeferred<Unit>()
            peer.execute = { accepted.await() }
            peer.batch(tap, ready("queued", """"type":"computer.text","text":"old""""))
            val result = async { agent.run("Type") {} }
            runCurrent()
            agent.interruptCurrentWork()
            runCurrent()
            assertEquals(0, peer.reconnections)
            accepted.complete(Unit)
            runCurrent()
            assertEquals(1, peer.inputs.size)
            assertEquals(1, peer.reconnections)
            peer.batch(ready("hold", """"type":"computer.hold","key":"shift""""))
            runCurrent()
            assertEquals(
                1,
                peer.sent
                    .last()["held_modifiers"]
                    ?.jsonArray
                    ?.size,
            )
            agent.interruptCurrentWork()
            runCurrent()
            peer.batch(ready("new", """"type":"computer.text","text":"fresh""""))
            peer.batch(done)
            assertEquals(SessionOutcome.COMPLETED, result.await().outcome)
            assertTrue(
                peer.sent
                    .last()
                    .getValue("held_modifiers")
                    .jsonArray
                    .isEmpty(),
            )
            assertEquals(2, peer.inputs.size)
        }

    @Test
    fun `internal error recovers a checkpoint without replaying ids or repeating a tap with a fresh id`() =
        runTest {
            peer.batch(tap)
            peer.event("""{"type":"error","error":{"code":"internal_error"}}""")
            val work = async { agent.run("Open the battery screen") {} }
            runCurrent()
            assertEquals(0, peer.reconnections)
            advanceTimeBy(750)
            runCurrent()
            assertEquals(1, peer.reconnections)
            assertTrue(peer.goals.last().contains("already accepted 1"))
            assertTrue(peer.goals.last().endsWith("Open the battery screen"))
            peer.batch(tap)
            peer.batch(ready("new", """"type":"computer.click","button":"left""""))
            peer.batch(ready("distinct", """"type":"computer.click","x":12,"y":200"""))
            peer.batch(done)
            val ended = work.await()
            assertEquals(2, ended.effects)
            assertEquals(2, peer.inputs.size)
            assertEquals(listOf("ok", "duplicate", "ok"), ended.steps.map { it.status })
            assertTrue(agent.diagnostics.contains("duplicate_id"))
            assertTrue(agent.diagnostics.contains("internal_error"))
            assertFalse(agent.diagnostics.contains("battery"))
        }

    @Test
    fun `the latest instruction wins during a disconnect delay and resets duplicate memory`() =
        runTest {
            peer.batch(tap)
            peer.events.close(SkydiveDisconnected())
            val work = async { agent.run("old") {} }
            runCurrent()
            agent.sendFollowUp("discard")
            agent.sendFollowUp("fresh")
            advanceTimeBy(751)
            runCurrent()
            assertEquals(listOf("old", "fresh"), peer.goals)
            peer.batch(tap, done)
            assertEquals(1, work.await().effects)
            assertEquals(2, peer.inputs.size)
            assertFalse(agent.diagnostics.contains("retry"))
        }

    @Test
    fun `a transport close and internal session close share the two retry budget`() =
        runTest {
            peer.events.close()
            val work = async { agent.run("test") {} }
            runCurrent()
            advanceTimeBy(751)
            runCurrent()
            peer.event("""{"type":"session.closed","reason":"internal_error"}""")
            runCurrent()
            advanceTimeBy(2001)
            runCurrent()
            peer.event("""{"type":"error","code":"internal_error"}""")
            assertEquals(SessionOutcome.FAILED, work.await().outcome)
            assertEquals(2, peer.reconnections)
            assertTrue(agent.diagnostics.contains("retry_exhausted"))
        }

    @Test
    fun `a retryable startup failure reconnects before any action`() =
        runTest {
            peer.onConnect = {
                if (peer.reconnections == 0) throw RecoverableSessionError("internal_error")
                peer.batch(done)
            }
            assertEquals(SessionOutcome.COMPLETED, agent.run("test") {}.outcome)
            assertEquals(1, peer.reconnections)
        }

    @Test
    fun `stop during backoff cannot create a new peer`() =
        runTest {
            peer.events.close()
            val work = async { agent.run("test") {} }
            runCurrent()
            agent.cancel()
            work.await()
            assertTrue(peer.closed)
            assertEquals(0, peer.reconnections)
        }

    @Test
    fun `do not auto resume after a safety check begins`() =
        runTest {
            peer.event("""{"type":"computer.safety.started"}""")
            peer.events.close()
            assertEquals(SessionOutcome.FAILED, agent.run("test") {}.outcome)
            assertEquals(0, peer.reconnections)
        }

    @Test
    fun `a completed typed task cannot restart on late commands or disconnect`() =
        runTest {
            peer.batch(tap)
            peer.batch(ready("stop", """"type":"computer.stop""""))
            peer.batch(ready("late", """"type":"computer.text","text":"never""""))
            peer.events.close()
            assertEquals(1, agent.run("test") {}.effects)
            assertEquals(1, peer.inputs.size)
            assertEquals(0, peer.reconnections)
        }

    @Test
    fun `live voice reconnect does not replay a superseded typed instruction`() =
        runTest {
            peer.voiceUsed = true
            peer.events.close()
            peer.onConnect = { if (peer.reconnections > 0) peer.batch(done) }
            agent.run("old") {}
            assertEquals(listOf("old", ""), peer.goals)
        }

    @Test
    fun `unknown input does not cause a retry`() =
        runTest {
            peer.execute = { throw java.io.IOException("never log me") }
            peer.batch(tap)
            peer.events.close()
            assertEquals(SessionOutcome.UNKNOWN, agent.run("test") {}.outcome)
            assertEquals(0, peer.reconnections)
            assertEquals(1, peer.inputs.size)
            assertFalse(agent.diagnostics.contains("never log me"))
        }

    @Test
    fun `missing post input frame stops queued input without a retry`() =
        runTest {
            peer.verification = VisualCheck.MISSING
            peer.batch(tap, ready("key", """"type":"computer.press","key":"enter""""))
            peer.events.close()
            val result = agent.run("test") {}
            assertEquals(SessionOutcome.FAILED, result.outcome)
            assertEquals(1, peer.inputs.size)
            assertEquals(0, peer.reconnections)
            assertEquals(VisualCheck.MISSING, result.steps.single().visual)
        }

    @Test
    fun `unchanged screen prevents a repeated text submission`() =
        runTest {
            peer.verification = VisualCheck.UNCHANGED
            peer.batch(ready("k1", """"type":"computer.text","text":"abc""""))
            peer.batch(ready("k2", """"type":"computer.text","text":"abc""""))
            peer.batch(done)
            assertEquals(1, agent.run("test") {}.effects)
            assertEquals(1, peer.inputs.size)
            assertFalse(agent.diagnostics.contains("abc"))
        }

    @Test
    fun `unrelated protocol error fails without retry`() =
        runTest {
            peer.event("""{"type":"error","error":{"code":"rate_limit"}}""")
            assertEquals(SessionOutcome.FAILED, agent.run("test") {}.outcome)
            assertEquals(0, peer.reconnections)
        }

    @Test
    fun `a double tap remains one gesture and cannot be reissued on reconnect`() =
        runTest {
            val double = ready("two", """"type":"computer.click","count":2""")
            peer.batch(double)
            peer.events.close()
            peer.onConnect = {
                if (peer.reconnections > 0) {
                    peer.batch(double)
                    peer.batch(done)
                }
            }
            val result = agent.run("double tap") {}
            assertEquals(2, result.effects)
            assertEquals(2, peer.inputs.size)
            assertEquals(VisualCheck.CHANGED, result.steps.single().visual)
        }

    @Test
    fun `failed receipt on an accepted action cannot redispatch it`() =
        runTest {
            peer.batch(tap)
            peer.failSend = true
            peer.onConnect = {
                if (peer.reconnections > 0) {
                    peer.failSend = false
                    peer.batch(tap, done)
                }
            }
            val result = agent.run("one tap") {}
            assertEquals(1, result.effects)
            assertEquals(1, peer.inputs.size)
        }

    @Test
    fun `repeated rejected submissions stop the loop`() =
        runTest {
            peer.verification = VisualCheck.UNCHANGED
            repeat(4) { peer.batch(ready("c$it", """"type":"computer.click"""")) }
            peer.batch(done)
            assertEquals(SessionOutcome.FAILED, agent.run("one tap") {}.outcome)
            assertEquals(1, peer.inputs.size)
        }

    @Test
    fun `ten accepted inputs survive internal error with reply and only remaining action executes`() =
        runTest {
            fun button(index: Int) = ready("button$index", """"type":"computer.click","x":$index,"y":125""")
            repeat(10) { peer.batch(button(it)) }
            peer.batch(ready("answer", """"type":"computer.ink","tool":"text1","text":"Storage observed","points":["40,90"]"""))
            val original = peer.events
            peer.event("""{"type":"error","code":"internal_error"}""")
            peer.batch(button(70))
            val work = async { agent.run("Check storage and battery") {} }
            runCurrent()
            advanceTimeBy(751)
            runCurrent()
            assertTrue(peer.events !== original)
            assertTrue(peer.goals.last().contains("already accepted 10 inputs"))
            assertFalse(peer.goals.last().contains("Storage observed"))
            repeat(10) { peer.batch(button(it)) }
            peer.batch(button(11))
            peer.batch(done)
            val ended = work.await()
            assertEquals(11, ended.effects)
            assertEquals(11, peer.inputs.size)
            assertEquals(11, ended.steps.size)
            assertEquals("Storage observed", ended.latestReply)
            assertEquals(SessionOutcome.COMPLETED, ended.outcome)
        }

    @Test
    fun `a safety refusal can never be retried by a following internal error`() =
        runTest {
            peer.batch(tap)
            peer.event("""{"type":"computer.safety.started"}""")
            peer.event("""{"type":"computer.safety.finished","outcome":"blocked"}""")
            peer.event("""{"type":"session.closed","reason":"internal_error"}""")
            peer.batch(ready("late", """"type":"computer.press","key":"enter""""))
            val result = agent.run("test") {}
            assertEquals(SessionOutcome.FAILED, result.outcome)
            assertEquals(0, peer.reconnections)
            assertEquals(1, peer.inputs.size)
            assertTrue(agent.diagnostics.contains("safety_block"))
        }

    private fun ready(
        id: String,
        command: String,
        capture: Long = 0,
    ) = """{"op":"ready","command_id":"$id","input_video_capture_ntp_ms":$capture,"command":{$command}}"""

    private class FakePeer : SkydiveSession {
        override val backend = "fixture"
        override var supportsPinch = false
        override var streamProblem: String? = null
        override var visibleSinceMillis: Long? = 0L
        override var frameAfterInput = true
        var verification = VisualCheck.CHANGED
        override var voiceUsed = false

        override suspend fun checkInput() = verification

        override var events = Channel<String>(Channel.UNLIMITED)
        var reconnections = 0
        var onShowInput: suspend () -> Unit = {}

        override fun interrupt() = Unit

        override suspend fun reconnect(goal: String): SkydiveDisplay {
            reconnections++
            events = Channel(Channel.UNLIMITED)
            return connect(goal)
        }

        val sent = mutableListOf<JsonObject>()
        val inputs = mutableListOf<PortalCommand>()
        val visuals = mutableListOf<InputVisual>()
        var closed = false
        var execute: suspend () -> Unit = {}
        val drawn = mutableListOf<SkydiveInk>()
        val labels = mutableListOf<String?>()
        val replies = mutableListOf<String?>()
        val stopReasons = mutableListOf<String>()

        override suspend fun showStopReason(reason: String) {
            stopReasons += reason
        }

        override suspend fun showLabel(text: String?) {
            labels += text
        }

        override suspend fun showReply(text: String?) {
            replies += text
        }

        override suspend fun showInput(visual: InputVisual) {
            visuals += visual
            onShowInput()
        }

        override suspend fun draw(ink: SkydiveInk): String? {
            drawn += ink
            return null
        }

        fun event(json: String) = events.trySend(json).getOrThrow()

        fun batch(vararg updates: String) = event("""{"type":"computer.commands","updates":[${updates.joinToString()}]}""")

        fun statuses() =
            sent.flatMap { it["results"]?.jsonArray.orEmpty() }.map {
                it.jsonObject
                    .getValue("status")
                    .jsonPrimitive.content
            }

        val goals = mutableListOf<String>()
        var onConnect: suspend () -> Unit = {}

        override suspend fun connect(goal: String): SkydiveDisplay {
            goals += goal
            onConnect()
            return SkydiveDisplay(500, 1000, 1000, 2000)
        }

        override suspend fun stream(): Nothing = awaitCancellation()

        var failSend = false

        override fun send(event: String) = !failSend && sent.add(Json.parseToJsonElement(event).jsonObject)

        override fun moveCursor(
            x: Int,
            y: Int,
        ) = Unit

        override suspend fun perform(
            command: PortalCommand,
            count: Int,
            current: () -> Boolean,
        ): Boolean {
            if (!current()) return false
            repeat(count) {
                inputs += command
                execute()
            }
            return true
        }

        override suspend fun close() {
            closed = true
        }
    }
}
