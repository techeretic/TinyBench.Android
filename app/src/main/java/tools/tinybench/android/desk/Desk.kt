package tools.tinybench.android.desk

import android.content.res.Resources
import android.graphics.Bitmap
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import java.io.OutputStream
import java.util.Locale

/**
 * A tool that works on what someone types and chooses. The result follows by itself, so there is no button to run it. A tool says
 * what it asks for and what it makes of that, and `DeskScreen` does the rest. The work itself is in `core/`.
 */
abstract class Desk {
    /** The long text it works on, if it takes one. */
    open val words: Words? = null
    /** What it asks for, under the text. It can depend on the other answers. */
    open fun parts(answers: Answers): List<Part> = emptyList()
    /** The rarer choices, behind one button that says what is chosen. */
    open fun options(answers: Answers): List<Part> = emptyList()
    open fun summary(answers: Answers, say: Resources): String = ""
    /** Not on the main thread. Throws what [Work.goOn] throws once nobody waits for it. */
    abstract fun make(answers: Answers, work: Work): Made
    /** For a text that is the result already: without the choices that would act a second time. */
    open fun afterReplacing(answers: Answers) = answers
    /** Offered for any text that is shared with the app. */
    open val suitsAnyText get() = words != null
    /** The result changes with the time. */
    /** Its text is still there the next time, until someone deletes it. */
    open val keepsDraft get() = false
    open fun isTicking(answers: Answers) = false
}

/** What a tool can use while it works. */
class Work(val say: Resources, val goOn: () -> Unit) {
    /** The device's language, for sorting and numbers. */
    val locale: Locale get() = say.configuration.locales[0]
}

/** What a tool made. */
data class Made(
    val blocks: List<Block> = emptyList(),
    /** What Copy, Share and Save to Files give. Null if there is no single text. */
    val words: String? = null,
    /** The text someone gave, changed: it can go back in the box, or on to another tool. */
    val text: String? = null,
    /** The most important part in one line, which stays in sight while someone types. */
    val fact: String = "",
    /** The word a saved file gets after the name of its text: "Notes, counts.txt". */
    val fileWord: String = "result",
    val ending: String = "txt",
    /** Files to share and save, in place of the words. */
    val files: List<MadeFile> = emptyList(),
    /** What the Copy button says. */
    val copyWords: Int? = null,
    /** Something for a part of the screen that only this tool has. */
    val extra: Any? = null,
)

/** A file that is only written once someone wants it. Files with a [label] are the same thing in several kinds, of which someone chooses one. */
class MadeFile(val name: String, val mime: String, @param:StringRes val label: Int? = null, val write: (OutputStream) -> Unit) {
    constructor(name: String, mime: String, bytes: ByteArray, label: Int? = null) : this(name, mime, label, { it.write(bytes) })
}

/** A part of a result. */
sealed interface Block {
    /** Numbers to see at a glance. */
    data class Big(val numbers: List<Pair<String, String>>) : Block
    data class Row(val name: String, val value: String, val id: String = name)
    /** [canCopy] is for values that someone may want one of. */
    data class Rows(val title: String?, val rows: List<Row>, val note: String? = null, val canCopy: Boolean = false) : Block
    /** One text, which can be a whole book. [nothing] is said if it is empty. */
    data class Long(val title: String, val text: String, val nothing: String, val fact: String? = null, val isCode: Boolean = false) : Block
    /** One of several results. [words] is all of it, made once someone wants it. */
    class Version(val beginning: String, val id: String, val name: String? = null, val spoken: String? = null, val canReplace: Boolean = false, val isCode: Boolean = false, val words: (goOn: () -> Unit) -> String)
    data class Versions(val title: String, val fact: String?, val versions: List<Version>, val nothing: String, val note: String? = null) : Block
    /** What is wrong, and what to do about it. */
    data class Trouble(val text: String) : Block
    data class Note(val text: String) : Block
    data class Good(val text: String) : Block
    data class Picture(val bitmap: Bitmap, val description: String) : Block
    data class Table(val title: String?, val head: List<String>, val rows: List<List<String>>) : Block
    class Drawn(val content: @Composable (DeskJob) -> Unit) : Block
}
