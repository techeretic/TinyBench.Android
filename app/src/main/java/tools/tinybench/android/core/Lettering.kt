package tools.tinybench.android.core

import android.graphics.Paint
import java.lang.Character.UnicodeScript

private val APART = setOf(UnicodeScript.LATIN, UnicodeScript.GREEK, UnicodeScript.CYRILLIC, UnicodeScript.COMMON, UnicodeScript.INHERITED)

/**
 * Draws each letter of this text by itself. Some phones have a font of their own that joins letters such as "Th" into one shape,
 * or has another colon between digits. Android doesn't write in a PDF what such a shape stands for, so it would be missing when
 * the text is copied or searched. Languages that need joined letters keep them.
 */
fun <P : Paint> P.apart(text: String): P = apply {
    if (text.codePoints().allMatch { UnicodeScript.of(it) in APART }) fontFeatureSettings = "'liga' 0, 'clig' 0, 'dlig' 0, 'calt' 0, 'ccmp' 0"
}
