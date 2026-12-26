package tools.tinybench.android.core.data

/** Sets out SQL over lines, or puts it on one. The words and their order stay as they are. */
class SqlText(private val dialect: Dialect = Dialect.SQL, private val case: Case = Case.UPPER, private val indent: String = "  ") {
    /** [hasHash]: # starts a comment. [hasBrackets]: names can be in [ ]. [hasBackslash]: a backslash goes before a quote. [hasDollar]: a text can be between $$. */
    enum class Dialect(val title: String, val hasHash: Boolean = false, val hasBrackets: Boolean = false, val hasBackslash: Boolean = false, val hasDollar: Boolean = false) {
        SQL("Standard SQL"), POSTGRES("PostgreSQL", hasDollar = true), MYSQL("MySQL", hasHash = true, hasBackslash = true), MARIADB("MariaDB", hasHash = true, hasBackslash = true), SQLITE("SQLite", hasBrackets = true),
        T_SQL("SQL Server (T-SQL)", hasBrackets = true), PL_SQL("Oracle PL/SQL"), BIG_QUERY("BigQuery", hasHash = true, hasBackslash = true), SNOWFLAKE("Snowflake", hasBackslash = true, hasDollar = true),
        REDSHIFT("Redshift", hasBackslash = true, hasDollar = true), SPARK("Spark SQL", hasBackslash = true), TRINO("Trino / Presto"), DB2("DB2"), DUCK("DuckDB", hasDollar = true),
    }
    enum class Case { UPPER, LOWER, KEEP }

    /** Lines and columns start at 1. */
    class Problem(val kind: Kind, val line: Int, val column: Int, val found: String) : Exception("$kind at $line:$column $found") { enum class Kind { OPEN_TEXT, OPEN_COMMENT, OPEN_BRACKET, EXTRA_BRACKET } }

    private enum class Kind { WORD, NAME, TEXT, NUMBER, SIGN, OPEN, CLOSE, COMMA, END, LINE_COMMENT, COMMENT }
    /** [hasSpace]: there was one before it. [hasLine]: with a line end in it. */
    private class Token(val kind: Kind, val text: String, val at: Int, val hasSpace: Boolean, val hasLine: Boolean) { val word = if (kind == Kind.WORD) text.uppercase() else "" }

    private fun fail(kind: Problem.Kind, text: String, at: Int): Nothing { val before = text.substring(0, at); throw Problem(kind, before.count { it == '\n' } + 1, at - before.lastIndexOf('\n'), text.substring(at, minOf(at + 1, text.length))) }

