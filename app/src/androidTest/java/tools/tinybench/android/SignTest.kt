package tools.tinybench.android

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.concurrent.CancellationException
import kotlin.math.abs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import tools.tinybench.android.core.FormField
import tools.tinybench.android.core.FormField.Kind
import tools.tinybench.android.core.FormField.Option
import tools.tinybench.android.core.FormField.Value
import tools.tinybench.android.core.Frame
import tools.tinybench.android.core.PageItems
import tools.tinybench.android.core.PageMark
import tools.tinybench.android.core.PageSize
import tools.tinybench.android.core.PdfFiles
import tools.tinybench.android.core.PdfLocks
import tools.tinybench.android.core.PdfPages
import tools.tinybench.android.core.PdfProblem
import tools.tinybench.android.core.PdfText
import tools.tinybench.android.core.PlacedText
import tools.tinybench.android.core.SignablePdf
import tools.tinybench.android.core.Signature
import tools.tinybench.android.core.SigningInk

/** Ported from the iOS app's tests for signing and forms. Results are read with Android's own reader. */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 35)
class SignTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private val folder = File(app.cacheDir, "sign-test").apply { mkdirs() }
    private val out = File(folder, "out.pdf")

    init { PdfFiles.start(app) }

    @After fun clean() { folder.deleteRecursively() }

    /** Values by the names of the fields. */
    private fun values(pdf: SignablePdf, vararg named: Pair<String, Value>) = named.associate { (name, value) -> pdf.fields.first { it.title == name }.id to value }

    private val filled = arrayOf(
        "Your name" to Value.Text("Größe (Ñ) \\ 1"), "city" to Value.Text("東京 Москва"), "notes" to Value.Text("First line\nمرحبا بالعالم"),
        "code" to Value.Text("12AB567"), "agree" to Value.On(true), "plain" to Value.On(true), "news" to Value.On(false), "size" to Value.Chosen(listOf("Männ")),
        "country" to Value.Chosen(listOf("jp")), "days" to Value.Chosen(listOf("Monday", "Friday")), "turned field" to Value.Text("Turned"), "cropped" to Value.Text("Cropped"),
    )

    /** Android's own reader stops at some letters of other languages. */
    private fun text(file: File) = PdfText.read(file, scratch = File(folder, "scratch")).joined(false)

    // Reading

    @Test fun findsEveryFieldAndWhatItSays() {
        val pdf = SignablePdf.open(FormSample.write(folder))
        assertEquals(
            listOf("Your name", "city", "notes", "code", "agree", "plain", "news", "size", "country", "days", "signature", "turned field", "cropped"),
            pdf.fields.map { it.title },
        )
        assertEquals(12, pdf.fillable.size)
        assertFalse(pdf.isSigned || pdf.addsUp || pdf.hasUnknownForm)
        val fields = pdf.fields.associateBy { it.title }
        assertTrue(fields["Your name"]!!.isRequired && !fields["city"]!!.isRequired)
        assertEquals(Value.Text("Utrecht"), fields["city"]!!.value)
        assertEquals(Kind.Text(true, null), fields["notes"]!!.kind)
        assertEquals(Kind.Text(false, 6), fields["code"]!!.kind)
        assertEquals(listOf(Value.On(false), Value.On(true)), listOf(fields["agree"]!!.value, fields["news"]!!.value))
        assertEquals(Kind.Radio(listOf(Option("0", "Small one"), Option("Männ", "Large one"))), fields["size"]!!.kind)
        assertEquals(Kind.Choice(listOf(Option("nl", "Netherlands"), Option("jp", "日本"), Option("Other", "Other")), several = false, canType = false), fields["country"]!!.kind)
        assertEquals(Kind.Signature, fields["signature"]!!.kind)
        // Where people see them: from the top left, turned and cropped.
        assertEquals(Frame(40f, 60f, 240f, 80f), fields["Your name"]!!.places[0].frame)
        assertEquals(Frame(100f, 100f, 260f, 120f), fields["turned field"]!!.places[0].frame)
        assertEquals(Frame(20f, 180f, 180f, 200f), fields["cropped"]!!.places[0].frame)
        assertEquals(listOf("0", "Männ"), fields["size"]!!.places.map { it.option })
    }

    @Test fun saysWhatToKnowBeforeItIsChanged() {
        assertTrue(SignablePdf.open(FormSample.write(folder, signed = true)).isSigned)
        assertTrue(SignablePdf.open(FormSample.write(folder, form = "/CO [7 0 R]")).addsUp)
        assertFalse("its fields can be used", SignablePdf.open(FormSample.write(folder, form = "/XFA (x)")).hasUnknownForm)
        val other = PdfSamples.write(
            listOf("<< /Type /Catalog /Pages 2 0 R /AcroForm << /Fields [] /XFA (x) >> >>", "<< /Type /Pages /Kids [3 0 R] /Count 1 >>", "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 300 300] >>"),
            File(folder, "other.pdf"),
        )
        assertTrue(SignablePdf.open(other).hasUnknownForm)
        val locked = File(folder, "locked.pdf")
        PdfLocks.protect(FormSample.write(folder), "abc", locked)
        assertEquals(PdfProblem.Kind.PROTECTED, assertThrows(PdfProblem::class.java) { SignablePdf.open(locked) }.kind)
        val junk = File(folder, "junk.pdf").apply { writeText("not a PDF") }
        assertEquals(PdfProblem.Kind.UNREADABLE, assertThrows(PdfProblem::class.java) { SignablePdf.open(junk) }.kind)
    }

    // Filling in

    @Test fun savesValuesThatCanStillBeChanged() {
        val source = FormSample.write(folder, form = "/NeedAppearances true /XFA (x)")
        val before = source.readBytes()
        val old = Look(source)
        val pdf = SignablePdf.open(source)
        assertEquals(3, pdf.save(emptyList(), values(pdf, *filled), false, out).pages)
        assertTrue(before.contentEquals(source.readBytes()))
        val new = SignablePdf.open(out)
        // It only has room for six.
        val wanted = filled.toMap() + ("code" to Value.Text("12AB56"))
        for (field in new.fillable) assertEquals(field.title, wanted[field.title], field.value)
        assertEquals(pdf.fields.map { it.kind to it.places }, new.fields.map { it.kind to it.places })
        val look = Look(out)
        assertTrue("${look.fields}", "city: 東京 Москва" in look.fields && "number: A-17" in look.fields)
        assertEquals(listOf(old.links, old.bookmarks, old.rotations), listOf(look.links, look.bookmarks, look.rotations))
        assertFalse(Look.everything(out).run { "NeedAppearances" in this || "XFA" in this })
        // And once more, starting from the result.
        val again = File(folder, "again.pdf")
        new.save(emptyList(), values(new, "agree" to Value.On(false), "size" to Value.Chosen(emptyList()), "city" to Value.Text("")), false, again)
        val last = SignablePdf.open(again).fields.associate { it.title to it.value }
        assertEquals(listOf(Value.On(false), Value.Chosen(emptyList()), Value.Text(""), wanted["Your name"]), listOf("agree", "size", "city", "Your name").map { last[it] })
    }

    /** How many dark or colored pixels there are at a place. */
    private fun ink(file: File, place: FormField.Place): Int = PdfPages(file).use { pages ->
        val picture = pages.draw(place.page - 1, (pages.size(place.page - 1).first * 2).toInt())
        val area = place.frame
        ((area.top * 2 + 6).toInt() until (area.bottom * 2 - 6).toInt()).sumOf { y ->
            ((area.left * 2 + 6).toInt() until (area.right * 2 - 6).toInt()).count { x -> picture.getPixel(x, y).let { minOf(Color.red(it), Color.green(it)) < 180 } }
        }
    }

    @Test fun everyValueShowsWhereItsFieldIs() {
        for (permanent in listOf(false, true)) {
            val source = FormSample.write(folder)
            val pdf = SignablePdf.open(source)
            pdf.save(emptyList(), values(pdf, *filled), permanent, out)
            for (field in pdf.fillable) for (place in field.places) {
                val was = ink(source, place)
                val now = ink(out, place)
                val name = "${field.title}, permanent $permanent: $was, then $now"
                when {
                    field.title == "news" -> assertTrue(name, now < was)
                    field.title == "city" -> assertTrue(name, now > 100)
                    field.title == "size" && place.option != "Männ" -> assertEquals(name, was, now)
                    else -> assertTrue(name, now > was + 20)
                }
            }
        }
    }

    @Test fun permanentLeavesNothingToEditAndAllValuesStayAsText() {
        for (form in listOf("", "/NeedAppearances true")) {
            val source = FormSample.write(folder, form = form)
            val old = Look(source)
            val pdf = SignablePdf.open(source)
            pdf.save(emptyList(), values(pdf, *filled), true, out)
            val new = Look(out)
            assertEquals(emptyList<String>(), new.fields)
            assertEquals(listOf(old.links, old.bookmarks, old.shapes, old.rotations), listOf(new.links, new.bookmarks, new.shapes, new.rotations))
            assertEquals(emptyList<FormField>(), SignablePdf.open(out).fields)
            val text = text(out)
            for (word in listOf("Größe (Ñ) \\ 1", "東京 Москва", "First line", "日本", "Friday", "Turned", "Cropped")) assertTrue("$word in $text", word in text)
            assertFalse(text, "Hidden" in text)
            val all = Look.everything(out)
            for (word in listOf("AcroForm", "COSName{Widget}", "COSName{FT}", "full_name", "Hidden")) assertFalse(word, word in all)
        }
    }

    @Test fun longTextsGetSmallerUntilAllOfItCanBeRead() {
        val pdf = SignablePdf.open(FormSample.write(folder))
        val long = Value.Text((1..60).joinToString(" ") { "word$it" })
        pdf.save(emptyList(), values(pdf, "notes" to long, "Your name" to long), true, out)
        PdfRenderer(ParcelFileDescriptor.open(out, ParcelFileDescriptor.MODE_READ_ONLY)).use { reader ->
            val found = reader.openPage(0).use { it.searchText("word60") }
            assertEquals(2, found.size)
            val boxes = listOf(RectF(39f, 118f, 241f, 182f), RectF(39f, 58f, 241f, 82f))
            for (match in found) for (place in match.bounds) assertTrue("$place", boxes.any { it.contains(place) })
        }
    }

    @Test fun onePageCanBeSeenBeforeAnythingIsSaved() {
        val pdf = SignablePdf.open(FormSample.write(folder))
        val all = values(pdf, *filled)
        pdf.save(emptyList(), all, true, out)
        for (number in 1..3) {
            val alone = File(folder, "page $number.pdf")
            pdf.preview(number, all, alone)
            assertEquals(1, PdfFiles.inspect(alone).pages)
            val one = PdfFiles.firstPage(alone, 500)
            val same = PdfPages(out).use { it.draw(number - 1, 500) }
            assertEquals(one.height, same.height)
            var different = 0
            for (y in 0 until one.height) for (x in 0 until one.width) if (abs(Color.green(one.getPixel(x, y)) - Color.green(same.getPixel(x, y))) > 60) different++
            // Phones smooth the edges of letters a little differently. A word that is missing or has moved is hundreds.
            assertTrue("page $number: $different", different < 100)
        }
    }

    @Test fun findsLettersThatNothingCanDraw() {
        val pdf = SignablePdf.open(FormSample.write(folder))
        assertNull(pdf.undrawable(values(pdf, *filled)))
        val odd = String(Character.toChars(0x10FFF0))
        assertEquals("notes" to odd, pdf.undrawable(values(pdf, "notes" to Value.Text("a${odd}b")))?.let { it.first.title to it.second })
    }

    // Putting signatures and texts on pages

    /** A solid block, easy to find in a picture of the page. */
    private fun block() = PageMark.Signed(Signature.drawn(listOf(listOf(0f to 20f, 100f to 20f)), 40f, SigningInk.BLUE))

    /** Where there is ink that is blue, in points from the top left. */
    private fun blue(file: File, page: Int): Frame? = PdfPages(file).use { pages ->
        val picture = pages.draw(page - 1, (pages.size(page - 1).first * 2).toInt())
        var found: Frame? = null
        for (y in 0 until picture.height) for (x in 0 until picture.width) {
            val color = picture.getPixel(x, y)
            if (Color.red(color) >= 50 || Color.green(color) !in 40..90 || Color.blue(color) !in 150..215) continue
            val dot = Frame(x / 2f, y / 2f, x / 2f + 0.5f, y / 2f + 0.5f)
            found = found?.with(dot) ?: dot
        }
        found
    }

    private fun near(wanted: Frame, found: Frame?, name: String) = assertTrue(
        "$name: $found for $wanted",
        found != null && listOf(found.left - wanted.left, found.top - wanted.top, found.right - wanted.right, found.bottom - wanted.bottom).all { abs(it) < 3 },
    )

    @Test fun landsWhereItWasPutUprightOnEveryKindOfPage() {
        for (source in listOf(PdfSamples.turned(folder), FormSample.write(folder))) {
            val pdf = SignablePdf.open(source)
            var items = PageItems<PageMark>()
            val frame = Frame(70f, 32f, 130f, 52f)
            for (number in 1..pdf.pages) items = items.add(block(), number, frame, PdfPages(source).use { it.size(number - 1) }.let { PageSize(it.first, it.second) })
            pdf.save(items.all, emptyMap(), false, out)
            assertEquals("text can still be selected", Look(source).words, Look(out).words)
            for (item in items.all) near(item.frame, blue(out, item.page), "${source.name} ${item.page}")
        }
    }

    @Test fun aSignatureOnAFieldIsAboveIt() {
        for (permanent in listOf(false, true)) for ((page, title) in listOf(1 to "Your name", 1 to "signature", 2 to "turned field", 3 to "cropped")) {
            val pdf = SignablePdf.open(FormSample.write(folder))
            val frame = pdf.fields.first { it.title == title }.places[0].frame
            val items = PageItems<PageMark>().add(block(), page, frame, PageSize(400f, 400f))
            pdf.save(items.all, values(pdf, "Your name" to Value.Text("Jane"), "cropped" to Value.Text("Jane")), permanent, out)
            near(frame, blue(out, page), "$title, permanent $permanent")
            val fields = SignablePdf.open(out).fields
            assertEquals(permanent, fields.isEmpty())
            if (!permanent) assertEquals(Value.Text("Jane"), fields.first { it.title == "Your name" }.value)
        }
    }

    @Test fun textsCanBeFoundInEveryLanguage() {
        val pdf = SignablePdf.open(FormSample.write(folder))
        var items = PageItems<PageMark>()
        listOf("2 March 2026", "東京", "مرحبا", "नमस्ते", "Two\nlines").forEachIndexed { index, words ->
            val text = PlacedText(words, SigningInk.BLACK)
            assertNull(text.problem)
            val size = text.size(12f)
            assertEquals(12f, text.points(size.height), 0.01f)
            items = items.add(PageMark.Words(text), 2, Frame(10f, 130f + index * 30, 10 + size.width, 130f + index * 30 + size.height), PageSize(400f, 300f))
        }
        pdf.save(items.all, emptyMap(), false, out)
        val words = text(out)
        for (word in listOf("2 March 2026", "東京", "lines", "Form page")) assertTrue("$word in $words", word in words)
        assertEquals(PlacedText.Problem.NothingToSee, PlacedText(" \n", SigningInk.BLACK).problem)
        assertEquals(PlacedText.Problem.TooLong, PlacedText("a".repeat(2001), SigningInk.BLACK).problem)
    }

    @Test fun leavesNothingBehindAlsoWhenItIsStopped() {
        val pdf = SignablePdf.open(FormSample.write(folder))
        val items = PageItems<PageMark>().add(block(), 1, Frame(50f, 50f, 110f, 70f), PageSize(300f, 400f))
        val before = folder.list()!!.toSet()
        pdf.save(items.all, values(pdf, *filled), false, out)
        assertEquals(before + "out.pdf", folder.list()!!.toSet())
        out.delete()
        for (stop in listOf(0f, 0.3f, 0.6f, 0.8f)) {
            assertThrows(CancellationException::class.java) { pdf.save(items.all, values(pdf, *filled), false, out) { if (it >= stop) throw CancellationException() } }
            assertEquals("$stop", before, folder.list()!!.toSet())
        }
    }

    // Signatures

    /** The signature on white: how dark each pixel is. */
    private fun picture(signature: Signature, width: Int = 200): Bitmap {
        val height = (width * signature.size.height / signature.size.width).toInt() + 1
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
            it.eraseColor(Color.WHITE)
            signature.draw(Canvas(it), RectF(0f, 0f, width.toFloat(), height.toFloat()))
        }
    }

    private fun Bitmap.count(isIt: (Int) -> Boolean) = (0 until height).sumOf { y -> (0 until width).count { x -> isIt(Color.red(getPixel(x, y))) } }
    private fun problem(work: () -> Unit) = assertThrows(Signature.Problem::class.java) { work() }

    @Test fun drawnLinesKeepTheirShapeAndWhichWayIsUp() {
        // An L: down along the left side, then right along the bottom.
        val drawn = Signature.drawn(listOf(listOf(10f to 10f, 10f to 60f, 10f to 110f), listOf(10f to 110f, 210f to 110f)), 4f, SigningInk.BLACK)
        assertEquals(204f, drawn.size.width, 1f)
        assertEquals(104f, drawn.size.height, 1f)
        val picture = picture(drawn)
        fun isInk(x: Double, y: Double) = Color.red(picture.getPixel((x * picture.width).toInt(), (y * picture.height).toInt())) < 128
        assertTrue(isInk(0.005, 0.3) && isInk(0.7, 0.98) && !isInk(0.7, 0.3) && !isInk(0.98, 0.1))
        assertEquals(Signature.Kind.NOTHING_THERE, problem { Signature.drawn(emptyList(), 4f, SigningInk.BLACK) }.kind)
        assertTrue("a dot is something", Signature.drawn(listOf(listOf(5f to 5f)), 4f, SigningInk.BLUE).size.width > 3)
        val straight = Signature.drawn(listOf(listOf(0f to 5f, 300f to 5f)), 2f, SigningInk.BLUE)
        assertTrue(straight.size.height >= straight.size.width / 21)
    }

    @Test fun aTypedNameWorksInEveryLanguageAndSaysNothingAboutItself() {
        for (name in listOf("Jane Doe", "José Ñuñez", "Иван Петров", "山田太郎", "محمد علي", "प्रिया शर्मा", "שרה כהן")) {
            val signature = Signature.typed("  $name ", SigningInk.BLUE)
            assertTrue(name, signature.size.width > signature.size.height)
            assertTrue(name, picture(signature).count { it < 140 } > 100)
            assertEquals("Signature", "$signature")
        }
        assertEquals(Signature.Kind.NOTHING_THERE, problem { Signature.typed(" \n ", SigningInk.BLUE) }.kind)
        val odd = String(Character.toChars(0x10FFF0))
        assertEquals(Signature.Kind.CANNOT_DRAW to odd, problem { Signature.typed("A$odd", SigningInk.BLUE) }.let { it.kind to it.text })
        assertEquals(Signature.Kind.CANNOT_DRAW to "😀", problem { Signature.typed("Jo 😀", SigningInk.BLUE) }.let { it.kind to it.text })
    }

    @Test fun thePaperInAPhotoGoesAwayAlsoInAShadow() {
        /** Gray paper with a shadow from left to right, and a thick line on it. */
        fun photo(name: String, hasLine: Boolean) = File(folder, name).also { file ->
            val paper = Bitmap.createBitmap(1000, 600, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(paper)
            for (x in 0 until 1000) canvas.drawLine(x + 0.5f, 0f, x + 0.5f, 600f, Paint().apply { val gray = ((0.95 - 0.4 * x / 1000) * 255).toInt(); color = Color.rgb(gray, gray, gray); strokeWidth = 1f })
            if (hasLine) canvas.drawLine(200f, 400f, 800f, 200f, Paint().apply { color = 0xFF262626.toInt(); strokeWidth = 12f })
            file.outputStream().use { paper.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        val file = photo("paper.png", true)
        val signature = Signature.photo(file, true, SigningInk.BLACK)
        assertEquals(610f, signature.size.width, 20f)
        assertEquals(212f, signature.size.height, 20f)
        val picture = picture(signature, 400)
        val all = picture.width * picture.height
        assertTrue("the paper is see-through", picture.count { it > 250 } > all * 8 / 10)
        assertTrue("the line is there", picture.count { it < 60 } > all * 4 / 100)
        assertTrue("it goes up to the right", (0 until 200).all { Color.red(picture.getPixel(it, 0)) > 250 })
        assertEquals(PageSize(1000f, 600f), Signature.photo(file, false, SigningInk.BLACK).size)
        assertEquals(Signature.Kind.NO_INK, problem { Signature.photo(photo("empty.png", false), true, SigningInk.BLACK) }.kind)
        assertEquals(Signature.Kind.UNREADABLE, problem { Signature.photo(File(folder, "text.png").apply { writeText("no picture") }, true, SigningInk.BLACK) }.kind)
    }
}
