package com.akash.dot

import com.akash.dot.skydive.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CaptureTest {
    @Test fun explicitScreenCommands() {
        for (s in listOf("take a screenshot","स्क्रीनशॉट ले लो","screenshot lo","स्क्रीन शॉट लो।"))
            assertEquals(s,CaptureOp.PHOTO,CaptureCommand.parse(s)?.op)
        for (s in listOf("screen recording on","स्क्रीन रिकॉर्डिंग चालू करो","record my screen","start screen recording"))
            assertEquals(s,CaptureOp.START,CaptureCommand.parse(s)?.op)
        for (s in listOf("stop recording","रिकॉर्डिंग बंद करो","screen recording off","recording band karo"))
            assertEquals(s,CaptureOp.STOP,CaptureCommand.parse(s)?.op)
    }

    @Test fun selectCorrectAttachment() {
        assertEquals(CaptureCommand(CaptureOp.SHARE_VIDEO,"Aman"),CaptureCommand.parse("send last recording to Aman"))
        assertEquals(CaptureCommand(CaptureOp.SHARE_PHOTO,"अमन"),CaptureCommand.parse("अमन को स्क्रीनशॉट भेजो"))
        assertEquals(CaptureCommand(CaptureOp.SHARE_PHOTO,"Aman"),CaptureCommand.parse("screenshot Aman ko bhejo"))
        assertEquals(CaptureCommand(CaptureOp.PHOTO,"Aman"),CaptureCommand.parse("take a screenshot and send it to Aman"))
        assertEquals(CaptureCommand(CaptureOp.SHARE_VIDEO),CaptureCommand.parse("share video"))
    }

    @Test fun pauseAndCallNotRecording() {
        for (s in listOf("pause","pause the video","वीडियो पॉज कर दो","video rok do","वीडियो रोक दो"))
            assertEquals(s,CaptureOp.PAUSE,CaptureCommand.parse(s)?.op)
        assertNull(CaptureCommand.parse("अमन को कॉल कर"))
        assertEquals("अमन",VoiceCommand.callTarget("अमन को कॉल कर"))
    }

    @Test fun pauseIsNotToggleOrUnrelatedAction() {
        assertTrue(VideoActions.pauseControl("Pause","player:id/exo_play_pause"))
        assertTrue(VideoActions.pauseControl("Pause video",""))
        assertFalse(VideoActions.pauseControl("Pause subscription","pause"))
        assertFalse(VideoActions.pauseControl("Play","play_pause"))
        assertFalse(VideoActions.pauseControl("Pause","upload"))
    }

    @Test fun noIndirectCapture() {
        for (s in listOf("don't start recording","स्क्रीनशॉट मत लो","note start recording",
            "Aman ko message bhejo ki stop recording","call Aman","open screenshots","stop","stop camera recording"))
            assertNull(s,CaptureCommand.parse(s))
        val tool = GeminiToolMapper.map("screen_capture",JSONObject(),1L,1,1)
        assertEquals(GeminiToolMapper.Action.Capture,tool)
        assertTrue(GuidePolicy.guarded(tool))
        assertFalse(GuidePolicy.readOnly(tool))
    }
}