    private fun split(text: String): List<Token> {
        val made = mutableListOf<Token>()
        var at = 0
        while (true) {
            val from = at
            while (at < text.length && text[at].isWhitespace()) at++
            if (at >= text.length) return made
            val start = at; val sign = text[at]; val next = text.getOrNull(at + 1)
            fun isWord(sign: Char?) = sign != null && (sign.isLetterOrDigit() || sign == '_' || sign == '$')
            val dollar = if (dialect.hasDollar && sign == '$') Regex("\\$([A-Za-z_]\\w*)?\\$").matchAt(text, at)?.value else null
            val kind = when {
                (sign == '-' && next == '-') || (sign == '#' && dialect.hasHash) -> { while (at < text.length && text[at] != '\n') at++; Kind.LINE_COMMENT }
                sign == '/' && next == '*' -> { at = text.indexOf("*/", at + 2).also { if (it < 0) fail(Problem.Kind.OPEN_COMMENT, text, start) } + 2; Kind.COMMENT }
                dollar != null -> { at = text.indexOf(dollar, at + dollar.length).also { if (it < 0) fail(Problem.Kind.OPEN_TEXT, text, start) } + dollar.length; Kind.TEXT }
                sign == '\'' || sign == '"' || sign == '`' -> { at = quoteEnd(text, at, sign, dialect.hasBackslash && sign != '`') ?: fail(Problem.Kind.OPEN_TEXT, text, start); if (sign == '\'') Kind.TEXT else Kind.NAME }
                sign == '[' && dialect.hasBrackets -> { at = quoteEnd(text, at, ']', false) ?: fail(Problem.Kind.OPEN_TEXT, text, start); Kind.NAME }
                // E'…', N'…', X'…' and others: the letter belongs to the text.
                sign.isLetter() && next == '\'' && sign in "eEnNxXbBrRuU" -> { at = quoteEnd(text, at + 1, '\'', dialect.hasBackslash || sign in "eE") ?: fail(Problem.Kind.OPEN_TEXT, text, start); Kind.TEXT }
                sign in '0'..'9' || (sign == '.' && next != null && next in '0'..'9' && made.lastOrNull()?.kind != Kind.WORD) -> { at = Regex("0[xX][0-9a-fA-F]+|[0-9]*\\.?[0-9]*([eE][-+]?[0-9]+)?").matchAt(text, at)!!.range.last + 1; while (isWord(text.getOrNull(at))) at++; Kind.NUMBER }
                isWord(sign) || (sign in "@:#" && (isWord(next) || (sign == '@' && next == '@'))) -> { at++; while (isWord(text.getOrNull(at)) || (text.getOrNull(at) == '@' && text[at - 1] == '@')) at++; if (sign in "@:#$") Kind.NAME else Kind.WORD }
                text.startsWith("{{", at) && text.indexOf("}}", at) > 0 -> { at = text.indexOf("}}", at) + 2; Kind.NAME }
                sign == '(' -> { at++; Kind.OPEN }
                sign == ')' -> { at++; Kind.CLOSE }
                sign == ',' -> { at++; Kind.COMMA }
                sign == ';' -> { at++; Kind.END }
                else -> { at += SIGNS.firstOrNull { text.startsWith(it, at) }?.length ?: 1; Kind.SIGN }
            }
            made += Token(kind, text.substring(start, at).trimEnd(), start, start > from, text.substring(from, start).contains('\n'))
        }
    }

    private fun quoteEnd(text: String, from: Int, quote: Char, hasBackslash: Boolean): Int? {
        var at = from + 1
        while (at < text.length) {
            if (text[at] == '\\' && hasBackslash) at++ else if (text[at] == quote) { if (text.getOrNull(at + 1) == quote) at++ else return at + 1 }
            at++
        }
        return null
    }

    /** All on one line, without comments. Texts and names in quotes stay as they are. */
    fun short(text: String): String {
        val made = StringBuilder()
        var before: Token? = null
        var isApart = false
        for (token in split(text)) {
            isApart = isApart || token.hasSpace
            // A hint for the database looks like a comment, but isn't one.
            val isHint = token.text.startsWith("/*+") || token.text.startsWith("/*!")
            if ((token.kind == Kind.LINE_COMMENT || token.kind == Kind.COMMENT) && !isHint) { isApart = true; continue }
            if (before != null && isApart && before.kind !in listOf(Kind.OPEN, Kind.COMMA, Kind.END) && token.kind !in listOf(Kind.CLOSE, Kind.COMMA, Kind.END)) made.append(' ')
            made.append(token.text)
            before = token; isApart = false
        }
        return made.toString()
    }

    /** A bracket, or the lines of a query. [level] is how deep its lines start. */
    private class Around(val level: Int, val isInLine: Boolean, val start: Token?) { var clause = ""; var isInside = false; var cases = mutableListOf<Int>(); var between = 0 }

