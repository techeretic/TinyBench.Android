package tools.tinybench.android.core.data

import androidx.annotation.StringRes
import java.util.Base64
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.tan
import tools.tinybench.android.R
import tools.tinybench.android.core.ColorCode
import tools.tinybench.android.core.CssColor

/**
 * Makes SVG files smaller without changing the drawing. The site uses SVGO for this, which is a library of JavaScript, and these are
 * its steps that matter most, written anew. Where a style sheet, a script or an animation could depend on a part, that part stays.
 */
class SvgOptimizer(private val options: Options, private val goOn: () -> Unit = {}) {
    enum class Step(@param:StringRes val title: Int, val isExtra: Boolean = false) {
        DOCTYPE(R.string.svg_doctype), DECLARATION(R.string.svg_declaration), COMMENTS(R.string.svg_comments), METADATA(R.string.svg_metadata), EDITOR(R.string.svg_editor),
        SPACES(R.string.svg_spaces), STYLES(R.string.svg_styles), IDS(R.string.svg_ids), DEFS(R.string.svg_defs), NUMBERS(R.string.svg_numbers), COLORS(R.string.svg_colors),
        DEFAULTS(R.string.svg_defaults), LINES(R.string.svg_lines), HIDDEN(R.string.svg_hidden), EMPTY_TEXT(R.string.svg_empty_text), SHAPES(R.string.svg_shapes),
        CIRCLES(R.string.svg_circles), GROUPS(R.string.svg_groups), PATHS(R.string.svg_paths), TRANSFORMS(R.string.svg_transforms), EMPTY_VALUES(R.string.svg_empty_values),
        EMPTY_GROUPS(R.string.svg_empty_groups), MERGE(R.string.svg_merge), PREFIXES(R.string.svg_prefixes), ORDER(R.string.svg_order), DESCRIPTIONS(R.string.svg_descriptions),
        DIMENSIONS(R.string.svg_dimensions, true), TITLE(R.string.svg_title, true), SCRIPTS(R.string.svg_scripts, true), LINKS(R.string.svg_links, true), BITMAPS(R.string.svg_bitmaps, true),
        VIEW_BOX(R.string.svg_view_box, true),
    }

    data class Options(val steps: Set<Step> = DEFAULTS, val places: Int = 3, val isRepeated: Boolean = true, val isPretty: Boolean = false)

    /** It is XML, but no drawing. */
    class NoSvg : Exception()

    private fun has(step: Step) = step in options.steps
    private val places get() = options.places

    // What makes a change unsafe, for the file as it is now.
    private var hasSheet = false
    private var moves = false
    private var hasMarkers = false
    private val isFree get() = !hasSheet && !moves

    fun run(text: String): String {
        var now = once(text)
        if (!options.isRepeated) return now
        repeat(9) {
            val next = once(now)
            if (next.length >= now.length) return now
            now = next
        }
        return now
    }

    private fun once(text: String): String {
        val file = Xml.read(text, needsPrefixes = false, goOn)
        val root = file.root
        if (root.name.substringAfter(':') != "svg") throw NoSvg()
        if (has(Step.SCRIPTS)) root.all().toList().forEach { element ->
            if (element.name == "script") element.parent?.children?.remove(element)
            element.attributes.removeAll { it.name.startsWith("on") || (it.name.endsWith("href") && it.value.trim().startsWith("javascript:", ignoreCase = true)) }
        }
        look(root)
        file.children.removeAll { (it is XmlDoctype && has(Step.DOCTYPE)) || (it is XmlComment && has(Step.COMMENTS) && !it.text.startsWith("!")) }
        // Names of other kinds, such as <svg:path>, are rare, and left as they are.
        if (root.name == "svg") {
            simple(root)
            if (has(Step.IDS) && isFree) ids(root)
            if (has(Step.DEFS)) unused(root)
            attributes(root, emptyList())
            if (has(Step.HIDDEN) && isFree) hidden(root, false)
            if (has(Step.SHAPES) && isFree) root.all().toList().forEach(::shape)
            if (has(Step.PATHS)) paths(root, emptyList())
            if (has(Step.MERGE) && isFree && !hasMarkers) merge(root, emptyList())
            if (has(Step.GROUPS) && isFree) groups(root)
            if (has(Step.EMPTY_GROUPS)) emptyGroups(root)
            if (has(Step.PREFIXES)) prefixes(root)
            if (has(Step.ORDER)) root.all().forEach { element -> element.attributes.sortWith(compareBy({ if (it.name == "xmlns") 0 else if (it.name.startsWith("xmlns:")) 1 else 2 }, { ORDER.indexOf(it.name.substringBefore('-')).let { at -> if (at < 0) ORDER.size else at } }, { it.name })) }
        }
        val declaration = if (has(Step.DECLARATION)) "" else file.declaration
        val between = if (options.isPretty && declaration.isNotEmpty()) "\n" else ""
        return declaration + between + write(file.children)
    }

