package org.computeruse.mobile.skydive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer

class VisualProbeTest {
    private fun sample(pixel: Int) = ScreenSample.sample(ByteBuffer.wrap(ByteArray(160 * 200) { pixel.toByte() }), 160, 144, 200)

    private val start = Observation(2, 10, 0, sample(20))
    private val probe = VisualProbe(start, 100)

    @Test
    fun `rejects a stale generation, different visibility, early frame and one frame animation`() {
        val after = Observation(4, 10, 400, sample(245))
        assertFalse(probe.accept(after.copy(generation = 2)))
        assertFalse(probe.accept(after.copy(visibleSince = 11)))
        assertFalse(probe.accept(after.copy(captureStarted = 130)))
        assertEquals(VisualCheck.MISSING, probe.result)
        assertFalse(probe.accept(after))
        assertFalse(probe.accept(after))
        assertTrue(probe.accept(after.copy(captureStarted = 960, sample = sample(22))))
        assertEquals(VisualCheck.UNCHANGED, probe.result)
    }

    @Test
    fun `two distinct later frames establish a visible change`() {
        val after = Observation(4, 10, 400, sample(245))
        assertFalse(probe.accept(after))
        assertTrue(probe.accept(after.copy(captureStarted = 501)))
        assertEquals(VisualCheck.CHANGED, probe.result)
    }

    @Test
    fun `persistent journal is bounded and only permits safe categories`() {
        val log = SessionJournal { 42L }
        repeat(75) { log.event("retry", it) }
        val sensitive = PhoneActionStep(3, "secret", "secret", "secret", 4, "secret")
        log.step(sensitive)
        log.event("secret")
        assertEquals(60, log.snapshot().lines().size)
        assertFalse(log.snapshot().contains("secret"))
        assertFalse(recoveryRequest("go", listOf(sensitive.copy(status = "ok")), 1).contains("secret"))
    }
}
