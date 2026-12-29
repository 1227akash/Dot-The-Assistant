package com.akash.dot

import com.akash.dot.skydive.GeminiToolMapper
import com.akash.dot.skydive.GeminiToolMapper.ContactEntry
import com.akash.dot.skydive.GuidePolicy
import com.akash.dot.skydive.VideoActions
import com.akash.dot.skydive.SkydiveNodeFinder
import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject

class VideoCallTest {
    private val one = ContactEntry("Aman Junior CVRU","+91 90000 00001")
    private val two = ContactEntry("Aman","9000000002")

    @Test fun shortHindiCall() {
        assertEquals("अमन",VoiceCommand.callTarget("अमन को कॉल कर।"))
        assertEquals("Aman",VoiceCommand.callTarget("Aman ko call kar"))
        assertEquals("अमन",VoiceCommand.callTarget("कॉल कर अमन को"))
        assertTrue("aman" in CallRanking.names("अमन"))
        assertTrue("rahul" in CallRanking.names("राहुल"))
        assertTrue("priya" in CallRanking.names("प्रिया"))
        assertTrue("ajay" in CallRanking.names("अजय"))
        assertEquals(setOf("aman"),CallRanking.names("Aman"))
        assertNull(VoiceCommand.callTarget("अमन को कॉल मत कर"))
    }

    @Test fun frequentNumberWinsOverShorterLabel() {
        for (rows in listOf(listOf(one,two),listOf(two,one))) {
            val winner = CallRanking.choose("अमन",rows) { mapOf("9000000001" to 10,"9000000002" to 2) }!!
            assertEquals(one.name,winner.name)
            assertTrue(GeminiToolMapper.directMatch("अमन",winner))
        }
    }

    @Test fun doNotRankMessagesOrGuessTies() {
        val rows = listOf(one,two)
        assertNull(CallRanking.choose("Aman",rows) { emptyMap() })
        assertNull(CallRanking.choose("Aman",rows) { it.associateWith { 2 } })
        assertEquals(two,GeminiToolMapper.matchContact("Aman",rows))
    }

    @Test fun skipHistoryForUniqueNumbers() {
        val winner = CallRanking.choose("Aman",listOf(one,one.copy(phone="9000000001"))) { error("Unnecessary lookup") }
        assertEquals(one.phone,winner?.phone)
    }

    @Test fun youtubeQueries() {
        assertEquals("क्रिकेट",VideoActions.query("यूट्यूब पर क्रिकेट चलाओ"))
        assertEquals("cricket highlights",VideoActions.query("YouTube par cricket highlights chalao"))
        assertEquals("Hindi News",VideoActions.query("Play Hindi News on YouTube"))
        assertNull(VideoActions.query("pause youtube"))
        assertEquals(2,VideoActions.position("दूसरा वीडियो चलाओ"))
        assertEquals(1,VideoActions.position("play the first video"))
        assertNull(VideoActions.position("do not play first video"))
    }

    @Test fun selectRealCards() {
        assertTrue(VideoActions.score("क्रिकेट के नियम • 15 मिनट • 20 हजार व्यू","","क्रिकेट",true)>0)
        assertTrue(VideoActions.score("Travel diary • 12:23","","",false)>0)
        assertEquals(0,VideoActions.score("Sponsored • Travel diary • 12:23","","travel",true))
        assertEquals(0,VideoActions.score("More options for video","","",true))
        assertEquals(0,VideoActions.score("Travel diary • 12:23","","cricket",true))
        assertTrue(SkydiveNodeFinder.scoreNode("हिंदी – कहानी","",listOf("हिंदी कहानी"))>0)
    }

    @Test fun videoToolRules() {
        fun map(args: JSONObject) = GeminiToolMapper.map("select_video",args,1,1,1)
        assertTrue(map(JSONObject().put("youtube_search",true)) is GeminiToolMapper.Action.Invalid)
        assertTrue(map(JSONObject().put("index",0)) is GeminiToolMapper.Action.Invalid)
        val second = map(JSONObject().put("index",2))
        assertEquals(GeminiToolMapper.Action.Video("",2,false),second)
        assertTrue(GuidePolicy.guarded(second))
        assertFalse(GuidePolicy.readOnly(second))
    }
}
