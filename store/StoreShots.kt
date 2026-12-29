package tools.tinybench.android

import android.app.LocaleManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.LocaleList
import android.os.ParcelFileDescriptor
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.Rule
import org.junit.Test
import tools.tinybench.android.core.Frame
import tools.tinybench.android.core.PageSize
import tools.tinybench.android.job.ToolCategory
import tools.tinybench.android.job.ToolJob
import tools.tinybench.android.job.ToolKind

/** The screenshots for Google Play, not a test. scripts/store-shots.ps1 puts it with the tests, runs it and takes it away again. */
class StoreShots {
    @get:Rule val screen = createEmptyComposeRule(StandardTestDispatcher())
    private val tools = InstrumentationRegistry.getInstrumentation()
    private val context = tools.targetContext
    private val folder = File(context.cacheDir, "store").apply { mkdirs() }
    private val language = InstrumentationRegistry.getArguments().getString("language")!!
    /** Only this picture, or all. */
    private val only = InstrumentationRegistry.getArguments().getString("only")

    /** File name, title, label and value, then plain lines. */
    private class Paper(val file: String, val title: String, val rows: List<Pair<String, String>>, val lines: List<String>)
    private val paper = when (language) {
        "es" -> Paper("Contrato de alquiler.pdf", "Contrato de alquiler", listOf("Inquilina" to "Ana Ejemplo", "Teléfono" to "600 000 000", "Correo" to "ana@example.com", "Cuenta" to "ES00 0000 0000 0000"), listOf("La vivienda se alquila por un año a partir", "del 1 de marzo. La renta se paga el primer", "día de cada mes.", "", "Las mascotas son bienvenidas."))
        "pt-BR" -> Paper("Contrato de aluguel.pdf", "Contrato de aluguel", listOf("Inquilina" to "Ana Exemplo", "Telefone" to "(11) 90000-0000", "E-mail" to "ana@example.com", "Conta" to "0000 00000-0"), listOf("O imóvel é alugado por um ano a partir de", "1º de março. O aluguel é pago no primeiro", "dia de cada mês.", "", "Animais de estimação são bem-vindos."))
        "fr" -> Paper("Bail.pdf", "Contrat de location", listOf("Locataire" to "Anne Exemple", "Téléphone" to "06 00 00 00 00", "E-mail" to "anne@example.com", "Compte" to "FR00 0000 0000 0000"), listOf("Le logement est loué pour un an à partir", "du 1er mars. Le loyer est payé le premier", "jour de chaque mois.", "", "Les animaux sont les bienvenus."))
        "de" -> Paper("Mietvertrag.pdf", "Mietvertrag", listOf("Mieterin" to "Anna Beispiel", "Telefon" to "030 000000", "E-Mail" to "anna@example.com", "Konto" to "DE00 0000 0000 0000"), listOf("Die Wohnung wird ab dem 1. März für ein", "Jahr vermietet. Die Miete ist am ersten", "Tag jedes Monats fällig.", "", "Haustiere sind willkommen."))
        else -> Paper("Rental agreement.pdf", "Rental agreement", listOf("Tenant" to "Anna Example", "Phone" to "(555) 010-0100", "Email" to "anna@example.com", "Account" to "0000 0000 0000"), listOf("The apartment is rented for one year from", "March 1. The rent is due on the first day", "of each month.", "", "Pets are welcome."))
    }

    private val colors = listOf(0xFFFF4D2E, 0xFF2F5BFF, 0xFF14B86E, 0xFFFFD23F, 0xFF7055FF, 0xFFFF9AD5).map { it.toInt() }

    private fun pdf(pages: Int): Uri {
        val document = PdfDocument()
        repeat(pages) { n ->
            val page = document.startPage(PdfDocument.PageInfo.Builder(595, 842, n + 1).create())
            val ink = Paint(Paint.ANTI_ALIAS_FLAG)
            page.canvas.apply {
                ink.color = colors[n % colors.size]; drawRect(0f, 0f, 595f, 90f, ink)
                ink.color = 0xFF111111.toInt(); ink.typeface = Typeface.DEFAULT_BOLD; ink.textSize = 38f
                drawText(if (n == 0) paper.title else "${n + 1}", 56f, 170f, ink)
                ink.textSize = 21f
                if (n == 0) paper.rows.forEachIndexed { i, (label, value) ->
                    ink.typeface = Typeface.DEFAULT_BOLD; drawText(label, 56f, 240f + i * 44, ink)
                    ink.typeface = Typeface.DEFAULT; drawText(value, 210f, 240f + i * 44, ink)
                }
                ink.typeface = Typeface.DEFAULT
                val top = if (n == 0) 450f else 230f
                if (n % 3 == 1) { ink.color = colors[(n + 2) % colors.size]; drawRect(56f, 560f, 539f, 780f, ink); ink.color = 0xFF111111.toInt() }
                if (n % 3 == 2) listOf(120f, 200f, 160f, 260f).forEachIndexed { i, high -> ink.color = colors[(n + i) % colors.size]; drawRect(76f + i * 120, 780 - high, 156f + i * 120, 780f, ink); ink.color = 0xFF111111.toInt() }
                repeat(if (n == 0) 1 else 2) { block -> paper.lines.forEachIndexed { i, line -> drawText(line, 56f, top + block * 160 + i * 32, ink) } }
            }
            document.finishPage(page)
        }
        val file = File(folder, paper.file)
        file.outputStream().use { document.writeTo(it) }; document.close()
        return Uri.fromFile(file)
    }

