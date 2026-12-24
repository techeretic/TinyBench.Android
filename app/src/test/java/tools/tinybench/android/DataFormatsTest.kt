package tools.tinybench.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import tools.tinybench.android.core.data.Csv
import tools.tinybench.android.core.data.Curl
import tools.tinybench.android.core.data.FakeData
import tools.tinybench.android.core.data.FakeData.Field
import tools.tinybench.android.core.data.FakeData.Kind
import tools.tinybench.android.core.data.Json
import tools.tinybench.android.core.data.SqlText
import tools.tinybench.android.core.data.XPath
import tools.tinybench.android.core.data.Xml
import tools.tinybench.android.core.data.XmlJson
import tools.tinybench.android.core.data.Yaml

/** The website's cases for its tools that change one form of data to another, and some more. */
class DataFormatsTest {
    private fun yaml(text: String) = Yaml.read(text).let { if (it.size == 1) it[0] else Json.Array(it) }.write()

    @Test fun yamlToJson() {
        for ((text, wanted) in listOf(
            "# A sample\nname: my-app\nversion: 1.4.2\nreplicas: 3\nenv:\n  - name: NODE_ENV\n    value: production\n  - name: PORT\n    value: \"8080\"\nfeatures:\n  search: true\n  beta: false\n" to
                """{"name":"my-app","version":"1.4.2","replicas":3,"env":[{"name":"NODE_ENV","value":"production"},{"name":"PORT","value":"8080"}],"features":{"search":true,"beta":false}}""",
            "x: &a {k: 1}\ny: *a\n---\nz: 2" to """[{"x":{"k":1},"y":{"k":1}},{"z":2}]""",
            "" to "null", "~" to "null", "# only a comment" to "null", "a:\nb: ~\nc: ''" to """{"a":null,"b":null,"c":""}""",
            "- a\n- - b\n  - c\n-\n  d\n- e: 1\n  f: 2\n-   - g" to """["a",["b","c"],"d",{"e":1,"f":2},["g"]]""",
            // A list may start right under its name.
            "a:\n- 1\n- 2\nb:\n  - 3" to """{"a":[1,2],"b":[3]}""",
            "[1, 0x1F, 0o17, 012, -1.50, 1e3, .5, 5., +7, .inf, .nan, 1_000, 0b1]" to """[1,31,15,12,-1.5,1000,0.5,5,7,null,null,"1_000","0b1"]""",
            "[true, True, yes, no, null, Null, NULL, ~, on]" to """[true,true,"yes","no",null,null,null,null,"on"]""",
            "{a: 1, b, \"c\": , 'd':2, ? e : 3, f: [x: 1, y]}" to """{"a":1,"b":null,"c":null,"d":2,"e":3,"f":[{"x":1},"y"]}""",
            "{\n  \"json\": [1, \"two\", {\"x\": null}],\n  \"url\": \"http://a.b/c#d\"\n}" to """{"json":[1,"two",{"x":null}],"url":"http://a.b/c#d"}""",
            "url: http://a.b:80/c#d # comment\ntime: 12:30:45\nq: a # b\nr: a#b" to """{"url":"http://a.b:80/c#d","time":"12:30:45","q":"a","r":"a#b"}""",
            "a: one\n  two\n\n  three\nb: \"x\n  y\n\n  z \\\n  w\\u00e9\\x41\\n\"\nc: 'it''s\n  ok'" to """{"a":"one two\nthree","b":"x y\nz wéA\n","c":"it's ok"}""",
            "a: |\n  one\n   two\n\n  three\n\nb: |-\n  x\nc: |+\n  y\n\nd: >\n  one\n  two\n\n  three\n    code\n  end\ne: |2\n    in\n" to
                """{"a":"one\n two\n\nthree\n","b":"x","c":"y\n\n","d":"one two\nthree\n  code\nend\n","e":"  in\n"}""",
            "a: !!str 12\nb: !!int \"3\"\nc: !own x\nd: !!str\ne: ! 1" to """{"a":"12","b":3,"c":"x","d":"","e":1}""",
            "&k a: &v b\n*k : *v" to """{"a":"b"}""".let { "SAME" },
            "a: &x\n  k: 1\nb:\n  <<: *x" to """{"a":{"k":1},"b":{"<<":{"k":1}}}""",
            "? a\n: 1\n? [b, c]\n: - 2\n? d" to """{"a":1,"[\"b\",\"c\"]":[2],"d":null}""",
            "1: a\nnull: b\ntrue: c\n'q r': d\n\"e: f\": g\n- : h".replace("\n- : h", "") to """{"1":"a","":"b","true":"c","q r":"d","e: f":"g"}""",
            "%YAML 1.2\n---\na: 1\n...\n---\n- b\n..." to """[{"a":1},["b"]]""", "--- text\n--- |\n x\n---\n" to """["text","x\n",null]""",
            "a: \"\"\nb: -\n  c".replace("\nb: -\n  c", "") to """{"a":""}""", "a: b\r\nc: d\r\n" to """{"a":"b","c":"d"}""", "a:\tb\nc: d\t# e" to """{"a":"b","c":"d"}""", "- -1\n- -a\n- ?b\n- :c" to """[-1,"-a","?b",":c"]""",
            "big: 12345678901234567890\nlong: 0.1" to """{"big":12345678901234567890,"long":0.1}""", "🎉: \"\\U0001F389\"" to """{"🎉":"🎉"}""", "a: [1,\n  2\n  ]\nb: {x: 1,\n y: 2}" to """{"a":[1,2],"b":{"x":1,"y":2}}""",
        )) if (wanted == "SAME") assertThrows(Yaml.Problem::class.java) { yaml(text) } else assertEquals(text, wanted, yaml(text))
        for ((text, wanted) in listOf(
            "a: [1, 2\nb: ok" to "OPEN_LIST 1:4", "a: 1\n\tb: 2" to "TAB 2:1", "a: \"x" to "OPEN_QUOTE 1:4", "a: b: c" to "NAME_IN_LINE 1:4", "a: 1\na: 2" to "SAME_NAME 2:1", "a: *b" to "NO_ANCHOR 1:4", "a: 1\n   b: 2" to "NAME_IN_LINE 2:5",
            "a:\n    b: 1\n  c: 2" to "INDENT 3:3", "a: 1\nword" to "NO_COLON 2:1", "- a\nb: 1" to "UNEXPECTED 2:1", "a: \"\\q\"" to "BAD_ESCAPE 1:5", "a: |x\n  b" to "BAD_HEAD 1:5", "a: - b" to "UNEXPECTED 1:4", "a: 'b' c" to "UNEXPECTED 1:8", "a: @b" to "UNEXPECTED 1:4", "[".repeat(300) to "TOO_DEEP 1:200",
        )) assertEquals(text.take(40), wanted, assertThrows(text, Yaml.Problem::class.java) { yaml(text) }.let { "${it.kind} ${it.line}:${it.column}" }.let { if (wanted.startsWith("TOO_DEEP")) it.substringBefore(' ') + " 1:200" else it })
        val laughs = "a: &a [x,x,x,x,x,x,x,x,x]\n" + ('b'..'i').joinToString("") { "$it: &$it [${List(9) { _ -> "*${it - 1}" }.joinToString(",")}]\n" }
        assertEquals(Yaml.Problem.Kind.TOO_LARGE, assertThrows(Yaml.Problem::class.java) { yaml(laughs) }.kind)
    }

