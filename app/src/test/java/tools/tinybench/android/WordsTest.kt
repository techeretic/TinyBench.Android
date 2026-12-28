package tools.tinybench.android

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WordsTest {
    /** People only see an app. Nothing goes online, so uploads need no mention. Tools may still speak of someone's own website, such as Favicon Generator. */
    @Test fun theAppDoesNotMentionItsWebsite() {
        val files = File("src/main/res").walk().filter { it.name.startsWith("strings") && it.extension == "xml" }.toList()
        assertTrue(files.size > 5)
        val mention = Regex("tinybench\\s*\\.?\\s*tools|\\b(?:the|our|this) (?:web ?)?site\\b|nothing is uploaded|bytes sent", RegexOption.IGNORE_CASE)
        val found = files.flatMap { it.readLines() }.filter { "<string" in it || "<item" in it }.filter { mention.containsMatchIn(it) }
        assertEquals(emptyList<String>(), found)
    }
}