    private fun look(root: XmlElement) {
        hasSheet = false; moves = false; hasMarkers = false
        for (element in root.all()) {
            when (element.name) { "style" -> hasSheet = true; "script", "animate", "set", "animateMotion", "animateTransform", "animateColor", "discard" -> moves = true }
            for (attribute in element.attributes) {
                if (attribute.name.startsWith("on") && attribute.name.length > 3) moves = true
                if (attribute.name.startsWith("marker") || (attribute.name == "style" && "marker" in attribute.value)) hasMarkers = true
            }
        }
    }

    // Simple things that go, or get shorter

    private fun simple(root: XmlElement) {
        val foreign = if (!has(Step.EDITOR)) emptySet() else root.all().flatMap { it.attributes }.filter { it.name.startsWith("xmlns:") && EDITORS.any { editor -> editor in it.value } }.map { it.name.drop(6) }.toSet()
        fun isForeign(name: String) = name.substringBefore(':', "") in foreign
        fun clean(element: XmlElement) {
            goOn()
            element.children.removeAll { child ->
                (child is XmlComment && has(Step.COMMENTS) && !child.text.startsWith("!")) ||
                    (child is XmlElement && (
                        (child.name == "metadata" && has(Step.METADATA)) || (child.name == "desc" && has(Step.DESCRIPTIONS) && child["id"] == null) || (child.name == "title" && has(Step.TITLE)) || isForeign(child.name) ||
                            (child.name == "image" && has(Step.BITMAPS) && (child["href"] ?: child["xlink:href"]).orEmpty().let { it.startsWith("data:image/") && !it.startsWith("data:image/svg") || BITMAP.containsMatchIn(it) }) ||
                            (has(Step.EMPTY_TEXT) && isFree && child.name in setOf("text", "tspan") && child.children.isEmpty() && child["id"] == null)
                        ))
            }
            // Spaces between shapes draw nothing, but those in a text do.
            if (element.name !in TEXTS && !isInText(element)) element.children.removeAll { it is XmlText && it.isBlank }
            if (element.name == "style" && has(Step.STYLES)) for ((index, child) in element.children.toList().withIndex()) if (child is XmlText) {
                val short = sheet(child.text)
                if (short != child.text) element.children[index] = XmlText(short, child.isRaw && short.any { it == '<' || it == '&' }).also { it.parent = element }
            }
            element.attributes.removeAll { isForeign(it.name) || (it.name.startsWith("xmlns:") && it.name.drop(6) in foreign) }
            for (attribute in element.attributes) {
                if (has(Step.SPACES) && !attribute.name.endsWith("href") && attribute.name != "id") attribute.value = attribute.value.trim().replace(SPACES, " ")
                if (has(Step.STYLES) && attribute.name == "style" && attribute.value.none { it == '"' || it == '\'' || it == '(' || it == '*' }) attribute.value = attribute.value.split(';').map { it.trim() }.filter { it.isNotEmpty() }.joinToString(";") { it.replaceFirst(Regex("""\s*:\s*"""), ":") }
            }
            if (has(Step.EMPTY_VALUES)) element.attributes.removeAll { it.value.isEmpty() && it.name !in MAY_BE_EMPTY && !(it.name == "id" && hasSheet) }
            if (has(Step.LINKS)) element.attributes.find { it.name == "xlink:href" }?.let { old -> element.attributes.remove(old); if (element["href"] == null) element["href"] = old.value }
            element.elements.forEach(::clean)
        }
        clean(root)
        if (has(Step.DIMENSIONS)) {
            val width = root["width"]; val height = root["height"]
            if (root["viewBox"] == null) { val w = plain(width); val h = plain(height); if (w != null && h != null) root["viewBox"] = "0 0 ${short(w)} ${short(h)}" }
            if (root["viewBox"] != null) { root["width"] = null; root["height"] = null }
        }
        if (has(Step.VIEW_BOX) && root["viewBox"] != null) {
            val box = root["viewBox"]!!.trim().split(Regex("""[\s,]+""")).mapNotNull { it.toDoubleOrNull() }
            // Only when the size already says the same.
            if (box.size == 4 && box[0] == 0.0 && box[1] == 0.0 && box[2] == plain(root["width"]) && box[3] == plain(root["height"])) root["viewBox"] = null
        }
    }

    private fun isInText(element: XmlElement): Boolean = generateSequence(element) { it.parent }.any { it.name in TEXTS }

    /** A style sheet with fewer spaces. One with texts in it stays as it is. */
    private fun sheet(text: String): String {
        if ('"' in text || '\'' in text || "url(" in text) return text
        return text.replace(Regex("""/\*[\s\S]*?\*/"""), "").replace(SPACES, " ").replace(Regex(""" ?([{};,]) ?"""), "$1").replace(Regex("""([{;][a-z-]+): """), "$1:").replace(";}", "}").trim()
    }

