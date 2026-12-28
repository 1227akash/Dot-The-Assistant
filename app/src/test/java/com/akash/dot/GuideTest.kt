package com.akash.dot
import com.akash.dot.skydive.GuidePolicy
import com.akash.dot.skydive.GeminiToolMapper.Action
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class GuideTest {
    @Test fun lessons() {
        val steps = listOf("time","volume 40%","timer 10")
        val book = Lessons(Lessons(null).save("Focus",steps))
        assertEquals(steps,book.read("FOCUS"))
        assertTrue(Lessons(book.delete("focus")).names.isEmpty())
        assertThrows(IllegalArgumentException::class.java) { book.save("x", List(13){"time"}) }
    }
    @Test fun tutorCannotAct() {
        assertTrue(GuidePolicy.readOnly(Action.Dispatch("skydive_ink",JSONObject())))
        listOf("type_text","click","press_key","drag","future").forEach {
            assertFalse(GuidePolicy.readOnly(Action.Dispatch(it,JSONObject())))
        }
        assertFalse(GuidePolicy.readOnly(Action.CallContact("Aman")))
        assertFalse(GuidePolicy.readOnly(Action.OpenApp("Settings")))
    }
    @Test fun protection() {
        assertTrue(GuidePolicy.guarded(Action.TapText("Send message",false)))
        assertTrue(GuidePolicy.guarded(Action.GalleryAction("delete","photo")))
        assertTrue(GuidePolicy.guarded(Action.CallContact("Aman")))
        assertFalse(GuidePolicy.guarded(Action.TapText("Inbox",false)))
    }
}
