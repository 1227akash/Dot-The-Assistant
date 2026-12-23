package com.akash.dot

import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject

class StudioTest {
    @Test fun onlyMediaKeys() {
        assertEquals(listOf(1,2,4,8,16,32),MediaKeys.names.indices.map { MediaKeys.press(it).single().toInt() })
        assertThrows(IllegalArgumentException::class.java) { MediaKeys.press(6) }
    }
    @Test fun protectedNames() {
        assertTrue(protectedApp("com.bank.test",""))
        assertTrue(protectedApp("in.org.npci.upiapp",""))
        assertTrue(protectedApp("com.authy.authenticator",""))
        assertTrue(protectedApp("com.demo","com.other, com.demo"))
        assertFalse(protectedApp("com.demo.app","com.demo"))
    }
    @Test fun calculation() {
        assertEquals("42",LocalCommands.calculate("7 × 6"))
        assertEquals("-4.5",LocalCommands.calculate("-9 / 2"))
        assertEquals("Undefined",LocalCommands.calculate("1/0"))
        assertNull(LocalCommands.calculate("1+2; open Phone"))
    }
    @Test fun timerBounds() {
        assertEquals(10,LocalCommands.minutes("timer 10 minutes"))
        listOf("timer 0","timer -1","timer 1441").forEach { assertNull(LocalCommands.minutes(it)) }
    }
    @Test fun wakeBoundaries() {
        assertEquals("note test",LocalCommands.wake("Hey DOT, note test","hey dot"))
        assertNull(LocalCommands.wake("Hey Dotty","hey dot"))
        assertNull(LocalCommands.wake("hey",""))
    }
    @Test fun callSpeakerAndVolumeParsing() {
        assertEquals("aman", LocalCommands.extractCallTarget("call aman"))
        assertEquals("Aman", LocalCommands.extractCallTarget("Aman ko call karo"))
        assertEquals("अमन", LocalCommands.extractCallTarget("अमन को कॉल करो"))
        assertEquals("Rahul", LocalCommands.extractCallTarget("phone lagao Rahul ko"))
        assertNull(LocalCommands.extractCallTarget("volume up"))

        assertEquals(true, LocalCommands.speakerCommand("speaker me karo"))
        assertEquals(true, LocalCommands.speakerCommand("put on speaker"))
        assertEquals(true, LocalCommands.speakerCommand("स्पीकर पर करो"))
        assertEquals(false, LocalCommands.speakerCommand("speaker off"))
        assertEquals(false, LocalCommands.speakerCommand("earpiece"))
        assertNull(LocalCommands.speakerCommand("hello dot"))

        assertEquals(com.akash.dot.skydive.DeviceControls.VolumeAction.UP, LocalCommands.volumeCommand("volume up")?.action)
        assertEquals(com.akash.dot.skydive.DeviceControls.VolumeAction.UP, LocalCommands.volumeCommand("awaaz badhao")?.action)
        assertEquals(com.akash.dot.skydive.DeviceControls.VolumeAction.DOWN, LocalCommands.volumeCommand("volume kam karo")?.action)
        val set50 = LocalCommands.volumeCommand("volume 50%")
        assertEquals(com.akash.dot.skydive.DeviceControls.VolumeAction.SET, set50?.action)
        assertEquals(50, set50?.level)
        assertEquals("ring", LocalCommands.volumeCommand("ring volume up")?.stream)
        assertEquals("call", LocalCommands.volumeCommand("call volume down")?.stream)
        assertEquals(com.akash.dot.skydive.DeviceControls.VolumeAction.MUTE, LocalCommands.volumeCommand("mute")?.action)
        assertEquals(com.akash.dot.skydive.DeviceControls.VolumeAction.UNMUTE, LocalCommands.volumeCommand("unmute")?.action)
    }
    @Test fun providerRouting() {
        val hosts = listOf("generativelanguage.googleapis.com","api.openai.com","api.anthropic.com","api.groq.com")
        Models.defaults.entries.forEachIndexed { index,(provider,model) ->
            val request = Models.request(provider,model,"secret","hello",null)
            assertEquals(hosts[index],request.url.host)
            assertTrue(request.url.isHttps)
            assertFalse(request.url.toString().contains("secret"))
        }
        assertThrows(IllegalArgumentException::class.java) { Models.request("Gemini","../test","key","q",null) }
        assertThrows(IllegalArgumentException::class.java) { Models.request("Unknown","a","key","q",null) }
    }
    @Test fun readProviderResponses() {
        assertEquals("ok",Models.answer("Gemini",JSONObject("""{"candidates":[{"content":{"parts":[{"text":"ok"}]}}]}""")))
        assertEquals("ok",Models.answer("Claude",JSONObject("""{"content":[{"text":"ok"}]}""")))
        assertEquals("ok",Models.answer("Groq",JSONObject("""{"choices":[{"message":{"content":"ok"}}]}""")))
    }
}
