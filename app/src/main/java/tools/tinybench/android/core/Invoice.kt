package tools.tinybench.android.core

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.time.LocalDate
import java.util.Currency
import java.util.Locale

/** What someone has to pay, and for what. */
data class Invoice(
    val number: String, val issued: LocalDate, val due: LocalDate?, val currency: String, val from: Party, val to: Party, val items: List<Item>,
    val taxName: String = "", val taxRate: BigDecimal = BigDecimal.ZERO, val discount: BigDecimal = BigDecimal.ZERO, val isDiscountPercent: Boolean = true,
    val notes: String = "", val accent: Int = 0x4F46E5, val isLetter: Boolean = false, /** A PNG. */ val logo: ByteArray? = null,
) {
    data class Party(val name: String = "", val address: String = "", val email: String = "", val taxId: String = "")
    data class Item(val words: String, val count: BigDecimal, val price: BigDecimal) { val isEmpty get() = words.isBlank() && count.signum() == 0 && price.signum() == 0 }
    data class Totals(val lines: List<BigDecimal>, val subtotal: BigDecimal, val discount: BigDecimal, val tax: BigDecimal, val total: BigDecimal)

    /** Each line is rounded first, so what someone adds up by hand is the same. The discount comes before the tax. */
    fun totals(): Totals {
        val digits = digits(currency)
        fun round(amount: BigDecimal) = amount.setScale(digits, RoundingMode.HALF_UP)
        fun percent(of: BigDecimal, rate: BigDecimal) = of * rate.movePointLeft(2)
        val lines = items.map { round(it.count * it.price) }
        val subtotal = lines.fold(round(BigDecimal.ZERO), BigDecimal::add)
        val less = round((if (isDiscountPercent) percent(subtotal, discount) else discount).coerceIn(BigDecimal.ZERO, subtotal.max(BigDecimal.ZERO)))
        val tax = round(percent(subtotal - less, taxRate))
        return Totals(lines, subtotal, less, tax, subtotal - less + tax)
    }

    fun money(amount: BigDecimal, locale: Locale): String = NumberFormat.getCurrencyInstance(locale).apply {
        currency = Currency.getInstance(this@Invoice.currency)
        minimumFractionDigits = digits(this@Invoice.currency)
        maximumFractionDigits = minimumFractionDigits
        // A price can be finer than what is paid.
        if (amount.stripTrailingZeros().scale() > maximumFractionDigits) maximumFractionDigits = 6
    }.format(amount)

    companion object {
        val CURRENCIES = "USD EUR GBP INR JPY CNY CAD AUD NZD CHF SEK NOK DKK PLN CZK SGD HKD AED SAR ZAR BRL MXN KRW IDR THB PHP MYR TRY ILS NGN KES".split(" ")
        private fun digits(currency: String) = Currency.getInstance(currency).defaultFractionDigits.coerceAtLeast(0)

        /** "INV-0009" becomes "INV-0010". Zeros in front stay. */
        fun next(number: String): String {
            val (before, digits, after) = (Regex("(.*?)(\\d+)(\\D*)").matchEntire(number) ?: return if (number.isBlank()) "INV-0001" else "$number-2").destructured
            return before + digits.toBigInteger().inc().toString().padStart(digits.length, '0') + after
        }
    }
}