    fun long(text: String, goOn: () -> Unit = {}): String {
        val tokens = split(text)
        val to = StringBuilder()
        var isNewLine = true
        fun line(level: Int) { while (to.isNotEmpty() && to.last() == ' ') to.setLength(to.length - 1); if (to.isNotEmpty() && to.last() != '\n') to.append('\n'); repeat(level) { to.append(indent) }; isNewLine = true }
        val around = ArrayDeque(listOf(Around(0, false, null)))
        fun now() = around.last()
        fun inside() = now().let { it.level + (if (it.isInside) 1 else 0) + it.cases.size }
        var at = 0
        var before: Token? = null
        fun put(token: Token, words: String = token.text, isTight: Boolean = false) {
            if (!isNewLine && !isTight && needsSpace(before, token)) to.append(' ')
            to.append(words); isNewLine = false; before = token
        }
        while (at < tokens.size) {
            if (at % 500 == 0) goOn()
            val token = tokens[at]; val own = now()
            when (token.kind) {
                Kind.LINE_COMMENT -> {
                    if (token.hasLine && !isNewLine) line(inside())
                    put(token); line(inside()); at++; continue
                }
                Kind.COMMENT -> {
                    if (token.hasLine && !isNewLine) line(inside())
                    put(token)
                    if (tokens.getOrNull(at + 1)?.hasLine == true || '\n' in token.text) line(inside())
                    at++; continue
                }
                Kind.END -> {
                    if (around.size > 1) fail(Problem.Kind.OPEN_BRACKET, text, own.start!!.at)
                    if (isNewLine && before?.kind != Kind.LINE_COMMENT) while (to.isNotEmpty() && to.last().isWhitespace()) to.setLength(to.length - 1)
                    to.append(';'); around.clear(); around += Around(0, false, null)
                    if (at < tokens.lastIndex) { to.append(if (tokens[at + 1].let { it.kind == Kind.LINE_COMMENT && !it.hasLine }) " " else "\n\n"); isNewLine = true }
                    before = null; at++; continue
                }
                Kind.COMMA -> {
                    if (isNewLine && before != null && before.kind != Kind.LINE_COMMENT && before.kind != Kind.COMMENT) { while (to.isNotEmpty() && to.last().isWhitespace()) to.setLength(to.length - 1) }
                    put(token, isTight = true)
                    val isCommented = tokens.getOrNull(at + 1).let { it != null && it.kind == Kind.LINE_COMMENT && !it.hasLine }
                    if (!own.isInLine && own.clause != "LIMIT" && !isCommented) line(inside())
                    at++; continue
                }
                Kind.OPEN -> {
                    val isInLine = own.isInLine || fitsOneLine(tokens, at)
                    put(token, isTight = before != null && !token.hasSpace && (before.kind == Kind.WORD || before.kind == Kind.NAME) && before.word !in APART)
                    val level = inside()
                    around += Around(level + 1, isInLine, token)
                    if (!isInLine) line(level + 1)
                    at++; continue
                }
                Kind.CLOSE -> {
                    if (around.size == 1) fail(Problem.Kind.EXTRA_BRACKET, text, token.at)
                    around.removeLast()
                    if (!own.isInLine) line(own.level - 1)
                    put(token, isTight = true); at++; continue
                }
                Kind.WORD -> {
                    val isPart = before?.kind == Kind.SIGN && before!!.text == "."
                    val phrase = if (isPart || tokens.getOrNull(at + 1)?.let { it.kind == Kind.SIGN && it.text == "." } == true) null else phrase(tokens, at)
                    if (phrase != null && !own.isInLine) {
                        val (words, count) = phrase
                        val written = tokens.subList(at, at + count).joinToString(" ") { cased(it) }
                        when {
                            // UPDATE after ON CONFLICT DO or FOR, and SET after ON DELETE, start nothing.
                            words in listOf("UPDATE", "DELETE", "SET", "INSERT") && before?.word in listOf("DO", "FOR", "ON", "THEN", "OR", "BEFORE", "AFTER") || (words == "VALUES" && own.clause == "UPDATE") -> put(token, written)
                            words in SETS -> { own.isInside = false; own.cases.clear(); line(own.level); put(token, written); line(own.level); own.clause = words }
                            words in CLAUSES -> { own.isInside = false; own.cases.clear(); line(own.level); put(token, written); own.isInside = true; own.clause = if (words.startsWith("LIMIT")) "LIMIT" else words; line(inside()) }
                            words in LINES -> { own.isInside = false; own.cases.clear(); if (before != null) line(own.level); put(token, written); own.clause = words }
                            words in JOINS || words.endsWith("JOIN") || words.endsWith("APPLY") -> { line(inside()); put(token, written) }
                            else -> put(token, written)
                        }
                        before = tokens[at + count - 1]; at += count; continue
                    }
                    when (token.word) {
                        "CASE" -> if (!isPart) { put(token, cased(token)); if (!own.isInLine) { own.cases += at; line(inside()) }; at++; continue }
                        "WHEN", "ELSE" -> if (own.cases.isNotEmpty()) { if (!isNewLine) line(inside()); put(token, cased(token)); at++; continue }
                        "END" -> if (own.cases.isNotEmpty()) { own.cases.removeAt(own.cases.lastIndex); line(inside()); put(token, cased(token)); at++; continue }
                        "BETWEEN" -> own.between++
                        "AND", "OR", "XOR" -> if (token.word == "AND" && own.between > 0) own.between-- else if (!own.isInLine && own.cases.isEmpty()) { line(inside()); put(token, cased(token)); at++; continue }
                    }
                    put(token, if (isPart) token.text else cased(token), isTight = isPart)
                }
                else -> put(token)
            }
            at++
        }
        if (around.size > 1) fail(Problem.Kind.OPEN_BRACKET, text, around.last().start!!.at)
        return to.toString().trimEnd()
    }

