package tools.tinybench.android.desk

import android.content.res.Resources
import android.icu.text.ListFormatter
import android.icu.text.RelativeDateTimeFormatter
import android.icu.text.RelativeDateTimeFormatter.RelativeDateTimeUnit
import androidx.compose.ui.text.input.KeyboardType
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalTime
import java.time.Month
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import tools.tinybench.android.R
import tools.tinybench.android.core.ZoneTimes
import tools.tinybench.android.core.data.Cron
import tools.tinybench.android.core.data.FileMode
import tools.tinybench.android.core.data.LineChanges
import tools.tinybench.android.core.data.Moment
import tools.tinybench.android.core.data.Radix
import tools.tinybench.android.core.data.Subnet
import tools.tinybench.android.core.data.TextCodes
import tools.tinybench.android.core.data.Token
import tools.tinybench.android.core.data.Uuids
import tools.tinybench.android.core.pattern.Pattern
import tools.tinybench.android.core.pattern.PatternProblem
import tools.tinybench.android.core.pattern.Replacement
import tools.tinybench.android.core.text.FindReplace
import tools.tinybench.android.ui.ChangesView
import tools.tinybench.android.ui.MatchesView
import tools.tinybench.android.ui.ModeGrid
import tools.tinybench.android.ui.Presets

internal fun trouble(text: String) = Made(listOf(Block.Trouble(text)))

/** Something to see what the tool does, while there is no text. */
internal fun sample(answers: Answers, words: Field<String>, text: String, also: (Answers) -> Answers = { it }) =
    Act("sample", R.string.try_sample, R.drawable.ic_text) { also(it.with(words, text)) }.takeIf { answers[words].isEmpty() }

/** From a text to its code, or the other way around. */
private fun direction() = Choice("direction", R.string.direction, listOf(false, true), false) { getString(if (it) R.string.decode else R.string.encode) }

/** The result in place of the text is the text of the other direction. */
private fun turned(answers: Answers, direction: Field<Boolean>) = answers.with(direction, !answers[direction])

private fun coded(work: Work, given: String, text: String, after: List<Block> = emptyList()) =
    long(work, given, text, if (given.isEmpty()) "" else work.say.count(R.plurals.characters_count, text.codePointCount(0, text.length)), R.string.nothing_left_options, "converted")
        .let { made -> made.copy(blocks = made.blocks.map { (it as? Block.Long)?.copy(isCode = true) ?: it } + after) }

object Base64Tool : Desk() {
    override val words = Words(isCode = true)
    private val isBack = direction()
    private val forUrl = Switch("url-safe", R.string.url_safe)

    override val suitsAnyText get() = true
    override fun parts(answers: Answers) = listOfNotNull(sample(answers, words, "Hello, world! 👋"), isBack, forUrl.takeIf { !answers[isBack] })
    override fun afterReplacing(answers: Answers) = turned(answers, isBack)
    override fun make(answers: Answers, work: Work): Made {
        val given = answers[words]
        return coded(work, given, try {
            if (answers[isBack]) TextCodes.ofBase64(given) else TextCodes.toBase64(given, answers[forUrl])
        } catch (_: TextCodes.NotCode) {
            return trouble(work.say.getString(R.string.not_base64))
        } catch (_: TextCodes.NotText) {
            return trouble(work.say.getString(R.string.base64_not_text))
        })
    }
}

object UrlEncoder : Desk() {
    override val words = Words(isCode = true)
    private val isBack = direction()
    private val isWhole = Switch("whole", R.string.whole_url)

    override fun parts(answers: Answers) = listOfNotNull(sample(answers, words, "https://example.com/café?q=fish and chips&page=2#menu"), isBack, isWhole.takeIf { !answers[isBack] })
    override fun afterReplacing(answers: Answers) = turned(answers, isBack)
    override fun make(answers: Answers, work: Work): Made {
        val say = work.say
        val given = answers[words]
        val parts = TextCodes.address(given)?.let { address ->
            val rows = listOf(R.string.url_protocol to address.scheme, R.string.url_host to address.host, R.string.url_path to address.path, R.string.url_hash to address.fragment)
                .filter { it.second.isNotEmpty() }.mapIndexed { index, (name, value) -> Block.Row(say.getString(name), value, "part-$index") }
            Block.Rows(say.getString(R.string.url_parts), rows + address.query.take(200).mapIndexed { index, (name, value) -> Block.Row("?$name", value, "query-$index") }, canCopy = true)
        }
        return coded(work, given, try {
            if (answers[isBack]) TextCodes.ofAddress(given) else TextCodes.toAddress(given, answers[isWhole])
        } catch (_: TextCodes.NotCode) {
            return Made(listOfNotNull(Block.Trouble(say.getString(R.string.not_url_code)), parts))
        }, listOfNotNull(parts))
    }
}