    // Names, and what nobody uses

    private fun ids(root: XmlElement) {
        val all = root.all().toList()
        val used = linkedMapOf<String, MutableList<XmlAttribute>>()
        for (element in all) for (attribute in element.attributes) {
            if (attribute.name == "id") continue
            if (attribute.name == "href" || attribute.name == "xlink:href") { if (attribute.value.startsWith('#')) used.getOrPut(decoded(attribute.value.drop(1))) { mutableListOf() } += attribute }
            else if (attribute.name in LISTS) attribute.value.split(' ').forEach { used.getOrPut(it) { mutableListOf() } += attribute }
            else for (found in LINK.findAll(attribute.value)) used.getOrPut(decoded(found.groupValues[2])) { mutableListOf() } += attribute
        }
        val owners = mutableMapOf<String, XmlElement>()
        for (element in all) { val id = element["id"] ?: continue; if (id !in used || id in owners) element["id"] = null else owners[id] = element }
        // Links to something that isn't there keep their name, which no one else may get.
        val taken = used.keys.filter { it !in owners }.toSet()
        var number = 0
        val names = owners.keys.associateWith { var name: String; do name = nameOf(number++) while (name in taken); name }
        for ((id, element) in owners) element["id"] = names[id]
        val links = used.filterKeys { it in names }.values.flatten().toSet()
        for (attribute in links) attribute.value = when {
            attribute.name.endsWith("href") -> "#" + names.getValue(decoded(attribute.value.drop(1)))
            attribute.name in LISTS -> attribute.value.split(' ').joinToString(" ") { names[it] ?: it }
            else -> LINK.replace(attribute.value) { found -> names[decoded(found.groupValues[2])]?.let { "url(#$it)" } ?: found.value }
        }
    }

    private fun decoded(id: String) = if ('%' in id) runCatching { java.net.URLDecoder.decode(id.replace("+", "%2B"), "UTF-8") }.getOrDefault(id) else id
    private fun nameOf(number: Int): String { val letters = ('a'..'z') + ('A'..'Z'); return if (number < letters.size) "${letters[number]}" else nameOf(number / letters.size - 1) + letters[number % letters.size] }

    /** Gradients and the like are only drawn by name. */
    private fun unused(element: XmlElement) {
        element.children.removeAll { child ->
            child is XmlElement && (child.name in NAMED || (element.name == "defs" && child.name !in setOf("style", "script", "font", "font-face", "title", "desc"))) && child.all().none { it["id"] != null || it.name == "style" || it.name == "script" }
        }
        element.elements.forEach(::unused)
    }

    // Attributes

    /** What an element looks like, by its own words or those of what it is in. */
    private fun look(name: String, element: XmlElement, above: List<XmlElement>): String? = own(name, element) ?: above.asReversed().firstNotNullOfOrNull { own(name, it) }
    private fun own(name: String, element: XmlElement): String? {
        val style = element["style"]
        if (style != null) style.split(';').firstOrNull { it.substringBefore(':').trim() == name }?.let { return it.substringAfter(':').replace("!important", "").trim() }
        return element[name]
    }

    private fun attributes(element: XmlElement, above: List<XmlElement>) {
        goOn()
        if (has(Step.CIRCLES) && isFree && element.name == "ellipse" && element["style"] == null) {
            val rx = element["rx"]
            if (rx != null && rx == element["ry"] && plain(rx) != null) { element.name = "circle"; element.attributes.removeAll { it.name == "rx" || it.name == "ry" }; element["r"] = rx }
        }
        for (attribute in element.attributes) {
            val name = attribute.name
            if (has(Step.NUMBERS)) when (name) {
                in NUMBERS -> attribute.value = number(attribute.value, if (name in FINE) max(places, 2) else places)
                "viewBox" -> attribute.value = numbers(attribute.value, " ") ?: attribute.value
                "points" -> attribute.value = numbers(attribute.value, null) ?: attribute.value
            }
            if (has(Step.COLORS) && name in COLORS) attribute.value = color(attribute.value)
            if (has(Step.TRANSFORMS) && name in TRANSFORMS) attribute.value = transform(attribute.value)
        }
        if (has(Step.TRANSFORMS)) element.attributes.removeAll { it.name in TRANSFORMS && it.value.isEmpty() }
        // Something that is drawn by name can look like the place it is drawn at.
        val isNamed = (above + element).any { it["id"] != null || it.name in NAMED || it.name == "defs" }
        if (isFree && has(Step.DEFAULTS)) {
            element.attributes.removeAll { attribute -> DEFAULT_LOOK[attribute.name] == attribute.value && !isNamed && above.none { own(attribute.name, it) != null } }
            element.attributes.removeAll { attribute -> DEFAULT_PLACE[element.name]?.get(attribute.name) == attribute.value && (element["href"] ?: element["xlink:href"]) == null }
            if (element.name == "svg") element.attributes.removeAll { (it.name == "version" || it.name == "baseProfile" || it.name == "enable-background") }
        }
        if (isFree && has(Step.LINES) && element.name in DRAWN && !isNamed && !hasMarkers) {
            if ((look("stroke", element, above) ?: "none") == "none") element.attributes.removeAll { it.name.startsWith("stroke-") }
            if (look("fill", element, above) == "none") element.attributes.removeAll { it.name == "fill-rule" || it.name == "fill-opacity" }
        }
        val next = above + element
        element.elements.forEach { attributes(it, next) }
    }