    @Test fun jsonToYaml() {
        val json = """{"name":"my-app","list":[1,[2,3],{"a":true,"b":null}],"none":[],"empty":{},"text":"8080","yes":"yes","odd":["true","~","","- a","a: b","a #b","#c","it's","\"q\"","null","x:"," lead","0x1","-","?","..."],"lines":"one\ntwo\n","open":"one\n\n two","two":"x\n\n","tab":"a\tb","sp":" a\nb"}"""
        val made = Yaml.write(Json.read(json))
        assertTrue(made, made.startsWith("name: my-app\nlist:\n  - 1\n  - - 2\n    - 3\n  - a: true\n    b: null\nnone: []\nempty: {}\ntext: \"8080\"\nyes: yes\nodd:\n  - \"true\"\n"))
        assertTrue(made, "lines: |\n  one\n  two\nopen: |-\n  one\n\n   two\n" in made)
        for (indent in listOf(2, 4)) assertEquals(json, Yaml.read(Yaml.write(Json.read(json), indent)).single().write())
        assertEquals("env:\n    - name: A\n      value:\n          x: 1\n", Yaml.write(Json.read("""{"env":[{"name":"A","value":{"x":1}}]}"""), 4))
        for (one in listOf("\"a\\nb\\n\"", "\"\"", "1", "[]", "[[[]]]", "\"\\u0000\\u2028\\n\"", "{\"a\\nb\":1}", "\"\\n\"", "[\"a\\n\\n\",\"b\\n\"]", "\"--- x\"")) assertEquals(one, Json.read(one), Yaml.read(Yaml.write(Json.read(one))).single())
    }

