package tools.tinybench.android.desk

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.ui.text.input.KeyboardType
import androidx.core.graphics.createBitmap
import kotlin.math.ceil
import kotlin.math.max
import tools.tinybench.android.R
import tools.tinybench.android.core.Barcode
import tools.tinybench.android.core.ColorCode
import tools.tinybench.android.core.QrCode

private val BLACK = 0xFF000000.toInt()
private val WHITE = 0xFFFFFFFF.toInt()

internal fun png(name: String, bitmap: Bitmap) = MadeFile("$name.png", "image/png", R.string.png_picture) { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
internal fun svg(name: String, text: String) = MadeFile("$name.svg", "image/svg+xml", text.toByteArray(), R.string.svg_drawing)

object QrMaker : Desk() {
    private val isWifi = Choice("kind", R.string.code_for, listOf(false, true), false) { getString(if (it) R.string.wifi else R.string.link_or_text) }
    private val text = Line("text", R.string.link_or_text, example = "https://example.com", isLong = true, isExact = true)
    private val network = Line("network", R.string.network_name)
    private val security = Choice("security", R.string.security, listOf("WPA", "WEP", "nopass"), "WPA") { if (it == "nopass") getString(R.string.none) else it }
    private val password = Line("password", R.string.password, suggests = KeyboardType.Password, isHidden = true)
    private val isHidden = Switch("hidden", R.string.hidden_network)
    private val level = Choice("level", R.string.correction, QrCode.Level.entries, QrCode.Level.M) {
        getString(when (it) { QrCode.Level.L -> R.string.correction_low; QrCode.Level.M -> R.string.correction_medium; QrCode.Level.Q -> R.string.correction_quartile; QrCode.Level.H -> R.string.correction_high })
    }
    private val ink = Tint("ink", R.string.code_color, BLACK)
    private val ground = Tint("ground", R.string.background_color, WHITE)
    private val side = Amount("side", R.string.picture_size, 128..2048, 512, 64) { getString(R.string.pixels_by, it, it) }

    /** So that a shared link becomes a code. */
    override val shared get() = text

    override fun parts(answers: Answers) = listOf(isWifi) + if (answers[isWifi]) listOfNotNull(network, security, password.takeIf { answers[security] != "nopass" }, isHidden) else listOf(text)
    override fun options(answers: Answers) = listOf(ink, ground, level, side)
    override fun summary(answers: Answers, say: Resources) =
        "${ColorCode.hex(answers[ink])} / ${ColorCode.hex(answers[ground])}, ${level.name(say, answers[level])}, ${answers[side]} × ${answers[side]}"

    override fun make(answers: Answers, work: Work): Made {
        val say = work.say
        val words = if (answers[isWifi]) answers[network].takeIf { it.isNotEmpty() }?.let { QrCode.wifi(it, answers[security], answers[password], answers[isHidden]) } else answers[text].ifEmpty { null }
        if (words == null) return Made(listOf(Block.Note(say.getString(if (answers[isWifi]) R.string.type_network else R.string.type_for_code))))
        val code = try { QrCode.of(words, answers[level]) } catch (_: QrCode.TooLong) { return Made(listOf(Block.Trouble(say.getString(R.string.code_too_long)))) }
        val picture = draw(code, answers[side], answers[ink], answers[ground])
        val warning = if (contrast(answers[ink], answers[ground])) null else Block.Trouble(say.getString(R.string.code_contrast))
        return Made(listOfNotNull(Block.Picture(picture, say.getString(R.string.code_preview)), warning), files = listOf(png("qr-code", picture), svg("qr-code", code.svg(answers[ink], answers[ground]))))
    }

    /** Whole pixels for each module, so it stays sharp. What is left over goes to the margin. */
    internal fun draw(code: QrCode, side: Int, ink: Int = BLACK, ground: Int = WHITE): Bitmap {
        val module = max(1, side / (code.size + 4))
        val whole = max(side, code.size + 4)
        val start = (whole - module * code.size) / 2
        val made = createBitmap(whole, whole).apply { eraseColor(ground) }
        val canvas = Canvas(made); val paint = Paint().apply { color = ink }
        for (y in 0 until code.size) for (x in 0 until code.size) if (code[x, y]) canvas.drawRect((start + x * module).toFloat(), (start + y * module).toFloat(), (start + (x + 1) * module).toFloat(), (start + (y + 1) * module).toFloat(), paint)
        return made
    }
}

/** Readers look for dark on light. */
private fun contrast(ink: Int, ground: Int) = ColorCode.contrast(ink, ground) >= 3 && ColorCode.luminance(ink) < ColorCode.luminance(ground)

object BarcodeMaker : Desk() {
    private val kind = Choice("kind", R.string.format, Barcode.entries, Barcode.CODE128) { it.title }
    // Each kind has its own value, as few fit another kind.
    private val values = Barcode.entries.associateWith { Line("value-${it.name}", R.string.value, it.sample, isCode = true) }
    private val width = Amount("width", R.string.bar_width, 1..4, 2) { getString(R.string.pixels_short, it) }
    private val height = Amount("height", R.string.height, 30..200, 90, 5) { getString(R.string.pixels_short, it) }
    private val hasText = Switch("shows-text", R.string.show_text, true)
    private val ink = Tint("ink", R.string.code_color, BLACK)
    private val ground = Tint("ground", R.string.background_color, WHITE)

    override fun parts(answers: Answers) = listOf(kind, values.getValue(answers[kind]), Hint(answers[kind].hint))
    override fun options(answers: Answers) = listOf(width, height, hasText, ink, ground)
    override fun summary(answers: Answers, say: Resources) = "${answers[width]} × ${answers[height]}, ${ColorCode.hex(answers[ink])} / ${ColorCode.hex(answers[ground])}"

    override fun make(answers: Answers, work: Work): Made {
        val say = work.say
        val value = answers[values.getValue(answers[kind])]
        val code = answers[kind].encode(value) ?: return Made(
            listOf(if (value.isEmpty()) Block.Note(say.getString(R.string.type_for_code)) else Block.Trouble(if (answers[kind] == Barcode.CODE128) say.getString(R.string.code128_only) else say.getString(R.string.not_valid_for, value, answers[kind].title))),
        )
        val picture = draw(code, answers)
        val warning = if (contrast(answers[ink], answers[ground])) null else Block.Trouble(say.getString(R.string.code_contrast))
        val name = "barcode-${answers[kind].name.lowercase()}-${value.replace(Regex("[^\\w-]+"), "_").take(40)}"
        return Made(listOfNotNull(Block.Picture(picture, say.getString(R.string.barcode_preview, answers[kind].title, code.text)), warning), files = listOf(png(name, picture), svg(name, drawing(code, answers))))
    }

    private const val MARGIN = 12
    private const val LETTERS = 16

    /** Three times as large as it says, for print. */
    private fun draw(code: Barcode.Drawn, answers: Answers): Bitmap {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = answers[ink]; textSize = LETTERS * 3f; typeface = Typeface.MONOSPACE; textAlign = Paint.Align.CENTER }
        val bar = answers[width] * 3; val tall = answers[height] * 3
        val under = if (answers[hasText]) (LETTERS + 4) * 3 else 0
        val across = max(code.bars.length * bar, if (under > 0) ceil(paint.measureText(code.text)).toInt() else 0)
        val made = createBitmap(across + MARGIN * 6, tall + under + MARGIN * 6).apply { eraseColor(answers[ground]) }
        val canvas = Canvas(made)
        val left = (made.width - code.bars.length * bar) / 2; val top = MARGIN * 3
        paint.isAntiAlias = false
        code.bars.forEachIndexed { i, one -> if (one == '1') canvas.drawRect((left + i * bar).toFloat(), top.toFloat(), (left + (i + 1) * bar).toFloat(), (top + tall).toFloat(), paint) }
        paint.isAntiAlias = true
        if (under > 0) canvas.drawText(code.text, made.width / 2f, top + tall + (LETTERS + 1) * 3f, paint)
        return made
    }

    private fun drawing(code: Barcode.Drawn, answers: Answers): String {
        val bar = answers[width]; val tall = answers[height]
        val wide = code.bars.length * bar + 2 * MARGIN; val all = tall + 2 * MARGIN + if (answers[hasText]) LETTERS + 4 else 0
        val bars = Regex("1+").findAll(code.bars).joinToString("") { "M${MARGIN + it.range.first * bar} ${MARGIN}h${it.value.length * bar}v${tall}h-${it.value.length * bar}z" }
        fun safe(text: String) = text.replace("&", "&amp;").replace("<", "&lt;").filter { it >= ' ' }
        val text = if (answers[hasText]) "<text x=\"${wide / 2.0}\" y=\"${MARGIN + tall + LETTERS + 1}\" font-family=\"monospace\" font-size=\"$LETTERS\" text-anchor=\"middle\" fill=\"${ColorCode.hex(answers[ink])}\" xml:space=\"preserve\">${safe(code.text)}</text>" else ""
        return "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"$wide\" height=\"$all\" viewBox=\"0 0 $wide $all\"><path fill=\"${ColorCode.hex(answers[ground])}\" d=\"M0 0h${wide}v${all}H0z\"/><path fill=\"${ColorCode.hex(answers[ink])}\" shape-rendering=\"crispEdges\" d=\"$bars\"/>$text</svg>\n"
    }
}