    /** A landscape: sky, sun and hills. */
    private fun photo(name: String, high: Int, low: Int, sun: Int, hills: List<Int>, seed: Float, wide: Int = 1600, tall: Int = 1200): Uri {
        val picture = Bitmap.createBitmap(wide, tall, Bitmap.Config.ARGB_8888)
        val ink = Paint(Paint.ANTI_ALIAS_FLAG)
        Canvas(picture).apply {
            ink.shader = LinearGradient(0f, 0f, 0f, tall * 0.7f, high, low, Shader.TileMode.CLAMP); drawPaint(ink); ink.shader = null
            ink.color = sun; drawCircle(wide * (0.3f + seed * 0.4f), tall * 0.38f, tall * 0.11f, ink)
            hills.forEachIndexed { i, color ->
                ink.color = color
                val path = Path().apply { moveTo(0f, tall.toFloat()) }
                for (x in 0..wide step 8) { val t = x / wide.toFloat(); path.lineTo(x.toFloat(), tall * (0.55f + i * 0.13f) + tall * 0.07f * kotlin.math.sin(t * (5 + i * 2) + seed * 9 + i * 2f) + tall * 0.02f * kotlin.math.sin(t * 23 + i)) }
                path.lineTo(wide.toFloat(), tall.toFloat()); path.close(); drawPath(path, ink)
            }
        }
        val file = File(folder, name)
        file.outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        ExifInterface(file).apply {
            setAttribute(ExifInterface.TAG_MAKE, "Example"); setAttribute(ExifInterface.TAG_MODEL, "Camera One")
            setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, "2026:08:14 19:42:00"); setAttribute(ExifInterface.TAG_F_NUMBER, "1.8"); setAttribute(ExifInterface.TAG_FOCAL_LENGTH, "24/1")
            setLatLong(46.5586, 7.8354); saveAttributes()
        }
        return Uri.fromFile(file)
    }
    private fun c(value: Long) = value.toInt()
    private val photos by lazy {
        listOf(
            photo("IMG_2041.jpg", c(0xFF2F5BFF), c(0xFFFFB37A), c(0xFFFFE9A8), listOf(c(0xFF7055FF), c(0xFF4A35B8), c(0xFF1E1650)), 0.2f),
            photo("IMG_2042.jpg", c(0xFF7ED0FF), c(0xFFE9F8FF), c(0xFFFFD23F), listOf(c(0xFF7FD6A6), c(0xFF14B86E), c(0xFF0B6B43)), 0.8f),
            photo("IMG_2043.jpg", c(0xFFFF4D2E), c(0xFFFFD23F), c(0xFFFFF4D0), listOf(c(0xFFC9372A), c(0xFF7D1F2E), c(0xFF33101F)), 0.5f, 1200, 1600),
            photo("IMG_2044.jpg", c(0xFF111133), c(0xFF7055FF), c(0xFFF4F1FF), listOf(c(0xFF3A3A8C), c(0xFF24245E), c(0xFF111133)), 0.9f),
            photo("IMG_2045.jpg", c(0xFFFF9AD5), c(0xFFFFE9F5), c(0xFFFF4D2E), listOf(c(0xFF9AD8E8), c(0xFF4AA3C7), c(0xFF1F5F8B)), 0.1f, 1200, 1600),
        )
    }

    private fun shell(command: String) = ParcelFileDescriptor.AutoCloseInputStream(tools.uiAutomation.executeShellCommand(command)).use { it.readBytes() }

    private fun shoot(name: String, dark: Boolean = false, scroll: Int = 0, act: (AppModel) -> Unit) {
        if (only != null && name != only) return
        shell("cmd uimode night ${if (dark) "yes" else "no"}")
        context.getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.forLanguageTags(language)
        Thread.sleep(700)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var model: AppModel
            scenario.onActivity { model = ViewModelProvider(it)[AppModel::class.java]; act(model) }
            screen.waitUntil(20_000) { model.desk?.let { it.number > 0 && !it.isUpdating && !it.isReading } ?: model.job?.items?.none { it.state == ToolJob.State.Reading } ?: true }
            if (name == "details") { screen.onNodeWithText("IMG_2041.jpg").performClick(); Thread.sleep(1500) }
            if (name == "redact") screen.waitUntil(20_000) { screen.onAllNodesWithTag("page-canvas").fetchSemanticsNodes().isNotEmpty() }
            if (name == "redact") scenario.onActivity {
                val size = PageSize(595f, 842f)
                val job = model.job!!
                for (i in 0..3) job.redacting = job.redacting!!.draw(Frame(204f, 218f + i * 44, 440f, 248f + i * 44), size)
            }
            screen.waitForIdle(); Thread.sleep(2500); screen.waitForIdle()
            if (scroll > 0) { shell("input swipe 540 1700 540 ${1700 - scroll} 1500"); repeat(5) { screen.waitForIdle(); Thread.sleep(300) } }
            val shot = tools.uiAutomation.takeScreenshot()
            File(folder, "$name.png").outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test fun shoot() {
        shoot("home") { }
        shoot("pdf") { it.unfolded = setOf(ToolCategory.PDF) }
        shoot("organize") { it.open(ToolKind.ORGANIZE, listOf(pdf(12))) }
        shoot("redact", dark = true) { it.open(ToolKind.REDACT, listOf(pdf(3))) }
        shoot("details") { it.open(ToolKind.DETAILS, listOf(photos[0])) }
        shoot("collage") { it.open(ToolKind.COLLAGE, photos) }
        shoot("qr") { it.open(ToolKind.QR_CODE, text = "https://example.com") }
        shoot("json", dark = true, scroll = 900) { it.open(ToolKind.JSON, text = """{"name":"Weekend trip","days":3,"budget":420.5,"packed":true,"stops":[{"city":"Thun","nights":1},{"city":"Bern","nights":2}]}""") }
        shell("cmd uimode night no")
    }
}
