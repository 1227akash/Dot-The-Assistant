package com.akash.dot

import com.akash.dot.skydive.GeminiToolMapper
import com.akash.dot.skydive.GeminiToolMapper.ContactEntry
import com.akash.dot.skydive.PlaybackWindow
import org.junit.Assert.*
import org.junit.Test

class FastActionsTest {
    @Test fun rejectAmbiguousNames() {
        val contacts = listOf(ContactEntry("Aman Verma","1234"), ContactEntry("Aman Singh","1235"))
        assertNull(GeminiToolMapper.matchContact("Aman",contacts))
        assertNull(GeminiToolMapper.matchContact("Aman",contacts.reversed()))
        assertEquals("1235",GeminiToolMapper.matchContact("Aman Singh",contacts)?.phone)
        assertFalse(GeminiToolMapper.exactContact("Aman",contacts.first()))
    }

    @Test fun duplicateNumberVsDifferentNumbers() {
        val a = ContactEntry("अमन","+91 123-456")
        val b = a.copy(phone="+91123456")
        assertEquals(a,GeminiToolMapper.matchContact("अमन",listOf(a,b)))
        assertNull(GeminiToolMapper.matchContact("अमन",listOf(a,b.copy(phone="2345"))))
        assertNull(GeminiToolMapper.phone("*123#"))
        assertNull(GeminiToolMapper.phone("123;456"))
    }

    @Test fun speechAndNotes() {
        assertEquals(listOf("time","date","battery"),CommandPlan.parse("time aur phir date और फिर battery"))
        assertEquals(listOf("remember rule = time then battery"),CommandPlan.parse("remember rule = time then battery"))
        assertEquals(listOf("time","note call me then send"),CommandPlan.parse("time then note call me then send"))
    }

    @Test fun staleScheduleDoesNotFire() {
        assertFalse(DailyRoutine.validDelivery(1000,999,1001))
        assertFalse(DailyRoutine.validDelivery(0,0,10))
        assertFalse(DailyRoutine.validDelivery(1000,1000,900))
        assertTrue(DailyRoutine.validDelivery(1000,1000,1001))
    }

    @Test fun preservesLastWordAndInterrupts() {
        val window = PlaybackWindow()
        window.submitted(4800,0)
        assertTrue(window.draining(2399,100))
        assertFalse(window.draining(2400,100))
        window.submitted(960,101)
        assertTrue(window.draining(2400,102))
        assertFalse(window.draining(2400,3000))
        window.reset()
        assertFalse(window.draining(0,103))
    }

    @Test fun shortRepliesAndStartupThreshold() {
        assertFalse(PlaybackWindow.ready(0,true,true))
        assertTrue(PlaybackWindow.ready(480,false,true))
        assertFalse(PlaybackWindow.ready(960,false,false))
        assertTrue(PlaybackWindow.ready(3840,false,false))
    }

    @Test fun noAccidentalVolumeOrSpeakerChanges() {
        assertNull(LocalCommands.speakerCommand("speaker volume up"))
        assertNull(LocalCommands.volumeCommand("volume -10%"))
        assertNull(LocalCommands.volumeCommand("volume 1000%"))
        assertNull(LocalCommands.volumeCommand("volume 30% and 40%"))
        assertEquals(45,LocalCommands.volumeCommand("media volume 45%.")?.level)
    }

    @Test fun windowsResponsesAndProtection() {
        assertEquals("next",DesktopLink.resolve("Next slide."))
        assertNull(DesktopLink.acknowledgement(-1,"lock"))
        assertTrue(DesktopLink.acknowledgement('F'.code,"next")!!.contains("Focus"))
        for (value in listOf("123456", "पासवर्ड", "delete_button", "send_message","OTP")) {
            assertTrue(com.akash.dot.skydive.GuidePolicy.sensitive(value))
        }
    }
}
