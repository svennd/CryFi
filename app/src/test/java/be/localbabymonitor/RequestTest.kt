package be.localbabymonitor

import org.junit.Assert.*
import org.junit.Test

class RequestTest {
    @Test fun validatesPrivateRequests() {
        val good = "1 " + "a".repeat(32) + " 1800000000 start"
        assertEquals(Command.start, Request.parse(good,1800000001).command)
        for (text in listOf(good+" extra",good.replace("start","shell"), good.drop(1),good.repeat(3)))
            assertThrows(IllegalArgumentException::class.java) { Request.parse(text,1800000001) }
        for (time in listOf(1799999999L,1800000016L))
            assertThrows(IllegalArgumentException::class.java) { Request.parse(good,time) }
    }
}