    private fun cased(token: Token) = if (token.word !in WORDS) token.text else when (case) { Case.UPPER -> token.text.uppercase(); Case.LOWER -> token.text.lowercase(); Case.KEEP -> token.text }

    /** The longest known words from here on, and how many they are. */
    private fun phrase(tokens: List<Token>, at: Int): Pair<String, Int>? {
        if (tokens[at].word !in STARTS) return null
        val words = mutableListOf<String>(); var best: Pair<String, Int>? = null
        for (index in at until minOf(at + 5, tokens.size)) { if (tokens[index].kind != Kind.WORD) break; words += tokens[index].word; val joined = words.joinToString(" "); if (joined in PHRASES) best = joined to words.size }
        return best
    }

    private fun needsSpace(before: Token?, token: Token): Boolean {
        if (before == null || before.kind == Kind.OPEN) return false
        if (token.text == "." || before.text == "." && before.kind == Kind.SIGN) return false
        if (token.text in TIGHT || before.text in TIGHT) return false
        // A[1], and -1 after a sign.
        if (token.text == "[" || token.text == "]" || before.text == "[") return token.text == "[" && token.hasSpace
        if ((before.text == "-" || before.text == "+") && !token.hasSpace && before.kind == Kind.SIGN && before.hasSpace) return false
        return true
    }

    /** A short list or sum stays on its line; a query never does. */
    private fun fitsOneLine(tokens: List<Token>, from: Int): Boolean {
        var depth = 0; var length = 0
        for (index in from until tokens.size) {
            val token = tokens[index]
            when (token.kind) { Kind.OPEN -> depth++; Kind.CLOSE -> if (--depth == 0) return true; Kind.LINE_COMMENT, Kind.END -> return false; Kind.COMMENT -> if ('\n' in token.text) return false; else -> Unit }
            if (token.word in listOf("SELECT", "CASE", "WITH")) return false
            length += token.text.length + if (token.hasSpace) 1 else 0
            if (length > 50) return false
        }
        return false
    }

