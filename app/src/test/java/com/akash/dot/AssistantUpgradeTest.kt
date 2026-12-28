package com.akash.dot

import com.akash.dot.skydive.CapturePolicy
import java.nio.ByteBuffer
import org.junit.Assert.*
import org.junit.Test

class AssistantUpgradeTest {
    @Test fun multilingualSteps() {
        assertEquals(listOf("time", "battery", "volume 40%", "timer 10"),
            CommandPlan.parse("time and then battery phir volume 40% फिर timer 10"))
        assertEquals(listOf("time", "date"), CommandPlan.parse("time;\ndate"))
        assertEquals(listOf("call Aman"), CommandPlan.parse("call Aman"))
    }

    @Test fun notesRemainLiteral() {
        assertEquals(listOf("note tea then call Aman"), CommandPlan.parse("note tea then call Aman"))
        assertEquals(listOf("time", "note tea; torch on"), CommandPlan.parse("time then note tea; torch on"))
    }

    @Test fun probeDoesNotConsumePixelsAndDetectsSmallChanges() {
        val policy = CapturePolicy()
        val pixels = ByteBuffer.allocateDirect(400)
        pixels.position(20)
        val hash = policy.fingerprint(pixels, 10, 10)
        assertEquals(20, pixels.position())
        pixels.put(333, 1.toByte())
        assertNotEquals(hash, policy.fingerprint(pixels, 10, 10))
    }

    @Test fun identicalFramesSkipEncodingExceptRefreshOrNewWindow() {
        val policy = CapturePolicy()
        assertTrue(policy.due(0, 1, false, false))
        policy.encoded(9, 0, 1)
        assertFalse(policy.due(899, 1, false, false))
        assertTrue(policy.due(900, 1, false, false))
        assertFalse(policy.needsEncoding(9, 900, 1, false))
        assertFalse(policy.due(920, 1, false, false))
        assertTrue(policy.needsEncoding(9, 921, 1, true))
        assertTrue(policy.needsEncoding(9, 922, 2, false))
        assertTrue(policy.needsEncoding(9, 12000, 1, false))
    }

    @Test fun saverBacksOffButDoesNotDelayForcedFrames() {
        val policy = CapturePolicy()
        policy.due(0, 1, false, true)
        policy.encoded(1, 0, 1)
        assertFalse(policy.due(1000, 1, false, true))
        assertTrue(policy.due(1001, 1, true, true))
        assertTrue(policy.due(1002, 2, false, true))
    }
}
