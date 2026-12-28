package tools.tinybench.android.job

import android.content.res.Resources
import android.graphics.Color
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import tools.tinybench.android.R
import tools.tinybench.android.core.Collage
import tools.tinybench.android.core.ImageDetails.Removal
import tools.tinybench.android.core.ImageFormat
import tools.tinybench.android.core.ImageResizer
import tools.tinybench.android.core.ImagesToPdf.Paper
import tools.tinybench.android.core.PageNumbers
import tools.tinybench.android.core.PdfCompressor
import tools.tinybench.android.core.PdfToImages
import tools.tinybench.android.core.PdfToImages.Resolution
import tools.tinybench.android.core.PhotoMark
import tools.tinybench.android.core.PhotoText
import tools.tinybench.android.core.Resizing
import tools.tinybench.android.core.SplitWay
import tools.tinybench.android.core.TurnWhich
import tools.tinybench.android.core.Upscaler
import tools.tinybench.android.core.Watermark
import tools.tinybench.android.desk.BarcodeMaker
import tools.tinybench.android.desk.Base64Tool
import tools.tinybench.android.desk.BaseConverter
import tools.tinybench.android.desk.CaseConverter
import tools.tinybench.android.desk.CertificateReader
import tools.tinybench.android.desk.CodeMaker
import tools.tinybench.android.desk.ColorConverter
import tools.tinybench.android.desk.ContrastChecker
import tools.tinybench.android.desk.CronReader
import tools.tinybench.android.desk.CurlConverter
import tools.tinybench.android.desk.DateCalculator
import tools.tinybench.android.desk.Desk
import tools.tinybench.android.desk.DiffChecker
import tools.tinybench.android.desk.Encrypter
import tools.tinybench.android.desk.EntityMaker
import tools.tinybench.android.desk.FakeMaker
import tools.tinybench.android.desk.FaviconMaker
import tools.tinybench.android.desk.FocusTimer
import tools.tinybench.android.desk.GradientMaker
import tools.tinybench.android.desk.HashMaker
import tools.tinybench.android.desk.InfoFinder
import tools.tinybench.android.desk.InvoiceMaker
import tools.tinybench.android.desk.JsonFormatter
import tools.tinybench.android.desk.JsonQuery
import tools.tinybench.android.desk.Lorem
import tools.tinybench.android.desk.MarkdownEditor
import tools.tinybench.android.desk.ModeCalculator
import tools.tinybench.android.desk.PaletteMaker
import tools.tinybench.android.desk.PasswordMaker
import tools.tinybench.android.desk.QrMaker
import tools.tinybench.android.desk.RegexTester
import tools.tinybench.android.desk.Replacing
import tools.tinybench.android.desk.SchemaChecker
import tools.tinybench.android.desk.ShadowMaker
import tools.tinybench.android.desk.Slugs
import tools.tinybench.android.desk.SqlFormatter
import tools.tinybench.android.desk.SshKeyMaker
import tools.tinybench.android.desk.SubnetCalculator
import tools.tinybench.android.desk.SvgMaker
import tools.tinybench.android.desk.TableViewer
import tools.tinybench.android.desk.TextCleaning
import tools.tinybench.android.desk.TimeZones
import tools.tinybench.android.desk.Timestamps
import tools.tinybench.android.desk.TokenReader
import tools.tinybench.android.desk.TypeMaker
import tools.tinybench.android.desk.UnitConverter
import tools.tinybench.android.desk.UrlEncoder
import tools.tinybench.android.desk.UuidMaker
import tools.tinybench.android.desk.WordCounter
import tools.tinybench.android.desk.XmlFormatter
import tools.tinybench.android.desk.YamlConverter
import tools.tinybench.android.generated.Catalog
import tools.tinybench.android.generated.SiteTool

