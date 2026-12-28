package com.akash.dot
import org.junit.Assert.*
import org.junit.Test
class RecallTest {
    @Test fun languages() {
        listOf("What is my laptop?", "Mera laptop kya hai?", "मेरा laptop क्या है", "recall laptop").forEach {
            assertEquals("laptop",Recall.topic(it))
        }
        assertNull(Recall.topic("call Mom"))
    }
    @Test fun preserveValue() {
        assertEquals("Laptop" to "Win 11", Recall.remember("Yaad rakho Laptop = Win 11"))
        assertNull(Recall.remember("remember name = "))
    }
    @Test fun exactFirst() {
        assertEquals("user · A",Recall.answer("user",listOf("user data" to "B","user" to "A")))
    }
}
