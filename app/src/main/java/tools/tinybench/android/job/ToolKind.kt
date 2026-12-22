package tools.tinybench.android.job

import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import tools.tinybench.android.R
import tools.tinybench.android.core.ImageFormat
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
    /** Joins everything into one file, so the order matters. */
    val joins: Boolean = false,
) {
    MERGE(
        "merge-pdf", R.string.merge_headline, R.string.merge_summary, R.string.merge_tagline, R.plurals.merge_pdfs,
        takesPdfs = true, joins = true,
    ),
    COMPRESS(
        "image-compressor", R.string.compressor_headline, R.string.compressor_summary, R.string.compressor_tagline,
        R.plurals.compress_photos,
    );

    val tool: SiteTool = Catalog.tools.first { it.slug == slug }
    val category get() = tool.category
    val fewest get() = if (this == MERGE) 2 else 1

    companion object {
        /** Tools that can work on files of all these types. */
        fun fitting(types: List<String?>) = entries.filter { kind ->
            types.isNotEmpty() && types.all { if (kind.takesPdfs) it == PDF else it?.startsWith("image/") == true }
        }

        const val PDF = "application/pdf"
    }
}

/** The groups of tools, in the order they are shown. */
enum class ToolCategory(val id: String, @param:StringRes val title: Int) {
    PDF("pdf", R.string.category_pdf), IMAGES("images", R.string.category_images);

    val tools get() = ToolKind.entries.filter { it.category == id }
}

enum class Shrink(val quality: Int, @param:StringRes val title: Int) {
    SMALLEST(45, R.string.smallest), BALANCED(70, R.string.balanced), BEST(88, R.string.best)
}

/** What someone chose on the tool's screen. Each tool uses its own part. */
data class ToolOptions(
    val shrink: Shrink = Shrink.BALANCED,
    /** Null keeps the size. */
    val longest: Int? = null,
    /** Null picks one that suits the photo. */
    val compressTo: ImageFormat? = null,
)
