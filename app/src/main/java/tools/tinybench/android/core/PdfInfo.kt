package tools.tinybench.android.core

import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDDocumentInformation
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Calendar
import java.util.GregorianCalendar

/** What a PDF says about itself, as people see it. The times are in this phone's time zone, to the minute. */
data class PdfInfo(
    val title: String = "", val author: String = "", val subject: String = "", val keywords: String = "", val creator: String = "", val producer: String = "",
    val created: LocalDateTime? = null, val modified: LocalDateTime? = null,
) {
    /** [hasMore] if it says things that aren't among the fields, such as a second copy of them (XMP). */
    data class Found(val info: PdfInfo, val hasMore: Boolean, val hasCopy: Boolean) {
        val isEmpty get() = info == PdfInfo() && !hasMore && !hasCopy
    }

    companion object {
        private val KNOWN = setOf("Title", "Author", "Subject", "Keywords", "Creator", "Producer", "CreationDate", "ModDate")
        /** What apps note about a page or a picture, next to what is on it. */
        private val NOTES = listOf(COSName.METADATA, COSName.getPDFName("PieceInfo"), COSName.getPDFName("LastModified"))

        fun read(file: File): Found = PdfFiles.writing(emptyList()) { PdfFiles.open(file).use(::read) }

        private fun read(document: PDDocument): Found {
            val info = document.documentInformation
            return Found(
                PdfInfo(
                    info.title.orEmpty(), info.author.orEmpty(), info.subject.orEmpty(), info.keywords.orEmpty(), info.creator.orEmpty(), info.producer.orEmpty(),
                    time(info.creationDate), time(info.modificationDate),
                ),
                hasMore = info.metadataKeys.any { it !in KNOWN } || dictionaries(document).any { it !== document.documentCatalog.cosObject && NOTES.any(it::containsKey) },
                hasCopy = document.documentCatalog.cosObject.containsKey(COSName.METADATA),
            )
        }

        /** Saves a copy that says [new], or nothing at all if that is null. The second copy goes too, as it would say something else. */
        fun write(file: File, new: PdfInfo?, to: File): PdfStamper.Result = PdfFiles.writing(listOf(to)) {
            PdfFiles.open(file, scratch = to).use { document ->
                if (document.isEncrypted && !document.currentAccessPermission.canModify()) throw PdfProblem(PdfProblem.Kind.PROTECTED)
                val isSigned = PdfFiles.isSigned(document)
                if (new == null) {
                    document.documentInformation = PDDocumentInformation()
                    for (part in dictionaries(document)) NOTES.forEach(part::removeItem)
                } else {
                    val old = read(document).info
                    document.documentInformation.apply {
                        // Null takes it out.
                        title = new.title.ifBlank { null }
                        author = new.author.ifBlank { null }
                        subject = new.subject.ifBlank { null }
                        keywords = new.keywords.ifBlank { null }
                        creator = new.creator.ifBlank { null }
                        producer = new.producer.ifBlank { null }
                        // One that wasn't changed keeps its seconds and its time zone.
                        if (new.created != old.created) creationDate = calendar(new.created)
                        if (new.modified != old.modified) modificationDate = calendar(new.modified)
                    }
                }
                document.documentCatalog.cosObject.removeItem(COSName.METADATA)
                document.isAllSecurityToBeRemoved = true
                PdfFiles.save(document, to)
                val summary = PdfFiles.inspect(to)
                val made = read(to)
                if (summary.pages != document.numberOfPages || made.hasCopy || (new == null && !made.isEmpty)) throw PdfProblem(PdfProblem.Kind.COULD_NOT_SAVE)
                PdfStamper.Result(summary, isSigned)
            }
        }

        private fun dictionaries(document: PDDocument) = document.document.objects.asSequence().mapNotNull { it.`object` as? COSDictionary }

        private fun time(calendar: Calendar?) = calendar?.let { LocalDateTime.ofInstant(it.toInstant(), ZoneId.systemDefault()).withSecond(0).withNano(0) }
        private fun calendar(time: LocalDateTime?): Calendar? = time?.let { GregorianCalendar.from(it.atZone(ZoneId.systemDefault())) }
    }
}