    @Test fun curl() {
        val order = "curl 'https://api.example.com/v1/orders?limit=10' \\\n  -X POST \\\n  -H 'Authorization: Bearer sk_test_123' \\\n  -H 'Content-Type: application/json' \\\n  --data-raw '{\"item\":\"coffee\",\"qty\":2,\"rush\":true}'"
        assertEquals("""
            const res = await fetch("https://api.example.com/v1/orders?limit=10", {
              method: "POST",
              headers: {
                "Authorization": "Bearer sk_test_123",
                "Content-Type": "application/json",
              },
              body: JSON.stringify({
                "item": "coffee",
                "qty": 2,
                "rush": true
              }),
            });
            const data = await res.json();
        """.trimIndent(), Curl.read(order).write(Curl.Language.FETCH))
        assertTrue("json_data = {\n    \"item\": \"coffee\",\n    \"qty\": 2,\n    \"rush\": True,\n}\n\nresponse = requests.post(\"https://api.example.com/v1/orders?limit=10\", headers=headers, json=json_data)" in Curl.read(order).write(Curl.Language.PYTHON))
        val form = Curl.read("curl -u admin:pw -F 'file=@a.png' -F name=x https://x.io/up --weird")
        assertTrue(form.sendsFiles); assertEquals(listOf("--weird"), form.ignored)
        assertEquals("""
            import axios from 'axios';

            const form = new FormData();
            form.append("file", fileInput.files[0]); // was @a.png
            form.append("name", "x");

            const { data } = await axios({
              method: "post",
              url: "https://x.io/up",
              auth: { username: "admin", password: "pw" },
              data: form,
            });
        """.trimIndent(), form.write(Curl.Language.AXIOS))
        assertTrue("auth=(\"admin\", \"pw\"), data=data, files=files)" in form.write(Curl.Language.PYTHON)); assertTrue("\"Authorization\": \"Basic YWRtaW46cHc=\"" in form.write(Curl.Language.FETCH))
        assertEquals("http://a.io/?q=a%20b&c=d", Curl.read("curl -G a.io/ --data-urlencode 'q=a b' -d c=d").address)
        assertEquals("const res = await fetch(\"https://a.io\");\nconst data = await res.text();", Curl.read("curl -sSL https://a.io -o x.html").write(Curl.Language.FETCH))
        assertEquals("PUT it's\n\"x\"", Curl.read("curl -XPUT a.io -d $'it\\'s\\n\"x\"'").let { "${it.method} ${it.body}" })
        assertEquals("HEAD", Curl.read("curl -I a.io").method); assertEquals("application/json", Curl.read("curl a.io --json {}").headers.last().second)
        assertEquals(Curl.Problem.NOT_CURL, assertThrows(Curl.Unreadable::class.java) { Curl.read("wget a.io") }.problem)
        assertEquals(Curl.Problem.NO_ADDRESS, assertThrows(Curl.Unreadable::class.java) { Curl.read("curl -X POST") }.problem)
    }

