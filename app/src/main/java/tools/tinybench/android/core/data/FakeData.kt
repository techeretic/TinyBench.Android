package tools.tinybench.android.core.data

import java.text.Normalizer
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** Rows of made-up data. The same seed gives the same rows, here and on the website: the lists, their order and the sums are the website's. */
object FakeData {
    const val MOST_ROWS = 100_000

    /** sfc32, started from a text with cyrb128. */
    class Chance(seed: String) {
        private var a: Int; private var b: Int; private var c: Int; private var d: Int

        init {
            var h1 = 1779033703; var h2 = -1150833019; var h3 = 1013904242; var h4 = -1521486534
            for (sign in seed) {
                val k = sign.code
                h1 = h2 xor ((h1 xor k) * 597399067); h2 = h3 xor ((h2 xor k) * M2)
                h3 = h4 xor ((h3 xor k) * 951274213); h4 = h1 xor ((h4 xor k) * M4)
            }
            h1 = (h3 xor (h1 ushr 18)) * 597399067; h2 = (h4 xor (h2 ushr 22)) * M2
            h3 = (h1 xor (h3 ushr 17)) * 951274213; h4 = (h2 xor (h4 ushr 19)) * M4
            a = h1 xor h2 xor h3 xor h4; b = h2 xor h1; c = h3 xor h1; d = h4 xor h1
            repeat(12) { next() }
        }

        fun next(): Double {
            var t = a + b
            a = b xor (b ushr 9); b = c + (c shl 3); c = (c shl 21) or (c ushr 11)
            d++; t += d; c += t
            return (t.toLong() and 0xFFFFFFFFL) / 4294967296.0
        }
        fun whole(from: Double, to: Double): Long = (from + floor(next() * (to - from + 1))).toLong()
        fun whole(from: Int, to: Int): Int = from + floor(next() * (to - from + 1)).toInt()
        fun <T> one(of: List<T>): T = of[floor(next() * of.size).toInt()]

        private companion object { val M2 = 2869860233L.toInt(); val M4 = 2716044179L.toInt() }
    }

