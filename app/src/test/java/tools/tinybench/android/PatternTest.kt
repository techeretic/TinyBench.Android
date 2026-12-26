package tools.tinybench.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import tools.tinybench.android.core.data.Json
import tools.tinybench.android.core.pattern.Pattern
import tools.tinybench.android.core.pattern.PatternProblem
import tools.tinybench.android.core.pattern.PatternProblem.Kind
import tools.tinybench.android.core.text.FindReplace
import tools.tinybench.android.core.text.FindReplace.Rule

class PatternTest {
    private fun pattern(find: String, replace: String = "", id: Int = 0) = Rule(id, find, replace, isPattern = true)
    private fun problem(find: String, text: String = "aab", seconds: Double = 5.0) = FindReplace(listOf(pattern(find))).run(text, seconds).steps[0].problem
    private fun replaced(find: String, replace: String, text: String) = FindReplace(listOf(pattern(find, replace))).run(text).text

    @Test fun replacesAsOnTheSite() {
        val cases = cases("FindReplace")
        assertTrue(cases.size > 200)
        val wrong = cases.mapNotNull { case ->
            val how = case["how"]!!.text!!
            val rule = Rule(find = case["find"]!!.text!!, replace = case["replace"]!!.text!!, isPattern = 'r' in how, matchesCase = 'c' in how, wholeWords = 'w' in how)
            val result = FindReplace(listOf(rule), 'e' in how).run(case["text"]!!.text!!)
            val count = if (result.steps[0].problem == null) result.steps[0].count else -1
            if (result.text == case["output"]!!.text && count == case["count"]!!.number!!.toInt()) null else "${case.write()} gave $count ${Json.quote(result.text)} ${result.steps[0].problem}"
        }
        assertEquals("", wrong.joinToString("\n"))
    }

    @Test fun rulesRunFromTopToBottom() {
        val tool = FindReplace(listOf(Rule(1, "a", "b"), pattern("(unclosed", id = 2), Rule(3), Rule(4, "b", "😀")), shown = 3)
        val result = tool.run("a-b")
        assertEquals("😀-😀", result.text)
        assertEquals(listOf(1, 0, 0, 2), result.steps.map { it.count })
        assertEquals(PatternProblem(Kind.OPEN_GROUP), result.steps[1].problem)
        assertEquals(FindReplace.Matches("b-b", listOf(0..0, 2..2)), result.matches)
        assertEquals(FindReplace.Matches("a-b", listOf(0..0)), tool.copy(shown = 0).run("a-b").matches)
        assertEquals("a\r\nb", FindReplace().run("a\r\nb").text)
        assertEquals("aa", FindReplace(listOf(Rule(find = "a", replace = "b", isOn = false))).run("aa").text)
    }

    @Test fun rulesComeAndGo() {
        var tool = FindReplace()
        tool = tool.changing(tool.current.copy(find = "a")).adding()
        assertTrue(tool.shown == 1 && tool.current.find.isEmpty() && tool.rules[0].id != tool.rules[1].id)
        tool = tool.changing(tool.current.copy(find = "b")).turnedOff()
        assertTrue(tool.rules.none { it.isOn })
        assertTrue(tool.changing(tool.current.copy(replace = "c")).current.isOn)
        assertEquals("b", tool.copy(shown = 0).removing().current.find)
        val last = tool.removing().removing()
        assertTrue(last.rules.size == 1 && last.current == Rule(last.current.id) && last.shown == 0)
    }

    @Test fun theLinesAroundTheFirstMatch() {
        fun pieces(text: String, vararg ranges: IntRange, lines: Int = 8, characters: Int = 400) =
            FindReplace.Matches(text, ranges.toList()).beginning(lines, characters).joinToString("") { if (it.isMatch) "[${it.words}]" else it.words }
        assertEquals("[∅]a[😀]b[↵\n]c", pieces("a😀b\nc", 0..-1, 1..2, 4..4))
        assertEquals("", pieces("a"))
        val text = List(1000) { "Line $it 😀" }.joinToString("\n")
        val at = text.indexOf("500")
        val next = text.indexOf("501")
        assertEquals("Line [500] 😀\nLine [501] 😀\n…", pieces(text, at..at + 2, next..next + 2, 9000..9000, lines = 2))
        val long = FindReplace.Matches("😀".repeat(1000), listOf(1000 until 1100)).beginning(4, 51).joinToString("") { it.words }
        assertTrue(long, long.startsWith("…") && long.endsWith("…") && long.trim('…').let { it == "😀".repeat(it.length / 2) })
    }