object EntityMaker : Desk() {
    override val words = Words(isCode = true)
    private val isBack = direction()
    private val scope = Choice("scope", R.string.entities_which, TextCodes.Scope.entries, TextCodes.Scope.NEEDED) {
        getString(when (it) { TextCodes.Scope.NEEDED -> R.string.entities_needed; TextCodes.Scope.NOT_ASCII -> R.string.entities_not_ascii; TextCodes.Scope.ALL_SIGNS -> R.string.entities_all })
    }
    private val usesNames = Switch("names", R.string.entities_names, true)

    override fun parts(answers: Answers) = listOfNotNull(sample(answers, words, "<p class=\"note\">Fish & chips — “£4.50” © 2026 😀</p>"), isBack) +
        if (answers[isBack]) emptyList() else listOf(scope, usesNames, Hint(R.string.about_entities))
    override fun afterReplacing(answers: Answers) = turned(answers, isBack)
    override fun make(answers: Answers, work: Work): Made {
        val given = answers[words]
        return coded(work, given, if (answers[isBack]) TextCodes.ofEntities(given) else TextCodes.toEntities(given, answers[scope], answers[usesNames]))
    }
}

/** "in 3 days", "2 hours ago" */
private fun ago(at: Instant, now: Instant, locale: Locale): String {
    val seconds = at.epochSecond - now.epochSecond
    val (unit, size) = when (abs(seconds)) {
        in 0..59 -> RelativeDateTimeUnit.SECOND to 1.0
        in 60..3599 -> RelativeDateTimeUnit.MINUTE to 60.0
        in 3600..86_399 -> RelativeDateTimeUnit.HOUR to 3600.0
        in 86_400..2_591_999 -> RelativeDateTimeUnit.DAY to 86_400.0
        in 2_592_000..31_535_999 -> RelativeDateTimeUnit.MONTH to 2_629_800.0
        else -> RelativeDateTimeUnit.YEAR to 31_557_600.0
    }
    return RelativeDateTimeFormatter.getInstance(locale).formatNumeric((seconds / size).roundToInt().toDouble(), unit)
}

private fun ZonedDateTime.inWords(locale: Locale): String = format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.FULL, FormatStyle.MEDIUM).withLocale(locale))

object TokenReader : Desk() {
    override val words = Words(label = R.string.jwt_token, hint = R.string.jwt_hint, isCode = true)
    private val secret = Line("secret", R.string.jwt_secret, isHidden = true)

    override val suitsAnyText get() = false
    override fun parts(answers: Answers) = listOfNotNull(sample(answers, words, Token.SAMPLE), secret, Hint { getString(R.string.jwt_sample_secret, Token.SAMPLE_SECRET) }.takeIf { answers[words] == Token.SAMPLE })
    override fun make(answers: Answers, work: Work): Made {
        val say = work.say
        if (answers[words].isBlank()) return Made()
        val token = try { Token.read(answers[words]) } catch (e: Token.Unreadable) { return trouble(say.getString(if (e.isIncomplete) R.string.jwt_not_three else R.string.jwt_unreadable)) }
        val key = answers[secret]
        val status = when {
            token.hasSecret && key.isNotEmpty() -> if (token.isFrom(key)) listOf(Block.Good(say.getString(R.string.jwt_right)), Block.Note(say.getString(R.string.jwt_right_note)))
            else listOf(Block.Trouble(say.getString(R.string.jwt_wrong)), Block.Note(say.getString(R.string.jwt_wrong_note)))
            else -> listOf(Block.Note(say.getString(R.string.jwt_unchecked) + " " + when {
                !token.isSigned -> say.getString(R.string.jwt_unsigned)
                token.hasSecret -> say.getString(R.string.jwt_can_check)
                else -> say.getString(R.string.jwt_cant_check, token.algorithm)
            }))
        }
        val now = Instant.now()
        val times = listOf("iat" to R.string.jwt_issued, "nbf" to R.string.jwt_not_before, "exp" to R.string.jwt_expires).mapNotNull { (name, label) ->
            val at = token.time(name)?.let(Instant::ofEpochSecond) ?: return@mapNotNull null
            Block.Row(say.getString(if (name == "exp" && at < now) R.string.jwt_expired else label), say.getString(R.string.time_and_ago, at.atZone(ZoneId.systemDefault()).inWords(work.locale), ago(at, now, work.locale)), name)
        }
        val header = token.header.write("  "); val payload = token.payload.write("  ")
        return Made(
            status + listOfNotNull(
                Block.Rows(say.getString(R.string.jwt_times), times).takeIf { times.isNotEmpty() },
                Block.Long(say.getString(R.string.jwt_payload), payload, "", isCode = true), Block.Long(say.getString(R.string.jwt_header), header, "", isCode = true),
            ),
            "{\n  \"header\": ${header.replace("\n", "\n  ")},\n  \"payload\": ${payload.replace("\n", "\n  ")}\n}", fact = token.algorithm, fileWord = "token", ending = "json",
        )
    }
}