    /** In [post] and [phone], # is a digit and A a letter. */
    enum class Place(val id: String, val title: String, val country: String, val post: String, val phone: String, val address: String, sites: String, first: String, last: String, cities: String, streets: String) {
        EN_US(
            "en-US", "English (US)", "United States", "#####", "(###) 555-####", "{n} {s}", "example.com,example.org,example.net",
            "James,Mary,Robert,Patricia,John,Jennifer,Michael,Linda,David,Elizabeth,William,Barbara,Richard,Susan,Joseph,Jessica,Thomas,Sarah,Carlos,Karen,Daniel,Lisa,Matthew,Nancy,Anthony,Betty,Mark,Sandra,Andre,Ashley,Kevin,Emily,Brian,Michelle,Jamal,Amanda,Ryan,Melissa,Wei,Stephanie",
            "Smith,Johnson,Williams,Brown,Jones,Garcia,Miller,Davis,Rodriguez,Martinez,Hernandez,Lopez,Gonzalez,Wilson,Anderson,Thomas,Taylor,Moore,Jackson,Martin,Lee,Perez,Thompson,White,Harris,Sanchez,Clark,Ramirez,Lewis,Robinson,Walker,Young,Allen,King,Wright,Scott,Nguyen,Hill,Flores,Green",
            "Springfield,Riverside,Franklin,Greenville,Bristol,Clinton,Fairview,Salem,Madison,Georgetown,Arlington,Ashland,Dover,Oxford,Jackson,Burlington,Manchester,Milton,Newport,Auburn",
            "Main St,Oak Ave,Maple Dr,Cedar Ln,Pine St,Elm St,Washington Ave,Lake Rd,Hill St,Park Ave,Sunset Blvd,River Rd,Church St,Highland Ave,Mill Rd",
        ),
        EN_GB(
            "en-GB", "English (UK)", "United Kingdom", "AA# #AA", "07700 900###", "{n} {s}", "example.co.uk,example.com,example.org",
            "Oliver,Amelia,George,Isla,Harry,Ava,Jack,Mia,Noah,Ivy,Leo,Lily,Arthur,Grace,Muhammad,Freya,Oscar,Emily,Charlie,Florence,Thomas,Sophie,Alfie,Evie,Henry,Poppy,Archie,Rosie,Theo,Ella",
            "Smith,Jones,Taylor,Brown,Williams,Wilson,Johnson,Davies,Patel,Robinson,Wright,Thompson,Evans,Walker,White,Roberts,Green,Hall,Wood,Jackson,Clarke,Khan,Hughes,Edwards,Turner,Hill,Moore,Cooper,Ward,Morris",
            "Ashford,Bradford,Chester,Derby,Exeter,Harrogate,Ipswich,Kendal,Lincoln,Norwich,Preston,Reading,Salisbury,Truro,Wakefield,York,Bath,Durham,Carlisle,Hereford",
            "High Street,Station Road,Church Lane,Victoria Road,Green Lane,Manor Road,Park Road,Queens Road,The Crescent,Mill Lane,Kings Road,New Road,School Lane,The Avenue,London Road",
        ),
        EN_IN(
            "en-IN", "English (India)", "India", "4#####", "+91 98### #####", "{n}, {s}", "example.in,example.com,example.org",
            "Aarav,Ananya,Vivaan,Diya,Aditya,Saanvi,Arjun,Aadhya,Reyansh,Isha,Sai,Kavya,Krishna,Meera,Ishaan,Priya,Rohan,Neha,Kabir,Pooja,Rahul,Sneha,Vikram,Anjali,Arnav,Riya,Siddharth,Tara,Dev,Nisha",
            "Sharma,Verma,Patel,Gupta,Singh,Kumar,Reddy,Iyer,Nair,Shetty,Joshi,Desai,Mehta,Rao,Pillai,Menon,Chopra,Banerjee,Das,Kulkarni,Bose,Malhotra,Shah,Agarwal,Mishra,Pandey,Chatterjee,Naidu,Kapoor,Fernandes",
            "Pune,Nagpur,Indore,Jaipur,Lucknow,Kochi,Mysuru,Surat,Bhopal,Coimbatore,Vadodara,Nashik,Mangaluru,Chandigarh,Dehradun,Goa,Ranchi,Patna,Agra,Udaipur",
            "MG Road,Station Road,Nehru Nagar,Gandhi Marg,Lake View Road,Temple Street,Park Street,Hill Road,Ring Road,Market Road,Church Street,College Road,Main Road,Link Road,Palace Road",
        ),
        DE_DE(
            "de-DE", "Deutsch", "Deutschland", "#####", "+49 30 #######", "{s} {n}", "example.de,example.com,example.org",
            "Lukas,Mia,Leon,Emma,Finn,Hannah,Jonas,Sophia,Paul,Lea,Felix,Marie,Elias,Lena,Noah,Anna,Ben,Laura,Max,Lina,Moritz,Clara,Tim,Johanna,Jan,Sarah,Emil,Ida,Anton,Greta",
            "Müller,Schmidt,Schneider,Fischer,Weber,Meyer,Wagner,Becker,Schulz,Hoffmann,Schäfer,Koch,Bauer,Richter,Klein,Wolf,Schröder,Neumann,Schwarz,Zimmermann,Braun,Krüger,Hofmann,Hartmann,Lange,Schmitt,Werner,Krause,Meier,Lehmann",
            "Lindenberg,Neustadt,Bergheim,Waldkirch,Rosenheim,Bad Homburg,Freiberg,Weiden,Landshut,Herford,Göttingen,Bamberg,Konstanz,Lüneburg,Marburg,Passau,Ulm,Fulda,Jena,Celle",
            "Hauptstraße,Schulstraße,Gartenstraße,Bahnhofstraße,Dorfstraße,Bergstraße,Lindenstraße,Kirchstraße,Waldstraße,Ringstraße,Mühlenweg,Am Markt,Rosenweg,Birkenweg,Feldstraße",
        ),
        FR_FR(
            "fr-FR", "Français", "France", "#####", "+33 1 ## ## ## ##", "{n} {s}", "example.fr,example.com,example.org",
            "Gabriel,Louise,Raphaël,Ambre,Léo,Jade,Louis,Alice,Arthur,Emma,Jules,Rose,Adam,Anna,Maël,Mia,Lucas,Léna,Hugo,Chloé,Noé,Inès,Paul,Juliette,Nathan,Manon,Tom,Camille,Théo,Zoé",
            "Martin,Bernard,Thomas,Petit,Robert,Richard,Durand,Dubois,Moreau,Laurent,Simon,Michel,Lefebvre,Leroy,Roux,David,Bertrand,Morel,Fournier,Girard,Bonnet,Dupont,Lambert,Fontaine,Rousseau,Vincent,Muller,Lefèvre,Faure,André",
            "Saint-Martin,Villeneuve,Montreuil,Beaumont,Annecy,Colmar,Dijon,Nîmes,Rennes,Tours,Angers,Brest,Limoges,Nancy,Pau,Poitiers,Reims,Vannes,Arles,Chartres",
            "rue de la Paix,rue Victor Hugo,avenue Jean Jaurès,rue du Moulin,place de l’Église,rue de la Gare,chemin des Vignes,rue Pasteur,boulevard Gambetta,rue des Écoles,allée des Tilleuls,rue du Château,rue de Paris,impasse des Lilas,rue Nationale",
        ),
        ES_ES(
            "es-ES", "Español", "España", "28###", "+34 91 ### ## ##", "{s}, {n}", "example.es,example.com,example.org",
            "Hugo,Lucía,Martín,Sofía,Mateo,Martina,Leo,María,Pablo,Julia,Daniel,Paula,Alejandro,Valeria,Manuel,Emma,Álvaro,Daniela,Adrián,Carla,Diego,Alba,Mario,Noa,Javier,Sara,Lucas,Carmen,Marcos,Elena",
            "García,Rodríguez,González,Fernández,López,Martínez,Sánchez,Pérez,Gómez,Martín,Jiménez,Ruiz,Hernández,Díaz,Moreno,Muñoz,Álvarez,Romero,Alonso,Gutiérrez,Navarro,Torres,Domínguez,Vázquez,Ramos,Gil,Ramírez,Serrano,Blanco,Molina",
            "Villanueva,San Martín,Santa Cruz,Alcalá,Toledo,Segovia,Cáceres,Logroño,Huesca,Cuenca,Teruel,Soria,Zamora,Lugo,Ourense,Jaén,Almería,Burgos,León,Ávila",
            "Calle Mayor,Calle Real,Avenida de la Constitución,Calle del Sol,Plaza de España,Calle de la Iglesia,Calle Nueva,Paseo del Prado,Calle Ancha,Calle del Carmen,Avenida de América,Calle San Juan,Calle Luna,Ronda Norte,Calle Alta",
        );

