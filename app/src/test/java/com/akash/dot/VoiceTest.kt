package com.akash.dot
import org.junit.Assert.*
import org.junit.Test
class VoiceTest {
    @Test fun inputBounds() {
        assertEquals(0f,VoiceStyle.level(Float.NaN))
        assertEquals(0f,VoiceStyle.level(-100f))
        assertEquals(1f,VoiceStyle.level(100f))
        assertTrue(VoiceStyle.level(3f) < VoiceStyle.level(8f))
    }
    @Test fun defaults() {
        assertTrue("Puck" in VoiceStyle.voices && "hi-IN" in VoiceStyle.languages)
        assertTrue(VoiceStyle.speeds.all { it.toFloat() in .8f..1.4f })
    }
}
