package com.akash.dot

import com.akash.dot.skydive.*
import java.nio.ByteBuffer
import org.junit.Assert.*
import org.junit.Test

class CaptureFixTest {
    @Test fun oneCommandUsesFreshImageAndOnlyTheSpokenName() {
        listOf(
            "स्क्रीनशॉट लेके व्हाट्स ऐप पर अमन को भेज दो",
            "स्क्रीनशॉट ले के व्हाट्सएप में अमन को भेज दे",
            "डॉट, स्क्रीनशॉट लेकर अमन को व्हाट्सऐप पर भेज दो।",
            "अमन को स्क्रीनशॉट लेकर व्हाट्सएप पे भेजो"
        ).forEach { assertEquals(it,CaptureCommand(CaptureOp.PHOTO,"अमन"),CaptureCommand.parse(it)) }
        for (s in listOf("screenshot le ke WhatsApp par Aman ko bhej do","take a screenshot and send it to Aman on WhatsApp"))
            assertEquals(s,CaptureCommand(CaptureOp.PHOTO,"Aman"),CaptureCommand.parse(s))
        assertNull(CaptureCommand.parse("स्क्रीनशॉट लेकर अमन को मत भेजो"))
    }

    @Test fun conversationalCommands() {
        assertEquals(CaptureOp.START,CaptureCommand.parse("स्क्रीन रिकॉर्डिंग चालू कर दे")?.op)
        assertEquals(CaptureOp.STOP,CaptureCommand.parse("रिकॉर्डिंग बंद कर दे")?.op)
        assertEquals(CaptureOp.PHOTO,CaptureCommand.parse("स्क्रीनशॉट ले ले")?.op)
    }

    @Test fun exactSingleRecipient() {
        fun matches(vararg titles: String) = MediaPreview.matches(titles.toSet(),"Aman Junior CVRU","+919000000001")
        assertTrue(matches("Aman Junior CVRU"))
        assertTrue(matches("+91 90000 00001"))
        assertFalse(matches())
        assertFalse(matches("Aman"))
        assertFalse(matches("Aman Junior CVRU","Ankit"))
    }

    @Test fun paddedFinalScanline() {
        val source = ByteBuffer.wrap(ByteArray(20) { it.toByte() })
        source.position(4)
        val pixels = CaptureBuffers.rgba(source,2,2,12)
        assertEquals(4,source.position())
        assertEquals(16,pixels.remaining())
        assertEquals(12,pixels.get(8).toInt())
        assertEquals(19,pixels.get(15).toInt())
        assertTrue(runCatching { CaptureBuffers.rgba(source,2,3,12) }.isFailure)
    }

    @Test fun alignedPortraitAndLandscapeProfiles() {
        val portrait = CaptureBuffers.sizes(540,1202)
        assertEquals(528 to 1200,portrait.first())
        assertEquals(portrait.map { it.second to it.first },CaptureBuffers.sizes(1202,540))
        assertTrue(portrait.all { it.first % 16 == 0 && it.second % 16 == 0 })
    }
}