object UuidMaker : Desk() {
    private val byTime = Choice("version", R.string.uuid_version, listOf(false, true), false) { getString(if (it) R.string.uuid_ordered else R.string.uuid_random) }
    private val count = Amount("count", R.string.how_many, 1..1000, 5)
    private val isUpper = Switch("upper", R.string.uuid_upper)
    private val isPlain = Switch("plain", R.string.uuid_plain)
    private object Lot : Hidden<Int>("lot", 0)

    override fun parts(answers: Answers) = listOf(byTime, count, isUpper, isPlain, Act("again", R.string.uuid_again, R.drawable.ic_again) { it.with(Lot, it[Lot] + 1) })
    override fun make(answers: Answers, work: Work): Made {
        val made = Uuids.make(answers[count], answers[byTime]).joinToString("\n") { id ->
            val short = if (answers[isPlain]) id.replace("-", "") else id
            if (answers[isUpper]) short.uppercase() else short
        }
        return Made(listOf(Block.Long(work.say.getString(R.string.result), made, "", work.say.count(R.plurals.uuids_count, answers[count]), isCode = true)), made, fileWord = "uuids", copyWords = R.string.copy_all)
    }
}

object Timestamps : Desk() {
    val moment = Line("moment", R.string.timestamp_or_date, example = "1764770000", isCode = true)
    private object Zone : Hidden<Unit>("", Unit) {
        private val own get() = ZoneId.systemDefault().id
        val field get() = Choice("zone", R.string.also_zone, (ZoneTimes.all + own).distinct(), own, isList = true) { zone -> "${tools.tinybench.android.job.Cities.name(zone, configuration.locales[0])} · $zone" }
    }

    override fun isTicking(answers: Answers) = answers[moment].isBlank()
    override fun parts(answers: Answers) = listOf(moment, Hint(R.string.timestamp_empty), Zone.field)
    override fun make(answers: Answers, work: Work): Made {
        val say = work.say
        val now = Instant.now()
        val own = ZoneId.systemDefault()
        val read = if (answers[moment].isBlank()) null else try { Moment.read(answers[moment], own) } catch (e: Moment.Problem) {
            return trouble(say.getString(if (e.isTooFar) R.string.timestamp_far else R.string.timestamp_unread))
        }
        val at = read?.at ?: Instant.ofEpochSecond(now.epochSecond)
        val zone = answers[Zone.field]
        val rows = listOfNotNull(
            Block.Row(say.getString(R.string.unix_seconds), "${at.epochSecond}", "seconds"), Block.Row(say.getString(R.string.unix_milliseconds), "${at.toEpochMilli()}", "milliseconds"),
            Block.Row(say.getString(R.string.iso_utc), DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.ROOT).format(at.atZone(ZoneOffset.UTC)), "iso"),
            Block.Row(say.getString(R.string.your_time, own.id), at.atZone(own).inWords(work.locale), "own"),
            Block.Row(tools.tinybench.android.job.Cities.name(zone, work.locale), at.atZone(ZoneId.of(zone)).inWords(work.locale), "zone").takeIf { zone != own.id && zone != "UTC" },
            Block.Row("UTC", at.atZone(ZoneOffset.UTC).inWords(work.locale), "utc"),
            Block.Row("RFC 2822", DateTimeFormatter.ofPattern("EEE, dd MMM uuuu HH:mm:ss xx", Locale.ENGLISH).format(at.atZone(own)), "rfc"),
        )
        val unit = read?.unit?.let { say.getString(when (it) { Moment.Unit.SECONDS -> R.string.unit_seconds; Moment.Unit.MILLISECONDS -> R.string.unit_milliseconds; Moment.Unit.MICROSECONDS -> R.string.unit_microseconds; Moment.Unit.NANOSECONDS -> R.string.unit_nanoseconds }) }
        val fact = ago(at, now, work.locale)
        return Made(
            listOfNotNull(read?.let { Block.Note(if (unit != null) say.getString(R.string.read_as, unit, fact) else fact) }, Block.Rows(null, rows, canCopy = true)),
            rows.joinToString("\n") { "${it.name}: ${it.value}" }, fact = fact, fileWord = "timestamp", copyWords = R.string.copy_all,
        )
    }
}