        val sites = sites.split(','); val first = first.split(','); val last = last.split(','); val cities = cities.split(','); val streets = streets.split(',')
    }

    private val LOREM = ("lorem ipsum dolor sit amet consectetur adipiscing elit sed do eiusmod tempor incididunt ut labore et dolore magna aliqua enim ad minim veniam quis nostrud exercitation ullamco laboris nisi aliquip ex ea commodo consequat duis " +
        "aute irure in reprehenderit voluptate velit esse cillum fugiat nulla pariatur excepteur sint occaecat cupidatat non proident sunt culpa qui officia deserunt mollit anim id est laborum").split(' ')
    private val COMPANY_FIRST = "Northwind,Bluefield,Acme,Brightline,Silverleaf,Redwood,Summit,Harbor,Pioneer,Evergreen,Lumen,Granite,Cobalt,Juniper,Orbit".split(',')
    private val COMPANY_LAST = "Labs,Systems,Works,Group,Studio,Trading,Logistics,Analytics,Partners,Foods,Health,Energy,Software,Media,Supply".split(',')
    private val PRODUCTS = "Chair,Lamp,Notebook,Backpack,Headphones,Mug,Keyboard,Bottle,Jacket,Desk,Monitor,Speaker,Wallet,Watch,Blender".split(',')
    private val PRODUCT_KINDS = "Classic,Compact,Deluxe,Ergonomic,Rustic,Sleek,Smart,Vintage,Wireless,Portable".split(',')

