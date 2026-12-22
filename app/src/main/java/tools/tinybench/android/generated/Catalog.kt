// Made by scripts/sync-from-ios.ps1. Do not edit.
package tools.tinybench.android.generated

import androidx.annotation.DrawableRes
import tools.tinybench.android.R

data class SiteTool(val slug: String, val name: String, val category: String, @param:DrawableRes val icon: Int)

object Catalog {
    val tools = listOf(
        SiteTool("merge-pdf", "Merge PDF", "pdf", R.drawable.tool_merge),
        SiteTool("split-pdf", "Split PDF", "pdf", R.drawable.tool_split),
        SiteTool("rotate-pdf", "Rotate PDF", "pdf", R.drawable.tool_rotate),
        SiteTool("organize-pdf", "Organize PDF Pages", "pdf", R.drawable.tool_organize),
        SiteTool("pdf-page-numbers", "Add Page Numbers", "pdf", R.drawable.tool_numbers),
        SiteTool("watermark-pdf", "Watermark PDF", "pdf", R.drawable.tool_stamp),
        SiteTool("sign-pdf", "Sign & Fill PDF", "pdf", R.drawable.tool_signature),
        SiteTool("redact-pdf", "Redact PDF", "pdf", R.drawable.tool_redact),
        SiteTool("compress-pdf", "Compress PDF", "pdf", R.drawable.tool_compress),
        SiteTool("protect-pdf", "Protect PDF", "pdf", R.drawable.tool_lock),
        SiteTool("unlock-pdf", "Unlock PDF", "pdf", R.drawable.tool_key),
        SiteTool("images-to-pdf", "Images to PDF", "pdf", R.drawable.tool_images_to_pdf),
        SiteTool("pdf-to-images", "PDF to Images", "pdf", R.drawable.tool_pdf_to_images),
        SiteTool("pdf-to-text", "PDF to Text", "pdf", R.drawable.tool_pdf_text),
        SiteTool("image-compressor", "Image Compressor", "images", R.drawable.tool_shrink),
        SiteTool("remove-image-metadata", "EXIF Viewer & Remover", "images", R.drawable.tool_eraser),
        SiteTool("heic-raw-converter", "HEIC & RAW Converter", "images", R.drawable.tool_heic_raw),
        SiteTool("image-to-text", "Image to Text (OCR)", "images", R.drawable.tool_ocr),
        SiteTool("background-remover", "Background Remover", "images", R.drawable.tool_cutout),
    )
}
