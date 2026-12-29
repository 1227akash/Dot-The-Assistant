package com.akash.dot

import com.akash.dot.skydive.*
import org.junit.Assert.*
import org.junit.Test

class PrecisionTest {
    @Test fun destinationBelongsToCommand() {
        for (phrase in listOf("स्क्रीनशॉट लेकर यहाँ भेजो","स्क्रीनशॉट लेके इसी ऐप में भेज दे","take a screenshot and send it here"))
            assertEquals(phrase,CaptureCommand(CaptureOp.PHOTO,null,Destination.CURRENT),CaptureCommand.parse(phrase))
        assertEquals(Destination.CURRENT,CaptureCommand.parse("यहाँ भेजो")?.destination)
        assertEquals(Destination.CURRENT,CaptureCommand.parse("इसे यहां भेज दे")?.destination)
        assertEquals(Destination.INSTAGRAM,CaptureCommand.parse("स्क्रीनशॉट ले के इंस्टा पे भेज दे")?.destination)
        assertEquals(Destination.WHATSAPP,CaptureCommand.parse("स्क्रीनशॉट लेकर व्हाट्सएप पर भेजो")?.destination)
        assertEquals(CaptureCommand(CaptureOp.PHOTO,"अमन",Destination.INSTAGRAM),
            CaptureCommand.parse("स्क्रीनशॉट लेकर इंस्टाग्राम पर अमन को भेजो"))
        assertNull(CaptureCommand.parse("स्क्रीनशॉट ले के इंस्टा पर मत भेजो"))
        assertNull(CaptureCommand.parse("स्क्रीनशॉट ले के इंस्टा पर व्हाट्सएप में भेजो"))
    }

    @Test fun braveTabIntent() {
        for (s in listOf("ब्रेव ब्राउज़र खोल के टैब खोलो","Brave browser में टैब खोल दो","open tabs in Brave","Brave browser khol ke tab kholo","टैब खोलो"))
            assertTrue(s,ExactTarget.spoken(s)?.let(ExactTarget::isTab) == true)
        assertEquals("नया टैब",ExactTarget.spoken("ब्रेव में नया टैब खोलो"))
        assertEquals("tabs",ExactTarget.spoken("open tabs"))
        assertNull(ExactTarget.spoken("टैब मत खोलो"))
    }

    @Test fun noNeighbourOrSubstring() {
        assertFalse(ExactTarget.matches("टैब","Downloads","","download_button",true))
        assertFalse(ExactTarget.matches("tabs","New tab","","new_tab_button",true))
        assertFalse(ExactTarget.matches("tab","Table","","",false))
        assertFalse(ExactTarget.matches("Mail","Gmail","","mail_icon",false))
        assertTrue(ExactTarget.matches("टैब","7","Switch tabs, 7 open tabs","tab_switcher_button",true))
        assertTrue(ExactTarget.matches("new tab","","New tab","new_tab_button",true))
        assertTrue(ExactTarget.matches("Travel","","Travel","",false))
        assertEquals("travel",ExactTarget.spoken("Travel पर क्लिक करो"))
    }
}
