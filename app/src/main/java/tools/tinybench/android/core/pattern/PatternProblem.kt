package tools.tinybench.android.core.pattern

/** Why a pattern can't be used. [part] is what is wrong in it, such as "{" for a sign that needs a backslash. */
class PatternProblem(val kind: Kind, val part: String = "") : Exception("$kind $part") {
    enum class Kind {
        OPEN_GROUP, OPEN_SET, STRAY_CLOSING, ENDS_IN_BACKSLASH, BACKWARDS, BAD_NAME, BARE_SIGN, NOTHING_TO_REPEAT, UNKNOWN_ESCAPE,
        UNKNOWN_PROPERTY, UNKNOWN_GROUP, SAME_NAME,
        /** Something of another kind of regular expression, such as "(?>". */
        OTHER_KIND,
        /** It tries too many ways to match. */
        TOO_SLOW,
        /** One match needs more memory than there is. */
        TOO_BIG,
        RESULT_TOO_LONG,
    }

    override fun equals(other: Any?) = other is PatternProblem && other.kind == kind && other.part == part
    override fun hashCode() = kind.hashCode() * 31 + part.hashCode()
}