object SubnetCalculator : Desk() {
    val address = Line("address", R.string.subnet_address, "192.168.10.37/22", isCode = true, suggests = KeyboardType.Uri)
    private const val SHOWN = 100
    private fun split(from: Subnet) = if (from.prefix > 30) null else Choice("split", R.string.subnet_split, (from.prefix + 1..32).toList(), maxOf(24, from.prefix + 1), isList = true) { "/$it" }
    /** What was chosen for another address can be too large for this one. */
    private fun chosen(answers: Answers, from: Subnet) = split(from)?.let { maxOf(answers[it], from.prefix + 1) }

    private fun read(answers: Answers) = try { Subnet.read(answers[address]) } catch (_: Subnet.Problem) { null }
    override fun parts(answers: Answers): List<Part> {
        val now = read(answers)
        return listOfNotNull(
            address, Drawn { job -> Presets(job, address, listOf("10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16", "192.168.1.0/24").map { it to it }) },
            now?.let { split(it) }?.let { if (answers[it] > now.prefix) it else Choice("split", R.string.subnet_split, it.values, now.prefix + 1, isList = true, begin = { now.prefix + 1 }) { to -> "/$to" } },
        )
    }

    override fun make(answers: Answers, work: Work): Made {
        val say = work.say
        if (answers[address].isBlank()) return trouble(say.getString(R.string.subnet_shape))
        val net = try { Subnet.read(answers[address]) } catch (e: Subnet.Problem) {
            return trouble(when (e.kind) {
                Subnet.Problem.Kind.SHAPE -> say.getString(R.string.subnet_shape)
                Subnet.Problem.Kind.ADDRESS -> say.getString(R.string.subnet_bad_address, e.part)
                Subnet.Problem.Kind.PREFIX -> say.getString(R.string.subnet_bad_prefix)
                Subnet.Problem.Kind.MASK -> say.getString(R.string.subnet_bad_mask, e.part)
            })
        }
        val number = NumberFormat.getIntegerInstance(work.locale)
        fun hosts(of: Subnet) = if (of.firstHost == of.lastHost) Subnet.write(of.firstHost) else "${Subnet.write(of.firstHost)} – ${Subnet.write(of.lastHost)}"
        val use = say.getString(when (net.use) {
            Subnet.Use.PRIVATE -> R.string.subnet_private; Subnet.Use.LOOPBACK -> R.string.subnet_loopback; Subnet.Use.LINK_LOCAL -> R.string.subnet_link_local; Subnet.Use.CARRIER -> R.string.subnet_carrier
            Subnet.Use.MULTICAST -> R.string.subnet_multicast; Subnet.Use.RESERVED -> R.string.subnet_reserved; Subnet.Use.THIS_NETWORK -> R.string.subnet_this; Subnet.Use.PUBLIC -> R.string.subnet_public
        })
        val rows = listOf(
            Block.Row(say.getString(R.string.subnet_network), net.written, "network"), Block.Row(say.getString(R.string.subnet_mask), Subnet.write(net.mask), "mask"),
            Block.Row(say.getString(R.string.subnet_wildcard), Subnet.write(net.wildcard), "wildcard"),
            Block.Row(say.getString(R.string.subnet_broadcast), net.broadcast?.let(Subnet::write) ?: say.getString(R.string.subnet_no_broadcast), "broadcast"),
            Block.Row(say.getString(R.string.subnet_usable), hosts(net), "usable"),
            Block.Row(say.getString(R.string.subnet_count), say.getString(R.string.subnet_count_of, number.format(net.hosts), number.format(net.size)), "count"),
            Block.Row(say.getString(R.string.subnet_type), use, "type"),
            Block.Row(say.getString(R.string.subnet_bits), Subnet.bits(net.address), "bits"), Block.Row(say.getString(R.string.subnet_mask_bits), Subnet.bits(net.mask), "mask-bits"),
        )
        val to = chosen(answers, net)
        val table = to?.let { prefix ->
            val count = 1L shl (prefix - net.prefix)
            val some = net.split(prefix).take(SHOWN).toMutableList()
            val own = Subnet(net.address, prefix)
            val head = listOf(R.string.subnet_subnet, R.string.subnet_usable, R.string.subnet_broadcast, R.string.subnet_yours).map(say::getString)
            val lines = some.map { listOf(it.written, hosts(it), it.broadcast?.let(Subnet::write) ?: "–", if (net.address in it) say.getString(R.string.subnet_has_yours) else "") }
            val rest = if (some.any { net.address in it }) lines else lines + listOf(listOf(own.written, hosts(own), own.broadcast?.let(Subnet::write) ?: "–", say.getString(R.string.subnet_has_yours)))
            val words = if (count > SHOWN) say.getString(R.string.subnet_split_first, number.format(count), number.format(own.size), SHOWN) else say.getString(R.string.subnet_split_count, number.format(count), number.format(own.size))
            listOf(Block.Table(say.getString(R.string.subnet_split) + " /$prefix", head, rest), Block.Note(words))
        }
        return Made(listOf(Block.Rows(null, rows, canCopy = true)) + table.orEmpty(), rows.joinToString("\n") { "${it.name}: ${it.value}" }, fact = net.written, fileWord = "subnet", copyWords = R.string.copy_all)
    }
}