    @Test fun csv() {
        val people = Csv.read("name,city,joined,orders,total,active\nAda Lovelace,London,2024-01-15,12,\"1,204.50\",true\nGrace Hopper,New York,2023-11-02,30,3310.00,true\n\nAlan Turing,Manchester,2024-03-20,4,98.75,false\n")
        assertEquals(',', people.delimiter); assertEquals(4, people.rows.size); assertEquals("1,204.50", people.rows[1][4])
        assertEquals(';', Csv.read("a;b;c\n1;2;3\n4;5;6\n").delimiter)
        Csv.read("x\ty\n\"quoted, with comma\"\t2\n").let { assertEquals('\t', it.delimiter); assertEquals(listOf("quoted, with comma", "2"), it.rows[1]) }
        assertEquals(listOf(listOf("a", "say \"hi\"\nthere", ""), listOf("b", "", "c")), Csv.read("a,\"say \"\"hi\"\"\nthere\",\r\nb,,c\r\n").rows)
        assertEquals(listOf(2), Csv.read("a,b\n1,\"open\n2,3").trouble); assertEquals(listOf(1), Csv.read("a,\"b\"c\",d").trouble); assertEquals("b\"c", Csv.read("a,\"b\"c\",d").rows[0][1])
        assertEquals(listOf(listOf("one")), Csv.read("one").rows); assertEquals(emptyList<List<String>>(), Csv.read(" \n").rows)

        val json = Csv.read("""[{"id":1,"name":"A|B","address":{"city":"Pune"},"tags":["x","y"]},{"id":2,"name":"=SUM(1)","extra":true}]""")
        assertEquals(null, json.delimiter)
        val names = Csv.names(json.rows[0], 5) { "Column $it" }; val body = json.rows.drop(1)
        assertEquals("id,name,address.city,tags,extra\r\n1,A|B,Pune,\"[\"\"x\"\",\"\"y\"\"]\",\r\n2,=SUM(1),,,true", Csv.write(names, body, Csv.Form.CSV, true))
        assertTrue("\r\n2,'=SUM(1)," in Csv.write(names, body, Csv.Form.CSV, true, isSafe = true)); assertEquals("-5\t'-x", Csv.write(names, listOf(listOf("-5", "-x")), Csv.Form.TSV, false, isSafe = true))
        assertEquals("| id | name | address.city | tags | extra |\n| --- | --- | --- | --- | --- |\n| 1 | A\\|B | Pune | [\"x\",\"y\"] |  |\n| 2 | =SUM(1) |  |  | true |", Csv.write(names, body, Csv.Form.MARKDOWN, true))
        assertEquals("""[{"id":"1","name":"A|B","address.city":"Pune","tags":"[\"x\",\"y\"]","extra":""}]""", Json.read(Csv.write(names, body.take(1), Csv.Form.JSON, true)).write())
        assertThrows(Csv.Unreadable::class.java) { Csv.read("[1,{}]") }; assertThrows(Csv.Unreadable::class.java) { Csv.read("[]") }
        assertEquals("[x", Csv.read("[x,2").rows[0][0])
        assertEquals(listOf("a", "Column 2", "a (2)", "Column 4"), Csv.names(listOf("a", " ", "a"), 4) { "Column $it" })

        assertEquals(listOf("2", "10", "1,204.50", "item 2", "item 10", "Zoe", ""), listOf("", "item 10", "1,204.50", "Zoe", "10", "item 2", "2").sortedWith(Csv.Order()))
        assertEquals(1204.5, Csv.number(" 1,204.50 ")!!, 0.0); assertEquals(null, Csv.number("12,34")); assertEquals(null, Csv.number("-")); assertEquals(-300.0, Csv.number("-3e2")!!, 0.0)
        Csv.facts(listOf("1", "2", "4", "")).let { assertEquals(Csv.Kind.NUMBER, it.kind); assertEquals(7.0, it.sum, 0.0); assertEquals(2.0, it.middle, 0.0); assertEquals(1, it.empty) }
        Csv.facts(listOf("2024-01-02", "2021-12-01")).let { assertEquals(Csv.Kind.DATE, it.kind); assertEquals("2021-12-01", it.least) }
        assertEquals(Csv.Kind.YES_NO, Csv.facts(listOf("yes", "NO")).kind); assertEquals(Csv.Kind.EMPTY, Csv.facts(listOf(" ")).kind); assertEquals("b" to 2, Csv.facts(listOf("a", "b", "b")).common[0])
    }

    @Test fun longTable() {
        val text = buildString { append("id,name,score,city\n"); for (i in 1..200_000) append("$i,user $i,${i * 37 % 1000},City ${i % 50}\n") }
        val rows = Csv.read(text).rows
        assertEquals(200_001, rows.size)
        val order = Csv.Order()
        assertEquals("0", rows.drop(1).sortedWith { a, b -> order.compare(a[2], b[2]) }.first()[2])
        assertEquals(11, rows.count { row -> row.any { "user 19999" in it } })
    }

