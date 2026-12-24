package tools.tinybench.android.core.data

import java.util.BitSet
import java.util.IdentityHashMap
import tools.tinybench.android.core.pattern.Pattern
import tools.tinybench.android.core.pattern.PatternProblem

/**
 * Says if a JSON document is as a schema has it. Follows drafts 2020-12, 2019-09 and 7, and passes their official tests. Nothing is ever
 * loaded: a schema that refers to one that isn't in it or in [others] can't be used. Throws [Unusable] if the schema itself is wrong.
 */
class JsonSchema(private val schema: Json, private val draft: Draft, private val checksFormats: Boolean, others: Map<String, Json> = emptyMap(), private val goOn: () -> Unit = {}) {
    enum class Draft(val title: String, val uri: String) {
        D2020("2020-12", "https://json-schema.org/draft/2020-12/schema"), D2019("2019-09", "https://json-schema.org/draft/2019-09/schema"), D7("7", "http://json-schema.org/draft-07/schema");
        companion object {
            /** What a schema says that it is. */
            fun of(schema: Json): Draft? = schema["\$schema"]?.text?.let { said -> if ("2020-12" in said) D2020 else if ("2019-09" in said) D2019 else if ("draft-07" in said || "draft-06" in said) D7 else null }
        }
    }

    class Unusable(val kind: Kind, val part: String, val path: List<String> = emptyList()) : Exception("$kind $part at $path") { enum class Kind { /** A rule with a value of the wrong kind. */ WRONG_VALUE, MISSING, PATTERN, ENDLESS } }

    enum class Rule {
        NOTHING, TYPE, ENUM, CONST, MULTIPLE, MAXIMUM, MINIMUM, BELOW, ABOVE, LONGEST, SHORTEST, PATTERN, FORMAT, MOST_ITEMS, LEAST_ITEMS, UNIQUE, MOST_MEMBERS, LEAST_MEMBERS,
        REQUIRED, EXTRA, CONTAINS, MOST_CONTAINED, ANY, NONE_OF_ONE, MANY_OF_ONE, NOT, NAME,
    }

    /** [path] is where in the document, and [rulePath] which rule of the schema. */
    class Problem(val rule: Rule, val path: List<String>, val rulePath: List<String>, val parts: List<String>)

    /** Where a schema is: what its references start from, and how it is read. */
    private class Scope(val base: String, val draft: Draft, val hasRules: Boolean)
    private class Resource(val root: Json, val isDynamic: Boolean)
    private class Target(val schema: Json, val scope: Scope, val path: List<String>)

    private val scopes = IdentityHashMap<Json, Scope>()
    private val resources = HashMap<String, Resource>()
    private val anchors = HashMap<String, Json>()
    private val dynamicAnchors = HashMap<String, Json>()
    private val patterns = HashMap<String, Pattern>()
    private val start = Scope(OWN, draft, true)

    init {
        for ((uri, other) in others) add(other, uri, dialect(other, others) ?: Scope(uri, draft, true))
        check(schema, dialect(schema, others)?.draft ?: draft, emptyList())
        add(schema, OWN, Scope(OWN, draft, dialect(schema, others)?.hasRules != false))
    }

    private fun dialect(schema: Json, others: Map<String, Json>): Scope? {
        val said = schema["\$schema"]?.text?.removeSuffix("#") ?: return null
        Draft.entries.firstOrNull { it.uri == said }?.let { return Scope("", it, true) }
        val own = others[said] ?: return null
        val hasRules = (own["\$vocabulary"] as? Json.Object)?.members?.keys?.any { it.endsWith("/vocab/validation") } != false
        return Scope("", Draft.of(own) ?: draft, hasRules)
    }

    // What is where

    private fun add(schema: Json, uri: String, kind: Scope) {
        resources[uri] = Resource(schema, false)
        index(schema, Scope(uri, kind.draft, kind.hasRules))
    }

