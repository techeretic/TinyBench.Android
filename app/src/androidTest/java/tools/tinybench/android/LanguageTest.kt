package tools.tinybench.android

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import tools.tinybench.android.core.text.LetterCase
import tools.tinybench.android.core.text.SlugMaker
import tools.tinybench.android.core.text.TextCounts

/** What Android's own knowledge of languages decides: where words, characters and sentences end. A computer's Java finds others. */
@RunWith(AndroidJUnit4::class)
class LanguageTest {
    private fun words(text: String) = buildList<String> { TextCounts.eachWord(text) { start, end -> add(text.substring(start, end)) } }

    @Test fun wordsAsPeopleCountThem() {
        assertEquals(listOf("Pi", "is", "3.14", "e.g", "1,000.50"), words("Pi is 3.14, e.g. 1,000.50"))
        assertEquals(listOf("I", "don't", "it’s", "O'Neil"), words("I don't, it’s O'Neil"))
        assertEquals(listOf("a", "well-known", "state‑of‑the‑art", "thing"), words("a well-known state\u2011of\u2011the\u2011art thing"))
        assertEquals(listOf("one", "two", "three", "four", "five"), words("one - two — three--four, -five-"))
        assertEquals(listOf("Hi", "there"), words("Hi 👨‍👩‍👧 there 😀😀 & * …"))
    }

    @Test fun otherScripts() {
        assertEquals(listOf("我", "喜欢", "吃", "苹果"), words("我喜欢吃苹果。"))
        assertTrue("東京" in words("東京に行く"))
        assertTrue(words("ฉันชอบกินข้าว").size > 1)
        assertEquals(listOf("안녕하세요", "세계"), words("안녕하세요 세계"))
        assertEquals(2, words("שלום עולם").size)
        assertEquals(listOf("नमस्ते", "दुनिया"), words("नमस्ते दुनिया"))
        assertEquals(3, TextCounts.of("我喜欢吃苹果。你呢？很好！").sentences)
        assertEquals(2, TextCounts.of("नमस्ते दुनिया। कैसे हो?").sentences)
        assertEquals(listOf(TextCounts.Used("ёлка", 3)), TextCounts.of("Ёлка ёлка ЁЛКА").mostUsed)
    }

    @Test fun charactersAsPeopleSeeThem() {
        assertEquals(3, TextCounts.of("👨‍👩‍👧👍🏽🇳🇱").characters)
        assertEquals(2, TextCounts.of("e\u0301é").characters)
        assertEquals(4, TextCounts.of("a\u00A0b\u3000c\r\nd").charactersWithoutSpaces)
        val only = TextCounts.of("👍")
        assertEquals(listOf(0, 0, 1), listOf(only.words, only.sentences, only.paragraphs))
    }

    @Test fun sentencesEndWithASentence() {
        assertEquals(2, TextCounts.of("Pi is 3.14, e.g. in a circle. Dr. Smith agreed.").sentences)
        assertEquals(2, TextCounts.of("Wait... what?! Yes!").sentences)
        assertEquals(1, TextCounts.of("This sentence goes\non over three\nlines.").sentences)
        assertEquals(2, TextCounts.of("A title\n\nA sentence. ***").sentences)
    }

    @Test fun lettersOfOtherScripts() {
        assertEquals("κόσμος οδός", LetterCase.LOWER.convert("ΚΌΣΜΟΣ ΟΔΌΣ"))
        assertEquals("κοσμος-οδος", SlugMaker().slug("ΚΌΣΜΟΣ ΟΔΟΣ"))
    }
}