    private fun short(value: Double, places: Int = this.places) = SvgPath.short(value, places)
    private fun plain(text: String?) = text?.trim()?.removeSuffix("px")?.toDoubleOrNull()?.takeIf { it.isFinite() && text.trim().last().let { sign -> sign.isDigit() || sign == '.' || sign == 'x' } }

    private fun number(text: String, places: Int): String {
        val found = NUMBER.matchEntire(text.trim()) ?: return text
        val (value, unit) = found.destructured
        return short(value.toDoubleOrNull() ?: return text, places) + if (unit == "px") "" else unit
    }

    private fun numbers(text: String, between: String?): String? {
        val parts = text.trim().split(Regex("""\s*,\s*|\s+|(?<=[\d.])(?=-)""")).map { (it.toDoubleOrNull() ?: return null) }
        val written = parts.map { short(it) }
        return if (between != null) written.joinToString(between) else SvgPath.joined(written)
    }

    private fun color(text: String): String {
        val read = CssColor.read(text) ?: return text
        if (read.alpha < 1) return text
        val hex = ColorCode.hex(read.color)
        val brief = if (hex[1] == hex[2] && hex[3] == hex[4] && hex[5] == hex[6]) "#${hex[1]}${hex[3]}${hex[5]}" else hex
        return CssColor.nameOf(read.color)?.takeIf { it.length < brief.length } ?: brief
    }

    // Moving and turning

    private fun transform(text: String): String {
        val found = TRANSFORM.findAll(text).toList()
        if (TRANSFORM.replace(text, "").any { !Xml.isSpace(it) && it != ',' }) return text
        if (found.isEmpty()) return if (text.isBlank()) "" else text
        val fine = places + 2
        var all = doubleArrayOf(1.0, 0.0, 0.0, 1.0, 0.0, 0.0)
        val parts = found.map { part ->
            val name = part.groupValues[1]
            val given = part.groupValues[2].trim().split(Regex("""\s*,\s*|\s+|(?<=[\d.])(?=-)""")).map { it.toDoubleOrNull() ?: return text }
            val matrix = matrix(name, given) ?: return text
            all = times(all, matrix)
            when {
                name == "translate" && given.size == 2 && given[1] == 0.0 -> "translate(${short(given[0])})"
                name == "scale" && given.size == 2 && given[0] == given[1] -> "scale(${short(given[0], fine)})"
                name == "rotate" && given.size == 3 && given[1] == 0.0 && given[2] == 0.0 -> "rotate(${short(given[0], fine)})"
                else -> "$name(" + SvgPath.joined(given.mapIndexed { at, it -> short(it, if (name == "translate" || (name == "matrix" && at > 3) || (name == "rotate" && at > 0)) places else fine) }) + ")"
            }
        }.joinToString("")
        val unit = 0.5 * Math.pow(10.0, -fine.toDouble())
        fun near(value: Double, to: Double) = abs(value - to) < unit
        val isPlain = near(all[0], 1.0) && near(all[1], 0.0) && near(all[2], 0.0) && near(all[3], 1.0)
        if (isPlain && short(all[4]) == "0" && short(all[5]) == "0") return ""
        val ways = mutableListOf(parts, "matrix(" + SvgPath.joined(all.mapIndexed { at, it -> short(it, if (at > 3) places else fine) }) + ")")
        if (isPlain) ways += if (short(all[5]) == "0") "translate(${short(all[4])})" else "translate(${SvgPath.joined(listOf(short(all[4]), short(all[5])))})"
        if (near(all[1], 0.0) && near(all[2], 0.0) && short(all[4]) == "0" && short(all[5]) == "0") ways += if (near(all[0], all[3])) "scale(${short(all[0], fine)})" else "scale(${SvgPath.joined(listOf(short(all[0], fine), short(all[3], fine)))})"
        return ways.minBy { it.length }
    }