object ModeCalculator : Desk() {
    val mode = Line("mode", R.string.chmod_mode, "755", isCode = true)
    private val path = Line("path", R.string.chmod_path, "script.sh", isCode = true)
    private val isRecursive = Switch("recursive", R.string.chmod_recursive)
    private val special = listOf(4 to R.string.chmod_setuid, 2 to R.string.chmod_setgid, 1 to R.string.chmod_sticky)

    fun change(job: DeskJob, to: FileMode) = job.set(mode, to.octal)
    fun read(answers: Answers) = FileMode.read(answers[mode])
    override fun parts(answers: Answers) = listOf(
        mode, Hint(R.string.chmod_hint),
        Drawn { job ->
            Presets(job, mode, listOf(
                R.string.chmod_files to "644", R.string.chmod_scripts to "755", R.string.chmod_keys to "600", R.string.chmod_private to "700", R.string.chmod_shared to "775", R.string.chmod_tmp to "1777",
            ).map { androidx.compose.ui.res.stringResource(it.first) to it.second })
        },
        Drawn { job -> ModeGrid(job, special) }, path, isRecursive,
    )

    override fun make(answers: Answers, work: Work): Made {
        val say = work.say
        val now = read(answers) ?: return trouble(say.getString(R.string.chmod_wrong))
        val file = answers[path].trim().ifEmpty { "script.sh" }.let { if (it.startsWith("-")) "./$it" else it }
        // Anything else would mean something to the shell.
        val quoted = if (Regex("[\\w@%+=:,./~-]+").matches(file)) file else "'" + file.replace("'", "'\\''") + "'"
        val command = "chmod ${if (answers[isRecursive]) "-R " else ""}${now.octal} $quoted"
        val rows = listOf(Block.Row(say.getString(R.string.chmod_octal), now.octal, "octal"), Block.Row(say.getString(R.string.chmod_symbolic), now.symbolic, "symbolic"), Block.Row(say.getString(R.string.chmod_command), command, "command"))
        return Made(listOf(Block.Rows(null, rows, canCopy = true)), command, fact = "${now.octal} ${now.symbolic}", copyWords = R.string.copy_command, canSave = false)
    }
}

object BaseConverter : Desk() {
    private val number = Line("number", R.string.number, "255", isCode = true)
    private fun Resources.base(it: Int) = when (it) {
        2 -> getString(R.string.radix_named, getString(R.string.radix_binary), 2); 8 -> getString(R.string.radix_named, getString(R.string.radix_octal), 8)
        10 -> getString(R.string.radix_named, getString(R.string.radix_decimal), 10); 16 -> getString(R.string.radix_named, getString(R.string.radix_hex), 16); else -> getString(R.string.radix_base, it)
    }
    private val usual = listOf(10, 16, 2, 8)
    private val from = Choice("from", R.string.radix_from, usual + ((2..36) - usual.toSet()), 10) { base(it) }
    private val other = Choice("other", R.string.radix_other, (2..36) - usual.toSet(), 36) { base(it) }
    private val width = Choice("width", R.string.radix_width, listOf(0, 8, 16, 32, 64), 0, isList = false) { if (it == 0) getString(R.string.radix_any) else "$it" }
    private val isSigned = Switch("signed", R.string.radix_signed, true)
    private val isGrouped = Switch("grouped", R.string.radix_grouped)