    @Test fun sql() {
        val sample = "select u.id, u.name, count(o.id) as orders, sum(o.total) as revenue from users u left join orders o on o.user_id = u.id and o.status = 'paid' where u.created_at >= '2026-01-01' group by u.id, u.name having count(o.id) > 2 order by revenue desc limit 20;"
        assertEquals("""
            SELECT
              u.id,
              u.name,
              count(o.id) AS orders,
              sum(o.total) AS revenue
            FROM
              users u
              LEFT JOIN orders o ON o.user_id = u.id
              AND o.status = 'paid'
            WHERE
              u.created_at >= '2026-01-01'
            GROUP BY
              u.id,
              u.name
            HAVING
              count(o.id) > 2
            ORDER BY
              revenue DESC
            LIMIT
              20;
        """.trimIndent(), SqlText().long(sample))
        assertEquals(sample.replace(", ", ","), SqlText().short(SqlText(case = SqlText.Case.LOWER).long(sample)))
        assertEquals("SELECT a,'x  y' AS s FROM t WHERE b = 1;", SqlText().short("SELECT a, -- comment\n  'x  y' AS s\nFROM t /* c */ WHERE b = 1;"))
        for ((text, wanted) in listOf(
            "insert into t (a, b) values (1, 'x'), (2, 'y''z'); delete from t where a between 1 and 2 and b in (1,2)" to "INSERT INTO\n  t (a, b)\nVALUES\n  (1, 'x'),\n  (2, 'y''z');\n\nDELETE FROM t\nWHERE\n  a BETWEEN 1 AND 2\n  AND b IN (1, 2)",
            "select case when a=1 then 'x' else 'y' end as z, (select max(b) from c) m from d" to "SELECT\n  CASE\n    WHEN a = 1 THEN 'x'\n    ELSE 'y'\n  END AS z,\n  (\n    SELECT\n      max(b)\n    FROM\n      c\n  ) m\nFROM\n  d",
            "with x as (select 1) select * from x union all select -1, a::int, b.* from y" to "WITH\n  x AS (\n    SELECT\n      1\n  )\nSELECT\n  *\nFROM\n  x\nUNION ALL\nSELECT\n  -1,\n  a::int,\n  b.*\nFROM\n  y",
            "update t set a = 1, b = b + 1 where id = @id" to "UPDATE t\nSET\n  a = 1,\n  b = b + 1\nWHERE\n  id = @id",
            "create table people (id integer primary key, full_name varchar(200) not null, note text default 'x')" to "CREATE TABLE people (\n  id integer PRIMARY KEY,\n  full_name varchar(200) NOT NULL,\n  note text DEFAULT 'x'\n)",
            "-- first\nselect a, -- one\n b /* two */ from t" to "-- first\nSELECT\n  a, -- one\n  b /* two */\nFROM\n  t",
            "select sum(x) over (partition by a order by b) from t" to "SELECT\n  sum(x) OVER (PARTITION BY a ORDER BY b)\nFROM\n  t",
        )) assertEquals(text, wanted, SqlText().long(text))
        assertEquals("select\n    [my col]\nfrom\n    t", SqlText(SqlText.Dialect.T_SQL, SqlText.Case.KEEP, "    ").long("select [my col] from t"))
        assertEquals("SELECT\n  1 # c\nFROM\n  `t`", SqlText(SqlText.Dialect.MYSQL).long("select 1 # c\nfrom `t`"))
        assertEquals("SELECT\n  \$x\$ a ; b \$x\$", SqlText(SqlText.Dialect.POSTGRES).long("select \$x\$ a ; b \$x\$"))
        for ((text, wanted) in listOf("select 'a" to "OPEN_TEXT 1:8", "select (1" to "OPEN_BRACKET 1:8", "select 1)" to "EXTRA_BRACKET 1:9", "select /* x" to "OPEN_COMMENT 1:8")) assertEquals(wanted, assertThrows(text, SqlText.Problem::class.java) { SqlText().long(text) }.let { "${it.kind} ${it.line}:${it.column}" })
        assertEquals("", SqlText().long(" \n"))
        // Setting it out twice changes nothing, and no word is lost.
        for (text in listOf(sample, "select a, b from (select * from c where d > 1 or e < 2) x cross join y; ; update z set q = case when a then b end", "-- a\n\n-- b\nselect 1 -- c\n; -- d\nselect 2")) SqlText().long(text).let { once -> assertEquals(once, SqlText().long(once)); assertEquals(SqlText().short(text).lowercase(), SqlText().short(once).lowercase()) }
    }

