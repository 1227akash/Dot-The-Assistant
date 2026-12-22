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
    @Test fun messageFilter() {
        assertEquals("[Private message]",Filter.mask("Your OTP is 993344"))
        assertEquals("Hello",Filter.mask("Hello"))
        assertTrue(Filter.priority("Akash","sam, akash"))
        assertFalse(Filter.priority("Ak","Akash"))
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