    override fun parts(answers: Answers) = listOfNotNull(number, from, Hint(R.string.radix_note), width, isSigned.takeIf { answers[width] != 0 }, isGrouped, other)
    override fun make(answers: Answers, work: Work): Made {
        val say = work.say
        val bits = answers[width]
        val value = try { Radix.read(answers[number], answers[from], bits, answers[isSigned]) } catch (e: Radix.Problem) {
            val (least, most) = if (bits == 0) "" to "" else Radix.range(bits, answers[isSigned]).let { "${it.first}" to "${it.second}" }
            return trouble(when (e.kind) {
                Radix.Problem.Kind.EMPTY -> say.getString(R.string.radix_empty)
                Radix.Problem.Kind.PREFIX -> say.getString(R.string.radix_prefix, e.part, e.base)
                Radix.Problem.Kind.DIGIT -> say.getString(R.string.radix_digit, e.part, e.base)
                Radix.Problem.Kind.TOO_MANY_BITS -> say.getString(R.string.radix_bits, e.part)
                Radix.Problem.Kind.OUT_OF_RANGE -> say.getString(R.string.radix_range, e.part, least, most)
            })
        }
        val rows = (usual + answers[other]).map { base ->
            val made = Radix.write(value, base, bits)
            Block.Row(say.base(base), if (answers[isGrouped]) Radix.grouped(made, if (base == 10 || base == 8) 3 else 4, if (base == 10) "," else " ") else made, "base-$base")
        }
        val needed = value.abs().bitLength().coerceAtLeast(1)
        val number = NumberFormat.getIntegerInstance(work.locale)
        val facts = listOf(
            if (bits == 0) Block.Row(say.getString(R.string.radix_needed), number.format(needed), "bits") else Block.Row(say.getString(R.string.radix_fixed), "$bits", "bits"),
            Block.Row(say.getString(R.string.radix_bytes), number.format(((if (bits == 0) needed else bits) + 7) / 8), "bytes"),
        )
        return Made(
            listOfNotNull(Block.Rows(null, rows, canCopy = true), Block.Rows(null, facts), Block.Note(say.getString(R.string.radix_negative)).takeIf { bits == 0 && value.signum() < 0 }),
            rows.joinToString("\n") { "${it.name}: ${it.value}" }, fact = rows[1].value, fileWord = "number", copyWords = R.string.copy_all,
        )
    }
}

object CronReader : Desk() {
    val expression = Line("expression", R.string.cron_expression, "0 9 * * 1-5", isCode = true)
    private val isUtc = Choice("times", R.string.cron_times, listOf(false, true), false) { if (it) "UTC" else getString(R.string.cron_local) }

    override fun parts(answers: Answers) = listOf(
        expression,
        Drawn { job ->
            Presets(job, expression, listOf(
                R.string.cron_weekdays to "0 9 * * 1-5", R.string.cron_hourly to "0 * * * *", R.string.cron_night to "30 2 * * *", R.string.cron_sunday to "0 0 * * 0", R.string.cron_first to "0 0 1 * *",
            ).map { androidx.compose.ui.res.stringResource(it.first) to it.second } + ("*/15" to "*/15 * * * *"))
        },
        Hint(R.string.cron_note), isUtc,
    )

    private val names = listOf(R.string.cron_minute, R.string.cron_hour, R.string.cron_day, R.string.cron_month, R.string.cron_weekday)

    override fun make(answers: Answers, work: Work): Made {
        val say = work.say
        val cron = try { Cron.read(answers[expression]) } catch (e: Cron.Problem) {
            val part = e.part
            val name = part?.let { say.getString(names[it.ordinal]) }
            return trouble(when (e.kind) {
                Cron.Problem.Kind.COUNT -> say.getString(R.string.cron_count, e.found)
                Cron.Problem.Kind.VALUE -> say.getString(R.string.cron_value, name, e.found, part!!.range.first, part.range.last)
                Cron.Problem.Kind.STEP -> say.getString(R.string.cron_step, name, e.found)
                Cron.Problem.Kind.BACKWARDS -> say.getString(R.string.cron_backwards, name, e.found)
            })
        }
        val zone = if (answers[isUtc]) ZoneOffset.UTC else ZoneId.systemDefault()
        val now = ZonedDateTime.now(zone)
        val next = cron.next(now, 8)
        val inWords = CronWords(say, work.locale).of(cron)
        val format = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.FULL, FormatStyle.SHORT).withLocale(work.locale)
        val runs = next.mapIndexed { index, at -> Block.Row(at.format(format), ago(at.toInstant(), now.toInstant(), work.locale), "run-$index") }
        return Made(
            listOf(
                Block.Good(inWords), if (runs.isEmpty()) Block.Trouble(say.getString(R.string.cron_never)) else Block.Rows(say.getString(R.string.cron_next), runs),
                Block.Rows(say.getString(R.string.cron_parts), cron.parts.mapIndexed { index, it -> Block.Row(say.getString(names[index]), it, "part-$index") }),
            ),
            (listOf(answers[expression].trim(), inWords) + runs.map { it.name }).joinToString("\n"), fact = inWords, fileWord = "schedule",
        )
    }
}

