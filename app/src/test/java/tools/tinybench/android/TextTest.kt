package tools.tinybench.android

import java.security.MessageDigest
import java.text.Normalizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import tools.tinybench.android.core.text.LetterCase
import tools.tinybench.android.core.text.LoremIpsum
import tools.tinybench.android.core.text.SlugMaker
import tools.tinybench.android.core.text.TextCleaner
import tools.tinybench.android.core.text.TextFile
import tools.tinybench.android.core.text.TextProblem

class TextTest {
    private fun all(text: String) = LetterCase.entries.map { it.convert(text) }

    @Test fun casesAsOnTheSite() {
        assertEquals(listOf(
            "THE QUICK BROWN FOX JUMPS OVER THE LAZY DOG", "the quick brown fox jumps over the lazy dog", "The Quick Brown Fox Jumps Over the Lazy Dog",
            "The quick brown fox jumps over the lazy dog", "theQuickBrownFoxJumpsOverTheLazyDog", "TheQuickBrownFoxJumpsOverTheLazyDog",
            "the_quick_brown_fox_jumps_over_the_lazy_dog", "the-quick-brown-fox-jumps-over-the-lazy-dog", "THE_QUICK_BROWN_FOX_JUMPS_OVER_THE_LAZY_DOG",
            "the.quick.brown.fox.jumps.over.the.lazy.dog", "tHe qUiCk bRoWn fOx jUmPs oVeR ThE LaZy dOg",
        ), all("the quick brown fox jumps over the lazy dog"))
        assertEquals(listOf("parse", "HTTP", "Response2", "Json", "my", "file", "name", "v3"), LetterCase.words("parseHTTPResponse2Json my-file_name.v3"))
        for (case in LetterCase.entries) {
            assertEquals(case.title, case.convert(case.title))
            assertEquals("", case.convert("") + case.beginning("") + case.beginning(" \n\n\t"))
            assertEquals("\n\n", case.convert("\n\n"))
        }
    }

    @Test fun titlesAndSentences() {
        val title = LetterCase.TITLE
        assertEquals("The Lord of the Rings", title.convert("THE LORD OF THE RINGS"))
        assertEquals("Of Mice and Men\nTo Kill a Mockingbird", title.convert("of mice and men\nto kill a mockingbird"))
        assertEquals("Don't, It’s the 3rd State-of-the-Art", title.convert("don't, it’s the 3rd state-of-the-art"))
        assertEquals("“The 'End' of 'the' Road” 'Tis", title.convert("“the 'end' of 'the' road” 'tis"))
        val sentence = LetterCase.SENTENCE
        assertEquals("Hello there. Is it warm? Yes! 3.5 kg of it.", sentence.convert("HELLO THERE. IS IT WARM? YES! 3.5 kg OF IT."))
        assertEquals("“Hi.” She left. (Then) back", sentence.convert("“hi.” she left. (then) back"))
        assertEquals("One\ntwo.\nThree\n \nFour", sentence.convert("one\ntwo.\nthree\n \nfour"))
        assertEquals("🍅 Tomatoes. 🌱 Beans", sentence.convert("🍅 tomatoes. 🌱 beans"))
        assertEquals("firstName\n\nlastName", LetterCase.CAMEL.convert("first name\n\nlast name"))
    }

    @Test fun otherLetters() {
        assertEquals("STRASSE CAFÉ FIN", LetterCase.UPPER.convert("straße café ﬁn"))
        assertEquals("Ssa Élan Fin E\u0301lan ǅep", LetterCase.TITLE.convert("ßa élan ﬁn e\u0301lan ǆep"))
        assertEquals("οδος σας", LetterCase.LOWER.convert("ΟΔΟΣ ΣΑΣ"))
        assertEquals("οδος_σας", LetterCase.SNAKE.convert("ΟΔΟΣ ΣΑΣ"))
        assertEquals("приветМир", LetterCase.CAMEL.convert("привет, мир"))
        for (text in listOf("我喜欢吃苹果。", "नमस्ते दुनिया", "שלום עולם", "مرحبا بالعالم", "می\u200Cخواهم", "👨‍👩‍👧👍🏽🇳🇱❤️")) {
            for (case in listOf(LetterCase.UPPER, LetterCase.LOWER, LetterCase.TITLE, LetterCase.SENTENCE)) assertEquals(text, case.convert(text))
        }
        assertEquals("नमस्ते_दुनिया", LetterCase.SNAKE.convert("नमस्ते दुनिया"))
        assertEquals("می\u200Cخواهم_بروم", LetterCase.SNAKE.convert("می\u200Cخواهم بروم"))
        assertEquals("i_you_e\u0301t", LetterCase.SNAKE.convert("I ❤️ you 👨‍👩‍👧, e\u0301t"))
    }