    @Test fun wholeWordsInOtherScripts() {
        fun words(find: String, text: String) = FindReplace(listOf(Rule(find = find, replace = "x", wholeWords = true))).run(text).text
        assertEquals("x cafe\u0301 e\u0301cafe", words("cafe", "cafe cafe\u0301 e\u0301cafe"))
        assertEquals("x की", words("क", "क की"))
        assertEquals("x, नमस्तेजी", words("नमस्ते", "नमस्ते, नमस्तेजी"))
        assertEquals("❤️x 1️⃣x", words("love", "❤️love 1️⃣love"))
    }

    @Test fun saysWhatIsWrong() {
        for ((find, kind, part) in listOf(
            Triple("(a", Kind.OPEN_GROUP, ""), Triple("a)", Kind.STRAY_CLOSING, ""), Triple("[a", Kind.OPEN_SET, ""), Triple("a\\", Kind.ENDS_IN_BACKSLASH, ""), Triple("[z-a]", Kind.BACKWARDS, ""),
            Triple("a{3,1}", Kind.BACKWARDS, ""), Triple("a{", Kind.BARE_SIGN, "{"), Triple("]", Kind.BARE_SIGN, "]"), Triple("*", Kind.NOTHING_TO_REPEAT, "*"), Triple("a+*", Kind.NOTHING_TO_REPEAT, "*"),
            Triple("^{2}", Kind.NOTHING_TO_REPEAT, "{2}"), Triple("\\-", Kind.UNKNOWN_ESCAPE, "\\-"), Triple("\\é", Kind.UNKNOWN_ESCAPE, "\\é"), Triple("\\p{Nope}", Kind.UNKNOWN_PROPERTY, "\\p{Nope}"),
            Triple("(a)\\3", Kind.UNKNOWN_GROUP, "\\3"), Triple("\\k<n>", Kind.UNKNOWN_GROUP, "\\k<n>"), Triple("(?<n>a)(?<n>b)", Kind.SAME_NAME, "n"), Triple("(?<1>a)", Kind.BAD_NAME, ""),
            Triple("(?>a)", Kind.OTHER_KIND, "(?>"), Triple("(?P<n>a)", Kind.OTHER_KIND, "(?P"),
        )) assertEquals(find, PatternProblem(kind, part), problem(find))
        assertNull(problem("(?<=a{0,9})b"))
    }

    @Test fun worksAsJavaScript() {
        assertEquals("2026 2025", replaced("(?<y>\\d{4})-\\d\\d|\\d\\d-(?<y>\\d{4})", "$<y>", "2026-12 11-2025"))
        assertEquals("x AB", replaced("(?-i:a)b", "x", "aB AB"))
        assertEquals("- a\n- b", replaced("(?m:^)", "- ", "a\nb"))
        assertEquals("x", replaced("a(?s:.)b", "x", "a\nb"))
        // Behind a place, any length. The site can do this too, iOS can't.
        assertEquals("aax", replaced("(?<=a+)b", "x", "aab"))
        // A group forgets what it found the time before, and what is behind is read backwards.
        fun groups(source: String, text: String) = Pattern(source).Run(text).find(0)!!.let { match -> List(match.count) { match.range(it)?.let(text::substring) } }
        assertEquals(listOf("zaacbbbcac", "z", "ac", "a", null, "c"), groups("(z)((a+)?(b+)?(c))*", "zaacbbbcac"))
        assertEquals(listOf("abc", "a", "bc"), groups("^(a)(bc)", "abc"))
        assertEquals(listOf("", "1", "053"), groups("(?<=(\\d+)(\\d+))$", "1053"))
        assertEquals(listOf("", "a"), groups("(?=(a+?))", "aaab"))
        assertEquals(listOf("aba", "a"), groups("(?=(a+))a*b\\1", "baaabac"))
        // Without the "u" flag, signs without a meaning are themselves.
        fun loose(source: String, text: String) = Pattern(source, isStrict = false).Run(text).find(0)?.let { text.substring(it.start, it.end) }
        assertEquals("a{", loose("a{", "a{"))
        assertEquals("]-", loose("]\\-", "]-"))
        assertEquals("k", loose("\\k", "k"))
        assertEquals("\u0001", loose("\\1", "\u0001"))
        assertNull(Pattern("^b").Run("ab").find(0))
        assertNull(Pattern("b").Run("ab").find(0, isSticky = true))
    }