    private fun matrix(name: String, given: List<Double>): DoubleArray? {
        fun turned(degrees: Double) = Math.toRadians(degrees).let { doubleArrayOf(cos(it), sin(it), -sin(it), cos(it), 0.0, 0.0) }
        fun moved(x: Double, y: Double) = doubleArrayOf(1.0, 0.0, 0.0, 1.0, x, y)
        return when {
            name == "matrix" && given.size == 6 -> given.toDoubleArray()
            name == "translate" && given.size in 1..2 -> moved(given[0], given.getOrElse(1) { 0.0 })
            name == "scale" && given.size in 1..2 -> doubleArrayOf(given[0], 0.0, 0.0, given.getOrElse(1) { given[0] }, 0.0, 0.0)
            name == "rotate" && given.size == 1 -> turned(given[0])
            name == "rotate" && given.size == 3 -> times(times(moved(given[1], given[2]), turned(given[0])), moved(-given[1], -given[2]))
            name == "skewX" && given.size == 1 -> doubleArrayOf(1.0, 0.0, tan(Math.toRadians(given[0])), 1.0, 0.0, 0.0)
            name == "skewY" && given.size == 1 -> doubleArrayOf(1.0, tan(Math.toRadians(given[0])), 0.0, 1.0, 0.0, 0.0)
            else -> null
        }
    }

    private fun times(a: DoubleArray, b: DoubleArray) = doubleArrayOf(
        a[0] * b[0] + a[2] * b[1], a[1] * b[0] + a[3] * b[1], a[0] * b[2] + a[2] * b[3], a[1] * b[2] + a[3] * b[3], a[0] * b[4] + a[2] * b[5] + a[4], a[1] * b[4] + a[3] * b[5] + a[5],
    )

    // Shapes

    /** Nothing of these can be seen. */
    private fun hidden(element: XmlElement, isCut: Boolean) {
        // The first child that fits is drawn, even if it is empty.
        if (element.name != "switch") element.children.removeAll { child ->
            if (child !is XmlElement || child.all().any { it["id"] != null }) return@removeAll false
            if (child.name in NAMED || child.name == "defs" || child.name == "style") return@removeAll false
            fun isZero(name: String) = child[name]?.let(::plain) == 0.0
            own("display", child) == "none" || (own("opacity", child)?.toDoubleOrNull() == 0.0 && !isCut) || when (child.name) {
                "rect", "image" -> isZero("width") || isZero("height")
                "circle" -> isZero("r")
                "ellipse" -> isZero("rx") || isZero("ry")
                "path" -> child["d"].isNullOrBlank()
                "polyline", "polygon" -> child["points"].isNullOrBlank()
                else -> false
            }
        }
        element.elements.forEach { hidden(it, isCut || it.name == "clipPath") }
    }

    /** A rectangle or line as a path, if that is shorter. */
    private fun shape(element: XmlElement) {
        // CSS can also say where it is.
        if (element["style"] != null) return
        fun at(name: String): Double? { val given = element[name] ?: return 0.0; return given.toDoubleOrNull() ?: plain(given) }
        val (names, path) = when (element.name) {
            "rect" -> {
                if (element["rx"] != null || element["ry"] != null || element["width"] == null || element["height"] == null) return
                val x = at("x") ?: return; val y = at("y") ?: return; val width = at("width") ?: return; val height = at("height") ?: return
                if (width <= 0 || height <= 0) return
                listOf("x", "y", "width", "height") to "M${short(x)} ${short(y)}H${short(x + width)}V${short(y + height)}H${short(x)}z"
            }
            "line" -> {
                // A line that ends where it begins has no other name for its ends.
                val x = at("x1") ?: return; val y = at("y1") ?: return; val x2 = at("x2") ?: return; val y2 = at("y2") ?: return
                listOf("x1", "y1", "x2", "y2") to "M${short(x)} ${short(y)}L${short(x2)} ${short(y2)}"
            }
            "polyline", "polygon" -> {
                val points = (element["points"] ?: return).trim().split(Regex("""\s*,\s*|\s+|(?<=[\d.])(?=-)""")).map { it.toDoubleOrNull() ?: return }
                if (points.size < 4 || points.size % 2 != 0) return
                listOf("points") to "M" + SvgPath.joined(points.map { short(it) }) + if (element.name == "polygon") "z" else ""
            }
            else -> return
        }
        val written = SvgPath.read(path)?.let { SvgPath.write(it, places, isPlain = false, hasMarkers) } ?: return
        val before = element.name.length + element.attributes.filter { it.name in names }.sumOf { it.name.length + it.value.length + 4 }
        if ("path".length + written.length + 5 > before) return
        element.name = "path"
        element.attributes.removeAll { it.name in names }
        element["d"] = written
    }