    private fun index(schema: Json, outer: Scope) {
        if (schema !is Json.Object) { return }
        if (schemas(schema, outer.draft).isEmpty() && schema.members.isEmpty()) { scopes[schema] = outer; return }
        var scope = outer
        val own = schema["\$schema"]?.text?.removeSuffix("#")?.let { said -> Draft.entries.firstOrNull { it.uri == said } }
        val id = schema["\$id"]?.text
        if (id != null && !(outer.draft == Draft.D7 && "\$ref" in schema.members)) {
            val name = id.substringAfter('#', "")
            val base = if (id.startsWith("#")) outer.base else resolved(id.substringBefore('#'), outer.base)
            scope = Scope(base, own ?: outer.draft, outer.hasRules)
            if (!id.startsWith("#")) resources[base] = Resource(schema, schema["\$recursiveAnchor"] == Json.Bool(true))
            if (name.isNotEmpty() && scope.draft == Draft.D7) anchors["$base#$name"] = schema
        } else {
            if (own != null) scope = Scope(outer.base, own, outer.hasRules)
            if (resources[outer.base]?.root === schema) resources[outer.base] = Resource(schema, schema["\$recursiveAnchor"] == Json.Bool(true))
        }
        scopes[schema] = scope
        if (scope.draft != Draft.D7) {
            schema["\$anchor"]?.text?.let { anchors["${scope.base}#$it"] = schema }
            if (scope.draft == Draft.D2020) schema["\$dynamicAnchor"]?.text?.let { anchors["${scope.base}#$it"] = schema; dynamicAnchors["${scope.base}#$it"] = schema }
        }
        for ((_, below) in schemas(schema, scope.draft)) index(below, scope)
    }

    /** The schemas right inside of one. */
    private fun schemas(schema: Json.Object, draft: Draft): List<Pair<List<String>, Json>> {
        val made = mutableListOf<Pair<List<String>, Json>>()
        for ((name, value) in schema.members) when {
            name in ONE && !(draft == Draft.D7 && (name == "unevaluatedItems" || name == "unevaluatedProperties")) -> if (name == "items" && value is Json.Array) value.items.forEachIndexed { index, it -> made += listOf(name, "$index") to it } else made += listOf(name) to value
            name in LISTS -> (value as? Json.Array)?.items?.forEachIndexed { index, it -> made += listOf(name, "$index") to it }
            name in MAPS -> (value as? Json.Object)?.members?.forEach { (key, it) -> if (it !is Json.Array) made += listOf(name, key) to it }
        }
        return made
    }

    private fun resolved(reference: String, base: String): String = try {
        if (reference.isEmpty()) base else java.net.URI(base).resolve(reference).toString().removeSuffix("#")
    } catch (_: Exception) { reference }

    private fun find(reference: String, scope: Scope): Target {
        val uri = resolved(reference.substringBefore('#'), scope.base)
        val fragment = try { TextCodes.ofAddress(reference.substringAfter('#', "").replace("+", "%2B")) } catch (_: TextCodes.NotCode) { reference.substringAfter('#') }
        val root = resources[uri]?.root
        if (root == null) {
            // The rules for schemas are in here, and not a schema themselves.
            Draft.entries.firstOrNull { it.uri == uri.removeSuffix("#") && fragment.isEmpty() }?.let { return Target(Json.Text(it.name), Scope(uri, it, true), emptyList()) }
            throw Unusable(Unusable.Kind.MISSING, if (uri.startsWith(OWN)) reference else uri)
        }
        if (fragment.isNotEmpty() && !fragment.startsWith("/")) {
            val found = anchors["$uri#$fragment"] ?: throw Unusable(Unusable.Kind.MISSING, reference)
            return Target(found, scopes[found] ?: Scope(uri, scope.draft, scope.hasRules), listOf("#$fragment"))
        }
        val steps = if (fragment.isEmpty()) emptyList() else steps(fragment)
        var now: Json = root; var around = scopes[root] ?: Scope(uri, scope.draft, scope.hasRules)
        for (step in steps) {
            now = (if (now is Json.Array) step.toIntOrNull()?.let(now.items::getOrNull) else now[step]) ?: throw Unusable(Unusable.Kind.MISSING, reference)
            scopes[now]?.let { around = it }
        }
        if (now is Json.Object && scopes[now] == null) { check(now, around.draft, steps); index(now, around); around = scopes[now]!! }
        if (now !is Json.Object && now !is Json.Bool) throw Unusable(Unusable.Kind.MISSING, reference)
        return Target(now, around, steps)
    }

    private fun pattern(source: String, path: List<String> = emptyList()) = patterns.getOrPut(source) { try { Pattern(source) } catch (_: PatternProblem) { try { Pattern(source, isStrict = false) } catch (_: PatternProblem) { throw Unusable(Unusable.Kind.PATTERN, source, path) } } }
    private fun matches(source: String, text: String) = try { pattern(source).Run(text, goOn).find(0) != null } catch (_: PatternProblem) { throw Unusable(Unusable.Kind.PATTERN, source) }

    // The rules for schemas