    @Test fun stopsWhatNeverFinishes() {
        val text = "a".repeat(5000) + "b"
        for (find in listOf("(a+)+$", "(a|aa)+$", "(.*)*x", "a+a+a+x")) {
            val start = System.nanoTime()
            assertEquals(find, Kind.TOO_SLOW, problem(find, text, 0.3)?.kind)
            assertTrue(System.nanoTime() - start < 5e9)
        }
        assertEquals(Kind.TOO_SLOW, problem("a*b", ("a".repeat(3000) + "\n").repeat(300), 0.3)?.kind)
        val both = FindReplace(listOf(pattern("(a+)+$", id = 1), Rule(2, "b", "c"))).run(text, 0.2)
        assertTrue(both.text.endsWith("ac") && both.steps[1].count == 1)
        assertThrows(Stopped::class.java) { FindReplace(listOf(pattern("(a+)+$"))).run(text) { throw Stopped() } }
    }

    @Test fun whatIsTooBig() {
        assertEquals(Kind.TOO_BIG, problem("(?:a|b)*", "a".repeat(3_000_000))?.kind)
        val result = FindReplace(listOf(pattern("a", "$'"), Rule(1, "a"))).run("a".repeat(100_000))
        assertTrue(result.steps[0].problem?.kind == Kind.RESULT_TOO_LONG && result.steps[1].count == 100_000 && result.text.isEmpty())
        assertEquals(Kind.RESULT_TOO_LONG, FindReplace(listOf(Rule(find = "a", replace = "b".repeat(9_000_000)))).run("aaa").steps[0].problem?.kind)
        for (isWhole in listOf(false, true)) {
            val many = FindReplace(listOf(pattern("(?<n>[a-z]+)", "$<n>-").copy(wholeWords = isWhole))).run("one é😀 2 ".repeat(100_000))
            assertTrue(many.count == 100_000 && many.matches.ranges.size == FindReplace.MOST_SHOWN)
        }
    }

    @Test fun readsJson() {
        val text = """{"b":[1,2.50,-3e5,true,null],"a":{"x":"é\n\"\u0001","":[]},"c":{}}"""
        assertEquals(text, Json.read(text).write())
        assertEquals("{\n  \"a\": 1,\n  \"b\": [\n    2\n  ]\n}", Json.read("{\"b\":[2],\"a\":1}").write("  ", sortsKeys = true))
        for ((wrong, kind, column) in listOf(
            Triple("", Json.Problem.Kind.EMPTY, 1), Triple("[1,]", Json.Problem.Kind.TRAILING_COMMA, 3), Triple("{'a':1}", Json.Problem.Kind.SINGLE_QUOTES, 2), Triple("{a:1}", Json.Problem.Kind.NAME_WITHOUT_QUOTES, 2),
            Triple("[1", Json.Problem.Kind.ENDS_EARLY, 3), Triple("[1] 2", Json.Problem.Kind.MORE_AFTER_END, 5), Triple("[01]", Json.Problem.Kind.BAD_NUMBER, 2), Triple("\"a", Json.Problem.Kind.OPEN_TEXT, 1),
            Triple("[\"\\x\"]", Json.Problem.Kind.BAD_ESCAPE, 3), Triple("[1 2]", Json.Problem.Kind.UNEXPECTED, 4), Triple("[nul]", Json.Problem.Kind.UNEXPECTED, 2), Triple("[1, // x\n2]", Json.Problem.Kind.COMMENT, 5),
        )) assertThrows(wrong, Json.Problem::class.java) { Json.read(wrong) }.let { assertEquals(wrong, kind to column, it.kind to it.column) }
        assertEquals(Json.Problem.Kind.TOO_DEEP, assertThrows(Json.Problem::class.java) { Json.read("[".repeat(100_000)) }.kind)
    }
}