    @Test fun theBeginningIsThatOfTheWhole() {
        val long = "\n  " + "The tomatoes need water. AND the ΟΔΟΣ, too!\nMore of it. ".repeat(50)
        for (case in LetterCase.entries) for (text in listOf(long, "\n short Text\n")) {
            val beginning = case.beginning(text)
            assertTrue(beginning.length in 1..101 && beginning.endsWith("…") == (text == long))
            assertTrue(case.convert(text).trim().startsWith(beginning.removeSuffix("…")))
        }
        assertEquals("aB\n\ncD…", LetterCase.CAMEL.beginning("a b\n\nc d\ne f"))
        assertEquals("aB\ncD\neF", LetterCase.CAMEL.beginning("a b\nc d\ne f\n \n"))
    }

    // Text Cleaner

    private val none = TextCleaner(collapsesSpaces = false, trims = false, dropsEmptyLines = false, dropsDuplicates = false)
    private val byCode = Comparator<String> { one, other -> one.compareTo(other, ignoreCase = true) }
    private fun clean(text: String, cleaner: TextCleaner) = cleaner.clean(text, byCode).text

    @Test fun cleansAsOnTheSite() {
        val sample = "  banana  \napple\n\nBanana\ncherry   pie\napple\n<b>bold</b> “quoted”\n"
        assertEquals(TextCleaner.Clean("banana\napple\nBanana\ncherry pie\n<b>bold</b> “quoted”", 8, 5), TextCleaner().clean(sample, byCode))
        val all = TextCleaner(ignoresCapitals = true, stripsTags = true, straightensQuotes = true, order = TextCleaner.Order.Z_TO_A, numbers = true)
        assertEquals("1. cherry pie\n2. bold \"quoted\"\n3. banana\n4. apple", clean(sample, all))
        assertEquals("1. apple\n2. banana\n3. bold \"quoted\"\n4. cherry pie", clean(sample, all.copy(reverses = true)))
        assertEquals(TextCleaner.Clean(), TextCleaner(numbers = true).clean("", byCode))
        assertEquals(TextCleaner.Clean("", 3, 0), TextCleaner(numbers = true).clean(" \n\t\n\u3000", byCode))
        assertEquals("1. \n2. ", clean("\n", TextCleaner(numbers = true, dropsEmptyLines = false)))
    }

    @Test fun eachStepAlone() {
        assertEquals("a\n\n", clean("a\n\n", none))
        assertEquals("a\nb\n😀", clean(" a \n\u00A0\uFEFFb\u3000\n😀 ", none.copy(trims = true)))
        assertEquals("a b c\td\u00A0\u00A0e", clean("a  b \t c\td\u00A0\u00A0e", none.copy(collapsesSpaces = true)))
        assertEquals("a\nb", clean("a\n \n\nb", none.copy(dropsEmptyLines = true)))
        assertEquals("a\n\nA\n\nb", clean("a\n\nA\na\n\nb", none.copy(dropsDuplicates = true)))
        assertEquals("'a' 'b' \"c\" \"d\" «e» 9′", clean("‘a’ ‚b‛ “c” „d‟ «e» 9′", none.copy(straightensQuotes = true)))
        assertEquals("c\nb\na", clean("a\nb\nc", none.copy(reverses = true)))
        assertTrue(clean(List(10) { "x" }.joinToString("\n"), none.copy(numbers = true)).endsWith(" 9. x\n10. x"))
        assertEquals("a\nb\nc\n\nd", clean("a\r\nb\rc\n\rd", none))
        assertEquals("ΟΔΟΣ\nПривет\n東京\n👩‍👩‍👧\n👩‍👩‍👦", clean("ΟΔΟΣ\nοδος\nПривет\nПРИВЕТ\n東京\n東京\n👩‍👩‍👧\n👩‍👩‍👧\n👩‍👩‍👦", none.copy(dropsDuplicates = true, ignoresCapitals = true)))
        assertEquals("caf\u00E9", clean("caf\u00E9\ncafe\u0301", none.copy(dropsDuplicates = true)))
        assertEquals("b\nApple\napple\nAPPLE", clean("Apple\napple\nb\nAPPLE", none.copy(order = TextCleaner.Order.Z_TO_A)))
    }