/** The tools that are built, by their address on the site. docs/PARITY.md lists the ones still to come. */
enum class ToolKind(
    val slug: String,
    @param:StringRes val headline: Int,
    @param:StringRes val summary: Int,
    @param:StringRes val tagline: Int,
    @param:PluralsRes val action: Int,
    val takesPdfs: Boolean = false,
    /** Its results are photos otherwise. */
    val makesPdfs: Boolean = takesPdfs,
    /** Joins everything into one file, so the order matters. */
    val joins: Boolean = false,
    /** Works on one file at a time. */
    val takesOne: Boolean = false,
    val fewest: Int = 1,
    val most: Int = if (takesOne) 1 else Int.MAX_VALUE,
    val makesText: Boolean = false,
    /** For a tool that works on what someone types. All others work on files. */
    val desk: Desk? = null,
) {
    MERGE(
        "merge-pdf", R.string.merge_headline, R.string.merge_summary, R.string.merge_tagline, R.plurals.merge_pdfs,
        takesPdfs = true, joins = true, fewest = 2,
    ),
    SPLIT(
        "split-pdf", R.string.split_headline, R.string.split_summary, R.string.split_tagline, R.plurals.split_pdfs, takesPdfs = true,
    ),
    ROTATE(
        "rotate-pdf", R.string.rotate_headline, R.string.rotate_summary, R.string.rotate_tagline, R.plurals.rotate_pdfs,
        takesPdfs = true,
    ),
    ORGANIZE(
        "organize-pdf", R.string.organize_headline, R.string.organize_summary, R.string.organize_tagline, R.plurals.save_pdf,
        takesPdfs = true, takesOne = true,
    ),
    NUMBERS(
        "pdf-page-numbers", R.string.numbers_headline, R.string.numbers_summary, R.string.numbers_tagline, R.plurals.number_pdfs,
        takesPdfs = true,
    ),
    WATERMARK(
        "watermark-pdf", R.string.watermark_headline, R.string.watermark_summary, R.string.watermark_tagline, R.plurals.watermark_pdfs,
        takesPdfs = true,
    ),
    SIGN(
        "sign-pdf", R.string.sign_headline, R.string.sign_summary, R.string.sign_tagline, R.plurals.save_pdf,
        takesPdfs = true, takesOne = true,
    ),
    REDACT(
        "redact-pdf", R.string.redact_headline, R.string.redact_summary, R.string.redact_tagline, R.plurals.save_pdf,
        takesPdfs = true, takesOne = true,
    ),
    COMPRESS_PDF(
        "compress-pdf", R.string.compress_pdf_headline, R.string.compress_pdf_summary, R.string.compress_pdf_tagline,
        R.plurals.compress_pdfs, takesPdfs = true,
    ),
    PROTECT(
        "protect-pdf", R.string.protect_headline, R.string.protect_summary, R.string.protect_tagline, R.plurals.protect_pdfs,
        takesPdfs = true,
    ),
    UNLOCK(
        "unlock-pdf", R.string.unlock_headline, R.string.unlock_summary, R.string.unlock_tagline, R.plurals.unlock_pdf,
        takesPdfs = true, takesOne = true,
    ),
    PDF_INFO(
        "pdf-metadata", R.string.info_headline, R.string.info_summary, R.string.info_tagline, R.plurals.save_pdf,
        takesPdfs = true, takesOne = true,
    ),
    IMAGES_TO_PDF(
        "images-to-pdf", R.string.images_to_pdf_headline, R.string.images_to_pdf_summary, R.string.images_to_pdf_tagline,
        R.plurals.make_pdf, makesPdfs = true, joins = true,
    ),
    PDF_TO_IMAGES(
        "pdf-to-images", R.string.pdf_to_images_headline, R.string.pdf_to_images_summary, R.string.pdf_to_images_tagline,
        R.plurals.convert_pdfs, takesPdfs = true, makesPdfs = false,
    ),
    PDF_TO_TEXT(
        "pdf-to-text", R.string.pdf_to_text_headline, R.string.pdf_to_text_summary, R.string.pdf_to_text_tagline, R.plurals.get_text,
        takesPdfs = true, makesPdfs = false, takesOne = true, makesText = true,
    ),
    SEARCHABLE(
        "searchable-pdf", R.string.searchable_headline, R.string.searchable_summary, R.string.searchable_tagline, R.plurals.make_searchable, takesPdfs = true,
    ),
    RESIZE("image-resizer", R.string.resizer_headline, R.string.resizer_summary, R.string.resizer_tagline, R.plurals.resize_photos),
    CROP("image-cropper", R.string.crop_headline, R.string.crop_summary, R.string.crop_tagline, R.plurals.crop_photo, takesOne = true),
    COMPRESS(
        "image-compressor", R.string.compressor_headline, R.string.compressor_summary, R.string.compressor_tagline,
        R.plurals.compress_photos,
    ),
    DETAILS(
        "remove-image-metadata", R.string.details_headline, R.string.details_summary, R.string.details_tagline, R.plurals.clean_photos,
    ),
    CONVERT_IMAGE("image-converter", R.string.converter_headline, R.string.converter_summary, R.string.converter_tagline, R.plurals.convert_photos),
    FIT("fit-upload", R.string.fit_headline, R.string.fit_summary, R.string.fit_tagline, R.plurals.prepare_photos),
    COMPARE("image-compare", R.string.compare_headline, R.string.compare_summary, R.string.compare_tagline, R.plurals.save_pictures, fewest = 2, most = 2),
    TILES("image-splitter", R.string.tiles_headline, R.string.tiles_summary, R.string.tiles_tagline, R.plurals.split_photos),
    COLLAGE("collage-maker", R.string.collage_headline, R.string.collage_summary, R.string.collage_tagline, R.plurals.make_collage, fewest = 2, most = Collage.MOST),
    MARK("add-text-watermark", R.string.mark_headline, R.string.mark_summary, R.string.mark_tagline, R.plurals.mark_photos),
    PICK_COLORS("image-color-picker", R.string.pick_headline, R.string.pick_summary, R.string.pick_tagline, R.plurals.save_colors, takesOne = true),
    EDIT_PHOTO("photo-editor", R.string.editor_headline, R.string.editor_summary, R.string.editor_tagline, R.plurals.save_edited),
    COVER_FACES("blur-faces", R.string.faces_headline, R.string.faces_summary, R.string.faces_tagline, R.plurals.save_covered),
    UPSCALE("image-upscaler", R.string.upscale_headline, R.string.upscale_summary, R.string.upscale_tagline, R.plurals.upscale_photos),
    ID_PHOTO("id-photo", R.string.id_headline, R.string.id_summary, R.string.id_tagline, R.plurals.save_id_photo, takesOne = true),
    REMOVE_NOISE("photo-noise-remover", R.string.noise_headline, R.string.noise_summary, R.string.noise_tagline, R.plurals.remove_noise),
    BEAUTIFY("screenshot-beautifier", R.string.beauty_headline, R.string.beauty_summary, R.string.beauty_tagline, R.plurals.save_screenshot, takesOne = true),
    FAVICON("favicon-generator", R.string.favicon_headline, R.string.favicon_summary, R.string.favicon_tagline, FaviconMaker),
    CONVERT(
        "heic-raw-converter", R.string.convert_headline, R.string.convert_summary, R.string.convert_tagline, R.plurals.convert_photos,
    ),
    READ_TEXT(
        "image-to-text", R.string.read_headline, R.string.read_summary, R.string.read_tagline, R.plurals.read_text,
        takesOne = true, makesText = true,
    ),
    CUT_OUT(
        "background-remover", R.string.cut_headline, R.string.cut_summary, R.string.cut_tagline, R.plurals.remove_backgrounds,
    ),
    WORD_COUNTER("word-counter", R.string.counter_headline, R.string.counter_summary, R.string.counter_tagline, WordCounter),
    CASE_CONVERTER("case-converter", R.string.case_headline, R.string.case_summary, R.string.case_tagline, CaseConverter),
    TEXT_CLEANER("text-cleaner", R.string.cleaner_headline, R.string.cleaner_summary, R.string.cleaner_tagline, TextCleaning),
    FIND_REPLACE("find-replace", R.string.replace_headline, R.string.replace_summary, R.string.replace_tagline, Replacing),
    SLUGS("slug-generator", R.string.slug_headline, R.string.slug_summary, R.string.slug_tagline, Slugs),
    LOREM_IPSUM("lorem-ipsum", R.string.lorem_headline, R.string.lorem_summary, R.string.lorem_tagline, Lorem),
    MARKDOWN("markdown-editor", R.string.markdown_headline, R.string.markdown_summary, R.string.markdown_tagline, MarkdownEditor),
    UNITS("unit-converter", R.string.units_headline, R.string.units_summary, R.string.units_tagline, UnitConverter),
    DATES("date-calculator", R.string.dates_headline, R.string.dates_summary, R.string.dates_tagline, DateCalculator),
    ZONES("time-zone-converter", R.string.zones_headline, R.string.zones_summary, R.string.zones_tagline, TimeZones),
    QR_CODE("qr-code-generator", R.string.qr_headline, R.string.qr_summary, R.string.qr_tagline, QrMaker),
    BARCODE("barcode-generator", R.string.barcode_headline, R.string.barcode_summary, R.string.barcode_tagline, BarcodeMaker),
    FOCUS("focus-timer", R.string.focus_headline, R.string.focus_summary, R.string.focus_tagline, FocusTimer),
    INVOICE("invoice-generator", R.string.invoice_headline, R.string.invoice_summary, R.string.invoice_tagline, InvoiceMaker),
    PASSWORDS("password-generator", R.string.password_headline, R.string.password_summary, R.string.password_tagline, PasswordMaker),
    PERSONAL_INFO("find-personal-info", R.string.pii_headline, R.string.pii_summary, R.string.pii_tagline, InfoFinder),
    CERTIFICATES("certificate-decoder", R.string.certificate_headline, R.string.certificate_summary, R.string.certificate_tagline, CertificateReader),
    SSH_KEYS("ssh-key-generator", R.string.ssh_headline, R.string.ssh_summary, R.string.ssh_tagline, SshKeyMaker),
    HASHES("hash-generator", R.string.hash_headline, R.string.hash_summary, R.string.hash_tagline, HashMaker),
    ENCRYPT("encrypt-decrypt", R.string.encrypt_headline, R.string.encrypt_summary, R.string.encrypt_tagline, Encrypter),
    CODES("totp-generator", R.string.totp_headline, R.string.totp_summary, R.string.totp_tagline, CodeMaker),
    COLORS("color-converter", R.string.color_headline, R.string.color_summary, R.string.color_tagline, ColorConverter),
    CONTRAST("contrast-checker", R.string.contrast_headline, R.string.contrast_summary, R.string.contrast_tagline, ContrastChecker),
    PALETTE("palette-generator", R.string.palette_headline, R.string.palette_summary, R.string.palette_tagline, PaletteMaker),
    GRADIENT("gradient-generator", R.string.gradient_headline, R.string.gradient_summary, R.string.gradient_tagline, GradientMaker),
    SHADOW("box-shadow-generator", R.string.shadow_headline, R.string.shadow_summary, R.string.shadow_tagline, ShadowMaker),
    SVG("svg-optimizer", R.string.svg_headline, R.string.svg_summary, R.string.svg_tagline, SvgMaker),
    BASE64("base64", R.string.base64_headline, R.string.base64_summary, R.string.base64_tagline, Base64Tool),
    URLS("url-encoder", R.string.url_headline, R.string.url_summary, R.string.url_tagline, UrlEncoder),
    TOKENS("jwt-decoder", R.string.jwt_headline, R.string.jwt_summary, R.string.jwt_tagline, TokenReader),
    REGEX("regex-tester", R.string.regex_headline, R.string.regex_summary, R.string.regex_tagline, RegexTester),
    DIFF("diff-checker", R.string.diff_headline, R.string.diff_summary, R.string.diff_tagline, DiffChecker),
    TIMESTAMPS("timestamp-converter", R.string.timestamp_headline, R.string.timestamp_summary, R.string.timestamp_tagline, Timestamps),
    UUIDS("uuid-generator", R.string.uuid_headline, R.string.uuid_summary, R.string.uuid_tagline, UuidMaker),
    CRON("cron-explainer", R.string.cron_headline, R.string.cron_summary, R.string.cron_tagline, CronReader),
    ENTITIES("html-entities", R.string.entities_headline, R.string.entities_summary, R.string.entities_tagline, EntityMaker),
    SUBNETS("subnet-calculator", R.string.subnet_headline, R.string.subnet_summary, R.string.subnet_tagline, SubnetCalculator),
    CHMOD("chmod-calculator", R.string.chmod_headline, R.string.chmod_summary, R.string.chmod_tagline, ModeCalculator),
    RADIX("number-base-converter", R.string.radix_headline, R.string.radix_summary, R.string.radix_tagline, BaseConverter),
    JSON("json-formatter", R.string.json_headline, R.string.json_summary, R.string.json_tagline, JsonFormatter),
    JSON_QUERY("json-query", R.string.query_headline, R.string.query_summary, R.string.query_tagline, JsonQuery),
    SCHEMAS("json-schema-validator", R.string.schema_headline, R.string.schema_summary, R.string.schema_tagline, SchemaChecker),
    TYPESCRIPT("json-to-typescript", R.string.typescript_headline, R.string.typescript_summary, R.string.typescript_tagline, TypeMaker),
    YAML("yaml-json", R.string.yaml_headline, R.string.yaml_summary, R.string.yaml_tagline, YamlConverter),
    SQL("sql-formatter", R.string.sql_headline, R.string.sql_summary, R.string.sql_tagline, SqlFormatter),
    CURL("curl-converter", R.string.curl_headline, R.string.curl_summary, R.string.curl_tagline, CurlConverter),
    TABLES("csv-viewer", R.string.csv_headline, R.string.csv_summary, R.string.csv_tagline, TableViewer),
    XML("xml-formatter", R.string.xml_headline, R.string.xml_summary, R.string.xml_tagline, XmlFormatter),
    FAKE_DATA("fake-data-generator", R.string.fake_headline, R.string.fake_summary, R.string.fake_tagline, FakeMaker),
    ;

    constructor(slug: String, headline: Int, summary: Int, tagline: Int, desk: Desk) : this(slug, headline, summary, tagline, 0, desk = desk)

    val tool: SiteTool = Catalog.tools.first { it.slug == slug }
    /** Its headline on one line. */
    fun name(say: Resources) = say.getString(headline).replace('\n', ' ')
    /** Its group and colour. The site and iOS keep the two that make text with PDF and Images. */
    val category get() = if (makesText) "text" else tool.category

    companion object {
        /** Tools that can work on files of all these types. */
        fun fitting(types: List<String?>) = entries.filter { kind ->
            if (types.isEmpty()) false
            else if (kind.desk != null) (kind.desk.suitsAnyText && types.all(::isText)) || (types.size == 1 && kind.desk.document?.takes(types[0]) == true)
            else types.size <= kind.most && types.all { if (kind.takesPdfs) it == PDF else it?.startsWith("image/") == true }
        }

        private fun isText(type: String?) = type != null && (type.startsWith("text/") || type in OTHER_TEXT)
        private val OTHER_TEXT = setOf("application/json", "application/xml", "application/javascript", "application/x-yaml", "application/yaml", "application/sql", "application/x-sh")

        const val PDF = "application/pdf"
    }
}

