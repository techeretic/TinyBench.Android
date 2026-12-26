package tools.tinybench.android.core.data

/** What a curl command asks for, and code that asks for the same. Follows the website. */
class Curl private constructor(val method: String, val address: String, val headers: List<Pair<String, String>>, val body: String?, val form: List<Pair<String, String>>, val user: String?, val ignored: List<String>) {
    enum class Problem { NOT_CURL, NO_ADDRESS }
    class Unreadable(val problem: Problem) : Exception("$problem")
    enum class Language(val ending: String) { FETCH("js"), AXIOS("js"), PYTHON("py") }

    val sendsFiles get() = form.any { it.second.startsWith("@") }
    private fun has(header: String) = headers.any { it.first.equals(header, true) }

    /** The body as JSON, if it is and says so. */
    private val json: Json? = if (body != null && headers.any { it.first.contains("content-type", true) && it.second.contains("json", true) }) try { Json.read(body) } catch (_: Json.Problem) { null } else null
    private fun sent(withUser: Boolean) = (if (withUser && user != null) headers + ("Authorization" to "Basic ${TextCodes.toBase64(user)}") else headers).filter { form.isEmpty() || !it.first.equals("content-type", true) }

    fun write(language: Language) = when (language) { Language.FETCH -> fetch(); Language.AXIOS -> axios(); Language.PYTHON -> python() }

    private fun formLines() = if (form.isEmpty()) emptyList() else listOf("const form = new FormData();") + form.map { (name, value) -> if (value.startsWith("@")) "form.append(${q(name)}, fileInput.files[0]); // was $value" else "form.append(${q(name)}, ${q(value)});" } + ""
    private fun headerLines(headers: List<Pair<String, String>>) = "  headers: {\n${headers.joinToString("\n") { "    ${q(it.first)}: ${q(it.second)}," }}\n  },"
    private fun inside(json: Json) = json.write("  ").replace("\n", "\n  ")

    private fun fetch(): String {
        val headers = sent(true)
        val options = listOfNotNull(
            if (method != "GET") "  method: ${q(method)}," else null, if (headers.isNotEmpty()) headerLines(headers) else null,
            if (form.isNotEmpty()) "  body: form," else if (body == null) null else if (json != null) "  body: JSON.stringify(${inside(json)})," else "  body: ${q(body)},",
        )
        val isJson = json != null || this.headers.any { it.first.equals("accept", true) && "json" in it.second }
        return (formLines() + "const res = await fetch(${q(address)}${if (options.isEmpty()) "" else ", {\n${options.joinToString("\n")}\n}"});" + "const data = await res.${if (isJson) "json" else "text"}();").joinToString("\n")
    }

    private fun axios(): String {
        val headers = sent(false)
        val options = listOfNotNull(
            "  method: ${q(method.lowercase())},", "  url: ${q(address)},", if (headers.isNotEmpty()) headerLines(headers) else null,
            user?.let { "  auth: { username: ${q(it.substringBefore(':'))}, password: ${q(it.substringAfter(':', ""))} }," },
            if (form.isNotEmpty()) "  data: form," else if (body == null) null else if (json != null) "  data: ${inside(json)}," else "  data: ${q(body)},",
        )
        return (listOf("import axios from 'axios';", "") + formLines() + "const { data } = await axios({\n${options.joinToString("\n")}\n});").joinToString("\n")
    }

