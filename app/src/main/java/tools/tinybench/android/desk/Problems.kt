package tools.tinybench.android.desk

import android.content.res.Resources
import tools.tinybench.android.R
import tools.tinybench.android.core.data.Json
import tools.tinybench.android.core.data.JsonPath
import tools.tinybench.android.core.data.JsonSchema
import tools.tinybench.android.core.data.SqlText
import tools.tinybench.android.core.data.XPath
import tools.tinybench.android.core.data.XmlProblem
import tools.tinybench.android.core.data.XmlProblem.Kind
import tools.tinybench.android.core.data.Yaml
import tools.tinybench.android.core.pattern.PatternProblem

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

/** What is wrong with a pattern, and what to do about it. */
fun PatternProblem.words(say: Resources): String {
    val text = when (kind) {
        PatternProblem.Kind.OPEN_GROUP -> R.string.pattern_open_group
        PatternProblem.Kind.STRAY_CLOSING -> R.string.pattern_stray_closing
        PatternProblem.Kind.OPEN_SET -> R.string.pattern_open_set
        PatternProblem.Kind.ENDS_IN_BACKSLASH -> R.string.pattern_ends_in_backslash
        PatternProblem.Kind.BACKWARDS -> R.string.pattern_backwards
        PatternProblem.Kind.BAD_NAME -> R.string.pattern_bad_name
        PatternProblem.Kind.BARE_SIGN -> R.string.pattern_bare_sign
        PatternProblem.Kind.NOTHING_TO_REPEAT -> R.string.pattern_nothing_to_repeat
        PatternProblem.Kind.UNKNOWN_ESCAPE -> R.string.pattern_unknown_escape
        PatternProblem.Kind.UNKNOWN_PROPERTY -> R.string.pattern_unknown_property
        PatternProblem.Kind.UNKNOWN_GROUP -> R.string.pattern_unknown_group
        PatternProblem.Kind.SAME_NAME -> R.string.pattern_same_name
        PatternProblem.Kind.OTHER_KIND -> R.string.pattern_other_kind
        PatternProblem.Kind.TOO_SLOW -> R.string.pattern_too_slow
        PatternProblem.Kind.TOO_BIG -> R.string.pattern_too_big
        PatternProblem.Kind.RESULT_TOO_LONG -> R.string.pattern_result_too_long
    }
    return say.getString(text, part)
}

/** What is wrong with a JSON text, and where. */
fun Json.Problem.words(say: Resources): String {
    val what = say.getString(when (kind) {
        Json.Problem.Kind.EMPTY -> return say.getString(R.string.json_empty)
        Json.Problem.Kind.ENDS_EARLY -> R.string.json_ends_early
        Json.Problem.Kind.UNEXPECTED -> R.string.json_unexpected
        Json.Problem.Kind.TRAILING_COMMA -> R.string.json_comma
        Json.Problem.Kind.SINGLE_QUOTES -> R.string.json_single_quotes
        Json.Problem.Kind.NAME_WITHOUT_QUOTES -> R.string.json_bare_name
        Json.Problem.Kind.OPEN_TEXT -> R.string.json_open_text
        Json.Problem.Kind.BAD_ESCAPE -> R.string.json_escape
        Json.Problem.Kind.LINE_IN_TEXT -> R.string.json_line
        Json.Problem.Kind.BAD_NUMBER -> R.string.json_number
        Json.Problem.Kind.MORE_AFTER_END -> R.string.json_more
        Json.Problem.Kind.COMMENT -> R.string.json_comments
        Json.Problem.Kind.TOO_DEEP -> R.string.json_deep
    }, found)
    return say.getString(R.string.at_line, line, column, what)
}

