package tools.tinybench.android.desk

import android.content.res.Resources
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.input.KeyboardType
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import tools.tinybench.android.R

/** Something on a tool's screen, above its result. */
sealed interface Part

/** Something someone types or chooses. [id] finds it in [Answers], and in tests. */
sealed class Field<T>(val id: String, @param:StringRes val label: Int, start: T) : Part {
    open val start: T = start
}

/** The long text a tool works on, in a box of its own. */
class Words(id: String = "text", @StringRes label: Int = R.string.your_text, @param:StringRes val hint: Int = R.string.type_or_paste, val isCode: Boolean = false, val isExact: Boolean = isCode) :
    Field<String>(id, label, "")

/** One line, or a few with [isLong]. [suggests] is for the kind of keyboard only: anything can be typed. With [isExact], the keyboard
 * changes no capitals or words, as in a link. */
class Line(
    id: String, @StringRes label: Int, start: String = "", val example: String? = null, val suggests: KeyboardType = KeyboardType.Text,
    val isHidden: Boolean = false, val isCode: Boolean = false, val isExact: Boolean = isCode, val isLong: Boolean = false, /** Any color CSS knows, typed or picked. */ val isColor: Boolean = false,
) : Field<String>(id, label, start)

/** A few choices next to each other, or a list to open if there are more. [begin] is for what depends on the phone's language. */
class Choice<T : Any>(
    id: String, @StringRes label: Int, val values: List<T>, start: T, val isList: Boolean = values.size > 4, private val begin: (() -> T)? = null, val name: Resources.(T) -> String,
) : Field<T>(id, label, start) { override val start get() = begin?.invoke() ?: super.start }

class Switch(id: String, @StringRes label: Int, start: Boolean = false) : Field<Boolean>(id, label, start)

/** A number that goes up and down in steps. [words] says it with its unit. */
class Amount(id: String, @StringRes label: Int, val range: IntRange, start: Int, val step: Int = 1, val words: Resources.(Int) -> String = { "$it" }) :
    Field<Int>(id, label, start)

/** A color, as 0xAARRGGBB. */
class Tint(id: String, @StringRes label: Int, start: Int) : Field<Int>(id, label, start)

/** [begin] is asked each time, as the app can be open for days. */
class Day(id: String, @StringRes label: Int, private val begin: () -> LocalDate = LocalDate::now) : Field<LocalDate>(id, label, begin()) { override val start get() = begin() }
class Clock(id: String, @StringRes label: Int, private val begin: () -> LocalTime) : Field<LocalTime>(id, label, begin()) { override val start get() = begin() }

/** A file of any kind, of which the job has a copy. [content] is what the tool read from it. */
data class Picked(val name: String, val file: File, val content: Any? = null)
class Document(id: String, @StringRes label: Int, val types: List<String> = listOf("*/*")) : Field<Picked?>(id, label, null) {
    fun takes(type: String?) = type != null && types.any { it == type || it == "*/*" || (it.endsWith("/*") && type.startsWith(it.dropLast(1))) }
}

/** Kept with the answers, but nothing on the screen. */
abstract class Hidden<T>(id: String, start: T) : Field<T>(id, 0, start)

class Section(@param:StringRes val title: Int) : Part
/** A title that says a number. */
class Heading(val words: Resources.() -> String) : Part
class Hint(val words: Resources.() -> String) : Part { constructor(@StringRes text: Int) : this({ getString(text) }) }
/** A button that changes what is chosen. */
class Act(
    val id: String, @param:StringRes val label: Int, @param:DrawableRes val symbol: Int? = null, val isMain: Boolean = false, val isReady: Boolean = true, val change: (Answers) -> Answers,
) : Part
/** Something only one tool has. */
class Drawn(val content: @Composable (DeskJob) -> Unit) : Part

/** Everything someone typed and chose. */
class Answers private constructor(private val all: Map<String, Any?>) {
    constructor() : this(emptyMap())

    @Suppress("UNCHECKED_CAST")
    operator fun <T> get(field: Field<T>): T = if (field.id in all) all[field.id] as T else field.start
    fun <T> with(field: Field<T>, value: T) = Answers(all + (field.id to value))
    fun has(field: Field<*>) = field.id in all
    val isEmpty get() = all.isEmpty()
    /** Apart from the long text. */
    fun isSame(other: Answers, words: Words?) = (all - listOfNotNull(words?.id).toSet()) == (other.all - listOfNotNull(words?.id).toSet())
}
