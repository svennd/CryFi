package be.localbabymonitor

import org.junit.Assert.*
import org.junit.Test

class UpdateTest {
    @Test fun tagsMatchPublishedVersionCodes() {
        assertEquals(1003L,releaseCode("v0.1.3"))
        assertEquals(2_099_999_999L,releaseCode("v2099.999.999"))
        assertTrue(releaseCode("v0.1.10")!! > releaseCode("v0.1.9")!!)
        assertTrue(releaseCode("v1.0.0")!! > releaseCode("v0.999.999")!!)
    }
    @Test fun otherTagsAreRejected() {
        for (tag in listOf("","0.1.3","v0.1","v0.1.3-beta","v0.1.1000","v0.1.3/../x")) assertNull(tag,releaseCode(tag))
    }
}