fun JsonPath.Problem.words(say: Resources): String {
    val what = say.getString(when (kind) {
        JsonPath.Problem.Kind.NO_START -> R.string.path_no_start
        JsonPath.Problem.Kind.SPACE_AT_START, JsonPath.Problem.Kind.SPACE_AT_END -> R.string.path_space
        JsonPath.Problem.Kind.UNEXPECTED -> R.string.path_unexpected
        JsonPath.Problem.Kind.EXPECTED -> R.string.path_expected
        JsonPath.Problem.Kind.NAME_AFTER_DOT -> R.string.path_name
        JsonPath.Problem.Kind.NO_SELECTOR -> R.string.path_selector
        JsonPath.Problem.Kind.BAD_INDEX -> R.string.path_index
        JsonPath.Problem.Kind.OPEN_TEXT -> R.string.path_open_text
        JsonPath.Problem.Kind.BAD_ESCAPE -> R.string.path_escape
        JsonPath.Problem.Kind.LINE_IN_TEXT -> R.string.path_line
        JsonPath.Problem.Kind.NOT_COMPARISON -> R.string.path_not
        JsonPath.Problem.Kind.NOT_LITERAL, JsonPath.Problem.Kind.LONE_LITERAL -> R.string.path_literal
        JsonPath.Problem.Kind.RETURNS_VALUE -> R.string.path_returns
        JsonPath.Problem.Kind.NOT_SINGULAR -> R.string.path_singular
        JsonPath.Problem.Kind.IS_TEST -> R.string.path_is_test
        JsonPath.Problem.Kind.BAD_NUMBER -> R.string.json_number
        JsonPath.Problem.Kind.UNKNOWN_FUNCTION -> R.string.path_function
        JsonPath.Problem.Kind.TAKES_QUERY -> R.string.path_takes_query
        JsonPath.Problem.Kind.ARGUMENTS -> R.string.path_arguments
        JsonPath.Problem.Kind.ENDS_EARLY -> R.string.path_ends
        JsonPath.Problem.Kind.TOO_DEEP -> R.string.path_deep
    }, part)
    return say.getString(R.string.at_character, at + 1, what)
}

/** [prefixes] are the ones the document has. */
fun XPath.Problem.words(say: Resources, prefixes: Collection<String>): String {
    val what = when (kind) {
        XPath.Problem.Kind.UNEXPECTED -> say.getString(R.string.path_unexpected, part)
        XPath.Problem.Kind.ENDS_EARLY -> say.getString(R.string.xpath_ends)
        XPath.Problem.Kind.OPEN_TEXT -> say.getString(R.string.path_open_text)
        XPath.Problem.Kind.UNKNOWN_PREFIX -> say.getString(R.string.xpath_prefix, part, prefixes.joinToString().ifEmpty { say.getString(R.string.xpath_none) })
        XPath.Problem.Kind.UNKNOWN_FUNCTION -> say.getString(R.string.xpath_function, part)
        XPath.Problem.Kind.ARGUMENTS -> say.getString(R.string.path_arguments, part)
        XPath.Problem.Kind.NOT_NODES -> say.getString(R.string.xpath_not_nodes)
        XPath.Problem.Kind.VARIABLE -> say.getString(R.string.xpath_variable)
        XPath.Problem.Kind.TOO_DEEP -> say.getString(R.string.xpath_deep)
    }
    return say.getString(R.string.at_character, at + 1, what)
}

fun Yaml.Problem.words(say: Resources): String {
    val what = say.getString(when (kind) {
        Yaml.Problem.Kind.TAB -> R.string.yaml_tab
        Yaml.Problem.Kind.OPEN_QUOTE -> R.string.json_open_text
        Yaml.Problem.Kind.OPEN_LIST -> R.string.open_bracket
        Yaml.Problem.Kind.UNEXPECTED -> R.string.yaml_unexpected
        Yaml.Problem.Kind.NO_COLON -> R.string.yaml_no_colon
        Yaml.Problem.Kind.INDENT -> R.string.yaml_indent
        Yaml.Problem.Kind.NAME_IN_LINE -> R.string.yaml_inline
        Yaml.Problem.Kind.SAME_NAME -> R.string.yaml_same
        Yaml.Problem.Kind.NO_ANCHOR -> R.string.yaml_anchor
        Yaml.Problem.Kind.BAD_ESCAPE -> R.string.path_escape
        Yaml.Problem.Kind.BAD_HEAD -> R.string.yaml_head
        Yaml.Problem.Kind.TOO_LARGE -> R.string.yaml_large
        Yaml.Problem.Kind.TOO_DEEP -> R.string.json_deep
    }, found)
    return say.getString(R.string.at_line, line, column, what)
}

fun SqlText.Problem.words(say: Resources): String = say.getString(R.string.at_line, line, column, say.getString(when (kind) {
    SqlText.Problem.Kind.OPEN_TEXT -> R.string.sql_open_text
    SqlText.Problem.Kind.OPEN_COMMENT -> R.string.sql_open_comment
    SqlText.Problem.Kind.OPEN_BRACKET -> R.string.open_bracket
    SqlText.Problem.Kind.EXTRA_BRACKET -> R.string.sql_extra_bracket
}))

