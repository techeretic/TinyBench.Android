package tools.tinybench.android

import org.junit.Assert.assertEquals
import org.junit.Test
import tools.tinybench.android.core.PhotoMark
import tools.tinybench.android.core.PhotoMark.Place

/** The website's own cases. */
class PhotoMarkTest {
    @Test fun findsTheCorner() {
        assertEquals(10.0 to 10.0, Place.TOP_LEFT.corner(1000.0, 800.0, 100.0, 50.0, 10.0))
        assertEquals(450.0 to 375.0, Place.MIDDLE.corner(1000.0, 800.0, 100.0, 50.0, 10.0))
        assertEquals(890.0 to 740.0, Place.BOTTOM_RIGHT.corner(1000.0, 800.0, 100.0, 50.0, 10.0))
    }

    @Test fun wrapsAtSpaces() {
        fun wrap(text: String) = PhotoMark.wrap(text, 9.0) { it.length.toDouble() }
        assertEquals(listOf("one two", "three"), wrap("one  two three"))
        assertEquals(listOf("a", "extraordinary", "b"), wrap("a extraordinary b"))
        assertEquals(listOf(""), wrap(""))
    }
}