    private companion object {
        val SIGNS = listOf("<=>", "->>", "#>>", "!~~*", "!~*", "||/", "->", "#>", "@>", "<@", "::", ":=", "=>", "<=", ">=", "<>", "!=", "==", "||", "&&", "<<", ">>", "!~", "~*", "**", "?|", "?&")
        val TIGHT = setOf("::")
        val CLAUSES = setOf(
            "SELECT", "SELECT DISTINCT", "SELECT ALL", "WITH", "WITH RECURSIVE", "FROM", "WHERE", "GROUP BY", "HAVING", "WINDOW", "PARTITION BY", "ORDER BY", "ORDER SIBLINGS BY", "LIMIT", "OFFSET", "FETCH FIRST", "FETCH NEXT",
            "INSERT INTO", "INSERT OVERWRITE", "REPLACE INTO", "INSERT IGNORE INTO", "INSERT OR REPLACE INTO", "INSERT OR IGNORE INTO", "VALUES", "SET", "RETURNING", "QUALIFY", "CLUSTER BY", "DISTRIBUTE BY", "SORT BY", "MERGE INTO", "USING", "START WITH", "CONNECT BY",
        ) - "USING"
        /** These keep what follows on their line. */
        val LINES = setOf(
            "UPDATE", "DELETE FROM", "DELETE", "INSERT", "CREATE", "ALTER TABLE", "DROP TABLE", "DROP TABLE IF EXISTS", "TRUNCATE TABLE", "ADD COLUMN", "ADD", "DROP COLUMN", "ALTER COLUMN", "RENAME TO", "RENAME COLUMN", "ON CONFLICT", "ON DUPLICATE KEY UPDATE",
            "WHEN MATCHED", "WHEN NOT MATCHED", "EXPLAIN", "BEGIN", "COMMIT", "ROLLBACK", "GRANT", "REVOKE", "USE", "DECLARE", "FOR UPDATE",
        ) - setOf("ADD", "INSERT", "DELETE", "BEGIN")
        val SETS = setOf("UNION", "UNION ALL", "UNION DISTINCT", "EXCEPT", "EXCEPT ALL", "EXCEPT DISTINCT", "INTERSECT", "INTERSECT ALL", "INTERSECT DISTINCT", "MINUS")
        val JOINS = listOf("", "INNER", "LEFT", "LEFT OUTER", "RIGHT", "RIGHT OUTER", "FULL", "FULL OUTER", "CROSS", "NATURAL", "NATURAL INNER", "NATURAL LEFT", "NATURAL RIGHT", "LEFT SEMI", "LEFT ANTI", "ASOF", "STRAIGHT").map { "$it JOIN".trim() }.toSet() + setOf("CROSS APPLY", "OUTER APPLY")
        val PHRASES = CLAUSES + LINES + SETS + JOINS
        val STARTS = PHRASES.map { it.substringBefore(' ') }.toSet()
        /** Before a bracket, these keep their space. */
        val APART = setOf("IN", "AND", "OR", "NOT", "ON", "AS", "WHERE", "FROM", "SELECT", "VALUES", "USING", "EXISTS", "ANY", "ALL", "SOME", "OVER", "BY", "HAVING", "WHEN", "THEN", "ELSE", "CASE", "BETWEEN", "LIKE", "IS", "WITH", "KEY", "CHECK", "UNIQUE", "INTO", "FILTER", "GROUP", "UNION", "EXCEPT", "INTERSECT", "JOIN", "RETURNS", "SET", "DISTINCT", "LATERAL", "RETURNING")
        val WORDS = PHRASES.flatMap { it.split(' ') }.toSet() + APART + ("ASC DESC NULLS FIRST LAST ROWS ROW ONLY RANGE GROUPS PRECEDING FOLLOWING UNBOUNDED CURRENT TABLE VIEW INDEX DATABASE SCHEMA SEQUENCE TRIGGER FUNCTION PROCEDURE TEMP TEMPORARY MATERIALIZED OR REPLACE IF PRIMARY FOREIGN REFERENCES DEFAULT NULL " +
            "CONSTRAINT CASCADE RESTRICT AUTO_INCREMENT GENERATED ALWAYS IDENTITY TRUE FALSE UNKNOWN ILIKE SIMILAR ESCAPE REGEXP RLIKE GLOB END XOR DIV MOD INTERVAL COLLATE RECURSIVE TOP PERCENT TIES FOR OF NOWAIT SKIP LOCKED SHARE DO NOTHING CONFLICT MATCHED TARGET SOURCE TO COLUMN COLUMNS RENAME DROP ALTER ADD CREATE " +
            "DELETE INSERT UPDATE BEGIN COMMIT ROLLBACK TRANSACTION WORK SAVEPOINT GRANT REVOKE ANALYZE EXPLAIN VERBOSE WITHIN PIVOT UNPIVOT TABLESAMPLE QUALIFY NATURAL CROSS OUTER INNER LEFT RIGHT FULL APPLY SEMI ANTI ASOF DECLARE RETURN LANGUAGE EXECUTE PREPARE STORED VIRTUAL WITHOUT TIES").split(' ')
    }
}