    private fun paths(element: XmlElement, above: List<XmlElement>) {
        if (element.name == "path") element["d"]?.let { old ->
            val steps = SvgPath.read(old, goOn)
            // A line without a length is a dot if it has round ends, so it only goes where no line is drawn at all.
            val isPlain = isFree && !hasMarkers && (look("stroke", element, above) ?: "none") == "none" && (above + element).none { it["id"] != null || it.name in NAMED || it.name == "defs" }
            if (steps != null) { val new = SvgPath.write(steps, places, isPlain, hasMarkers, goOn); if (new.length <= old.length && (new.isNotEmpty() || isPlain)) element["d"] = new }
        }
        val next = above + element
        element.elements.forEach { paths(it, next) }
    }

    /** Neighbours that look the same and don't touch. */
    private fun merge(element: XmlElement, above: List<XmlElement>) {
        val next = above + element
        var last: XmlElement? = null
        var places = mutableListOf<DoubleArray>()
        val gone = mutableSetOf<XmlNode>()
        for (child in element.children) {
            goOn()
            val before = last
            val steps = (child as? XmlElement)?.takeIf { it.name == "path" && it.children.isEmpty() && canMerge(it, next) }?.get("d")?.let { SvgPath.read(it, goOn) }
            if (child !is XmlElement || steps.isNullOrEmpty()) { last = null; continue }
            val place = SvgPath.bounds(steps)
            fun others(of: XmlElement) = of.attributes.filter { it.name != "d" }.associate { it.name to it.value }
            if (before != null && places.size < 500 && others(before) == others(child) && places.none { place[0] <= it[2] && it[0] <= place[2] && place[1] <= it[3] && it[1] <= place[3] }) {
                before["d"] = before["d"] + child["d"]
                places += place
                gone += child
            } else { last = child; places = mutableListOf(place) }
        }
        if (gone.isNotEmpty()) {
            element.children.removeAll { it in gone }
            for (child in element.elements) if (child.name == "path") child["d"]?.let { old -> SvgPath.read(old, goOn)?.let { child["d"] = SvgPath.write(it, this.places, false, false, goOn) } }
        }
        element.elements.forEach { merge(it, next) }
    }

    private fun canMerge(path: XmlElement, above: List<XmlElement>): Boolean {
        if (path.attributes.any { it.name in setOf("id", "class", "opacity", "filter", "mask", "clip-path", "pathLength", "style", "tabindex") || it.name.startsWith("aria-") }) return false
        // Where lines cross that can be seen through, or a gradient fills each shape anew, one is not the same as two.
        for (name in listOf("fill-opacity", "stroke-opacity")) if ((look(name, path, above)?.toDoubleOrNull() ?: 1.0) != 1.0) return false
        if (look("paint-order", path, above) != null) return false
        for (name in listOf("fill", "stroke")) { val value = look(name, path, above) ?: continue; if (value.startsWith("url") || (CssColor.read(value) ?: CssColor(0)).alpha < 1) return false }
        // The line of one can lie on the fill of its neighbour.
        val hasLine = (look("stroke", path, above) ?: "none") != "none"
        return !hasLine || look("fill", path, above) == "none" || path["d"].orEmpty().let { "z" !in it.lowercase() && isLine(it) }
    }
    /** One straight line has nothing to fill. */
    private fun isLine(d: String) = SvgPath.read(d)?.let { steps -> steps.size == 2 && steps[1].kind == 'L' } == true

    // Groups

    private fun groups(element: XmlElement) {
        element.elements.forEach(::groups)
        if (element.name == "switch") return
        for (group in element.elements) {
            if (group.name != "g") continue
            val only = (group.children.singleOrNull() as? XmlElement)?.takeIf { it.name in DRAWN || it.name == "g" || it.name == "text" || it.name == "use" }
            if (group.attributes.isNotEmpty() && only != null && only["id"] == null && only["class"] == null && only["style"] == null &&
                group.attributes.all { it.name in INHERITED || it.name == "transform" || (it.name == "opacity" && only["opacity"] == null) } &&
                !(group["transform"] != null && listOf("clip-path", "mask", "filter").any { only[it] != null })
            ) {
                for (attribute in group.attributes.toList()) {
                    if (attribute.name == "transform") only["transform"] = (attribute.value + only["transform"].orEmpty()).let { if (has(Step.TRANSFORMS)) transform(it).ifEmpty { null } else it }
                    else if (only[attribute.name] == null || only[attribute.name] == "inherit") only[attribute.name] = attribute.value
                }
                group.attributes.clear()
            }
            if (group.attributes.isEmpty() && group.children.none { it is XmlElement && it.name in setOf("title", "desc") }) {
                val at = element.children.indexOf(group)
                element.children.removeAt(at)
                group.children.forEach { it.parent = element }
                element.children.addAll(at, group.children)
            }
        }
    }

