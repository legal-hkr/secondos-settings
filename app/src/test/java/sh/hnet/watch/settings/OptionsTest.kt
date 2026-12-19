package sh.hnet.watch.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import sh.hnet.watch.settings.options.watchId

class OptionsTest {
    @Test fun aWatchIsToldByADigestOfItsNumber() {
        val id = watchId("ABC123")!!
        // Sixteen characters, as a file's name takes them; the same each time; nothing of the number in it
        assertTrue(Regex("[0-9a-f]{16}").matches(id))
        assertEquals(id, watchId("ABC123"))
        assertEquals(id, watchId(" ABC123 "))
        assertTrue("ABC123" !in id.uppercase())
        assertNotEquals(id, watchId("ABC124"))
    }

    @Test fun aWatchWithoutANumberHasNoId() {
        assertNull(watchId(null))
        assertNull(watchId(""))
        assertNull(watchId("unknown"))
    }
}