fun JsonSchema.Unusable.words(say: Resources): String = when (kind) {
    JsonSchema.Unusable.Kind.WRONG_VALUE -> if (path.isEmpty()) say.getString(R.string.schema_not_schema) else say.getString(R.string.schema_wrong_value, part, "#" + JsonSchema.pointer(path))
    JsonSchema.Unusable.Kind.MISSING -> say.getString(R.string.schema_missing, part)
    JsonSchema.Unusable.Kind.PATTERN -> say.getString(R.string.schema_pattern, part)
    JsonSchema.Unusable.Kind.ENDLESS -> say.getString(R.string.schema_endless)
}

/** What a value has to be, and isn't. */
fun JsonSchema.Problem.words(say: Resources): String {
    fun type(name: String) = when (name) {
        "null" -> "null"
        "boolean" -> say.getString(R.string.type_boolean)
        "object" -> say.getString(R.string.type_object)
        "array" -> say.getString(R.string.type_array)
        "number" -> say.getString(R.string.type_number)
        "string" -> say.getString(R.string.type_string)
        "integer" -> say.getString(R.string.type_integer)
        else -> name
    }
    val all = parts.joinToString().let { if (it.length > 300) it.take(300) + "…" else it }
    return when (rule) {
        JsonSchema.Rule.NOTHING -> say.getString(R.string.rule_nothing)
        JsonSchema.Rule.TYPE -> say.getString(R.string.rule_type, parts.map(::type).reduceOrNull { one, other -> say.getString(R.string.type_or, one, other) }.orEmpty())
        JsonSchema.Rule.ENUM -> say.getString(R.string.rule_enum, all)
        JsonSchema.Rule.CONST -> say.getString(R.string.rule_const, all)
        JsonSchema.Rule.MULTIPLE -> say.getString(R.string.rule_multiple, all)
        JsonSchema.Rule.MAXIMUM -> say.getString(R.string.rule_maximum, all)
        JsonSchema.Rule.MINIMUM -> say.getString(R.string.rule_minimum, all)
        JsonSchema.Rule.BELOW -> say.getString(R.string.rule_below, all)
        JsonSchema.Rule.ABOVE -> say.getString(R.string.rule_above, all)
        JsonSchema.Rule.LONGEST -> say.getString(R.string.rule_longest, parts[0], parts[1])
        JsonSchema.Rule.SHORTEST -> say.getString(R.string.rule_shortest, parts[0], parts[1])
        JsonSchema.Rule.PATTERN -> say.getString(R.string.rule_pattern, all)
        JsonSchema.Rule.FORMAT -> say.getString(R.string.rule_format, all)
        JsonSchema.Rule.MOST_ITEMS -> say.getString(R.string.rule_most_items, parts[0], parts[1])
        JsonSchema.Rule.LEAST_ITEMS -> say.getString(R.string.rule_least_items, parts[0], parts[1])
        JsonSchema.Rule.UNIQUE -> say.getString(R.string.rule_unique, "${parts[0].toInt() + 1}", "${parts[1].toInt() + 1}")
        JsonSchema.Rule.MOST_MEMBERS -> say.getString(R.string.rule_most_members, parts[0], parts[1])
        JsonSchema.Rule.LEAST_MEMBERS -> say.getString(R.string.rule_least_members, parts[0], parts[1])
        JsonSchema.Rule.REQUIRED -> say.getString(R.string.rule_required, all)
        JsonSchema.Rule.EXTRA -> say.getString(R.string.rule_extra, all)
        JsonSchema.Rule.CONTAINS -> say.getString(R.string.rule_contains, parts[0], parts[1])
        JsonSchema.Rule.MOST_CONTAINED -> say.getString(R.string.rule_most_contained, parts[0], parts[1])
        JsonSchema.Rule.ANY -> say.getString(R.string.rule_any)
        JsonSchema.Rule.NONE_OF_ONE -> say.getString(R.string.rule_none)
        JsonSchema.Rule.MANY_OF_ONE -> say.getString(R.string.rule_many, all)
        JsonSchema.Rule.NOT -> say.getString(R.string.rule_not)
        JsonSchema.Rule.NAME -> say.getString(R.string.rule_name, all)
    }
}