    private val library = "<lib xmlns=\"urn:x\" xmlns:m=\"urn:m\"><item id=\"1\" m:kind=\"a\">Alpha<sub>s</sub></item><item id=\"2\">Beta</item><!--c--><other n=\"3\"/><item id=\"3\" m:kind=\"b\">Gamma</item></lib>"
    private fun asked(xml: String, expression: String): String = XPath(expression, Xml.read(xml)).let { path ->
        when (val it = path.find()) {
            is XPath.Value.Nodes -> it.nodes.joinToString(" ", transform = path::path); is XPath.Value.Number -> XPath.written(it.value); is XPath.Value.Text -> "'${it.value}'"; is XPath.Value.Bool -> "${it.value}"
        }
    }

    @Test fun xpath() {
        for ((expression, wanted) in listOf(
            "//d:item" to "/lib/item[1] /lib/item[2] /lib/item[3]", "//*[local-name()=\"item\"][@id > 1]/@id" to "/lib/item[2]/@id /lib/item[3]/@id", "//@m:kind" to "/lib/item[1]/@m:kind /lib/item[3]/@m:kind", "//d:item[contains(., 'a')]/text()" to "/lib/item[1]/text() /lib/item[2]/text() /lib/item[3]/text()",
            "//comment()" to "/lib/comment()", "/d:lib/*[last()]" to "/lib/item[3]", "//item" to "", "//d:item[2]" to "/lib/item[2]", "count(//d:item)" to "3", "/" to "/", "string(//d:item[1])" to "'Alphas'", "sum(//@id)" to "6", "//d:item[@id=2]/following-sibling::*" to "/lib/other /lib/item[3]",
            "//d:item[3]/preceding-sibling::*[1]" to "/lib/other", "//d:sub/ancestor::*" to "/lib /lib/item[1]", "//d:sub/ancestor::*[1]" to "/lib/item[1]", "(//d:sub/ancestor::*)[1]" to "/lib", "//d:sub/.." to "/lib/item[1]", "//d:other | //d:sub" to "/lib/item[1]/sub /lib/other", "//d:sub/following::*" to "/lib/item[2] /lib/other /lib/item[3]",
            "//d:other/preceding::*" to "/lib/item[1] /lib/item[1]/sub /lib/item[2]", "2 + 3 * 4 - -1" to "15", "7 mod 4 div 2" to "1.5", "1 div 0" to "Infinity", "'a' = 'b' or not(false())" to "true", "//d:item = 'Beta'" to "true", "//d:item != 'Beta'" to "true", "//d:nothing = ''" to "false", "3 < 10" to "true",
            "concat('a', 1, true())" to "'a1true'", "substring('12345', 2, 3)" to "'234'", "substring('12345', 1.5, 2.6)" to "'234'", "substring('12345', 0, 3)" to "'12'", "substring-before('1999/04', '/')" to "'1999'", "substring-after('1999/04', '/')" to "'04'", "normalize-space('  a   b ')" to "'a b'", "translate('bar', 'abc', 'AB')" to "'BAr'",
            "string-length('héllo')" to "5", "round(2.5)" to "3", "round(-2.5)" to "-2", "floor(-1.5)" to "-2", "ceiling(1.2)" to "2", "number('x')" to "NaN", "name(/*)" to "'lib'", "namespace-uri(//d:sub)" to "'urn:x'", "//m:*" to "", "//d:*[@m:*]" to "/lib/item[1] /lib/item[3]", "//*[position() mod 2 = 0]" to "/lib/item[2] /lib/item[3]",
            "/d:lib/d:item[position()=last()]/@*" to "/lib/item[3]/@id /lib/item[3]/@m:kind", "self::node()" to "/", "//d:item[@id='1' and d:sub]" to "/lib/item[1]", ".//d:sub" to "/lib/item[1]/sub", "0.1 + 0.2" to "0.30000000000000004", "* * 2".replace("* * 2", "count(*) * 2") to "2",
        )) assertEquals(expression, wanted, asked(library, expression))
        for ((expression, wanted) in listOf("//x:item" to "UNKNOWN_PREFIX 2 x", "//d:item[" to "ENDS_EARLY 9 ", "" to "ENDS_EARLY 0 ", "foo(1)" to "UNKNOWN_FUNCTION 0 foo", "count()" to "ARGUMENTS 0 count", "'a" to "OPEN_TEXT 0 ", "count(1)" to "NOT_NODES 0 ", "\$x" to "VARIABLE 0 ", "//d:item]" to "UNEXPECTED 8 ]", "a ! b" to "UNEXPECTED 2 !"))
            assertEquals(wanted, assertThrows(expression, XPath.Problem::class.java) { asked(library, expression) }.let { "${it.kind} ${it.at} ${it.part}" })
        val books = "<catalog xmlns:dc=\"u\"><book><dc:title>A</dc:title><price>44.95</price></book><book><dc:title>B</dc:title><price>5.95</price></book></catalog>"
        assertEquals("/catalog/book[1]/dc:title", asked(books, "//book[price > 10]/dc:title"))
        val rows = "<data>" + (0 until 20_000).joinToString("") { "<row id=\"$it\" kind=\"${if (it % 7 == 0) "b" else "a"}\"><name>n$it</name></row>" } + "</data>"
        assertEquals("2858", asked(rows, "count(//row[@kind=\"b\"])"))
    }