    private fun wrong(path: List<String>): Nothing = throw Unusable(Unusable.Kind.WRONG_VALUE, path.last(), path)

    private fun check(schema: Json, outer: Draft, path: List<String>) {
        if (schema is Json.Bool) return
        if (schema !is Json.Object) if (path.isEmpty()) throw Unusable(Unusable.Kind.WRONG_VALUE, "", path) else wrong(path)
        val draft = schema["\$schema"]?.text?.removeSuffix("#")?.let { said -> Draft.entries.firstOrNull { it.uri == said } } ?: outer
        if (draft == Draft.D7 && "\$ref" in schema.members) { if (schema["\$ref"] !is Json.Text) wrong(path + "\$ref"); return }
        fun isNames(value: Json) = value is Json.Array && value.items.all { it is Json.Text } && value.items.toSet().size == value.items.size
        for ((name, value) in schema.members) {
            val isRight = when (name) {
                in NUMBERS -> value is Json.Number && (name != "multipleOf" || value.exact.signum() > 0)
                in COUNTS -> value is Json.Number && value.isWhole && value.exact.signum() >= 0
                "uniqueItems", "readOnly", "writeOnly" -> value is Json.Bool
                "deprecated", "\$recursiveAnchor" -> value is Json.Bool || draft == Draft.D7
                "pattern", "format", "title", "description", "\$comment", "\$id", "\$ref", "\$schema" -> value is Json.Text
                "\$anchor", "\$dynamicRef", "\$dynamicAnchor", "\$recursiveRef" -> value is Json.Text || draft == Draft.D7
                "required" -> isNames(value)
                "type" -> value.text in TYPES || (value is Json.Array && value.items.isNotEmpty() && isNames(value) && value.items.all { it.text in TYPES })
                "enum", "examples" -> value is Json.Array
                "items" -> value is Json.Object || value is Json.Bool || (value is Json.Array && draft != Draft.D2020)
                "dependentRequired" -> draft == Draft.D7 || (value is Json.Object && value.members.values.all(::isNames))
                "dependencies" -> draft != Draft.D7 || (value is Json.Object && value.members.values.all { it !is Json.Array || isNames(it) })
                in LISTS -> value is Json.Array && value.items.isNotEmpty()
                in MAPS -> value is Json.Object
                else -> true
            }
            if (!isRight) wrong(path + name)
            if (name == "pattern") pattern(value.text!!, path + name)
            if (name == "patternProperties") for (source in (value as Json.Object).members.keys) pattern(source, path + name + source)
        }
        for ((steps, below) in schemas(schema, draft)) { if (path.size > 400) throw Unusable(Unusable.Kind.ENDLESS, ""); check(below, draft, path + steps) }
    }

    // The document

    /** What was looked at, for the rules about what is left. */
    private class Seen(val isValid: Boolean, val names: Set<String> = emptySet(), val items: BitSet = NO_BITS)

    fun problems(document: Json): List<Problem> {
        val made = mutableListOf<Problem>()
        judge(schema, scopes[schema] ?: start, document, emptyList(), emptyList(), listOf((scopes[schema] ?: start).base), made, 0)
        return made
    }

    private var steps = 0

