package com.akash.dot
import java.time.*
import org.junit.Assert.*
import org.junit.Test

class DailyTest {
    @Test fun rollsToTomorrow() {
        val now = ZonedDateTime.parse("2026-12-29T20:00:00+05:30")
        assertEquals(30,DailyRoutine.next(now,LocalTime.of(8,0)).dayOfMonth)
        assertEquals(29,DailyRoutine.next(now,LocalTime.of(21,0)).dayOfMonth)
        assertEquals(30,DailyRoutine.next(now,LocalTime.of(20,0)).dayOfMonth)
    }
    @Test fun onlySingleMediaAction() {
        assertEquals(40,DailyRoutine.volume("media volume 40%"))
        for (line in listOf("call Aman","media volume 101%","media volume 10%\ncall Aman","ring volume 20%"))
            assertNull(DailyRoutine.volume(line))
    }
}
