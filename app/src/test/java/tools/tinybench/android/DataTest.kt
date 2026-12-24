package tools.tinybench.android

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import tools.tinybench.android.core.data.Json
import tools.tinybench.android.core.data.JsonPath
import tools.tinybench.android.core.data.JsonPlaces
import tools.tinybench.android.core.data.JsonSchema
import tools.tinybench.android.core.data.JsonSchema.Draft
import tools.tinybench.android.core.data.SchemaMaker
import tools.tinybench.android.core.data.TypeScript

/** The website's cases for its tools that read data, and some more. */
class DataTest {
    private val store = Json.read(
        """{"store":{"book":[
        {"category":"reference","author":"Nigel Rees","title":"Sayings of the Century","price":8.95},
        {"category":"fiction","author":"Evelyn Waugh","title":"Sword of Honour","price":12.99},
        {"category":"fiction","author":"Herman Melville","title":"Moby Dick","isbn":"0-553-21311-3","price":8.99},
        {"category":"fiction","author":"J. R. R. Tolkien","title":"The Lord of the Rings","isbn":"0-395-19395-8","price":22.99}],
        "bicycle":{"color":"red","price":399}}}""",
    )
    private fun found(document: Json, query: String) = Json.Array(JsonPath(query).find(document).map { it.value }).write()

    /** The examples of RFC 9535. */
    @Test fun jsonPath() {
        val filters = Json.read("""{"a":[3,5,1,2,4,6,{"b":"j"},{"b":"k"},{"b":{}},{"b":"kilo"}],"o":{"p":1,"q":2,"r":3,"s":5,"t":{"u":6}},"e":"f"}""")
        val deep = Json.read("""{"o":{"j":1,"k":2},"a":[5,3,[{"j":4},{"k":6}]]}""")
        val letters = Json.read("""["a","b","c","d","e","f","g"]""")
        val nulls = Json.read("""{"a":null,"b":[null],"c":[{}],"null":1}""")
        val authors = """["Nigel Rees","Evelyn Waugh","Herman Melville","J. R. R. Tolkien"]"""
        for ((document, query, wanted) in listOf(
            Triple(store, "$.store.book[*].author", authors), Triple(store, "$..author", authors), Triple(store, "$.store..price", "[8.95,12.99,8.99,22.99,399]"),
            Triple(store, "$..book[2].author", """["Herman Melville"]"""), Triple(store, "$..book[2].publisher", "[]"), Triple(store, "$..book[-1].price", "[22.99]"),
            Triple(store, "$..book[0,1].price", "[8.95,12.99]"), Triple(store, "$..book[:2].price", "[8.95,12.99]"), Triple(store, "$..book[?@.isbn].price", "[8.99,22.99]"), Triple(store, "$..book[?@.price<10].price", "[8.95,8.99]"),
            Triple(letters, "$[1:3]", """["b","c"]"""), Triple(letters, "$[5:]", """["f","g"]"""), Triple(letters, "$[1:5:2]", """["b","d"]"""), Triple(letters, "$[5:1:-2]", """["f","d"]"""),
            Triple(letters, "$[::-1]", """["g","f","e","d","c","b","a"]"""), Triple(letters, "$[::0]", "[]"), Triple(letters, "$[-2:]", """["f","g"]"""),
            Triple(filters, "$.a[?@.b == 'kilo']", """[{"b":"kilo"}]"""), Triple(filters, "$.a[?(@.b == 'kilo')]", """[{"b":"kilo"}]"""), Triple(filters, "$.a[?@>3.5]", "[5,4,6]"),
            Triple(filters, "$.a[?@.b]", """[{"b":"j"},{"b":"k"},{"b":{}},{"b":"kilo"}]"""), Triple(filters, "$[?@[?@.b]][0]", "[3]"), Triple(filters, "$.o[?@<3, ?@<3]", "[1,2,1,2]"),
            Triple(filters, "$.a[?@<2 || @.b == \"k\"]", """[1,{"b":"k"}]"""), Triple(filters, "$.a[?match(@.b, \"[jk]\")]", """[{"b":"j"},{"b":"k"}]"""), Triple(filters, "$.a[?search(@.b, \"[jk]\")]", """[{"b":"j"},{"b":"k"},{"b":"kilo"}]"""),
            Triple(filters, "$.o[?@>1 && @<4]", "[2,3]"), Triple(filters, "$.o[?@.u || @.x]", """[{"u":6}]"""), Triple(filters, "$.a[?@.b == $.x]", "[3,5,1,2,4,6]"), Triple(filters, "$.a[?@ == @]", filters["a"]!!.write()),
            Triple(filters, "$.a[?!(@.b) && !(@ > 2)]", "[1,2]"), Triple(filters, "$.a[?@.b != 'j' && @.b]", """[{"b":"k"},{"b":{}},{"b":"kilo"}]"""),
            Triple(deep, "$..j", "[1,4]"), Triple(deep, "$..[0]", """[5,{"j":4}]"""), Triple(deep, "$.o..[*, *]", "[1,2,1,2]"), Triple(deep, "$.a..[0, 1]", """[5,3,{"j":4},{"k":6}]"""),
            Triple(nulls, "$.a", "[null]"), Triple(nulls, "$.a[0]", "[]"), Triple(nulls, "$.b[0]", "[null]"), Triple(nulls, "$.null", "[1]"), Triple(nulls, "$.b[?@==null]", "[null]"), Triple(nulls, "$.c[?@.d==null]", "[]"),
            Triple(store, "$..book[?length(@.title) > 15].author", """["Nigel Rees","J. R. R. Tolkien"]"""), Triple(store, "$.store[?count(@.*) == 2].color", """["red"]"""), Triple(store, "$.store[?value(@..color) == 'red'].price", "[399]"),
        )) assertEquals(query, wanted, found(document, query))
        assertEquals(listOf("$['store']['book'][2]['title']", "$['store']['book'][3]['title']"), JsonPath("$..book[?@.isbn].title").find(store).map { it.written })
        assertEquals("$['it\\'s']['a\\nb']['\\u0001']", JsonPath("$..*").find(Json.read("""{"it's":{"a\nb":{"\u0001":1}}}""")).last().written)
        for (bad in listOf("", "store", "$.", "$[", "$[01]", "$[-0]", "$[?@.a == @.*]", "$[?count(@.a)]", "$[?length(@.*) > 1]", "$[?!@.a == 1]", "$[?foo(@)]", " $", "$ ", "$['a]", "$[?@.a == 1 = 2]", "$[?1]", "$[?length()>1]", "$['\\q']", "$[?" + "(".repeat(200)))
            assertThrows(bad, JsonPath.Problem::class.java) { JsonPath(bad) }
        assertEquals(23, assertThrows(JsonPath.Problem::class.java) { JsonPath("$.store.book[?@.price <]") }.at)
    }