    /** [outer] has the resources on the way here. [to] is null if only yes or no matters. */
    private fun judge(schema: Json, scope: Scope, value: Json, path: List<String>, rulePath: List<String>, outer: List<String>, to: MutableList<Problem>?, depth: Int): Seen {
        if (++steps % 500 == 0) goOn()
        if (depth > 400) throw Unusable(Unusable.Kind.ENDLESS, "")
        if (schema is Json.Bool) { if (!schema.value) to?.add(Problem(Rule.NOTHING, path, rulePath, emptyList())); return Seen(schema.value) }
        if (schema is Json.Text) return try { check(value, Draft.valueOf(schema.value), emptyList()); Seen(true) } catch (e: Unusable) { to?.add(Problem(Rule.NOTHING, path + e.path, rulePath, emptyList())); Seen(false) }
        val rules = (schema as Json.Object).members
        val draft = scope.draft
        var isValid = true
        val names = HashSet<String>(); val items = BitSet()
        fun fail(rule: Rule, name: String, vararg parts: String) { isValid = false; if (to != null && to.size < MOST) to += Problem(rule, path, rulePath + name, parts.toList()) }
        fun take(seen: Seen) { names += seen.names; items.or(seen.items) }
        fun here(below: Json, step: List<String>, isQuiet: Boolean = false) = judge(below, scopes[below] ?: scope, value, path, rulePath + step, entered(outer, scopes[below]), if (isQuiet) null else to, depth + 1)
        fun inside(below: Json, item: Json, name: String, step: List<String>, isQuiet: Boolean = false) = judge(below, scopes[below] ?: scope, item, path + name, rulePath + step, entered(outer, scopes[below]), if (isQuiet) null else to, depth + 1).isValid
        fun needs(seen: Seen) { if (seen.isValid) take(seen) else isValid = false }
        fun goTo(target: Target, name: String) = needs(judge(target.schema, target.scope, value, path, target.path.ifEmpty { rulePath + name }, entered(outer, target.scope), to, depth + 1))

        rules["\$ref"]?.text?.let { goTo(find(it, scope), "\$ref"); if (draft == Draft.D7) return Seen(isValid) }
        if (draft == Draft.D2019) rules["\$recursiveRef"]?.text?.let { reference ->
            var target = find(reference, scope)
            if (resources[target.scope.base]?.isDynamic == true) outer.firstOrNull { resources[it]?.isDynamic == true }?.let { base -> val root = resources.getValue(base).root; target = Target(root, scopes[root]!!, emptyList()) }
            goTo(target, "\$recursiveRef")
        }
        if (draft == Draft.D2020) rules["\$dynamicRef"]?.text?.let { reference ->
            var target = find(reference, scope)
            val name = reference.substringAfter('#', "")
            if (dynamicAnchors["${target.scope.base}#$name"] === target.schema) outer.firstNotNullOfOrNull { dynamicAnchors["$it#$name"] }?.let { target = Target(it, scopes[it]!!, listOf("#$name")) }
            goTo(target, "\$dynamicRef")
        }

        if (scope.hasRules) simpleRules(rules, value, draft, ::fail)
        if (checksFormats && value is Json.Text) rules["format"]?.text?.let { if (!Formats.fits(it, value.value)) fail(Rule.FORMAT, "format", it) }

        if (value is Json.Object) {
            val properties = (rules["properties"] as? Json.Object)?.members.orEmpty()
            val byPattern = (rules["patternProperties"] as? Json.Object)?.members.orEmpty()
            val extra = rules["additionalProperties"]
            val forbidden = mutableListOf<String>()
            for ((name, member) in value.members) {
                var isKnown = false
                properties[name]?.let { isKnown = true; if (!inside(it, member, name, listOf("properties", name))) isValid = false }
                for ((source, below) in byPattern) if (matches(source, name)) { isKnown = true; if (!inside(below, member, name, listOf("patternProperties", source))) isValid = false }
                if (!isKnown && extra != null) { isKnown = true; if (extra == Json.Bool(false)) forbidden += name else if (!inside(extra, member, name, listOf("additionalProperties"))) isValid = false }
                if (isKnown) names += name
            }
            if (forbidden.isNotEmpty()) fail(Rule.EXTRA, "additionalProperties", *forbidden.toTypedArray())
            rules["propertyNames"]?.let { below ->
                for (name in value.members.keys) if (!judge(below, scopes[below] ?: scope, Json.Text(name), path + name, rulePath, entered(outer, scopes[below]), null, depth + 1).isValid) fail(Rule.NAME, "propertyNames", name)
            }
            for (rule in if (draft == Draft.D7) listOf("dependencies") else listOf("dependentSchemas", "dependentRequired")) for ((name, below) in (rules[rule] as? Json.Object)?.members.orEmpty()) if (name in value.members) {
                if (below is Json.Array) { below.items.mapNotNull { it.text }.filter { it !in value.members }.let { if (it.isNotEmpty()) fail(Rule.REQUIRED, rule, *it.toTypedArray()) } } else needs(here(below, listOf(rule, name)))
            }
        }

        if (value is Json.Array) {
            val first = (if (draft == Draft.D2020) rules["prefixItems"] else rules["items"]).let { (it as? Json.Array)?.items }
            val rest = if (draft == Draft.D2020 || first == null) rules["items"] else rules["additionalItems"]
            val firstName = if (draft == Draft.D2020) "prefixItems" else "items"; val restName = if (draft == Draft.D2020 || first == null) "items" else "additionalItems"
            value.items.forEachIndexed { index, item ->
                val own = first?.getOrNull(index)
                if (own != null) { items.set(index); if (!inside(own, item, "$index", listOf(firstName, "$index"))) isValid = false }
                else if (rest != null) { items.set(index); if (!inside(rest, item, "$index", listOf(restName))) isValid = false }
            }
            rules["contains"]?.let { below ->
                var count = 0
                value.items.forEachIndexed { index, item -> if (inside(below, item, "$index", listOf("contains"), isQuiet = true)) { count++; if (draft == Draft.D2020) items.set(index) } }
                val least = rules["minContains"]?.number?.takeIf { draft != Draft.D7 && scope.hasRules }?.toInt() ?: 1
                if (count < least) fail(Rule.CONTAINS, "contains", "$least", "$count")
                rules["maxContains"]?.number?.takeIf { draft != Draft.D7 && scope.hasRules && count > it }?.let { fail(Rule.MOST_CONTAINED, "maxContains", "${it.toLong()}", "$count") }
            }
        }

        (rules["allOf"] as? Json.Array)?.items?.forEachIndexed { index, it -> needs(here(it, listOf("allOf", "$index"))) }
        (rules["anyOf"] as? Json.Array)?.items?.let { all ->
            // Every one counts for what was looked at.
            val right = all.mapIndexed { index, it -> here(it, listOf("anyOf", "$index"), isQuiet = true) }.filter { it.isValid }
            if (right.isEmpty()) fail(Rule.ANY, "anyOf") else right.forEach(::take)
        }
        (rules["oneOf"] as? Json.Array)?.items?.let { all ->
            val right = all.mapIndexed { index, it -> here(it, listOf("oneOf", "$index"), isQuiet = true) }.filter { it.isValid }
            if (right.isEmpty()) fail(Rule.NONE_OF_ONE, "oneOf") else if (right.size > 1) fail(Rule.MANY_OF_ONE, "oneOf", "${right.size}") else take(right[0])
        }
        rules["not"]?.let { if (here(it, listOf("not"), isQuiet = true).isValid) fail(Rule.NOT, "not") }
        rules["if"]?.let { condition ->
            val seen = here(condition, listOf("if"), isQuiet = true)
            if (seen.isValid) take(seen)
            val next = if (seen.isValid) "then" else "else"
            rules[next]?.let { needs(here(it, listOf(next))) }
        }

        if (draft != Draft.D7) {
            if (value is Json.Object) rules["unevaluatedProperties"]?.let { below ->
                val forbidden = mutableListOf<String>()
                for ((name, member) in value.members) if (name !in names) { if (below == Json.Bool(false)) forbidden += name else if (!inside(below, member, name, listOf("unevaluatedProperties"))) isValid = false }
                if (forbidden.isNotEmpty()) fail(Rule.EXTRA, "unevaluatedProperties", *forbidden.toTypedArray())
                names += value.members.keys
            }
            if (value is Json.Array) rules["unevaluatedItems"]?.let { below ->
                value.items.forEachIndexed { index, item -> if (!items[index] && !inside(below, item, "$index", listOf("unevaluatedItems"))) isValid = false }
                items.set(0, value.items.size)
            }
        }
        return Seen(isValid, names, items)
    }