    enum class Kind(val id: String, val sql: String = "TEXT") {
        ID("id", "INTEGER PRIMARY KEY"), UUID("uuid"), FIRST_NAME("firstName"), LAST_NAME("lastName"), FULL_NAME("fullName"), EMAIL("email"), USERNAME("username"), PHONE("phone"), ADDRESS("address"), CITY("city"), POSTCODE("postcode"),
        COUNTRY("country"), COMPANY("company"), PRODUCT("product"), URL("url"), IPV4("ipv4"), COLOR("color"), INTEGER("integer", "INTEGER"), DECIMAL("decimal", "NUMERIC"), BOOLEAN("boolean", "BOOLEAN"), DATE("date", "DATE"),
        DATETIME("datetime", "TIMESTAMP"), ENUM("enum"), WORDS("words"), SENTENCE("sentence"), PARAGRAPH("paragraph"), CONSTANT("constant"), REF("ref"),
    }

    /** [nulls] is the share of rows without a value. [ref] is "table.field". */
    data class Field(
        val name: String, val kind: Kind, val min: Double? = null, val max: Double? = null, val decimals: Int? = null, val from: String? = null, val to: String? = null,
        val values: List<String> = emptyList(), val value: String = "", val chance: Double = 0.5, val nulls: Double = 0.0, val ref: String = "",
    )
    data class Table(val name: String, val rows: Int, val fields: List<Field>)
    data class Shape(val tables: List<Table>, val seed: String, val place: Place)

    /** The tables of [name] and others need each other. */
    class Loop(val name: String) : Exception("loop at $name")

    private fun filled(chance: Chance, pattern: String) = buildString { for (sign in pattern) append(when (sign) { '#' -> '0' + chance.whole(0, 9); 'A' -> 'A' + chance.whole(0, 25); else -> sign }) }
    private fun short(name: String) = Normalizer.normalize(name, Normalizer.Form.NFD).lowercase().filter { it in 'a'..'z' || it in '0'..'9' }
    private fun sentence(chance: Chance): String { val words = List(chance.whole(6, 14)) { chance.one(LOREM) }; return words.joinToString(" ", postfix = ".").replaceFirstChar { it.uppercase() } }
    private const val DAY = 86_400_000L
    private val NOW = LocalDate.of(2026, 1, 1).toEpochDay() * DAY
    private fun time(day: String?, other: Long) = try { if (day.isNullOrEmpty()) other else LocalDate.parse(day).toEpochDay() * DAY } catch (_: java.time.DateTimeException) { other }

    /** Name and address of one row belong together. */
    private class Person(val first: String, val last: String)

