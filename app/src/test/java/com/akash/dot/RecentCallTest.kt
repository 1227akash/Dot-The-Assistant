package com.akash.dot

import com.akash.dot.CallRanking.Outgoing
import com.akash.dot.skydive.GeminiToolMapper
import com.akash.dot.skydive.GeminiToolMapper.ContactEntry
import org.junit.Assert.*
import org.junit.Test

class RecentCallTest {
    private val old = ContactEntry("Aman","9000000001")
    private val latest = ContactEntry("Aman Junior CVRU","+91 90000 00002")
    private val other = ContactEntry("Rahul","9000000003")
    private val calls = listOf(Outgoing(other.phone),Outgoing("9000000002")) + List(10) { Outgoing(old.phone) }

    @Test fun newestMatchingCallBeatsCountAndExactName() {
        for (query in listOf("अम","अमन","Am","Ama","AMAN","Aman Ju")) {
            val resolved = CallRanking.resolve(query,listOf(old,other,latest),calls)!!
            assertEquals(query,latest.phone,resolved.phone)
            assertTrue(GeminiToolMapper.directMatch(query,resolved))
        }
    }

    @Test fun identicalNamesAndSeveralNumbers() {
        val contacts = listOf(old,latest.copy(name="Aman"))
        assertEquals(latest.phone,CallRanking.resolve("aman",contacts,calls)?.phone)
        assertEquals(old.phone,CallRanking.resolve("aman",contacts,calls.reversed())?.phone)
        assertNull(CallRanking.resolve("aman",contacts,emptyList()))
    }

    @Test fun historyDeniedDoesNotGuessPartialOrAmbiguous() {
        assertNull(CallRanking.resolve("Am",listOf(old),emptyList()))
        assertNull(CallRanking.resolve("Aman",listOf(old,latest),emptyList()))
        assertEquals(latest.phone,CallRanking.resolve("अमन",listOf(latest),emptyList())?.phone)
        assertNull(CallRanking.resolve("man",listOf(old,latest),calls))
        assertNull(CallRanking.resolve("A",listOf(old,latest),calls))
    }

    @Test fun aliasAndCachedNames() {
        assertEquals(old.phone,CallRanking.resolve("Am",listOf(latest,old),calls,"Aman")?.phone)
        assertEquals(old.phone,CallRanking.resolve("Am",emptyList(),listOf(Outgoing(old.phone,"Aman")) )?.phone)
        assertEquals(old.phone,CallRanking.resolve("Aman",emptyList(),listOf(Outgoing(old.phone,"अमन कुमार")))?.phone)
        assertNull(CallRanking.resolve("Am",emptyList(),listOf(Outgoing("112","Aman"))))
        assertNull(CallRanking.resolve("Am",emptyList(),listOf(Outgoing("*123#","Aman"))))
    }

    @Test fun naturalHindiAndWakePhrase() {
        for (s in listOf("अम को कॉल कर दे","अम कॉल कर दे","डॉट, अम को फोन लगा","कॉल कर दे अम को","हे डॉट अम को कॉल लगा दो"))
            assertEquals(s,"अम",VoiceCommand.callTarget(s))
        assertEquals("Ama",VoiceCommand.callTarget("Hey Dot, Ama ko call kar de"))
        for (s in listOf("कॉल कर दे","कॉल कर दो","call kar de","फोन लगा दो","अम को कॉल मत कर","call history","call Aman and Rahul","send a message to Aman saying call Rahul"))
            assertNull(s,VoiceCommand.callTarget(s))
    }
}
