package tools.tinybench.android.core

/** Something to fill in on a PDF. It can be on its pages more than once. */
data class FormField(
    /** The same each time the same file is read. */
    val id: Int,
    /** What the form says it is for, or else its name. */
    val title: String,
    val kind: Kind,
    /** What it says in the file. A signature field that is signed isn't empty. */
    val value: Value,
    val isRequired: Boolean,
    val places: List<Place>,
) {
    sealed interface Kind {
        /** [longest] is how many characters fit, if there is a limit. */
        data class Text(val isLong: Boolean, val longest: Int?) : Kind
        data object Checkbox : Kind
        /** One of these, or none. */
        data class Radio(val options: List<Option>) : Kind
        /** [canType] allows a text that isn't in the list. */
        data class Choice(val options: List<Option>, val several: Boolean, val canType: Boolean) : Kind
        /** Where a signature is meant to go. */
        data object Signature : Kind
    }

    /** [id] is what the form calls it. */
    data class Option(val id: String, val name: String)

    sealed interface Value {
        val isEmpty: Boolean

        data class Text(val text: String) : Value { override val isEmpty get() = text.isEmpty() }
        data class On(val isOn: Boolean) : Value { override val isEmpty get() = !isOn }
        /** The ids of options. */
        data class Chosen(val ids: List<String>) : Value { override val isEmpty get() = ids.isEmpty() }
    }

    /** [page] starts at 1. [option] is which one this is, for radio buttons. */
    data class Place(val page: Int, val frame: Frame, val option: String?)

    fun names(ids: List<String>): List<String> {
        val options = when (kind) { is Kind.Choice -> kind.options; is Kind.Radio -> kind.options; else -> emptyList() }
        return ids.map { id -> options.find { it.id == id }?.name ?: id }
    }
}