    private fun emptyGroups(element: XmlElement) {
        element.elements.forEach(::emptyGroups)
        // An empty group can still be filled by a filter.
        if (element.name != "switch") element.children.removeAll { it is XmlElement && it.name in setOf("g", "defs", "switch", "a") && it.children.isEmpty() && it["id"] == null && own("filter", it) == null && !(hasSheet && it["class"] != null) }
    }

    private fun prefixes(root: XmlElement) {
        val used = root.all().flatMap { element -> element.attributes.filter { !it.name.startsWith("xmlns") }.map { it.name } + element.name }.map { it.substringBefore(':', "") }.toSet()
        root.all().forEach { element -> element.attributes.removeAll { it.name.startsWith("xmlns:") && it.name.drop(6) !in used } }
    }

    // Writing

    private fun write(children: List<XmlNode>): String {
        val to = StringBuilder()
        fun line(depth: Int) { to.append('\n'); repeat(depth) { to.append("  ") } }
        fun add(node: XmlNode, depth: Int, canBreak: Boolean) {
            when (node) {
                is XmlElement -> {
                    goOn()
                    to.append('<').append(node.name)
                    for (attribute in node.attributes) to.append(' ').append(attribute.name).append("=\"").append(Xml.escapedValue(attribute.value)).append('"')
                    if (node.children.isEmpty()) to.append("/>") else {
                        // More spaces in a text would be drawn.
                        val breaks = canBreak && node.name !in TEXTS && node.children.none { it is XmlText }
                        to.append('>')
                        for (child in node.children) { if (breaks) line(depth + 1); add(child, depth + 1, breaks) }
                        if (breaks) line(depth)
                        to.append("</").append(node.name).append('>')
                    }
                }
                is XmlText -> to.append(if (node.isRaw) "<![CDATA[${node.text}]]>" else Xml.escaped(node.text))
                else -> to.append(Xml.write(listOf(node), null))
            }
        }
        for ((index, child) in children.withIndex()) { if (options.isPretty && index > 0) to.append('\n'); add(child, 0, options.isPretty) }
        if (options.isPretty) to.append('\n')
        return to.toString()
    }