    /** Gives a text, a Long, a Double, a Boolean or null. */
    private fun maker(field: Field, place: Place, known: Map<String, List<Any?>>): (Chance, Int, () -> Person) -> Any? {
        val low = field.min ?: 0.0; val high = field.max ?: 1000.0
        return when (field.kind) {
            Kind.ID -> { _, row, _ -> (field.min ?: 1.0).toLong() + row }
            Kind.UUID -> { chance, _, _ ->
                val signs = CharArray(32) { "0123456789abcdef"[chance.whole(0, 15)] }
                signs[12] = '4'; signs[16] = "89ab"[chance.whole(0, 3)]
                String(signs).let { "${it.take(8)}-${it.substring(8, 12)}-${it.substring(12, 16)}-${it.substring(16, 20)}-${it.drop(20)}" }
            }
            Kind.FIRST_NAME -> { _, _, person -> person().first }
            Kind.LAST_NAME -> { _, _, person -> person().last }
            Kind.FULL_NAME -> { _, _, person -> "${person().first} ${person().last}" }
            Kind.EMAIL -> { chance, row, person -> "${short(person().first)}.${short(person().last)}${if (row % 7 == 0) chance.whole(1, 99) else ""}@${chance.one(place.sites)}" }
            Kind.USERNAME -> { chance, _, person -> "${short(person().first)}${short(person().last).take(1)}${chance.whole(1, 999)}" }
            Kind.PHONE -> { chance, _, _ -> filled(chance, place.phone) }
            Kind.ADDRESS -> { chance, _, _ -> val number = chance.whole(1, 250); place.address.replace("{n}", "$number").replace("{s}", chance.one(place.streets)) }
            Kind.CITY -> { chance, _, _ -> chance.one(place.cities) }
            Kind.POSTCODE -> { chance, _, _ -> filled(chance, place.post) }
            Kind.COUNTRY -> { _, _, _ -> place.country }
            Kind.COMPANY -> { chance, _, _ -> "${chance.one(COMPANY_FIRST)} ${chance.one(COMPANY_LAST)}" }
            Kind.PRODUCT -> { chance, _, _ -> "${chance.one(PRODUCT_KINDS)} ${chance.one(PRODUCTS)}" }
            Kind.URL -> { chance, _, _ -> "https://${chance.one(place.sites)}/${chance.one(LOREM)}/${chance.whole(1, 9999)}" }
            Kind.IPV4 -> { chance, _, _ -> "${chance.whole(1, 223)}.${chance.whole(0, 255)}.${chance.whole(0, 255)}.${chance.whole(1, 254)}" }
            Kind.COLOR -> { chance, _, _ -> "#" + chance.whole(0, 0xFFFFFF).toString(16).padStart(6, '0') }
            Kind.INTEGER -> { chance, _, _ -> chance.whole(ceil(min(low, high)), floor(max(low, high))) }
            Kind.DECIMAL -> { val size = Math.pow(10.0, (field.decimals ?: 2).toDouble()); { chance, _, _ -> floor((low + chance.next() * (high - low)) * size + 0.5) / size } }
            Kind.BOOLEAN -> { chance, _, _ -> chance.next() < field.chance }
            Kind.DATE, Kind.DATETIME -> {
                val a = time(field.from, NOW - 3 * 365 * DAY); val b = time(field.to, NOW); val isDay = field.kind == Kind.DATE
                { chance, _, _ -> val at = Instant.ofEpochMilli((min(a, b) + chance.next() * abs(b - a)).toLong()).atOffset(ZoneOffset.UTC); if (isDay) "${at.toLocalDate()}" else at.toLocalDate().toString() + "T%02d:%02d:%02dZ".format(java.util.Locale.ROOT, at.hour, at.minute, at.second) }
            }
            Kind.ENUM -> { val values = field.values.filter { it.isNotEmpty() }; { chance, _, _ -> if (values.isEmpty()) null else chance.one(values) } }
            Kind.WORDS -> { chance, _, _ -> List(chance.whole((field.min ?: 2.0).toInt(), (field.max ?: 5.0).toInt()).coerceIn(0, 200)) { chance.one(LOREM) }.joinToString(" ") }
            Kind.SENTENCE -> { chance, _, _ -> sentence(chance) }
            Kind.PARAGRAPH -> { chance, _, _ -> List(chance.whole(3, 6)) { sentence(chance) }.joinToString(" ") }
            Kind.CONSTANT -> { _, _, _ -> field.value }
            Kind.REF -> { val pool = known[field.ref].orEmpty(); { chance, _, _ -> if (pool.isEmpty()) null else chance.one(pool) } }
        }
    }

    /** Every table after those that it refers to. */
    fun order(tables: List<Table>): List<Table> {
        val byName = tables.associateBy { it.name }
        val made = mutableListOf<Table>(); val busy = HashSet<String>()
        fun visit(table: Table) {
            if (made.any { it.name == table.name }) return
            if (!busy.add(table.name)) throw Loop(table.name)
            for (field in table.fields) if (field.kind == Kind.REF) byName[field.ref.substringBefore('.')]?.let { if (it !== table) visit(it) }
            busy -= table.name; made += table
        }
        tables.forEach(::visit)
        return made
    }

    enum class Form(val ending: String) { JSON("json"), CSV("csv"), NDJSON("ndjson"), SQL("sql") }
    class Made(val name: String, val count: Int, val text: String, val names: List<String>, val first: List<List<Any?>>)