    @Test fun tags() {
        val tags = none.copy(stripsTags = true)
        assertEquals("Hi é😀\nend", clean("<p>Hi <a href=\"x\">é😀</a></p>\n<br\n/>end", tags))
        assertEquals("1 < 2", clean("1 < 2", tags))
        val random = java.util.Random(5)
        repeat(2000) {
            val text = String(CharArray(random.nextInt(15)) { "<<>>a\né"[random.nextInt(7)] })
            var site = text
            while (true) site = Regex("<[^>]*>").replaceFirst(site, "").also { if (it == site) return@repeat assertEquals(site, clean(text, tags)) }
        }
        for (text in listOf("<".repeat(1_000_000), "<".repeat(1_000_000) + ">", "<>".repeat(500_000), ">" + "<a ".repeat(300_000))) clean(text, tags)
        val lines = List(20000) { "Line ${it * 7919 % 20000} é “x”  y" }.joinToString("\n")
        assertThrows(Stopped::class.java) { TextCleaner(order = TextCleaner.Order.A_TO_Z).clean(lines, byCode) { throw Stopped() } }
    }

    // Slug Generator

    private fun maker(separator: String = "-", how: String = "l", longest: Int = 0) =
        SlugMaker(SlugMaker.Separator.entries.first { it.sign == separator }, 'l' in how, 'd' in how, longest)

    @Test fun slugsAsOnTheSite() {
        val cases = cases("Slug")
        assertTrue(cases.size > 300)
        val wrong = cases.filter { maker(it["separator"]!!.text!!, it["how"]!!.text!!, it["longest"]!!.number!!.toInt()).slug(it["title"]!!.text!!) != it["slug"]!!.text }
        assertEquals("", wrong.joinToString("\n") { "$it gave ${maker(it["separator"]!!.text!!, it["how"]!!.text!!, it["longest"]!!.number!!.toInt()).slug(it["title"]!!.text!!)}" })
    }

    @Test fun signsStayOnTheirLetter() {
        for ((title, slug) in listOf(
            "हिन्दी में लिखें" to "हिन्दी-में-लिखें", "क्\u200Dष और क़लम" to "क्ष-और-क़लम", "ภาษาไทย ที่นี่" to "ภาษาไทย-ที่นี่", "தமிழ் மொழி" to "தமிழ்-மொழி", "ガイドブック が" to "ガイドブック-が",
            "ｶﾞｲﾄﾞ" to "ガイド", "한국어 제목" to "한국어-제목", "أحمد مُحَمَّد" to "أحمد-مُحَمَّد", "שָׁלוֹם" to "שָׁלוֹם", "葛\uDB40\uDD00城市" to "葛城市",
        )) assertEquals(Normalizer.normalize(slug, Normalizer.Form.NFC), maker().slug(title))
        assertEquals("𠮷𠮷", maker(longest = 2).slug("𠮷𠮷𠮷"))
        assertEquals("𠮷", maker(longest = 1).slug("𠮷"))
        assertEquals("한국", maker(longest = 2).slug("한국어"))
        assertEquals("cafe", maker(longest = 5).slug("Café au lait"))
    }

    @Test fun oneSlugForEachLine() {
        val slugs = maker().slugs("One Two\r\n\n  \n🍅!\nCafé\n")
        assertEquals(listOf("one-two", "cafe"), slugs.text.split('\n').filter { it.isNotEmpty() })
        assertTrue(slugs.first == listOf("one-two", "cafe") && slugs.count == 2 && slugs.skipped == 1)
        assertEquals("a\n\n\nb", maker().slugs("a\n\n🍅\nb").text)
        for (empty in listOf("", "\n\n", " \n")) assertEquals(SlugMaker.Slugs(), maker().slugs(empty))
        assertEquals(SlugMaker.Slugs(skipped = 2), maker().slugs("🍅\n!!"))
        val made = maker(how = "ld", longest = 20).slugs("How to grow tomatoes in a small garden\nThe Café & the Bar")
        assertEquals(made, maker(how = "ld", longest = 20).slugs(made.text))
        for (word in listOf("ガイドブック", "한국어", "नि")) assertEquals(maker().slug(word).repeat(100_000), maker().slug(word.repeat(100_000)))
        assertThrows(Stopped::class.java) { maker().slugs("a\nb") { throw Stopped() } }
    }

    // Lorem Ipsum Generator

    private fun lorem(unit: LoremIpsum.Unit, count: Int = unit.usual, classic: Boolean = true, tags: Boolean = false, seed: Int = 7) =
        LoremIpsum(unit, count, classic, tags, seed).make()