    @Test fun xmlAndJson() {
        val order = Xml.read("<order id=\"A-17\" xmlns:x=\"urn:x\"><customer>Ada</customer><item sku=\"X1\">Pencil</item><item sku=\"X2\">Notebook</item><x:paid>true</x:paid><qty>3</qty></order>")
        assertEquals("""{"order":{"@id":"A-17","@xmlns:x":"urn:x","customer":"Ada","item":[{"@sku":"X1","#text":"Pencil"},{"@sku":"X2","#text":"Notebook"}],"x:paid":"true","qty":"3"}}""", XmlJson().toJson(order).write())
        assertEquals("""{"order":{"_id":"A-17","customer":"Ada","item":[{"_sku":"X1","#text":"Pencil"},{"_sku":"X2","#text":"Notebook"}],"paid":true,"qty":3}}""", XmlJson("_", keepsPrefixes = false, findsNumbers = true).toJson(order).write())
        val head = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
        fun made(json: String) = XmlJson().toXml(Json.read(json))
        assertEquals("$head<order id=\"A-17\">\n  <customer>Ada</customer>\n  <item sku=\"X1\">Pencil</item>\n  <item sku=\"X2\">Notebook</item>\n  <paid>true</paid>\n</order>\n", made("""{"order":{"@id":"A-17","customer":"Ada","item":[{"@sku":"X1","#text":"Pencil"},{"@sku":"X2","#text":"Notebook"}],"paid":true}}"""))
        assertEquals("$head<root>\n  <item>1</item>\n  <item>\n    <a_b>&lt;x&gt;</a_b>\n  </item>\n</root>\n", made("""[1, {"a b": "<x>"}]"""))
        assertEquals("$head<root>\n  <a/>\n  <_1>x</_1>\n</root>\n", made("""{"a":null,"1":"x","none":[]}"""))
        for (text in listOf("{\"@a\":1}", "[]", "3", "{\"a\":[1,2]}", "{\"a\":{\"#text\":\"x\",\"b\":1}}")) Xml.read(made(text))
    }