/** The groups of tools, in the order they are shown. */
enum class ToolCategory(val id: String, @param:StringRes val title: Int, @param:StringRes val summary: Int) {
    PDF("pdf", R.string.category_pdf, R.string.category_pdf_summary),
    IMAGES("images", R.string.category_images, R.string.category_images_summary),
    TEXT("text", R.string.category_text, R.string.category_text_summary),
    UTILITIES("utilities", R.string.category_utilities, R.string.category_utilities_summary),
    SECURITY("security", R.string.category_security, R.string.category_security_summary),
    DESIGN("design", R.string.category_design, R.string.category_design_summary),
    DEVELOPER("developer", R.string.category_developer, R.string.category_developer_summary);

    val tools by lazy { ToolKind.entries.filter { it.category == id } }

    companion object { val shown by lazy { entries.filter { it.tools.isNotEmpty() } } }
}

enum class Shrink(val quality: Int, @param:StringRes val title: Int) {
    SMALLEST(45, R.string.smallest), BALANCED(70, R.string.balanced), BEST(88, R.string.best)
}

enum class SplitBy(@param:StringRes val title: Int) {
    PAGE(R.string.every_page), COUNT(R.string.every_n_pages), RANGES(R.string.custom_ranges)
}

/** How far to turn, clockwise. */
enum class Turn(val degrees: Int, @param:StringRes val title: Int) {
    LEFT(270, R.string.left), RIGHT(90, R.string.right), AROUND(180, R.string.upside_down)
}