    @Test fun loremAsOnTheSite() {
        assertEquals(
            "Lorem ipsum dolor sit amet, consectetur adipiscing elit, sed do eiusmod tempor incididunt ut labore et dolore magna aliqua. Nisi deserunt velit eget risus pretium. " +
                "Elit nulla quam lacus excepteur varius sem duis eiusmod nulla eu nisi malesuada quis. Maecenas tempor pretium pretium varius lacus mollis tincidunt aliquip mollit magna " +
                "mollit nisl. Tempor culpa ut risus nec in pretium, eiusmod odio nulla donec aenean vulputate commodo eros.",
            lorem(LoremIpsum.Unit.SENTENCES, 5).text,
        )
        assertEquals("<p>nullam dolor sollicitudin eu augue minim commodo irure ex ipsum ad etiam</p>", lorem(LoremIpsum.Unit.WORDS, 12, false, true, 999_999_999).text)
        for ((made, print) in listOf(
            lorem(LoremIpsum.Unit.PARAGRAPHS, 200, tags = true) to "d01eaef5b14fa6c4f6f0e1f37efc6c68e8d3d0d3356251694b04e1a94ccc673f",
            lorem(LoremIpsum.Unit.SENTENCES, 200, false, seed = 2_147_483_647) to "19f7539f14d42bbe7f6ae3861fc6a6658baad191a5e325c04ce2453a4f40bf8f",
            lorem(LoremIpsum.Unit.WORDS, 5000, seed = 42) to "3110c70f6c4881b492b644a7bf17003fb483a9b96f213f1bd32e94d3572c9d20",
        )) assertEquals(print, MessageDigest.getInstance("SHA-256").digest(made.text.toByteArray()).joinToString("") { "%02x".format(it) })
    }

    @Test fun loremAsMuchAsAskedFor() {
        for (count in listOf(1, 2, 7, 8, 9, 199, 200)) for (classic in listOf(true, false)) {
            assertEquals(count, lorem(LoremIpsum.Unit.WORDS, count, classic).text.split(' ').size)
            assertEquals(count, lorem(LoremIpsum.Unit.SENTENCES, count, classic).text.count { it == '.' || it == '?' })
            assertEquals(count, lorem(LoremIpsum.Unit.PARAGRAPHS, count, classic).text.split("\n\n").size)
        }
        for (unit in LoremIpsum.Unit.entries) {
            val plain = lorem(unit, 20)
            val tagged = lorem(unit, 20, tags = true)
            assertEquals(plain.text, tagged.text.replace("<p>", "").replace("</p>", ""))
            assertTrue(plain.words == tagged.words && plain.words == plain.text.split(Regex("\\s+")).size)
            assertEquals(plain.text, lorem(unit, 20).text)
            assertNotEquals(plain.text, lorem(unit, 20, seed = 8, classic = false).text)
            assertEquals(lorem(unit, unit.most), lorem(unit, Int.MAX_VALUE))
            assertEquals(lorem(unit, 1), lorem(unit, -4))
        }
        for ((typed, number) in listOf("250" to 250, "" to 0, "abc" to 0, " 12 " to 12, "5,000" to 5000, "٢٥" to 25, "１" to 1, "🍅4" to 4, "007" to 7, "9".repeat(100) to 1_000_000)) {
            assertEquals(number, LoremIpsum.number(typed))
        }
    }

    // Files

    private fun problem(bytes: ByteArray) = assertThrows(TextProblem::class.java) { TextFile.text(bytes) }.kind

    @Test fun readsTextFiles() {
        val text = "Café in Łódź 😀, 東京\nשלום and a second line of plain words"
        for (charset in listOf(Charsets.UTF_8, Charsets.UTF_16, Charsets.UTF_16LE, Charsets.UTF_16BE)) assertEquals(text, TextFile.text(text.toByteArray(charset)))
        assertEquals("Hi 😀", TextFile.text("\uFEFFHi 😀".toByteArray()))
        assertEquals("one\ntwo\nthree\n", TextFile.text("one\r\ntwo\rthree\n".toByteArray()))
        assertEquals("", TextFile.text(ByteArray(0)))
        val old = "Le café est fermé à Noël, mais l’été est très bientôt là."
        assertEquals(old, TextFile.text(old.toByteArray(charset("windows-1252"))))
    }

    @Test fun whatIsNotText() {
        val picture = intArrayOf(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0x0D, 0x49, 0x48, 0x44, 0x52, 0, 0, 1)
        assertEquals(TextProblem.Kind.NOT_TEXT, problem(ByteArray(picture.size) { picture[it].toByte() }))
        assertEquals(TextProblem.Kind.NOT_TEXT, problem(ByteArray(5000) { (it * 7 % 255 + 1).toByte() }))
        assertEquals(TextProblem.Kind.TOO_BIG, problem(ByteArray(TextFile.MOST + 1)))
    }
}
