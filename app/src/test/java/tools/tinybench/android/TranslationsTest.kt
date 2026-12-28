package tools.tinybench.android

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/** Each language has every text, with the same values in it. */
class TranslationsTest {
    private val languages = mapOf("es" to "es", "pt" to "pt-BR", "fr" to "fr", "de" to "de")

    /** Each text by its name, and each form of a plural by "name.one". */
    private fun texts(folder: String): Map<String, String> = File("src/main/res/$folder").listFiles { file -> file.name.startsWith("strings") }.orEmpty().flatMap { file ->
        val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).documentElement
        (0 until root.childNodes.length).mapNotNull { root.childNodes.item(it) as? Element }.flatMap { one ->
            val name = one.getAttribute("name")
            if (one.tagName == "string") listOf(name to one.textContent)
            else one.getElementsByTagName("item").let { items -> (0 until items.length).map { items.item(it) as Element }.map { "$name.${it.getAttribute("quantity")}" to it.textContent } }
        }
    }.toMap()

    private fun values(text: String) = Regex("%(?:\\d+\\$)?[\\d.]*[sdf%]").findAll(text).map { it.value }.sorted().toList()
    private val english = texts("values")

    private fun everywhere(check: (String, Map<String, String>) -> List<String>) = assertEquals(emptyList<String>(), languages.keys.flatMap { language -> check(language, texts("values-$language")).map { "$language: $it" } })

    @Test fun nothingIsMissingOrTooMuch() {
        assertTrue(english.size > 2000)
        everywhere { _, all -> (english.keys - all.keys - "app_name").map { "no $it" } + all.keys.filter { it !in english && !it.endsWith(".many") }.map { "$it is not in English" } }
    }

    @Test fun theValuesAreTheSame() = everywhere { _, all -> all.filter { (name, text) -> values(text) != values(english[name] ?: english.getValue(name.replace(".many", ".other"))) }.keys.toList() }

    @Test fun nothingIsEmptyOrHasOddSpaces() = everywhere { _, all -> all.filter { (name, text) ->
        // Some texts are about the characters \n themselves.
        val same = english[name].orEmpty().let { "\\n " in it || " \\n" in it }
        text.isBlank() || text != text.trim() || !same && ("\\n " in text || " \\n" in text)
    }.keys.toList() }

    /** What Android offers, the app has. */
    @Test fun theListOfLanguagesIsRight() {
        val offered = Regex("android:name=\"([^\"]+)\"").findAll(File("src/main/res/xml/languages.xml").readText()).map { it.groupValues[1] }.toSet()
        assertEquals(languages.values.toSet() + "en", offered)
        assertEquals(languages.keys, File("src/main/res").listFiles().orEmpty().filter { File(it, "strings.xml").exists() && it.name != "values" }.map { it.name.removePrefix("values-") }.toSet())
    }

    /** `core` asks for words in English. Terms has each, with the same English. */
    @Test fun termsAreTheSameInEnglish() {
        val terms = Regex("\"((?:[^\"\\\\]|\\\\.)+)\" to R\\.string\\.(\\w+)").findAll(File("src/main/java/tools/tinybench/android/job/Terms.kt").readText()).associate { it.groupValues[1].replace("\\$", "$") to it.groupValues[2] }
        assertTrue(terms.size > 100)
        assertEquals(emptyList<String>(), terms.filter { (words, name) -> english[name] != words }.keys.toList())
        val asked = File("src/main/java").walk().filter { it.extension == "kt" && it.name != "Terms.kt" }.flatMap { file ->
            val code = file.readText()
            Regex("(?:say|\\))\\.of\\(\"((?:[^\"\\\\]|\\\\.)+)\"|fileWord = \"([^\"]+)\"|Rule\\(Kind\\.\\w+, \"([^\"]+)\"").findAll(code).map { found -> found.groupValues.drop(1).first { it.isNotEmpty() }.replace("\\$", "$") }
        }.toSet()
        assertEquals(emptyList<String>(), (asked - terms.keys).filter { it != "\$1" }.toList())
    }
}