/** A cron expression as a sentence. */
class CronWords(private val say: Resources, private val locale: Locale) {
    private fun list(parts: List<String>) = ListFormatter.getInstance(locale).format(parts)
    private fun time(hour: Int, minute: Int): String = LocalTime.of(hour, minute).format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale))
    private fun isSingles(field: Cron.Field) = field.pieces.all { it.from == it.to }

    /** Each piece on its own: "every 2 …", "3 to 5" or one value. */
    private fun pieces(field: Cron.Field, name: (Int) -> String) = list(field.pieces.flatMap { piece ->
        when {
            piece.step > 1 -> (piece.from..piece.to step piece.step).map(name)
            piece.from == piece.to -> listOf(name(piece.from))
            else -> listOf(say.getString(R.string.cron_range, name(piece.from), name(piece.to)))
        }
    })

    private fun every(field: Cron.Field, plural: Int): String? = field.pieces.singleOrNull()?.takeIf { it.isAll }?.let { say.count(plural, it.step) }
    private fun stepped(field: Cron.Field, plural: Int, name: (Int) -> String): String? = field.pieces.singleOrNull()?.takeIf { !it.isAll && it.from != it.to && it.step > 1 }
        ?.let { say.getString(R.string.cron_step_from, say.count(plural, it.step), name(it.from), name(it.to)) }

    fun of(cron: Cron): String {
        val (minutes, hours, days, months, weekdays) = cron.fields
        val parts = mutableListOf<String>()
        val isEveryHour = hours.pieces.singleOrNull()?.isAll == true
        val isAtTimes = isSingles(minutes) && isSingles(hours) && minutes.values.size * hours.values.size <= 6
        if (isAtTimes) parts += say.getString(R.string.cron_at, list(hours.values.flatMap { hour -> minutes.values.map { time(hour, it) } }))
        else {
            val isOnTheHour = minutes.values.toList() == listOf(0)
            // "Every 2 hours" says it all if it is on the hour.
            if (!isOnTheHour) parts += every(minutes, R.plurals.cron_minutes) ?: stepped(minutes, R.plurals.cron_minutes) { "$it" } ?: say.getString(R.string.cron_at_minute, pieces(minutes) { "$it" })
            val last = minutes.values.last()
            if (isEveryHour) { if (isOnTheHour || hours.pieces[0].step > 1 || !minutes.pieces.any { it.isAll }) parts += every(hours, R.plurals.cron_hours)!! }
            else parts += (stepped(hours, R.plurals.cron_hours) { time(it, 0) } ?: hours.pieces.singleOrNull()?.takeIf { it.step == 1 && it.from != it.to }?.let {
                val between = say.getString(R.string.cron_in_hour, time(it.from, 0), time(it.to, last))
                if (isOnTheHour) say.count(R.plurals.cron_hours, 1) + " " + between else between
            } ?: say.getString(R.string.cron_hours_of, pieces(hours) { time(it, 0) }))
        }
        val day = if (days.isStar) null else every(days, R.plurals.cron_month_days) ?: say.getString(R.string.cron_on_day, pieces(days) { "$it" })
        fun weekday(value: Int) = java.time.DayOfWeek.of(if (value % 7 == 0) 7 else value).getDisplayName(TextStyle.FULL, locale)
        val weekday = if (weekdays.isStar) null else weekdays.pieces.singleOrNull()?.takeIf { it.step == 1 && it.from != it.to }?.let { say.getString(R.string.cron_in_hour, weekday(it.from), weekday(it.to)) }
            ?: say.getString(R.string.cron_on, pieces(weekdays, ::weekday))
        if (day != null && weekday != null) parts += say.getString(R.string.cron_either, day, weekday) else (day ?: weekday)?.let { parts += it }
        if (!months.isStar) parts += say.getString(R.string.cron_in, pieces(months) { Month.of(it).getDisplayName(TextStyle.FULL, locale) })
        else if (day == null && weekday == null && isAtTimes) parts += say.count(R.plurals.cron_days, 1)
        return parts.joinToString(", ").replaceFirstChar { it.titlecase(locale) }
    }
}

object DiffChecker : Desk() {
    override val words = Words(label = R.string.diff_original, hint = R.string.diff_original_hint, isExact = true)
    val changed = Line("changed", R.string.diff_changed, isLong = true, isExact = true)
    private val ignoresSpaces = Switch("ignore-spaces", R.string.diff_spaces)
    private val ignoresCase = Switch("ignore-case", R.string.diff_case)
    override val document = Document("changed-file", R.string.diff_open, listOf("text/*", "application/*"))
    override val opensDocument get() = false

    override fun taken(document: Document, file: java.io.File): (Answers) -> Answers {
        val text = tools.tinybench.android.core.text.TextFile.read(file)
        return { it.with(changed, text) }
    }
    override fun parts(answers: Answers) = listOfNotNull(
        sample(answers, words, "The quick brown fox\njumps over\nthe lazy dog.\nThe end.") { it.with(changed, "The quick brown fox\nleaps over\nthe lazy dog.\nThe end.\nP.S. hello") },
        changed, document, ignoresSpaces, ignoresCase,
    )
    override fun make(answers: Answers, work: Work): Made {
        val say = work.say
        val one = answers[words]; val other = answers[changed]
        if (one.isEmpty() && other.isEmpty()) return Made()
        if (other.isEmpty()) return Made(listOf(Block.Note(say.getString(R.string.diff_need))))
        val changes = try { LineChanges.of(one, other, answers[ignoresSpaces], answers[ignoresCase], work.goOn) } catch (_: LineChanges.TooLong) { return trouble(say.getString(R.string.diff_long)) }
        val fact = say.getString(R.string.diff_count, changes.added, changes.removed)
        return Made(
            listOf(if (changes.added + changes.removed == 0) Block.Good(say.getString(R.string.diff_same)) else Block.Drawn { ChangesView(it, changes) }),
            changes.written, fact = fact, fileWord = "diff", copyWords = R.string.copy_diff, extra = changes,
        )
    }
}

