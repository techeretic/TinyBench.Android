package tools.tinybench.android.desk

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.text.input.KeyboardType
import java.io.ByteArrayOutputStream
import java.io.File
import java.math.BigDecimal
import java.time.LocalDate
import java.util.Base64
import java.util.Currency
import java.util.Locale
import kotlin.math.min
import kotlin.math.roundToInt
import tools.tinybench.android.R
import tools.tinybench.android.job.Terms
import tools.tinybench.android.core.ImageFiles
import tools.tinybench.android.core.ImageProblem
import tools.tinybench.android.core.ImageResizer
import tools.tinybench.android.core.Invoice
import tools.tinybench.android.core.InvoicePdf
import tools.tinybench.android.core.Numbers

object InvoiceMaker : Desk() {
    private enum class Terms(val days: Long?) { NOW(0), WEEK(7), TWO_WEEKS(14), MONTH(30), OTHER(null) }
    private class Party(id: String) {
        val name = Line("$id-name", R.string.name_or_business)
        val address = Line("$id-address", R.string.address, isLong = true)
        val email = Line("$id-email", R.string.email, suggests = KeyboardType.Email)
        val taxId = Line("$id-tax", R.string.tax_id)
        val all = listOf(name, address, email, taxId)
    }
    private class Item(val words: Line, val count: Line, val price: Line) { val all = listOf(words, count, price) }

    private const val MOST = 100
    private val number = Line("number", R.string.invoice_number, "INV-0001")
    private val issued = Day("issued", R.string.issue_date)
    private val terms = Choice("terms", R.string.due, Terms.entries, Terms.TWO_WEEKS) { terms ->
        when (terms) { Terms.NOW -> getString(R.string.on_receipt); Terms.OTHER -> getString(R.string.another_day); else -> terms.days!!.toInt().let { getQuantityString(R.plurals.in_days, it, it) } }
    }
    private val due = Day("due", R.string.due_date) { LocalDate.now().plusDays(14) }
    private val from = Party("from")
    private val to = Party("to")
    private val count = HiddenNumber("items", 1)
    private val items = List(MOST) { Item(Line("item-$it", R.string.item_words, example = "Logo design"), Line("count-$it", R.string.quantity, "1", suggests = KeyboardType.Decimal), Line("price-$it", R.string.unit_price, "", "0.00", KeyboardType.Decimal)) }
    private val currency = Choice("currency", R.string.currency, Invoice.CURRENCIES, "USD", isList = true, begin = ::usual) { code -> "$code · ${Currency.getInstance(code).getDisplayName(configuration.locales[0])}" }
    private val taxName = Line("tax-name", R.string.tax_name, example = "Tax, VAT, GST")
    private val taxRate = Line("tax-rate", R.string.tax_rate, "0", suggests = KeyboardType.Decimal)
    private val discount = Line("discount", R.string.discount, "0", suggests = KeyboardType.Decimal)
    private val isPercent = Choice("discount-kind", R.string.discount_in, listOf(true, false), true) { getString(if (it) R.string.in_percent else R.string.in_money) }
    private val notes = Line("notes", R.string.payment_notes, isLong = true)
    private val logoFile = Document("logo-file", R.string.add_logo, listOf("image/*"))
    private val logo = HiddenText("logo")
    private val accent = Tint("accent", R.string.accent, 0xFF4F46E5.toInt())
    private val isLetter = Choice("paper", R.string.paper, listOf(false, true), false, begin = { Locale.getDefault().country in listOf("US", "CA") }) { if (it) "Letter" else "A4" }

    /** What the next invoice has too. */
    private val own = from.all + listOf(currency, taxName, taxRate, notes, logo, accent, isLetter)
    private val all = own + listOf(number, issued, terms, due, count, discount, isPercent) + to.all + items.flatMap { it.all }

    private fun usual() = try { Currency.getInstance(Locale.getDefault())?.currencyCode?.takeIf { it in Invoice.CURRENCIES } } catch (_: IllegalArgumentException) { null } ?: "USD"
    private fun count(answers: Answers) = answers[count].toInt().coerceIn(1, MOST)

    override fun parts(answers: Answers): List<Part> {
        val many = count(answers)
        val lines = (0 until many).flatMap { index ->
            listOfNotNull(Heading { getString(R.string.item_number, index + 1) }) + items[index].all + if (many > 1) listOf(Act("remove-$index", R.string.remove_item, R.drawable.ic_close) { without(it, index) }) else emptyList()
        }
        return listOf(number, issued, terms) + listOfNotNull(due.takeIf { answers[terms] == Terms.OTHER }) +
            Section(R.string.from_you) + from.all + Section(R.string.bill_to) + to.all + lines +
            listOfNotNull(Act("add-item", R.string.add_item, R.drawable.ic_add) { it.with(count, count(it) + 1L) }.takeIf { many < MOST }) +
            Section(R.string.sums) + listOf(currency, taxName, taxRate, discount, isPercent, notes) +
            Section(R.string.look) + listOf(if (answers[logo].isEmpty()) logoFile else Act("no-logo", R.string.remove_logo, R.drawable.ic_close) { it.with(logo, "") }, accent, isLetter)
    }