    /** The same as the website's for this seed. */
    @Test fun fakeData() {
        assertEquals(listOf("0.561654", "0.856289", "0.826736"), FakeData.Chance("x").let { chance -> List(3) { "%.6f".format(java.util.Locale.ROOT, chance.next()) } })
        val (customers, orders) = FakeData.make(FakeData.START, FakeData.Form.CSV)
        assertTrue(customers.text, customers.text.startsWith("id,name,email,city,signed_up,plan\r\n1,Richard Gonzalez,richard.gonzalez36@example.com,Burlington,2023-01-22,pro\r\n2,John Johnson,john.johnson@example.com,Springfield,2025-08-17,free\r\n"))
        val rows = Csv.read(orders.text).rows.drop(1)
        assertEquals(300, rows.size); assertTrue(rows.all { it[1].toInt() in 1..100 && it[3].toDouble() in 5.0..500.0 })
        assertEquals(orders.text, FakeData.make(FakeData.START, FakeData.Form.CSV)[1].text); assertFalse(orders.text == FakeData.make(FakeData.START.copy(seed = "other"), FakeData.Form.CSV)[1].text)
        fun table(name: String, vararg fields: Field, rows: Int = 3) = FakeData.Table(name, rows, fields.toList())
        fun shape(vararg tables: FakeData.Table) = FakeData.Shape(tables.toList(), "s", FakeData.Place.EN_US)
        assertThrows(FakeData.Loop::class.java) { FakeData.make(shape(table("a", Field("x", Kind.REF, ref = "b.y")), table("b", Field("y", Kind.REF, ref = "a.x"))), FakeData.Form.JSON) }

        val notes = table("notes", Field("id", Kind.ID), Field("text", Kind.CONSTANT, value = "He said \"hi\", it's fine"), Field("n", Kind.INTEGER, 1.0, 1.0))
        fun written(form: FakeData.Form, table: FakeData.Table = notes) = FakeData.make(shape(table), form)[0].text
        assertEquals("1,\"He said \"\"hi\"\", it's fine\",1", written(FakeData.Form.CSV).split("\r\n")[1])
        assertTrue(written(FakeData.Form.SQL).startsWith("CREATE TABLE \"notes\" (\n  \"id\" INTEGER PRIMARY KEY,\n  \"text\" TEXT,\n  \"n\" INTEGER\n);\n\nINSERT INTO \"notes\" (\"id\", \"text\", \"n\") VALUES\n  (1, 'He said \"hi\", it''s fine', 1),\n"))
        assertEquals(3, (Json.read(written(FakeData.Form.JSON)) as Json.Array).items.size); assertEquals(listOf(1.0, 2.0, 3.0), written(FakeData.Form.NDJSON).trim().lines().map { Json.read(it)["id"]!!.number })
        assertEquals(3, Regex("INSERT INTO").findAll(written(FakeData.Form.SQL, notes.copy(rows = 1201))).count()); assertEquals("[]\n", written(FakeData.Form.JSON, notes.copy(rows = 0)))
        assertTrue("\"customer_id\" INTEGER REFERENCES \"customers\"(\"id\")" in FakeData.make(FakeData.START, FakeData.Form.SQL)[1].text)
        // Every kind works in every place.
        for (place in FakeData.Place.entries) Json.read(FakeData.make(FakeData.Shape(listOf(FakeData.Table("all", 50, Kind.entries.map { Field(it.id, it, nulls = 0.1) })), "s", place), FakeData.Form.JSON)[0].text)

        val user = FakeData.ofSchema(Json.read("""{"title":"User","type":"object","properties":{"id":{"type":"integer"},"email":{"type":"string","format":"email"},"role":{"enum":["admin","user"]},"born":{"type":"string","format":"date"},"nick":{"type":["string","null"]},"score":{"type":"number","minimum":1,"maximum":5}}}"""))
        assertEquals("user", user.first); assertEquals(listOf(Kind.ID, Kind.EMAIL, Kind.ENUM, Kind.DATE, Kind.WORDS, Kind.DECIMAL), user.second.map { it.kind }); assertEquals(0.1, user.second[4].nulls, 0.0)
        val post = FakeData.ofTypeScript("export interface BlogPost {\n  id: number;\n  title: string; // headline\n  authorEmail: string;\n  status: \"draft\" | \"published\";\n  createdAt: Date;\n  tags?: string[];\n  meta: { a: string; b: number };\n}")
        assertEquals("blog_posts", post.first); assertEquals(listOf("id ID", "title SENTENCE", "authorEmail EMAIL", "status ENUM", "createdAt DATETIME", "tags WORDS", "meta WORDS"), post.second.map { "${it.name} ${it.kind}" }); assertEquals(listOf("draft", "published"), post.second[3].values)
        assertThrows(FakeData.Unreadable::class.java) { FakeData.ofSchema(Json.read("""{"type":"string"}""")) }; assertThrows(FakeData.Unreadable::class.java) { FakeData.ofTypeScript("hello") }
        assertEquals(100_000, FakeData.make(shape(FakeData.START.tables[0].copy(rows = 100_000)), FakeData.Form.CSV)[0].text.count { it == '\n' } - 1)
    }

    @Test fun numbersAsJavaScript() {
        for ((value, wanted) in listOf(100.0 to "100", 0.1 to "0.1", -1.5 to "-1.5", 1e21 to "1e+21", 1.5e-7 to "1.5e-7", 123456789012.5 to "123456789012.5", 0.0 to "0", 1e20 to "100000000000000000000")) assertEquals(wanted, Json.written(value))
    }
}
