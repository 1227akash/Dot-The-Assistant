package com.akash.dot

import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test

class TinyTurnsTest {
    private val turns = TinyTurns()
    private val drafts = mutableListOf<String>()
    private val finals = mutableListOf<String>()
    private fun feed(json: String) = turns.read(JSONArray(json), { drafts.add(it) }, { finals.add(it) })

    @Test fun waitsForFinalEvenAfterEndPrediction() {
        feed("""[{"type":"partial","open":[{"text":"हे"}],"tail":[{"text":"डॉट"}]}]""")
        feed("""[{"type":"eou","p":0.91}]""")
        assertEquals(listOf("हे डॉट"), drafts)
        assertTrue(finals.isEmpty())
        feed("""[{"type":"commit","words":[{"text":"हे"},{"text":"डॉट"},{"text":"!","join":true}]},{"type":"partial","open":[],"tail":[]}]""")
        feed("""[{"type":"eou","p":0.99}]""")
        assertEquals(listOf("हे डॉट!"), finals)
    }

    @Test fun prefixAndContinuationFormOneCommand() {
        feed("""[{"type":"commit","words":[{"text":"Open"}]},{"type":"partial","open":[{"text":"the"}],"tail":[]}]""")
        feed("""[{"type":"eou","p":0.1}]""")
        assertTrue(finals.isEmpty())
        feed("""[{"type":"commit","words":[{"text":"Maps."}]}]""")
        assertEquals(listOf("Open Maps."), finals)
    }

    @Test fun discardDropsUnfinishedCommand() {
        feed("""[{"type":"commit","words":[{"text":"Call"}]},{"type":"partial","tail":[{"text":"Sam"}]}]""")
        turns.clear()
        feed("""[{"type":"commit","words":[{"text":"Hello."}]}]""")
        assertEquals(listOf("Hello."), finals)
    }

    @Test fun wakeRequiresExactNameAndBoundary() {
        assertEquals("Hey Dot open Maps", TinyTurns.normalizeWake("Hey, Dot! open Maps", "Hey Dot"))
        assertEquals("Hey Dot कैमरा खोलो", TinyTurns.normalizeWake("हे डॉट, कैमरा खोलो", "Hey Dot"))
        assertEquals("Hey doctor", TinyTurns.normalizeWake("Hey doctor", "Hey Dot"))
        assertEquals("Hey not", TinyTurns.normalizeWake("Hey not", "Hey Dot"))
        assertEquals("हे डॉट", TinyTurns.normalizeWake("हे डॉट", "My wake word"))
    }

    @Test fun languageChoice() {
        assertTrue(TinyTurns.hindi("hi-IN", "en"))
        assertTrue(TinyTurns.hindi("Device default", "hi"))
        assertFalse(TinyTurns.hindi("en-IN", "hi"))
        assertFalse(TinyTurns.hindi(null, "en"))
    }
}
