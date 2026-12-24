package tools.tinybench.android.desk

import android.content.res.Resources
import tools.tinybench.android.R
import tools.tinybench.android.core.data.XmlProblem
import tools.tinybench.android.core.data.XmlProblem.Kind

/** "12 bytes", "3.4 kB" */
fun Resources.size(bytes: Long): String {
    val locale = configuration.locales[0]
    return when {
        bytes < 1000 -> getQuantityString(R.plurals.bytes_count, bytes.toInt(), bytes.toInt())
        bytes < 999_950 -> "%.1f kB".format(locale, bytes / 1000.0)
        else -> "%.1f MB".format(locale, bytes / 1_000_000.0)
    }
}

/** What is wrong with an XML text, and where. */
fun XmlProblem.words(say: Resources): String {
    val what = when (kind) {
        Kind.EMPTY -> say.getString(R.string.xml_empty)
        Kind.NO_TAG -> say.getString(R.string.xml_no_tag)
        Kind.ENDS_EARLY -> say.getString(R.string.xml_ends_early)
        Kind.NOT_CLOSED -> say.getString(R.string.xml_not_closed, found)
        Kind.WRONG_END -> if (expected.isEmpty()) say.getString(R.string.xml_only_end, found) else say.getString(R.string.xml_wrong_end, found, expected)
        Kind.BAD_NAME -> say.getString(R.string.xml_bad_name, found)
        Kind.NO_EQUALS -> say.getString(R.string.xml_no_equals, found)
        Kind.NO_QUOTES -> say.getString(R.string.xml_no_quotes, found)
        Kind.NO_SPACE -> say.getString(R.string.xml_no_space, found)
        Kind.LESS_IN_VALUE -> say.getString(R.string.xml_less, found)
        Kind.TWICE -> say.getString(R.string.xml_twice, found)
        Kind.BAD_AMPERSAND -> say.getString(R.string.xml_ampersand)
        Kind.UNKNOWN_ENTITY -> say.getString(R.string.xml_entity, found)
        Kind.TEXT_OUTSIDE -> say.getString(R.string.xml_outside)
        Kind.SECOND_ROOT -> say.getString(R.string.xml_second_root)
        Kind.UNKNOWN_PREFIX -> say.getString(R.string.xml_prefix, found)
        Kind.BAD_COMMENT -> say.getString(R.string.xml_comment)
        Kind.BAD_SIGN -> say.getString(R.string.xml_sign, found)
        Kind.TOO_DEEP -> say.getString(R.string.xml_deep)
        Kind.TOO_LARGE -> say.getString(R.string.xml_large)
    }
    return if (kind == Kind.EMPTY) what else say.getString(R.string.at_line, line, column, what)
}
