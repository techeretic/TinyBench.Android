package tools.tinybench.android

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WordsTest {
    /** People only see an app. Tools may still speak of someone's own website, such as Favicon Generator. */
    @Test fun theAppDoesNotMentionItsWebsite() {
        val files = File("src/main/res/values").listFiles { file -> file.name.startsWith("strings") }!!
        assertTrue(files.size > 5)
        val mention = Regex("tinybench\\s*\\.?\\s*tools|\\b(?:the|our|this) (?:web ?)?site\\b", RegexOption.IGNORE_CASE)
        val found = files.flatMap { it.readLines() }.filter { "<string" in it || "<item" in it }.filter { mention.containsMatchIn(it) }
        assertEquals(emptyList<String>(), found)
    }
}