enum class Turning(@param:StringRes val title: Int) {
    ALL(R.string.every_page), SIDEWAYS(R.string.sideways_ones), CHOSEN(R.string.chosen_pages)
}

/** What comes behind a subject that was cut out. Null is see-through. */
enum class Backdrop(val color: Int?, @param:StringRes val title: Int) {
    NONE(null, R.string.none), WHITE(Color.WHITE, R.string.white), BLACK(Color.BLACK, R.string.black), BLUE(Color.rgb(67, 142, 219), R.string.blue)
}

/** What someone chose on the tool's screen. Each tool uses its own part. */
data class ToolOptions(
    val shrink: Shrink = Shrink.BALANCED,
    /** Null keeps the size. */
    val longest: Int? = null,
    /** Null picks one that suits the photo. */
    val compressTo: ImageFormat? = null,
    val splitBy: SplitBy = SplitBy.PAGE,
    val pagesPerFile: Int = 2,
    val rangesTogether: Boolean = false,
    /** Pages someone typed. */
    val ranges: String = "",
    val turn: Turn = Turn.RIGHT,
    val turning: Turning = Turning.ALL,
    val paper: Paper = Paper.FIT,
    val hasMargin: Boolean = false,
    val pagesAs: ImageFormat = ImageFormat.JPEG,
    val resolution: Resolution = Resolution.NORMAL,
    val onlySomePages: Boolean = false,
    val removal: Removal = Removal.EVERYTHING,
    val convertTo: ImageFormat = ImageFormat.JPEG,
    val backdrop: Backdrop = Backdrop.NONE,
    val numbers: PageNumbers = PageNumbers(),
    /** As someone typed it. */
    val firstNumber: String = "1",
    val watermark: Watermark = Watermark(),
    val level: PdfCompressor.Level = PdfCompressor.Level.BALANCED,
    val marksPages: Boolean = false,
    /** Of the text in a photo or scan. */
    val language: PhotoText.Language = PhotoText.Language.usual,
    /** Pages that have text already are left as they are. */
    val skipsText: Boolean = true,
    val password: String = "",
    val repeated: String = "",
    val tiling: Tiling = Tiling(),
    val mark: PhotoMark = PhotoMark(),
    /** Otherwise the name says what was done. */
    val keepsNames: Boolean = false,
    val resizing: Resizing = Resizing.WIDTH,
    /** Pixels, as someone typed them. Empty until there is a photo to go by. */
    val wide: String = "",
    val tall: String = "",
    val percent: Int = 50,
    val enlarges: Boolean = false,
    /** Null keeps the format. */
    val resizeTo: ImageFormat? = null,
    val imageTo: ImageFormat = ImageFormat.WEBP,
    /** For JPEG and WebP, in percent. */
    val finish: Int = 90,
    /** Behind see-through parts. */
    val behind: Int = Color.WHITE,
    /** What a form allows. No height is any height. */
    val mostWide: String = "1200",
    val mostTall: String = "",
    val mostKilobytes: String = "500",
    val keepsDetails: Boolean = false,
    val upscaler: Upscaler.Kind = Upscaler.Kind.PHOTO,
    /** How many times as wide and as tall. */
    val times: Int = 4,
) {
    val split: SplitWay get() = when (splitBy) {
        SplitBy.PAGE -> SplitWay.EveryPage
        SplitBy.COUNT -> SplitWay.Every(pagesPerFile)
        SplitBy.RANGES -> SplitWay.Ranges(ranges, rangesTogether)
    }
    /** Null if the first number isn't one. */
    val numbering: PageNumbers? get() = PageNumbers.number(firstNumber)?.let { numbers.copy(first = it) }
    /** The numbers of the pages to make pictures of. */
    fun pictured(count: Int) = PdfToImages.pages(ranges.takeIf { onlySomePages }, count)
    /** Null if a number that is needed isn't one. */
    fun resized(width: Int, height: Int): ImageResizer.Size? {
        val needsWide = resizing in listOf(Resizing.WIDTH, Resizing.FIT, Resizing.STRETCH)
        val needsTall = resizing in listOf(Resizing.HEIGHT, Resizing.FIT, Resizing.STRETCH)
        return ImageResizer.target(
            width, height, resizing, if (needsWide) pixels(wide) ?: return null else 0, if (needsTall) pixels(tall) ?: return null else 0, percent, enlarges,
        )
    }
    val limits: ImageResizer.Limits? get() {
        val bytes = mostKilobytes.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 && it.isFinite() } ?: return null
        return ImageResizer.Limits(pixels(mostWide) ?: return null, if (mostTall.isBlank()) null else pixels(mostTall) ?: return null, bytes * 1000)
    }
    private fun pixels(typed: String) = typed.trim().toIntOrNull()?.takeIf { it in 1..ImageResizer.LONGEST }
    val turned: TurnWhich get() = when (turning) {
        Turning.ALL -> TurnWhich.All
        Turning.SIDEWAYS -> TurnWhich.Sideways
        Turning.CHOSEN -> TurnWhich.Chosen(ranges)
    }
}

