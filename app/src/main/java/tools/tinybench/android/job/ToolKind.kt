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
) {
    COMPRESS(
        "image-compressor", R.string.compressor_headline, R.string.compressor_summary, R.string.compressor_tagline,
        R.plurals.compress_photos,
    );

    val tool: SiteTool = Catalog.tools.first { it.slug == slug }
    val category get() = tool.category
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