object RegexTester : Desk() {
    override val words = Words(label = R.string.regex_text, isExact = true)
    val pattern = Line("pattern", R.string.regex_pattern, isCode = true, example = "(\\w+)@(\\w+)\\.com")
    private val replacement = Line("replacement", R.string.regex_replace, isCode = true)
    private val flags = linkedMapOf(
        'g' to Switch("flag-g", R.string.regex_global, true), 'i' to Switch("flag-i", R.string.regex_case), 'm' to Switch("flag-m", R.string.regex_lines),
        's' to Switch("flag-s", R.string.regex_dot), 'u' to Switch("flag-u", R.string.regex_unicode), 'y' to Switch("flag-y", R.string.regex_sticky),
    )
    private const val MOST = 1000

    override fun parts(answers: Answers) = listOfNotNull(sample(answers, words, "Contact alice@example.com or bob@test.com for details.") { if (it[pattern].isEmpty()) it.with(pattern, "(\\w+)@(\\w+)\\.com") else it }, pattern, replacement)
    override fun options(answers: Answers) = listOf(Section(R.string.regex_flags)) + flags.values
    override fun summary(answers: Answers, say: Resources) = flags.filterValues { answers[it] }.keys.joinToString("").let { if (it.isEmpty()) say.getString(R.string.regex_no_flags) else "${say.getString(R.string.regex_flags)}: $it" }

    override fun make(answers: Answers, work: Work): Made {
        val say = work.say
        val text = answers[words]
        if (answers[pattern].isEmpty()) return if (text.isEmpty()) Made() else Made(listOf(Block.Note(say.getString(R.string.regex_type))))
        fun has(flag: Char) = answers[flags.getValue(flag)]
        val matches = mutableListOf<Pattern.Match>()
        val replaced = StringBuilder()
        val names: List<String?>
        try {
            val rule = Pattern(answers[pattern], has('i'), has('m'), has('s'), has('u'))
            names = rule.names
            val new = Replacement.of(answers[replacement], names)
            var place = 0
            rule.Run(text, work.goOn).each(has('y')) { match ->
                matches += match
                val at = match.range(0)!!
                replaced.append(text, place, at.first)
                new.add(replaced, match, text, MOST_TEXT)
                place = at.last + 1
                has('g') && matches.size < MOST
            }
            replaced.append(text, place, text.length)
        } catch (e: PatternProblem) { return trouble(e.words(say)) }
        val fact = say.count(R.plurals.regex_matches, matches.size)
        val groups = names.size
        val rows = matches.take(100).map { match -> listOf("${match.range(0)!!.first}") + (0 until groups).map { group -> match.range(group)?.let { short(text.substring(it.first, it.last + 1)) } ?: "–" } }
        val head = listOf(say.getString(R.string.regex_index), say.getString(R.string.regex_match)) + (1 until groups).map { names[it]?.let { name -> "$$it $name" } ?: "$$it" }
        val isReplacing = answers[replacement].isNotEmpty()
        val list = matches.joinToString("\n") { match -> match.range(0)!!.let { text.substring(it.first, it.last + 1) } }
        return Made(
            listOfNotNull(
                (if (matches.isEmpty()) Block.Note(fact) else Block.Good(fact)),
                Block.Drawn { MatchesView(FindReplace.Matches(text, matches.map { it.range(0)!! })) }.takeIf { matches.isNotEmpty() },
                Block.Table(null, head, rows).takeIf { matches.isNotEmpty() }, Block.Note(say.getString(R.string.regex_first, 100)).takeIf { matches.size > 100 },
                Block.Note(say.getString(R.string.regex_most, MOST)).takeIf { matches.size == MOST }, Block.Long(say.getString(R.string.regex_replaced), replaced.toString(), "–").takeIf { isReplacing },
            ),
            if (isReplacing) replaced.toString() else list, text = replaced.toString().takeIf { isReplacing }, fact = fact, fileWord = if (isReplacing) "replaced" else "matches",
            copyWords = if (isReplacing) null else R.string.copy_matches,
        )
    }
    private const val MOST_TEXT = 20_000_000
    private fun short(text: String) = if (text.isEmpty()) "∅" else text.replace("\n", "↵").let { if (it.length > 80) it.take(80) + "…" else it }
}