    @Test fun placesInJson() {
        fun place(text: String, vararg path: String) = JsonPlaces.find(text, path.toList()).let { "${it.line}:${it.column}" }
        val text = "{\n  \"a/b\": [10, {\"~k\": true}],\n  \"s\": \"}\\\"]\", \"n\" : -1.5e3 , \"last\":[]\n}"
        assertEquals("2:22", place(text, "a/b", "1", "~k"))
        assertEquals("1:1", place(text)); assertEquals("2:10", place(text, "a/b")); assertEquals("3:8", place(text, "s")); assertEquals("3:22", place(text, "n")); assertEquals("3:38", place(text, "last"))
        assertEquals("2:10", place(text, "a/b", "7"))
        assertEquals("1:14", place("{\"a\":1, \"a\": 2}", "a"))
    }

    private val suite = File("src/test/resources/json-schema-suite")
    private val others by lazy {
        val root = File(suite, "remotes")
        root.walk().filter { it.extension == "json" }.associate { "http://localhost:1234/" + it.relativeTo(root).invariantSeparatorsPath to Json.read(it.readText()) }
    }

    /** The official tests. The website leaves out the two about schemas read from files, and three more for draft 7. */
    @Test fun jsonSchema() {
        for ((folder, draft) in listOf("draft2020-12" to Draft.D2020, "draft2019-09" to Draft.D2019, "draft7" to Draft.D7)) {
            val wrong = mutableListOf<String>(); var count = 0
            for (file in File(suite, "tests/$folder").listFiles()!!.sorted()) for (group in (Json.read(file.readText()) as Json.Array).items) {
                val schema = try { JsonSchema(group["schema"]!!, draft, checksFormats = false, others) } catch (e: JsonSchema.Unusable) { wrong += "${file.name} ${group["description"]?.text}: $e"; continue }
                for (test in (group["tests"] as Json.Array).items) {
                    count++
                    val isValid = try { schema.problems(test["data"]!!).isEmpty() } catch (e: Exception) { wrong += "${file.name} ${group["description"]?.text}: ${test["description"]?.text}: $e"; continue }
                    if (Json.Bool(isValid) != test["valid"]) wrong += "${file.name} ${group["description"]?.text}: ${test["description"]?.text}"
                }
            }
            assertEquals("$folder, $count tests, ${wrong.size} wrong", "", wrong.joinToString("\n"))
            assertTrue("$count", count > 700)
        }
    }

