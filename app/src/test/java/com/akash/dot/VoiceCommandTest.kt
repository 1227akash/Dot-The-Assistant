package com.akash.dot

import com.akash.dot.skydive.GeminiToolMapper
import com.akash.dot.skydive.GeminiToolMapper.ContactEntry
import com.akash.dot.skydive.GuidePolicy
import org.junit.Assert.*
import org.junit.Test

class VoiceCommandTest {
    @Test fun voiceNameOverridesAreExplicit() {
        val saved = voiceAliases("अमन = Aman Verma\nMaa = Mother")
        assertEquals("Aman Verma",saved["अमन"])
        assertTrue(runCatching { voiceAliases("Maa = Mother\nmaa = Aunt") }.isFailure)
        assertTrue(runCatching { voiceAliases("Maa = ") }.isFailure)
        assertTrue(GeminiToolMapper.directMatch("अमन",ContactEntry("Aman Verma","1234","अमन")))
    }

    @Test fun mixedScriptCalls() {
        for (words in listOf("Aman को कॉल कर दो।","कॉल करो Aman को","Aman ko phone laga do!","call Aman.")) {
            assertEquals(words,"Aman",VoiceCommand.callTarget(words))
        }
        assertNull(VoiceCommand.callTarget("Aman ko call mat karo"))
        assertNull(VoiceCommand.callTarget("don't call Aman"))
    }

    @Test fun whatsappByDefault() {
        for (words in listOf("Aman ko message bhejo ki Hello","Aman को मैसेज भेज दो कि Hello",
            "WhatsApp pe Aman ko message bhej do Hello","send Aman a message saying Hello",
            "send a WhatsApp message to Aman saying Hello","Aman ko WhatsApp par message bhejo: Hello")) {
            assertEquals(words,Dictation("Aman","Hello",false),VoiceCommand.message(words))
        }
        assertEquals(Dictation("अमन","मैं आ रहा हूँ",false),VoiceCommand.message("अमन को मैसेज भेजो कि मैं आ रहा हूँ"))
    }

    @Test fun explicitSmsOnly() {
        assertEquals(Dictation("Aman Verma","hi",true),VoiceCommand.message("send an SMS to Aman Verma saying hi"))
        assertEquals(Dictation("अमन","हाँ",true),VoiceCommand.message("अमन को एसएमएस भेजो हाँ"))
        assertEquals(false,VoiceCommand.message("Aman ko message bhejo ki SMS check karo")?.sms)
    }

    @Test fun noGuessing() {
        for (words in listOf("message Aman Verma","send a message to Aman Verma","WhatsApp pe Riya ko likho, Hello",
            "Aman ko message bhejo","Aman ko message bhejo ki","Aman ko message mat bhejo Hello",
            "don't send Aman a message saying Hello","draft a message to Aman saying Hello")) {
            assertNull(words,VoiceCommand.message(words))
        }
    }

    @Test fun neverExecuteDictation() {
        val text = "Aman ko message bhejo ki volume up; फिर call Rahul then timer 10"
        assertEquals(listOf(text),CommandPlan.parse(text))
        assertEquals(listOf("time",text),CommandPlan.parse("time then $text"))
        assertEquals(text.substringAfter("ki "),VoiceCommand.message(text)?.body)
    }

    @Test fun exactChatAndBodyRequired() {
        val contact = ContactEntry("Aman Verma","+919000000000")
        fun check(name: String?, draft: String?) = SendCommand.matches(name,draft,contact,contact.phone,"Hello")
        assertTrue(check("Aman Verma","Hello"))
        assertTrue(check("+91 90000 00000","Hello"))
        assertFalse(check("Aman","Hello"))
        assertFalse(check("Aman Verma","Hello!"))
        assertFalse(check(null,null))
        assertFalse(check("Aman Verma",null))
    }

    @Test fun guardSendAndPartialNames() {
        assertTrue(GuidePolicy.guarded(GeminiToolMapper.Action.SendMessage))
        assertFalse(GuidePolicy.readOnly(GeminiToolMapper.Action.SendMessage))
        val entry = ContactEntry("Aman Verma","12345")
        assertTrue(GeminiToolMapper.directMatch("Aman",entry))
        assertFalse(GeminiToolMapper.directMatch("Ama",entry))
        assertFalse(GeminiToolMapper.directMatch("Verma",entry))
    }

    @Test fun lowConfidenceRequiresReview() {
        assertFalse(VoiceCommand.reliable(0.31f))
        assertFalse(VoiceCommand.reliable(Float.NaN))
        assertTrue(VoiceCommand.reliable(0.91f))
        assertTrue(VoiceCommand.reliable(-1f))
    }
}