    companion object {
        val DEFAULTS = Step.entries.filter { !it.isExtra }.toSet()

        /** Only the signs that have to be are written another way, which is usually shorter than Base64. */
        fun address(svg: String): String {
            val line = svg.trim().replace(SPACES, " ")
            // The other quotes need no escaping in CSS, unless they are in use already.
            val quoted = if ('\'' in line) line else line.replace('"', '\'')
            return "data:image/svg+xml," + buildString { for (sign in quoted) if (sign in "%#<>?[\\]^`{|}\"") append('%').append("%02X".format(sign.code)) else append(sign) }
        }
        fun base64Address(svg: String) = "data:image/svg+xml;base64," + Base64.getEncoder().encodeToString(svg.toByteArray())

        private val SPACES = Regex("""[ \t\r\n]+""")
        private val NUMBER = Regex("""([+-]?(?:\d+\.?\d*|\.\d+)(?:[eE][+-]?\d+)?)(px|pt|pc|mm|cm|in|em|ex|rem|%)?""")
        private val LINK = Regex("""\burl\(\s*(["']?)#(.+?)\1\s*\)""")
        private val TRANSFORM = Regex("""(matrix|translate|scale|rotate|skewX|skewY)\s*\(([^()]*)\)""")
        private val BITMAP = Regex("""\.(jpe?g|png|gif|webp|avif)$""", RegexOption.IGNORE_CASE)
        private val EDITORS = listOf("inkscape.org", "sodipodi", "sketch", "ns.adobe.com", "krita.org", "figma.com", "macromedia.com", "serif.com", "corel.com", "taptrix.com", "vectornator", "boxy-svg", "gravit", "svgedit", "vector.evaxdesign", "schemas.microsoft.com/visio")
        private val LISTS = setOf("aria-labelledby", "aria-describedby", "aria-controls", "aria-owns")
        private val TEXTS = setOf("text", "tspan", "textPath", "title", "desc", "style", "script", "foreignObject")
        private val NAMED = setOf("linearGradient", "radialGradient", "pattern", "clipPath", "mask", "marker", "symbol", "filter")
        private val DRAWN = setOf("path", "rect", "circle", "ellipse", "line", "polyline", "polygon")
        private val MAY_BE_EMPTY = setOf("requiredExtensions", "requiredFeatures", "systemLanguage", "alt", "in", "in2", "result")
        private val COLORS = setOf("fill", "stroke", "stop-color", "flood-color", "lighting-color", "color")
        private val TRANSFORMS = setOf("transform", "gradientTransform", "patternTransform")
        /** Of these, a small part more or less can be seen. */
        private val FINE = setOf("opacity", "fill-opacity", "stroke-opacity", "stop-opacity", "flood-opacity", "offset")
        private val NUMBERS = FINE + setOf("x", "y", "width", "height", "cx", "cy", "r", "rx", "ry", "fx", "fy", "x1", "y1", "x2", "y2", "dx", "dy", "stroke-width", "stroke-dashoffset", "stroke-miterlimit", "font-size", "letter-spacing", "word-spacing", "markerWidth", "markerHeight", "refX", "refY")
        private val INHERITED = setOf(
            "clip-rule", "color", "color-interpolation", "cursor", "direction", "dominant-baseline", "fill", "fill-opacity", "fill-rule", "font-family", "font-size", "font-size-adjust", "font-stretch", "font-style",
            "font-variant", "font-weight", "image-rendering", "letter-spacing", "marker-end", "marker-mid", "marker-start", "paint-order", "pointer-events", "shape-rendering", "stroke", "stroke-dasharray", "stroke-dashoffset",
            "stroke-linecap", "stroke-linejoin", "stroke-miterlimit", "stroke-opacity", "stroke-width", "text-anchor", "text-rendering", "visibility", "word-spacing", "writing-mode",
        )
        /** After their color, as the shorter ones are looked for. */
        private val DEFAULT_LOOK = mapOf(
            "stroke" to "none", "stroke-width" to "1", "stroke-linecap" to "butt", "stroke-linejoin" to "miter", "stroke-miterlimit" to "4", "stroke-dasharray" to "none", "stroke-dashoffset" to "0",
            "stroke-opacity" to "1", "fill" to "#000", "fill-opacity" to "1", "fill-rule" to "nonzero", "clip-rule" to "nonzero", "opacity" to "1", "font-style" to "normal", "font-variant" to "normal", "font-stretch" to "normal",
            "font-weight" to "normal", "text-anchor" to "start", "visibility" to "visible", "display" to "inline", "letter-spacing" to "normal", "word-spacing" to "normal", "text-decoration" to "none", "filter" to "none", "mask" to "none",
            "clip-path" to "none", "stop-opacity" to "1", "stop-color" to "#000",
        )
        private val PLACE = mapOf("x" to "0", "y" to "0")
        private val DEFAULT_PLACE = mapOf(
            "svg" to PLACE + mapOf("preserveAspectRatio" to "xMidYMid meet", "zoomAndPan" to "magnify"), "rect" to PLACE, "image" to PLACE + mapOf("preserveAspectRatio" to "xMidYMid meet"), "circle" to mapOf("cx" to "0", "cy" to "0"), "ellipse" to mapOf("cx" to "0", "cy" to "0"),
            "line" to mapOf("x1" to "0", "y1" to "0", "x2" to "0", "y2" to "0"), "linearGradient" to mapOf("x1" to "0", "y1" to "0", "x2" to "100%", "y2" to "0", "gradientUnits" to "objectBoundingBox", "spreadMethod" to "pad"),
            "radialGradient" to mapOf("cx" to "50%", "cy" to "50%", "r" to "50%", "gradientUnits" to "objectBoundingBox", "spreadMethod" to "pad"),
        )
        private val ORDER = listOf("id", "class", "width", "height", "x", "x1", "x2", "y", "y1", "y2", "cx", "cy", "r", "rx", "ry", "fill", "stroke", "marker", "d", "points", "transform")

        val SAMPLE = """
            <?xml version="1.0" encoding="UTF-8" standalone="no"?>
            <!-- Drawn in a vector editor and saved with all its extras -->
            <!DOCTYPE svg PUBLIC "-//W3C//DTD SVG 1.1//EN" "http://www.w3.org/Graphics/SVG/1.1/DTD/svg11.dtd">
            <svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" version="1.1" width="120px" height="120px" viewBox="0 0 120 120">
              <title>Sun</title>
              <metadata>Created 2026-12-05</metadata>
              <defs>
                <linearGradient id="unusedGradient"><stop offset="0" stop-color="#ffffff"/></linearGradient>
              </defs>
              <g id="Layer_1" fill="none">
                <g>
                  <circle cx="60.000000" cy="60.000000" r="24.000000" fill="#FFAA00" stroke="none" stroke-width="1.000000"/>
                </g>
                <g stroke="#FF8800" stroke-width="6.000000" stroke-linecap="round">
                  <line x1="60.000000" y1="8.000000" x2="60.000000" y2="24.000000"/>
                  <line x1="60.000000" y1="96.000000" x2="60.000000" y2="112.000000"/>
                  <line x1="8.000000" y1="60.000000" x2="24.000000" y2="60.000000"/>
                  <line x1="96.000000" y1="60.000000" x2="112.000000" y2="60.000000"/>
                </g>
                <rect x="0" y="0" width="0" height="0" fill="#000000"/>
              </g>
            </svg>
        """.trimIndent() + "\n"
    }
}
