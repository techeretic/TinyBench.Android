package tools.tinybench.android.core

import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import java.io.File

/** Puts a password on a PDF, or takes it off. */
object PdfLocks {
    /** The most a PDF password can hold. */
    private const val LONGEST = 127

    /** Some PDF apps can't open files whose password has accents or other scripts, even though the standard allows them. */
    fun accepts(password: String) = password.length in 1..LONGEST && password.all { it in ' '..'~' }

    /** Saves a copy that needs [password] to open, with AES-256. */
    fun protect(file: File, password: String, to: File): PdfSummary = PdfFiles.writing(listOf(to)) {
        require(accepts(password))
        val pages = PdfFiles.open(file, scratch = to).use { document ->
            if (document.isEncrypted) throw PdfProblem(PdfProblem.Kind.PROTECTED)
            document.protect(StandardProtectionPolicy(password, password, AccessPermission()).apply { encryptionKeyLength = 256 })
            PdfFiles.save(document, to)
            document.numberOfPages
        }
        // Opened the way a reader would, so nobody ends up with a file that is broken or not protected.
        val isLocked = inspect(to).isLocked
        val opened = PdfFiles.load(to, password).use { it.numberOfPages }
        if (!isLocked || opened != pages) throw PdfProblem(PdfProblem.Kind.COULD_NOT_SAVE)
        PdfSummary(pages, to.length(), isEncrypted = true, isLocked = true)
    }

    /** Says whether a PDF needs a password, only has limits set by its owner, or neither. */
    fun inspect(file: File): PdfSummary = try {
        PdfFiles.load(file).use { document ->
            if (document.numberOfPages == 0) throw PdfProblem(PdfProblem.Kind.EMPTY)
            PdfSummary(document.numberOfPages, file.length(), isEncrypted = document.isEncrypted)
        }
    } catch (e: PdfProblem) {
        when {
            e.kind == PdfProblem.Kind.PROTECTED -> PdfSummary(0, file.length(), isEncrypted = true, isLocked = true)
            e.kind == PdfProblem.Kind.UNREADABLE && hasOtherLock(file) -> throw PdfProblem(PdfProblem.Kind.UNKNOWN_LOCK, e)
            else -> throw e
        }
    }

    /** [hadLimits] if the owner didn't allow everything, such as printing or copying. The copy has no such limits. */
    data class Unlocked(val summary: PdfSummary, val hadLimits: Boolean, val brokeSignature: Boolean)

    /** [password] can be the one to open it, or the owner's. It is empty for a PDF that only has limits. */
    fun unlock(file: File, password: String, to: File): Unlocked = PdfFiles.writing(listOf(to)) {
        val document = try {
            PdfFiles.load(file, password, to)
        } catch (e: PdfProblem) {
            throw if (e.kind == PdfProblem.Kind.PROTECTED) PdfProblem(PdfProblem.Kind.WRONG_PASSWORD, e) else e
        }
        document.use {
            val allowed = document.encryption?.let { AccessPermission(it.permissions) }
            val hadLimits = allowed != null && !(
                allowed.canPrint() && allowed.canModify() && allowed.canExtractContent() && allowed.canModifyAnnotations() &&
                    allowed.canFillInForm() && allowed.canAssembleDocument()
                )
            val isSigned = PdfFiles.isSigned(document)
            document.isAllSecurityToBeRemoved = true
            PdfFiles.save(document, to)
            val summary = PdfFiles.inspect(to)
            if (summary.isEncrypted || summary.pages != document.numberOfPages) throw PdfProblem(PdfProblem.Kind.COULD_NOT_SAVE)
            Unlocked(summary, hadLimits, isSigned)
        }
    }

    /** Locked to a certificate, or to one app, which no password can open. */
    private fun hasOtherLock(file: File): Boolean = file.bufferedReader(Charsets.ISO_8859_1).useLines { lines ->
        lines.any { "/Adobe.PubSec" in it || "/EBX_HANDLER" in it || "/Adobe.APS" in it || "/FOPN_" in it }
    }
}
