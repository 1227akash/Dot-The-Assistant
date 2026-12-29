package com.akash.dot.skydive

import org.junit.Assert.*
import org.junit.Test

class LiveRecoveryTest {
    private val state = LiveRecovery()

    @Test fun intermittentFailuresBackOffAndResetAfterSetup() {
        assertEquals(listOf(1,2,4,8,16,30,30), List(7) { state.retryDelay(0,true)!!.toInt()/1000 })
        state.ready()
        assertEquals(1000L,state.retryDelay(503,false))
        assertEquals(30000L,state.retryDelay(429,true))
    }

    @Test fun authAndPolicyFailuresStop() {
        for (code in listOf(400,401,403,404,1007,1008)) assertNull(state.retryDelay(code,true))
        state.checkpoint(true,"checkpoint")
        assertNull(state.retryDelay(1008,false))
    }

    @Test fun expiredHandleFallsBackOnlyOnce() {
        state.checkpoint(true,"checkpoint")
        assertNotNull(state.retryDelay(1006,false))
        assertEquals("checkpoint",state.handle)
        assertEquals(0L,state.retryDelay(1007,true))
        assertNull(state.handle)
        assertNull(state.retryDelay(1007,true))
    }

    @Test fun unsafeCheckpointClearsEarlierHandle() {
        state.checkpoint(true,"previous")
        state.checkpoint(false,"incomplete")
        assertNull(state.handle)
    }

    @Test fun reconnectPreservesMuteAndDropsStaleCallbacks() {
        val enabled = mutableListOf<Boolean>()
        val callbacks = mutableListOf<() -> Unit>()
        val messages = mutableListOf<Int>()
        val mic = SessionMicrophone({ v, applied -> enabled.add(v); callbacks.add(applied) }, { messages.add(it) })
        mic.connect()
        mic.disconnect()
        mic.disconnect()
        callbacks.first()()
        assertTrue(messages.isEmpty())
        mic.connect()
        callbacks.first()()
        assertTrue(messages.isEmpty())
        mic.mute(true)
        mic.disconnect()
        mic.connect()
        assertTrue(mic.muted)
        assertEquals(listOf(true,false,true,false),enabled)
    }
}