    /** Each table has its own chances, so changing one doesn't change the others. Only what others refer to is kept, as there can be many rows. */
    fun make(shape: Shape, form: Form, hasTables: Boolean = true, goOn: () -> Unit = {}): List<Made> {
        val known = HashMap<String, List<Any?>>()
        val wanted = shape.tables.flatMap { it.fields }.filter { it.kind == Kind.REF }.map { it.ref }.toSet()
        val made = order(shape.tables).map { table ->
            val chance = Chance("${shape.seed}\u0000${table.name}")
            val makers = table.fields.map { maker(it, shape.place, known) }
            val kept = table.fields.map { if ("${table.name}.${it.name}" in wanted) ArrayList<Any?>() else null }
            val count = table.rows.coerceIn(0, MOST_ROWS)
            val writer = Writer(table, form, if (hasTables) shape.tables else null, count)
            val first = mutableListOf<List<Any?>>()
            for (index in 0 until count) {
                if (index % 500 == 0) goOn()
                var person: Person? = null
                val who = { person ?: Person(chance.one(shape.place.first), chance.one(shape.place.last)).also { person = it } }
                val row = List(makers.size) { at ->
                    val field = table.fields[at]
                    val value = makers[at](chance, index, who)
                    if (field.nulls > 0 && field.kind != Kind.ID && chance.next() < field.nulls) null else value
                }
                row.forEachIndexed { at, value -> kept[at]?.add(value) }
                if (index < 20) first += row
                writer.add(row, index)
            }
            table.fields.forEachIndexed { at, field -> kept[at]?.let { known["${table.name}.${field.name}"] = it } }
            Made(table.name, count, writer.end(), table.fields.map { it.name }, first)
        }
        return shape.tables.map { table -> made.first { it.name == table.name } }
    }

    fun words(value: Any?): String = when (value) { null -> "null"; is Double -> Json.written(value); else -> "$value" }

    private class Writer(private val table: Table, private val form: Form, tables: List<Table>?, private val count: Int) {
        private val to = StringBuilder()
        private val names = table.fields.map { it.name }
        private val start = "INSERT INTO ${name(table.name)} (${names.joinToString(", ", transform = ::name)}) VALUES\n"

        init {
            if (form == Form.JSON) to.append(if (count == 0) "[]\n" else "[\n")
            if (form == Form.CSV) to.append(names.joinToString(",") { cell(it) }).append("\r\n")
            if (form == Form.SQL && tables != null) {
                to.append("CREATE TABLE ${name(table.name)} (\n")
                to.append(table.fields.joinToString(",\n") { field ->
                    val target = field.ref.split('.', limit = 2).takeIf { field.kind == Kind.REF && it.size == 2 }
                    val other = target?.let { (own, column) -> tables.find { it.name == own }?.fields?.find { it.name == column } }
                    "  ${name(field.name)} " + (if (field.kind == Kind.REF) other?.kind?.sql?.removeSuffix(" PRIMARY KEY") ?: "TEXT" else field.kind.sql) + if (target != null) " REFERENCES ${name(target[0])}(${name(target[1])})" else ""
                }).append("\n);\n")
                if (count > 0) to.append('\n')
            }
        }