    private fun problems(schema: String, data: String, draft: Draft = Draft.D2020, formats: Boolean = true) =
        JsonSchema(Json.read(schema), draft, formats).problems(Json.read(data)).map { "${it.rule} ${JsonSchema.pointer(it.path)} ${it.parts} ${JsonSchema.pointer(it.rulePath)}" }

    @Test fun schemaProblems() {
        assertEquals(listOf("REQUIRED  [name, email] /required", "FORMAT /mail [email] /properties/mail/format", "EXTRA  [x, y] /additionalProperties").sorted(),
            problems("""{"required":["name","email","mail"],"properties":{"mail":{"format":"email"}},"additionalProperties":false}""", """{"mail":"no","x":1,"y":2}""").sorted())
        assertEquals(emptyList<String>(), problems("""{"format":"email"}""", "\"no\"", formats = false))
        assertEquals(listOf("MINIMUM /2 [1] /\$defs/pos/minimum"), problems("""{"${'$'}defs":{"pos":{"type":"integer","minimum":1}},"items":{"${'$'}ref":"#/${'$'}defs/pos"}}""", "[1,2,0]"))
        assertEquals(Draft.D7, Draft.of(Json.read("""{"${'$'}schema":"http://json-schema.org/draft-07/schema#"}""")))
        fun unusable(schema: String) = assertThrows(schema, JsonSchema.Unusable::class.java) { problems(schema, "1") }
        assertEquals("https://example.com/a.json", unusable("""{"${'$'}ref":"https://example.com/a.json"}""").part)
        assertEquals(listOf("properties", "a", "type"), unusable("""{"properties":{"a":{"type":"text"}}}""").path)
        assertEquals(JsonSchema.Unusable.Kind.PATTERN, unusable("""{"pattern":"("}""").kind)
        assertEquals(JsonSchema.Unusable.Kind.ENDLESS, unusable("""{"${'$'}ref":"#"}""").kind)
        unusable("[]"); unusable("""{"required":"a"}"""); unusable("""{"${'$'}ref":"#/nothing"}""")
    }

    @Test fun schemaFormats() {
        for ((format, good, bad) in listOf(
            Triple("date", listOf("2024-02-29"), listOf("2023-02-29", "2024-2-1", "24-02-01")), Triple("time", listOf("08:30:06Z", "23:59:60Z", "15:59:60-08:00", "08:30:06.28+01:30"), listOf("08:30:06", "24:00:00Z", "22:59:60Z", "08:30Z")),
            Triple("date-time", listOf("1963-06-19T08:30:06.283185Z", "1998-12-31t15:59:60.123-08:00"), listOf("1963-06-19 08:30:06Z", "1990-02-31T15:59:59Z")), Triple("duration", listOf("P4DT12H30M5S", "PT0S", "P2W", "P1Y"), listOf("P", "PT", "P1D2H", "P2D1Y", "P1W2D", "4D")),
            Triple("email", listOf("joe.bloggs@example.com", "\"joe bloggs\"@example.com", "te~st@example.com", "a@[127.0.0.1]", "a@[IPv6:::1]"), listOf("2962", ".test@example.com", "te..st@example.com", "a@b_c.com", "joe bloggs@example.com")),
            Triple("hostname", listOf("www.example.com", "xn--4gbwdl.xn--wgbh1c", "a", "1host"), listOf("-a.com", "a-.com", "a_b", "", "a".repeat(64) + ".com", "a..b")), Triple("ipv4", listOf("192.168.0.1"), listOf("256.1.1.1", "1.2.3", "01.2.3.4", "1.2.3.4.5", "0x7f.0.0.1")),
            Triple("ipv6", listOf("::1", "::", "12345::".drop(1), "1:2:3:4:5:6:7:8", "::ffff:192.168.0.1", "1::d6:192.168.0.1"), listOf("12345::", ":2:3:4:5:6:7:8", "1::2::3", "1:2:3:4:5:6:7", "::laptop", "1:2:3:4:1.2.3", "fe80::a%eth1")),
            Triple("uri", listOf("http://foo.bar/?baz=qux#quux", "urn:oasis:names", "mailto:a@b.c", "http://foo.com/blah_(wiki)", "ldap://[2001:db8::7]/c=GB?objectClass?one", "http://a:80/"), listOf("//foo.bar", "/abc", "http:// shouldfail.com", ":// no", "bar,baz:foo%", "http://a\\b", "http://a:b/", "http://x/<>")),
            Triple("uri-reference", listOf("/abc", "abc", "//foo.bar/?baz", "#frag", ""), listOf("\\\\WINDOWS\\share", "#frag\\ment", "abc:%")), Triple("iri", listOf("http://ƒøø.ßår/?∂éœ=πîx#πîüx"), listOf("/abc", "âππ", "http://a b")),
            Triple("uri-template", listOf("http://example.com/{term:1}/{term}", "x{?a,b*}"), listOf("http://example.com/{term:1}/{term")), Triple("uuid", listOf("2EB8AA08-aa98-11ea-b4aa-73b441d16380"), listOf("2eb8aa08-aa98-11ea-b4aa-73b441d1638", "2eb8aa08aa9811eab4aa73b441d16380")),
            Triple("json-pointer", listOf("", "/foo//bar~0/baz~1/%a", "/"), listOf("/foo/bar~", "a", "#/", "/~2")), Triple("relative-json-pointer", listOf("1", "0/foo/bar", "0#"), listOf("/foo", "-1/a", "01/a", "0##")), Triple("regex", listOf("([abc])+\\s+$"), listOf("^(abc]")), Triple("other", listOf("anything"), emptyList()),
        )) {
            for (text in good) assertEquals("$format $text", emptyList<String>(), problems("""{"format":"$format"}""", Json.quote(text)))
            for (text in bad) assertEquals("$format $text", 1, problems("""{"format":"$format"}""", Json.quote(text)).size)
        }
    }