    private fun without(answers: Answers, index: Int): Answers {
        val last = count(answers) - 1
        val moved = (index until last).fold(answers) { all, at -> items[at].all.zip(items[at + 1].all).fold(all) { now, (to, from) -> now.with(to, answers[from]) } }
        return items[last].all.fold(moved) { all, field -> all.with(field, field.start) }.with(count, last.toLong())
    }

    override fun taken(document: Document, file: File): (Answers) -> Answers {
        val picture = try { ImageFiles.picture(file, 1200) } catch (e: ImageProblem) { throw IllegalArgumentException(e) }
        val scale = min(1f, min(600f / picture.width, 300f / picture.height))
        val small = if (scale == 1f) picture else ImageResizer.scaled(picture, (picture.width * scale).roundToInt().coerceAtLeast(1), (picture.height * scale).roundToInt().coerceAtLeast(1))
        val bytes = ByteArrayOutputStream().also { small.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        return { it.with(logo, Base64.getEncoder().encodeToString(bytes)) }
    }

    override fun toKeep(answers: Answers) = answers.pack(all)
    override fun fromKept(text: String) = unpack(text, all)
    /** The next invoice, from the same sender. */
    override fun afterStartingOver(answers: Answers): Answers {
        val kept = unpack(answers.pack(own), own)
        return if (isUsed(answers)) kept.with(number, Invoice.next(answers[number].trim())) else kept.with(number, answers[number])
    }
    private fun isUsed(answers: Answers) = (to.all + items.flatMap { it.all }).any { answers[it] != it.start }
    override fun canStartOver(answers: Answers) = isUsed(answers)

    private class Wrong(val field: Line) : Exception()

    /** Throws if something isn't a number. */
    private fun invoice(answers: Answers, locale: Locale): Invoice {
        fun number(field: Line, most: Double = 1e12): BigDecimal {
            val typed = answers[field]
            if (typed.isBlank()) return BigDecimal.ZERO
            return BigDecimal.valueOf(Numbers.read(typed, locale)?.takeIf { it in -most..most } ?: throw Wrong(field))
        }
        fun party(of: Party) = Invoice.Party(answers[of.name], answers[of.address], answers[of.email], answers[of.taxId])
        val day = answers[issued]
        return Invoice(
            answers[number].trim(), day, answers[terms].days.let { if (it == null) answers[due] else day.plusDays(it) }, answers[currency], party(from), party(to),
            (0 until count(answers)).map { Invoice.Item(answers[items[it].words], number(items[it].count), number(items[it].price)) },
            answers[taxName], number(taxRate, 1000.0), number(discount), answers[isPercent], answers[notes], answers[accent], answers[isLetter],
            answers[logo].ifEmpty { null }?.let { try { Base64.getDecoder().decode(it) } catch (_: IllegalArgumentException) { null } }?.takeIf { BitmapFactory.decodeByteArray(it, 0, it.size) != null },
        )
    }

    override fun make(answers: Answers, work: Work): Made {
        val say = work.say
        val invoice = try { invoice(answers, work.locale) } catch (e: Wrong) {
            val index = e.field.id.substringAfter('-').toIntOrNull()
            return Made(listOf(Block.Trouble((if (index != null) say.getString(R.string.item_number, index + 1) + ", " else "") + say.getString(R.string.check_number, say.getString(e.field.label)))))
        }
        val totals = invoice.totals()
        work.goOn()
        val paper = InvoicePdf(invoice, say)
        work.goOn()
        fun money(amount: BigDecimal) = invoice.money(amount, work.locale)
        val rows = listOfNotNull(
            Block.Row(say.getString(R.string.paper_subtotal), money(totals.subtotal), "subtotal"),
            if (totals.discount.signum() == 0) null else Block.Row(say.getString(R.string.paper_discount), "-" + money(totals.discount), "discount"),
            if (invoice.taxRate.signum() == 0) null else Block.Row(invoice.taxName.trim().ifEmpty { say.getString(R.string.paper_tax) }, money(totals.tax), "tax"),
            Block.Row(say.getString(R.string.paper_total), money(totals.total), "total"),
        )
        fun safe(text: String) = text.replace(Regex("[^\\p{L}\\p{N}_.-]+"), "-").trim('-').take(40)
        val name = listOf(Terms(say).of("invoice"), safe(invoice.number), safe(invoice.to.name)).filter { it.isNotEmpty() }.joinToString("-")
        val sheets = say.getQuantityString(R.plurals.pages, paper.count, paper.count)
        return Made(
            listOf(Block.Rows(say.getString(R.string.sums), rows), Block.Picture(paper.picture(0, 2f), say.getString(R.string.invoice_preview, invoice.number), isPage = true), Block.Note("$sheets. ${say.getString(R.string.invoice_kept)}")),
            files = listOf(MadeFile("$name.pdf", "application/pdf", null) { paper.write(it) }), fact = "${say.getString(R.string.paper_total)}: ${money(totals.total)}",
        )
    }
}
