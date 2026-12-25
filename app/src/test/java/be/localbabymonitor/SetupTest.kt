package be.localbabymonitor

import org.junit.Assert.*
import org.junit.Test

class SetupTest {
    @Test fun noDefaultRole() = assertNull(Setup().role)

    @Test fun eitherRoleCanBeCleared() {
        for (role in Role.entries) {
            val selected = Setup().choose(role)
            assertEquals(role, selected.role)
            assertEquals(Setup(), selected.reset())
        }
    }
}
