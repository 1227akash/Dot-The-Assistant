package com.akash.dot
import org.junit.Test
import org.junit.Assert.*

class DeveloperTest {
    @Test fun publicEndpointsOnly() {
        assertEquals("1227akash/Dot-The-Assistant",Developer.repo("https://github.com/1227akash/Dot-The-Assistant.git"))
        assertEquals("https://dot.onrender.com/",Developer.service("dot.onrender.com"))
        for (host in listOf("localhost","dot.vercel.app.invalid","x@a.vercel.app","a.vercel.app/test"))
            assertThrows(IllegalArgumentException::class.java) { Developer.service(host) }
        assertThrows(IllegalArgumentException::class.java) { Developer.repo("../bad") }
    }
    @Test fun responses() {
        assertEquals("#8 · test",Developer.summary("pulls","""[{"number":8,"title":"test"}]"""))
        assertEquals("CI · failure",Developer.summary("runs","""{"workflow_runs":[{"name":"CI","conclusion":"failure"}]}"""))
        assertEquals("abcdefg · Add",Developer.summary("commits","""[{"sha":"abcdefgh","commit":{"message":"Add"}}]"""))
        assertTrue(Developer.diagnose("NullPointerException").contains("null"))
    }
}
