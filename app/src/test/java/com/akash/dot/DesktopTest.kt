package com.akash.dot
import org.junit.Assert.*
import org.junit.Test
class DesktopTest {
    @Test fun onlyKnownActions() {
        assertEquals("next",DesktopLink.resolve("Next slide"))
        assertNull(DesktopLink.resolve("cmd.exe"))
        assertNull(DesktopLink.resolve("calc\nlock"))
        assertEquals(9,DesktopLink.commands.values.distinct().size)
    }
}
