package tools.tinybench.android

import android.app.LocaleManager
import android.net.Uri
import android.os.LocaleList
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import tools.tinybench.android.job.ToolCategory
import tools.tinybench.android.job.ToolJob
import tools.tinybench.android.job.ToolKind

/** Every tool opens and works in each language. Whether all texts are there, with the same values in them, is for [TranslationsTest] and lint. */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 33)
class LanguagesTest {
    @get:Rule val screen = createEmptyComposeRule(StandardTestDispatcher())
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val folder = File(context.cacheDir, "languages-test").apply { mkdirs() }

    @After fun clean() { folder.deleteRecursively(); speak("") }

    private fun speak(language: String) { context.getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.forLanguageTags(language) }

    /** Words that are broken in the middle or cut off, because there is no room for them. Not in what is typed, code or long names. */
    private fun broken(node: SemanticsNode): List<String> {
        val found = mutableListOf<TextLayoutResult>()
        if (SemanticsProperties.EditableText !in node.config) node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(found)
        return found.filter { made ->
            val text = made.layoutInput.text.text
            (0 until made.lineCount - 1).any { line -> made.getLineEnd(line).let { it in 1 until text.length && text[it - 1].isLetter() && text[it].isLetter() } } || (0 until made.lineCount).any(made::isLineEllipsized)
        }.map { it.layoutInput.text.text.take(80) }.filter { "otpauth" !in it && !Regex("[A-Z2-7]{32}").matches(it) } + node.children.flatMap(::broken)
    }

    private fun texts(node: SemanticsNode): List<String> = node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + node.children.flatMap(::texts)

    private fun walk(language: String) {
        speak(language)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var model: AppModel
            scenario.onActivity { model = ViewModelProvider(it)[AppModel::class.java]; assertEquals(language, it.resources.configuration.locales[0].toLanguageTag()) }
            val cut = mutableListOf<String>()
            val noName = mutableListOf<String>()
            fun look(place: String): List<String> { val roots = screen.onAllNodes(isRoot()).fetchSemanticsNodes(); cut += roots.flatMap(::broken).map { "$place: $it" }; return roots.flatMap(::texts) }
            scenario.onActivity { model.unfolded = ToolCategory.shown.toSet() }
            for (place in Place.entries) { scenario.onActivity { model.place = place }; screen.waitForIdle(); look("$place") }
            val photo = Uri.fromFile(Samples.photo(folder, "Tree.jpg"))
            val pdf = Uri.fromFile(Samples.pdf(folder, "Lease.pdf", 3))
            for (kind in ToolCategory.shown.flatMap { it.tools }) {
                scenario.onActivity { if (kind.desk != null) model.open(kind, text = if (kind.desk.words == null) "" else "Hello 12") else model.open(kind, listOf(if (kind.takesPdfs) pdf else photo)) }
                try {
                    screen.waitUntil(20_000) { model.desk?.let { it.number > 0 && !it.isUpdating && !it.isReading } ?: model.job!!.items.none { it.state == ToolJob.State.Reading } }
                    screen.waitForIdle()
                    val name = scenario.resources { getString(kind.headline) }
                    if (!look(kind.slug).any { it.replace('\n', ' ') == name.replace('\n', ' ') }) noName += kind.slug
                } catch (e: Throwable) { throw AssertionError("${kind.slug} in $language", e) }
                scenario.onActivity { model.closeJob() }
                File(context.noBackupFilesDir, "draft.md").delete()
            }
            // Some open in an editor that has no room for their name.
            assertTrue("$noName", noName.size < 10)
            assertEquals(emptyList<String>(), cut.distinct())
        }
    }

    private fun <T> ActivityScenario<MainActivity>.resources(read: android.content.res.Resources.() -> T): T { var got: T? = null; onActivity { got = it.resources.read() }; return got!! }

    @Test fun speaksSpanish() = walk("es")
    @Test fun speaksPortuguese() = walk("pt-BR")
    @Test fun speaksFrench() = walk("fr")
    @Test fun speaksGerman() = walk("de")
}