    private fun entered(outer: List<String>, scope: Scope?) = if (scope == null || outer.last() == scope.base) outer else outer + scope.base

    private fun simpleRules(rules: Map<String, Json>, value: Json, draft: Draft, fail: (Rule, String, Array<out String>) -> Unit) {
        fun fails(rule: Rule, name: String, vararg parts: String) = fail(rule, name, parts)
        rules["type"]?.let { type ->
            val types = (type as? Json.Array)?.items?.mapNotNull { it.text } ?: listOf(type.text!!)
            if (types.none { isType(value, it) }) fails(Rule.TYPE, "type", *types.toTypedArray())
        }
        (rules["enum"] as? Json.Array)?.items?.let { all -> if (all.none { it.isSame(value) }) fails(Rule.ENUM, "enum", *all.map { it.write() }.toTypedArray()) }
        rules["const"]?.let { if (!it.isSame(value)) fails(Rule.CONST, "const", it.write()) }
        fun limit(name: String) = (rules[name] as? Json.Number)
        when (value) {
            is Json.Number -> {
                val number = value.exact
                limit("multipleOf")?.let { if (!isMultiple(number, it.exact)) fails(Rule.MULTIPLE, "multipleOf", it.written) }
                limit("maximum")?.let { if (number > it.exact) fails(Rule.MAXIMUM, "maximum", it.written) }
                limit("minimum")?.let { if (number < it.exact) fails(Rule.MINIMUM, "minimum", it.written) }
                limit("exclusiveMaximum")?.let { if (number >= it.exact) fails(Rule.BELOW, "exclusiveMaximum", it.written) }
                limit("exclusiveMinimum")?.let { if (number <= it.exact) fails(Rule.ABOVE, "exclusiveMinimum", it.written) }
            }
            is Json.Text -> {
                val length = value.value.codePointCount(0, value.value.length)
                limit("maxLength")?.let { if (length > it.value) fails(Rule.LONGEST, "maxLength", "${it.value.toLong()}", "$length") }
                limit("minLength")?.let { if (length < it.value) fails(Rule.SHORTEST, "minLength", "${it.value.toLong()}", "$length") }
                rules["pattern"]?.text?.let { if (!matches(it, value.value)) fails(Rule.PATTERN, "pattern", it) }
            }
            is Json.Array -> {
                val size = value.items.size
                limit("maxItems")?.let { if (size > it.value) fails(Rule.MOST_ITEMS, "maxItems", "${it.value.toLong()}", "$size") }
                limit("minItems")?.let { if (size < it.value) fails(Rule.LEAST_ITEMS, "minItems", "${it.value.toLong()}", "$size") }
                if (rules["uniqueItems"] == Json.Bool(true)) twice(value.items)?.let { fails(Rule.UNIQUE, "uniqueItems", "${it.first}", "${it.second}") }
            }
            is Json.Object -> {
                val size = value.members.size
                limit("maxProperties")?.let { if (size > it.value) fails(Rule.MOST_MEMBERS, "maxProperties", "${it.value.toLong()}", "$size") }
                limit("minProperties")?.let { if (size < it.value) fails(Rule.LEAST_MEMBERS, "minProperties", "${it.value.toLong()}", "$size") }
                (rules["required"] as? Json.Array)?.items?.mapNotNull { it.text }?.filter { it !in value.members }?.let { if (it.isNotEmpty()) fails(Rule.REQUIRED, "required", *it.toTypedArray()) }
            }
            else -> Unit
        }
    }