        private fun name(text: String) = "\"${text.replace("\"", "\"\"")}\""
        private fun cell(value: Any?) = if (value == null) "" else words(value).let { if (it.any { sign -> sign == '"' || sign == ',' || sign == '\n' || sign == '\r' } || (it.isNotEmpty() && (it.first().isWhitespace() || it.last().isWhitespace()))) name(it) else it }

        fun add(row: List<Any?>, index: Int) {
            when (form) {
                Form.JSON, Form.NDJSON -> {
                    if (form == Form.JSON) to.append("  ")
                    // Of two fields with one name, JSON keeps the last.
                    val members = LinkedHashMap<String, Any?>()
                    names.forEachIndexed { at, name -> members[name] = row[at] }
                    members.entries.joinTo(to, ",", "{", "}") { (name, value) -> Json.quote(name) + ":" + if (value is String) Json.quote(value) else words(value) }
                    to.append(if (form == Form.JSON && index < count - 1) ",\n" else "\n")
                }
                Form.CSV -> row.joinTo(to, ",", postfix = "\r\n") { cell(it) }
                Form.SQL -> {
                    if (index % 500 == 0) { if (index > 0) to.append('\n'); to.append(start) }
                    row.joinTo(to, ", ", "  (", ")") { value -> when (value) { null -> "NULL"; is Boolean -> if (value) "TRUE" else "FALSE"; is String -> "'${value.replace("'", "''")}'"; else -> words(value) } }
                    to.append(if (index % 500 == 499 || index == count - 1) ";\n" else ",\n")
                }
            }
        }
        fun end(): String { if (form == Form.JSON && count > 0) to.append("]\n"); return to.toString() }
    }

    // Tables from a schema or a type

    enum class NoTable { NO_PROPERTIES, NO_TYPE, NO_FIELDS }
    class Unreadable(val kind: NoTable) : Exception("$kind")

    /** What a field with this name is likely to be. */
    fun kindOf(name: String): Kind? {
        val plain = name.lowercase().replace(Regex("[_\\s-]"), "")
        fun has(pattern: String) = Regex(pattern).containsMatchIn(plain)
        return when {
            plain == "id" -> Kind.ID
            has("uuid|guid") -> Kind.UUID
            has("^(first|given)name$|^firstname") -> Kind.FIRST_NAME
            has("^(last|family|sur)name$") -> Kind.LAST_NAME
            has("^(full)?name$|displayname|customername|username$") -> if ("user" in plain) Kind.USERNAME else Kind.FULL_NAME
            has("email|mail$") -> Kind.EMAIL
            has("phone|mobile|tel$") -> Kind.PHONE
            has("street|address") && !has("^ip(v4)?address$") -> Kind.ADDRESS
            has("city|town") -> Kind.CITY
            has("zip|postcode|postalcode") -> Kind.POSTCODE
            has("country") -> Kind.COUNTRY
            has("company|organi[sz]ation|employer") -> Kind.COMPANY
            has("product|item$") -> Kind.PRODUCT
            has("url|website|link|homepage") -> Kind.URL
            has("^ip(v4)?(address)?$") -> Kind.IPV4
            has("colou?r") -> Kind.COLOR
            has("description|bio|about|body|content|notes?$|comment") -> Kind.PARAGRAPH
            has("title|summary|subject") -> Kind.SENTENCE
            has("(created|updated|deleted|modified)(at|on)?$|timestamp|datetime") -> Kind.DATETIME
            has("date|birthday|dob|day$") -> Kind.DATE
            else -> null
        }
    }

    fun ofSchema(schema: Json): Pair<String, List<Field>> {
        val own = if (schema["type"]?.text == "array" && schema["items"] is Json.Object) schema["items"]!! else schema
        val properties = (own["properties"] as? Json.Object)?.members ?: throw Unreadable(NoTable.NO_PROPERTIES)
        val fields = properties.map { (name, about) ->
            val types = (about["type"] as? Json.Array)?.items?.mapNotNull { it.text } ?: listOfNotNull(about["type"]?.text)
            val nulls = if (types.size > 1 && "null" in types) 0.1 else 0.0
            val type = types.firstOrNull { it != "null" }
            fun words(value: Json) = value.text ?: value.write()
            val values = (about["enum"] as? Json.Array)?.items?.filter { it !is Json.Null }?.map(::words)
            val constant = about["const"]
            val format = mapOf("email" to Kind.EMAIL, "uuid" to Kind.UUID, "date" to Kind.DATE, "date-time" to Kind.DATETIME, "uri" to Kind.URL, "url" to Kind.URL, "ipv4" to Kind.IPV4, "hostname" to Kind.URL)[about["format"]?.text]
            val low = about["minimum"]?.number ?: 0.0; val high = about["maximum"]?.number ?: 1000.0
            when {
                values != null -> Field(name, Kind.ENUM, values = values, nulls = nulls)
                constant != null -> Field(name, Kind.CONSTANT, value = words(constant), nulls = nulls)
                type == "integer" -> if (name.equals("id", true)) Field(name, Kind.ID, min = about["minimum"]?.number) else Field(name, Kind.INTEGER, low, high, nulls = nulls)
                type == "number" -> Field(name, Kind.DECIMAL, low, high, 2, nulls = nulls)
                type == "boolean" -> Field(name, Kind.BOOLEAN, nulls = nulls)
                else -> plain(name, format ?: kindOf(name), nulls)
            }
        }
        return ((own["title"]?.text ?: "rows").replace(Regex("\\W+"), "_").lowercase().ifEmpty { "rows" }) to fields
    }
    private fun plain(name: String, kind: Kind?, nulls: Double) = if (kind == null) Field(name, Kind.WORDS, 2.0, 4.0, nulls = nulls) else Field(name, kind, nulls = nulls)

    /** Reads one interface or type: `interface User { id: number; role: "admin" | "user" }` */
    fun ofTypeScript(text: String): Pair<String, List<Field>> {
        val title = Regex("(?:interface|type)\\s+([A-Za-z_$][\\w$]*)").find(text)?.groupValues?.get(1)
        val open = text.indexOf('{'); val close = text.lastIndexOf('}')
        if (title == null || open < 0 || close <= open || text.substring(open + 1, close).isBlank()) throw Unreadable(NoTable.NO_TYPE)
        val body = text.substring(open + 1, close).replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "").replace(Regex("(?<!:)//.*"), "")
        val lines = mutableListOf<String>(); val line = StringBuilder(); var depth = 0
        for (sign in body) {
            if (sign in "{<([") depth++ else if (sign in "}>)]") depth--
            if (sign in ";\n," && depth == 0) { lines += "$line"; line.clear() } else line.append(sign)
        }
        lines += "$line"
        val fields = lines.mapNotNull { one ->
            val (name, mark, type) = Regex("(?:readonly\\s+)?[\"']?([A-Za-z_$][\\w$-]*)[\"']?(\\?)?\\s*:\\s*(.+)", RegexOption.DOT_MATCHES_ALL).matchEntire(one.trim())?.destructured ?: return@mapNotNull null
            val parts = type.split('|').map { it.trim() }.filter { it.isNotEmpty() }
            val real = parts.filter { it != "null" && it != "undefined" }
            val nulls = if (mark.isNotEmpty() || real.size < parts.size) 0.1 else 0.0
            val words = real.map { Regex("(['\"`])(.*)\\1", RegexOption.DOT_MATCHES_ALL).matchEntire(it)?.groupValues?.get(2) }
            when {
                real.isNotEmpty() && null !in words -> Field(name, Kind.ENUM, values = words.filterNotNull(), nulls = nulls)
                real.firstOrNull() in listOf("number", "bigint") -> if (kindOf(name) == Kind.ID) Field(name, Kind.ID) else Field(name, Kind.INTEGER, 0.0, 1000.0, nulls = nulls)
                real.firstOrNull() == "boolean" -> Field(name, Kind.BOOLEAN, nulls = nulls)
                real.firstOrNull() == "Date" -> Field(name, if (kindOf(name) == Kind.DATE) Kind.DATE else Kind.DATETIME, nulls = nulls)
                else -> plain(name, kindOf(name), nulls)
            }
        }
        if (fields.isEmpty()) throw Unreadable(NoTable.NO_FIELDS)
        return title.replace(Regex("([a-z])([A-Z])"), "$1_$2").lowercase() + "s" to fields
    }

    val START = Shape(
        listOf(
            Table("customers", 100, listOf(
                Field("id", Kind.ID), Field("name", Kind.FULL_NAME), Field("email", Kind.EMAIL), Field("city", Kind.CITY), Field("signed_up", Kind.DATE, from = "2023-01-01", to = "2025-12-31"), Field("plan", Kind.ENUM, values = listOf("free", "pro", "team")),
            )),
            Table("orders", 300, listOf(
                Field("id", Kind.ID), Field("customer_id", Kind.REF, ref = "customers.id"), Field("product", Kind.PRODUCT), Field("total", Kind.DECIMAL, 5.0, 500.0, 2), Field("paid", Kind.BOOLEAN, chance = 0.9),
            )),
        ),
        "tinybench", Place.EN_US,
    )
}