    private fun python(): String {
        val lines = mutableListOf("import requests", ""); val given = mutableListOf(q(address))
        fun add(name: String, argument: String, value: String) { lines += "$name = $value"; lines += ""; given += "$argument=$name" }
        fun pairs(all: List<Pair<String, String>>) = "{\n${all.joinToString("\n") { "    ${q(it.first)}: ${it.second}," }}\n}"
        sent(false).let { all -> if (all.isNotEmpty()) add("headers", "headers", pairs(all.map { it.first to q(it.second) })) }
        user?.let { given += "auth=(${q(it.substringBefore(':'))}, ${q(it.substringAfter(':', ""))})" }
        val (files, fields) = form.partition { it.second.startsWith("@") }
        if (fields.isNotEmpty()) add("data", "data", pairs(fields.map { it.first to q(it.second) }))
        if (files.isNotEmpty()) add("files", "files", pairs(files.map { it.first to "open(${q(it.second.drop(1))}, \"rb\")" }))
        if (form.isEmpty() && body != null) if (json != null) add("json_data", "json", python(json, "")) else add("data", "data", if ('\n' in body) "\"\"\"${body.replace("\\", "\\\\").replace("\"\"\"", "\\\"\\\"\\\"")}\"\"\"" else q(body))
        val call = method.lowercase().let { if (it in listOf("get", "post", "put", "patch", "delete", "head", "options")) "requests.$it(" else "requests.request(${q(method)}, " }
        return (lines + "response = $call${given.joinToString(", ")})" + "print(response.status_code)" + "print(response.text)").joinToString("\n")
    }

    private fun python(value: Json, indent: String): String = when (value) {
        is Json.Null -> "None"
        is Json.Bool -> if (value.value) "True" else "False"
        is Json.Array -> if (value.items.isEmpty()) "[]" else value.items.joinToString("", "[\n", "$indent]") { "$indent    ${python(it, "$indent    ")},\n" }
        is Json.Object -> if (value.members.isEmpty()) "{}" else value.members.entries.joinToString("", "{\n", "$indent}") { "$indent    ${q(it.key)}: ${python(it.value, "$indent    ")},\n" }
        else -> value.write()
    }

    companion object {
        private fun q(text: String) = Json.quote(text)
        private val JOINED = Regex("-[XHdubAeF].+", RegexOption.DOT_MATCHES_ALL)
        private val HARMLESS = Regex("-[sSLkivfgN#]+|--(compressed|location|insecure|silent|show-error|verbose|fail|include|globoff|http1\\.1|http2)")

        /** The words of a command, as a shell reads them. */
        fun words(command: String): List<String> {
            val text = command.replace(Regex("[\\\\^]\\r?\\n"), " ")
            val made = mutableListOf<String>()
            var word: StringBuilder? = null
            var at = 0
            while (at < text.length) {
                val sign = text[at]
                if (sign.isWhitespace()) { word?.let { made += "$it" }; word = null; at++; continue }
                val to = word ?: StringBuilder().also { word = it }
                when {
                    sign == '\'' -> { val end = text.indexOf('\'', at + 1).let { if (it < 0) text.length else it }; to.append(text, at + 1, end); at = end }
                    sign == '$' && text.getOrNull(at + 1) == '\'' -> {
                        at += 2
                        while (at < text.length && text[at] != '\'') {
                            if (text[at] == '\\' && at + 1 < text.length) {
                                at++
                                val code = if (text[at] == 'u') text.substring(at + 1, minOf(at + 5, text.length)).takeIf { it.length == 4 }?.toIntOrNull(16) else null
                                if (code != null) { to.append(code.toChar()); at += 4 } else to.append(when (text[at]) { 'n' -> '\n'; 't' -> '\t'; 'r' -> '\r'; else -> text[at] })
                            } else to.append(text[at])
                            at++
                        }
                    }
                    sign == '"' -> { at++; while (at < text.length && text[at] != '"') { if (text[at] == '\\' && at + 1 < text.length && text[at + 1] in "\"\\$`") at++; to.append(text[at++]) } }
                    sign == '\\' -> text.getOrNull(++at)?.let(to::append)
                    else -> to.append(sign)
                }
                at++
            }
            word?.let { made += "$it" }
            return made
        }

        fun read(command: String): Curl {
            val words = words(command.trim().removePrefix("$ "))
            if (words.firstOrNull()?.removeSuffix(".exe") != "curl") throw Unreadable(Problem.NOT_CURL)
            var method = ""; var address = ""; var user: String? = null
            var isJson = false; var isInAddress = false
            val headers = mutableListOf<Pair<String, String>>(); val form = mutableListOf<Pair<String, String>>(); val data = mutableListOf<String>(); val ignored = mutableListOf<String>()
            var at = 1
            while (at < words.size) {
                var word = words[at]; var own: String? = null
                if (word.startsWith("--") && word.indexOf('=') > 0) { own = word.substringAfter('='); word = word.substringBefore('=') } else if (!word.startsWith("--") && JOINED.matches(word)) { own = word.drop(2); word = word.take(2) }
                fun next() = own ?: words.getOrNull(++at) ?: ""
                when (word) {
                    "-X", "--request" -> method = next().uppercase()
                    "-H", "--header" -> next().let { if (it.indexOf(':') > 0) headers += it.substringBefore(':').trim() to it.substringAfter(':').trim() }
                    "-d", "--data", "--data-raw", "--data-binary", "--data-ascii" -> data += next()
                    "--data-urlencode" -> next().let { data += if ('=' in it) it.substringBefore('=') + "=" + TextCodes.toAddress(it.substringAfter('=')) else TextCodes.toAddress(it) }
                    "--json" -> { data += next(); isJson = true }
                    "-F", "--form" -> next().let { form += it.substringBefore('=') to it.substringAfter('=', "") }
                    "-u", "--user" -> user = next()
                    "-b", "--cookie" -> headers += "Cookie" to next()
                    "-A", "--user-agent" -> headers += "User-Agent" to next()
                    "-e", "--referer" -> headers += "Referer" to next()
                    "-G", "--get" -> isInAddress = true
                    "-I", "--head" -> method = "HEAD"
                    "--url" -> address = next()
                    "-o", "--output", "--connect-timeout", "-m", "--max-time", "--retry" -> next()
                    else -> if (word.startsWith("-")) { if (!HARMLESS.matches(word)) ignored += word } else if (address.isEmpty()) address = words[at]
                }
                at++
            }
            if (address.isEmpty()) throw Unreadable(Problem.NO_ADDRESS)
            if (!Regex("https?://.*", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).matches(address)) address = "http://$address"
            var body: String? = null
            if (data.isNotEmpty()) data.joinToString("&").let { if (isInAddress) address += (if ('?' in address) "&" else "?") + it else body = it }
            fun has(name: String) = headers.any { it.first.equals(name, true) }
            if (isJson) { if (!has("Content-Type")) headers += "Content-Type" to "application/json"; if (!has("Accept")) headers += "Accept" to "application/json" }
            else if (body != null && !has("Content-Type")) headers += "Content-Type" to "application/x-www-form-urlencoded"
            return Curl(method.ifEmpty { if (body != null || form.isNotEmpty()) "POST" else "GET" }, address, headers, body, form, user, ignored)
        }
    }
}
