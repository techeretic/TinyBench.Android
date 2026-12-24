package tools.tinybench.android.core

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withTranslation
import com.tom_roush.pdfbox.pdmodel.PDDocument
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.math.BigDecimal
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import tools.tinybench.android.R

/** An invoice on paper: first where everything goes, then the same pages on the screen and in the PDF. */
class InvoicePdf(private val invoice: Invoice, private val say: Resources) {
    private val locale: Locale = say.configuration.locales[0]
    private val width = if (invoice.isLetter) 612 else 595
    private val height = if (invoice.isLetter) 792 else 842
    private val accent = invoice.accent or (0xFF shl 24)
    private val pages = mutableListOf<MutableList<(Canvas) -> Unit>>()
    /** From the top. */
    private var y = 0f

    val count get() = pages.size

    init { layOut() }

    private fun draw(what: (Canvas) -> Unit) { pages.last() += what }
    private fun paint(size: Float, color: Int = INK, isBold: Boolean = false) = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        textSize = size; this.color = color; typeface = if (isBold) Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) else Typeface.SANS_SERIF
    }

    /** [y] is where the letters stand. Returns how wide it is. */
    private fun line(text: String, x: Float, y: Float, paint: TextPaint, isRight: Boolean = false): Float {
        val wide = paint.apart(text).measureText(text)
        draw { it.drawText(text, if (isRight) x - wide else x, y, paint) }
        return wide
    }

    private fun lines(text: String, wide: Float, paint: TextPaint, step: Float): StaticLayout =
        StaticLayout.Builder.obtain(text, 0, text.length, paint.apart(text), max(1, wide.toInt())).setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false)
            .setLineSpacing(step - (paint.fontMetrics.descent - paint.fontMetrics.ascent), 1f).build()

    /** [y] is where the first line stands. */
    private fun block(text: StaticLayout, x: Float, y: Float) { val top = y - text.getLineBaseline(0); draw { it.withTranslation(x, top) { text.draw(this) } } }

    private fun newPage() { pages += mutableListOf<(Canvas) -> Unit>(); y = MARGIN }

    private fun layOut() {
        val right = width - MARGIN
        val totals = invoice.totals()
        fun money(amount: BigDecimal) = invoice.money(amount, locale)
        newPage()
        val band = Paint().apply { color = accent }
        draw { it.drawRect(0f, 0f, width.toFloat(), 6f, band) }

        var logoHeight = 0f
        val logo = invoice.logo?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
        if (logo != null) {
            val scale = min(1f, min(150f / logo.width, 60f / logo.height))
            logoHeight = logo.height * scale
            draw { it.drawBitmap(logo, null, RectF(MARGIN, MARGIN, MARGIN + logo.width * scale, MARGIN + logoHeight), Paint(Paint.FILTER_BITMAP_FLAG)) }
        } else if (invoice.from.name.isNotBlank()) {
            // Without a logo, the name stands in for it.
            block(lines(invoice.from.name.trim(), width / 2f - MARGIN, paint(16f, isBold = true), 20f).also { logoHeight = it.height.toFloat() }, MARGIN, MARGIN + 22)
        }
        line(say.getString(R.string.paper_invoice), right, MARGIN + 22, paint(24f, accent, true), isRight = true)
        var meta = MARGIN + 44
        for ((name, value) in listOfNotNull(R.string.paper_number to invoice.number, R.string.paper_issued to date(invoice.issued), invoice.due?.let { R.string.paper_due to date(it) })) {
            val wide = line(value, right, meta, paint(10f, isBold = true), isRight = true)
            line(say.getString(name), right - wide - 8, meta, paint(10f, MUTED), isRight = true)
            meta += 15
        }
        y = max(MARGIN + logoHeight + 24, meta + 14)

        val column = (width - 2 * MARGIN - 24) / 2
        y = max(party(R.string.paper_from, invoice.from, MARGIN, column), party(R.string.paper_to, invoice.to, MARGIN + column + 24, column)) + 18
        items(totals, ::money)
        sums(totals, ::money)
        notes()
        for ((index, page) in pages.withIndex()) {
            val text = if (pages.size > 1) say.getString(R.string.paper_page, invoice.number, index + 1, pages.size) else invoice.number
            val small = paint(8f, MUTED).apart(text)
            page += { it.drawText(text, (width - small.measureText(text)) / 2, height - MARGIN + 20, small) }
        }
    }

    private fun date(day: LocalDate) = day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale))

    /** Returns where it ends. */
    private fun party(title: Int, party: Invoice.Party, x: Float, wide: Float): Float {
        var at = y
        line(say.getString(title).uppercase(locale), x, at, paint(8f, accent, true))
        at += 14
        fun add(text: String, paint: TextPaint, step: Float) { if (text.isNotBlank()) lines(text.trim(), wide, paint, step).let { block(it, x, at); at += it.lineCount * step } }
        add(party.name, paint(11f, isBold = true), 14f)
        add(party.address, paint(9.5f), 12.5f)
        add(party.email, paint(9.5f, MUTED), 12.5f)
        if (party.taxId.isNotBlank()) add(say.getString(R.string.paper_tax_id, party.taxId.trim()), paint(9.5f, MUTED), 12.5f)
        return at
    }

    private val bottom get() = height - MARGIN - 30
    private val countEnd get() = width - MARGIN - 230
    private val priceEnd get() = width - MARGIN - 100
    private val amountEnd get() = width - MARGIN - 6

    private fun head() {
        val pale = Paint().apply { color = Color.rgb(pale(Color.red(accent)), pale(Color.green(accent)), pale(Color.blue(accent))) }
        val top = y - 16
        draw { it.drawRect(MARGIN, top, width - MARGIN, top + 22, pale) }
        line(say.getString(R.string.paper_words), MARGIN + 6, y, paint(9f, isBold = true))
        for ((name, end) in listOf(R.string.paper_count to countEnd, R.string.paper_price to priceEnd, R.string.paper_amount to amountEnd)) line(say.getString(name), end, y, paint(9f, isBold = true), isRight = true)
        y += 24
    }
    private fun pale(part: Int) = (part * 0.12 + 255 * 0.88).toInt()

    private fun items(totals: Invoice.Totals, money: (BigDecimal) -> String) {
        head()
        val rule = Paint().apply { color = RULE; strokeWidth = 0.5f }
        for ((index, item) in invoice.items.withIndex()) {
            if (item.isEmpty) continue
            val words = lines(item.words.trim().ifEmpty { "–" }, countEnd - 60 - MARGIN, paint(10f), 13f)
            val tall = words.lineCount * 13f + 8
            if (y + tall > bottom && y > MARGIN + 30) { newPage(); y += 16; head() }
            line(item.count.stripTrailingZeros().toPlainString(), countEnd, y, paint(10f), isRight = true)
            line(money(item.price), priceEnd, y, paint(10f), isRight = true)
            line(money(totals.lines[index]), amountEnd, y, paint(10f), isRight = true)
            block(words, MARGIN + 6, y)
            y += tall
            val at = y - 10
            draw { it.drawLine(MARGIN, at, width - MARGIN, at, rule) }
        }
    }

    private fun sums(totals: Invoice.Totals, money: (BigDecimal) -> String) {
        fun percent(rate: BigDecimal) = "${rate.stripTrailingZeros().toPlainString()}%"
        val rows = listOfNotNull(
            say.getString(R.string.paper_subtotal) to money(totals.subtotal),
            if (totals.discount.signum() == 0) null else say.getString(R.string.paper_discount) + (if (invoice.isDiscountPercent) " (${percent(invoice.discount)})" else "") to "-" + money(totals.discount),
            if (invoice.taxRate.signum() == 0) null else "${invoice.taxName.trim().ifEmpty { say.getString(R.string.paper_tax) }} (${percent(invoice.taxRate)})" to money(totals.tax),
        )
        if (y + rows.size * 16 + 40 > bottom) newPage()
        y += 8
        for ((name, value) in rows) {
            line(name, priceEnd, y, paint(10f, MUTED), isRight = true)
            line(value, amountEnd, y, paint(10f), isRight = true)
            y += 16
        }
        y += 8
        val top = y - 18
        val fill = Paint().apply { color = accent }
        draw { it.drawRect(countEnd - 40, top, width - MARGIN, top + 28, fill) }
        val on = if (0.2126 * Color.red(accent) + 0.7152 * Color.green(accent) + 0.0722 * Color.blue(accent) > 0.55 * 255) INK else Color.WHITE
        line(say.getString(R.string.paper_total), priceEnd, y, paint(12f, on, true), isRight = true)
        line(money(totals.total), amountEnd, y, paint(12f, on, true), isRight = true)
        y += 44
    }

    private fun notes() {
        if (invoice.notes.isBlank()) return
        val all = lines(invoice.notes.trim(), width - 2 * MARGIN, paint(9.5f), 12.5f)
        if (y + 16 + all.lineCount * 12.5f > bottom) newPage().also { y += 8 }
        line(say.getString(R.string.paper_notes).uppercase(locale), MARGIN, y, paint(8f, accent, true))
        y += 14
        for (index in 0 until all.lineCount) {
            if (y > bottom) { newPage(); y += 8 }
            line(all.text.substring(all.getLineStart(index), all.getLineEnd(index)).trimEnd(), MARGIN, y, paint(9.5f))
            y += 12.5f
        }
    }

    fun picture(page: Int, scale: Float): Bitmap {
        val made = createBitmap((width * scale).toInt(), (height * scale).toInt()).apply { eraseColor(Color.WHITE) }
        val canvas = Canvas(made).apply { scale(scale, scale) }
        pages[page].forEach { it(canvas) }
        return made
    }

    fun write(to: OutputStream) {
        val drawn = ByteArrayOutputStream()
        val document = PdfDocument()
        try {
            for ((index, page) in pages.withIndex()) {
                val sheet = document.startPage(PdfDocument.PageInfo.Builder(width, height, index + 1).create())
                page.forEach { it(sheet.canvas) }
                document.finishPage(sheet)
            }
            document.writeTo(drawn)
        } finally {
            document.close()
        }
        PDDocument.load(drawn.toByteArray()).use { made ->
            made.documentInformation.title = say.getString(R.string.paper_title, invoice.number)
            invoice.from.name.trim().ifEmpty { null }?.let { made.documentInformation.author = it }
            made.documentInformation.creator = "TinyBench"
            made.save(to)
        }
    }

    private companion object {
        const val MARGIN = 48f
        val INK = Color.rgb(26, 26, 31)
        val MUTED = Color.rgb(107, 107, 120)
        val RULE = Color.rgb(217, 217, 224)
    }
}
