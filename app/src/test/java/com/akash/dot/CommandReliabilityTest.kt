package com.akash.dot

import com.akash.dot.skydive.*
import org.junit.Assert.*
import org.junit.Test

class CommandReliabilityTest {
    @Test fun namedChatIsNotADictationOrButtonLabel() {
        for (s in listOf("व्हाट्सएप में अमन का मैसेज खोलो","अमन की व्हाट्सऐप चैट खोल दे","डॉट, अमन का मेसेज खोल दो।"))
            assertEquals(s,ChatRequest("अमन"),ChatRequest.parse(s))
        for (s in listOf("open Aman's WhatsApp chat","WhatsApp pe Aman ka message kholo","open WhatsApp chat with Aman",
            "open messages from Aman on WhatsApp","Aman ki chat khol do"))
            assertEquals(s,ChatRequest("Aman"),ChatRequest.parse(s))
        assertEquals(ChatRequest("Aman Junior CVRU"),ChatRequest.parse("open chat with Aman Junior CVRU"))
    }

    @Test fun distinguishAppFromChat() {
        assertTrue(CommandFeedback.openWhatsApp("open WhatsApp"))
        assertTrue(CommandFeedback.openWhatsApp("व्हाट्सएप खोलो"))
        assertFalse(CommandFeedback.openWhatsApp("WhatsApp"))
        assertFalse(CommandFeedback.openWhatsApp("open WhatsApp chat with Aman"))
        assertFalse(CommandFeedback.openWhatsApp("WhatsApp मत खोलो"))
    }

    @Test fun firstFiveRows() {
        for ((i,s) in listOf("पहला मैसेज खोलो","दूसरी चैट खोलो","open third chat","चौथा मैसेज खोल दो","open fifth WhatsApp chat").withIndex())
            assertEquals(s,ChatRequest(position=i+1),ChatRequest.parse(s))
    }

    @Test fun avoidWrongActions() {
        for (s in listOf("WhatsApp kholo","open WhatsApp","don't open chat with Aman","अमन की चैट मत खोलो","open messages",
            "send a message to Aman saying open chat","अमन को मैसेज भेजो कि मैं आ रहा हूं","open camera","open WhatsApp settings"))
            assertNull(s,ChatRequest.parse(s))
    }

    @Test fun successNeedsConversationAndCorrectTitle() {
        assertFalse(ChatRequest.verified(null,"Aman",null,true))
        assertFalse(ChatRequest.verified("Aman","Aman",null,false))
        assertFalse(ChatRequest.verified("Aman Junior","Aman",null,true))
        assertTrue(ChatRequest.verified("Aman Junior","Aman Junior",null,true))
        assertTrue(ChatRequest.verified("+91 90000 00001","Aman","+919000000001",true))
    }

    @Test fun localFeedbackForDeviceRequestsOnly() {
        for (s in listOf("open WhatsApp","व्हाट्सएप में अमन का मैसेज खोलो","स्क्रीनशॉट लो","open downloads"))
            assertTrue(s,CommandFeedback.local(s))
        for (s in listOf("What is a screenshot?","How do I open WhatsApp?","मौसम कैसा है"))
            assertFalse(s,CommandFeedback.local(s))
    }

    @Test fun naturalScreenshotSpeech() {
        for (s in listOf("इसका स्क्रीनशॉट ले लो","इस स्क्रीन का एक स्क्रीन शॉट खींच दो","एक स्क्रीनशॉट ले ले","take the screen-shot","स्क्रीनशॉट कैप्चर करो"))
            assertEquals(s,CaptureCommand(CaptureOp.PHOTO),CaptureCommand.parse(s))
        assertNull(CaptureCommand.parse("इसका स्क्रीनशॉट मत लेना"))
    }
}