    @Test fun makesSchemas() {
        val samples = """[{"id":1,"name":"a","email":"a@x.io","role":"admin","when":"2024-01-02T03:04:05Z","score":1},
            {"id":2,"name":"b","email":"b@x.io","role":"user","when":"2024-02-02T03:04:05Z","score":2.5,"team":null},{"id":3,"name":"c","email":"c@x.io","role":"user","when":"2024-03-02T03:04:05Z","score":3,"team":"x"}]"""
        val all = (Json.read(samples) as Json.Array).items
        val made = SchemaMaker(hasEnums = true).make(all, "People")
        assertEquals("https://json-schema.org/draft/2020-12/schema", made["\$schema"]?.text); assertEquals("People", made["title"]?.text)
        assertEquals("""["id","name","email","role","when","score"]""", made["required"]?.write())
        assertEquals("""{"id":{"type":"integer"},"name":{"type":"string"},"email":{"type":"string","format":"email"},"role":{"type":"string","enum":["admin","user"]},"when":{"type":"string","format":"date-time"},"score":{"type":"number"},"team":{"type":["null","string"]}}""", made["properties"]?.write())
        for (one in all) assertTrue(JsonSchema(made, Draft.D2020, true).problems(one).isEmpty())
        val inner = SchemaMaker().make(listOf(Json.read("""{"a":[{"b":1},{"b":2,"c":true}]}""")))["properties"]!!["a"]!!["items"]!!
        assertEquals("""["b"]""", inner["required"]?.write()); assertEquals("""{"type":"boolean"}""", inner["properties"]!!["c"]?.write())
        assertEquals("""[{"type":"integer"},{"type":"array","items":{"type":"string"}}]""", SchemaMaker().make(listOf(Json.read("1"), Json.read("[\"a\"]")))["anyOf"]?.write())
    }

    @Test fun typeScript() {
        val data = """{"id":1,"full name":"Ada","tags":["a"],"addresses":[{"city":"London","zip":null},{"city":"Paris","zip":"75","main":true}],"mixed":[1,"a",{"x":1}],"none":[],"boss":null,"home":{"city":"X","zip":null}}"""
        assertEquals("""
            export interface User {
              id: number;
              "full name": string;
              tags: string[];
              addresses: Address[];
              mixed: (number | string | Mixed)[];
              none: unknown[];
              boss: null;
              home: Home;
            }

            export interface Home {
              city: string;
              zip: null;
            }

            export interface Mixed {
              x: number;
            }

            export interface Address {
              city: string;
              zip: null | string;
              main?: boolean;
            }
        """.trimIndent().replace("Mixed", "MixedItem"), TypeScript().write(Json.read(data), "User"))
        assertEquals("export type PeopleList = Person[];\n\nexport type Person = {\n  readonly a?: unknown;\n  readonly b?: null | number;\n};".replace("Person", "PeopleItem"),
            TypeScript(isInterface = false, isReadOnly = true, nullIsOptional = true).write(Json.read("""[{"a":null,"b":null},{"a":null,"b":2}]"""), "people"))
        assertEquals("export type Root = string;", TypeScript().write(Json.read("\"x\""), "root"))
        // The same shape has one type.
        assertFalse("P2" in TypeScript().write(Json.read("""{"p":{"x":1},"q":{"x":2}}"""), "A"))
    }
}
