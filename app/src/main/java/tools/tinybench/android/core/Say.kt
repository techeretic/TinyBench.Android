package tools.tinybench.android.core

import java.util.Locale

/** Says a few words from [core] in the language of the app. They are asked for in English, like "row %1$s, column %2$s". */
fun interface Say {
    fun of(english: String, vararg parts: Any): String

    companion object {
        val English = Say { english, parts -> if (parts.isEmpty()) english else english.format(Locale.ROOT, *parts) }
    }
}