    private fun isMultiple(number: java.math.BigDecimal, of: java.math.BigDecimal) = number.remainder(of).signum() == 0

    /** Only values with the same key can be the same, so a long list is no trouble. */
    private fun twice(items: List<Json>): Pair<Int, Int>? {
        val seen = HashMap<Any, MutableList<Int>>()
        for ((index, item) in items.withIndex()) {
            if (index % 500 == 0) goOn()
            val same = seen.getOrPut(key(item)) { mutableListOf() }
            same.firstOrNull { items[it].isSame(item) }?.let { return it to index }
            same += index
        }
        return null
    }
    private fun key(item: Json): Any = when (item) { is Json.Number -> item.exact.stripTrailingZeros(); is Json.Array -> item.items.size to item.items.firstOrNull()?.let(::key); is Json.Object -> item.members.keys to (item.members.minByOrNull { it.key }?.value?.let(::key)); else -> item }

    companion object {
        private const val OWN = "https://schema.invalid/schema.json"
        private const val MOST = 200
        private val NO_BITS = BitSet()
        private val TYPES = setOf("null", "boolean", "object", "array", "number", "string", "integer")
        private val NUMBERS = setOf("multipleOf", "maximum", "exclusiveMaximum", "minimum", "exclusiveMinimum")
        private val COUNTS = setOf("maxLength", "minLength", "maxItems", "minItems", "maxProperties", "minProperties", "maxContains", "minContains")
        private val ONE = setOf("additionalItems", "additionalProperties", "contains", "contentSchema", "else", "if", "items", "not", "propertyNames", "then", "unevaluatedItems", "unevaluatedProperties")
        private val LISTS = setOf("allOf", "anyOf", "oneOf", "prefixItems")
        private val MAPS = setOf("\$defs", "definitions", "dependentSchemas", "patternProperties", "properties", "dependencies")

        /** The steps of a JSON Pointer. */
        fun steps(pointer: String) = pointer.split('/').drop(1).map { it.replace("~1", "/").replace("~0", "~") }
        fun pointer(steps: List<String>) = steps.joinToString("") { if (it.startsWith("#")) it else "/" + it.replace("~", "~0").replace("/", "~1") }

        fun isType(value: Json, type: String) = when (type) {
            "null" -> value is Json.Null; "boolean" -> value is Json.Bool; "object" -> value is Json.Object; "array" -> value is Json.Array; "string" -> value is Json.Text; "number" -> value is Json.Number
            else -> value is Json.Number && value.isWhole
        }
    }
}
