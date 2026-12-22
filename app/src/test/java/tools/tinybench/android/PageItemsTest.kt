package tools.tinybench.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tools.tinybench.android.core.FoldedText
import tools.tinybench.android.core.Frame
import tools.tinybench.android.core.PageItems
import tools.tinybench.android.core.PageSize

class PageItemsTest {
    private val size = PageSize(300f, 400f)
    private val frame = Frame(10f, 10f, 110f, 60f)
    private val one = PageItems<String>().add("a", 1, frame, size)

    @Test fun staysOnThePage() {
        assertEquals(Frame(200f, 350f, 300f, 400f), one.move(1, 900f, 900f, size).all[0].frame)
        assertEquals(Frame(0f, 0f, 100f, 50f), one.move(1, -900f, -900f, size).all[0].frame)
        assertEquals(Frame(10f, 10f, 300f, 400f), one.pull(1, 900f, 900f, false, size).all[0].frame)
        assertEquals(Frame(10f, 10f, 16f, 16f), one.pull(1, 0f, 0f, false, size).all[0].frame)
        val shape = one.pull(1, 210f, 110f, true, size).all[0].frame
        assertEquals(2f, shape.width / shape.height, 0.001f)
        assertEquals(300f, one.scale(1, 99f, size).all[0].frame.width, 0.01f)
    }

    @Test fun cutsWhatGoesPastTheEdge() {
        val cut = PageItems<String>().addCut("b", listOf(PageItems.Cut(2, Frame(-20f, 50f, 40f, 70f), size), PageItems.Cut(2, Frame(500f, 500f, 600f, 600f), size)))
        assertEquals(Frame(0f, 50f, 40f, 70f), cut.all[0].frame)
        assertEquals(Frame(294f, 394f, 300f, 400f), cut.all[1].frame)
        assertNull(cut.selection)
        assertEquals("one step", 0, cut.undo().all.size)
    }

    @Test fun undoesADragAsAWhole() {
        val moved = one.beginDrag().move(1, 5f, 0f, size).move(1, 5f, 0f, size).endDrag()
        assertEquals(20f, moved.all[0].frame.left)
        assertEquals(frame, moved.undo().all[0].frame)
        assertEquals("nothing moved after all", one, one.beginDrag().endDrag())
        val gone = one.remove(1)
        assertNull(gone.selection)
        assertEquals(1, gone.undo().all.size)
        assertFalse(gone.undo().undo().canUndo)
    }

    @Test fun findsWordsWithoutCapitalsAndAccents() {
        fun finds(text: String, words: String) = FoldedText(text).matches(FoldedText.pattern(words)).map { text.substring(it) }
        assertEquals(listOf("JOSÉ"), finds("Dr. JOSÉ!", " jose "))
        assertEquals(listOf("o\uFB03ce"), finds("the o\uFB03ce", "office"))
        assertEquals(listOf("Straße"), finds("Straße 1", "strasse"))
        assertEquals(listOf("agree-\nment"), finds("agree-\nment", "agreement"))
        assertEquals(listOf("two\nwords"), finds("two\nwords", "two words"))
        assertEquals(listOf("1234 5678 90"), finds("no 1234 5678 90", "1234567890"))
        assertEquals("too short to be sure", emptyList<String>(), finds("no 12 34", "1234"))
        assertEquals(2, finds("aaaa", "aa").size)
        assertTrue(FoldedText.pattern(" \n ").isEmpty())
    }
}
