# Why PdfBox-Android

Android can draw PDFs but not change them. Tried on 2026-12-21, on an Android 16 emulator. The code is on the local branch
`evaluate-pdfbox`. Each result was opened again with Android's own reader, which shares no code with PdfBox.

**Good**
- Merging, splitting, rotating, AES-256 passwords, unlocking (RC4 and AES), stamping, forms, text and shrinking pictures work.
- Merging keeps links and bookmarks. Splitting doesn't drag the rest of the file along.
- With its temporary files on disk, 63 MB of scans took at most 59 MB of the 201 MB Java heap, and 3 seconds.
- Apache 2.0 licence. Adds about 2.3 MB to the download, before Android's own splitting.

**Not good**
- No release since January 2023, and no real change since. Fixes in Apache PDFBox after 2.0.27 aren't in it. PDFs come from
  strangers, so this matters. The app has no internet permission, which limits what a bad file could do.
- It asks for Bouncy Castle 1.72, which has known holes, so the build uses a newer one. Check for updates now and then.
- Its own code can't fill in forms with letters that the form's font lacks, such as Japanese. `FormFilling` does that instead, see below.
- It can't read JPEG 2000 pictures, and people report slow or missing text in some files.

**So:** use it, but only in `core/`. Nothing else may import `com.tom_roush`, so our own code can replace it one tool at a time. The iOS app has such code for Compress, Redact, Unlock and Forms (`TinyBenchCore`), and is the place to start.

`PageCopy` replaces PdfBox's own `Splitter`. A page that anything still points at gets saved, and forms, links, tags and scripts
can all point at pages, so a deleted page could stay in the file unseen. `PageCopy` only takes along what is known to be safe,
and `PagesPdfTest` looks through the whole new file for what was deleted.

`PdfStamper` lets Android draw numbers and watermarks in a PDF of its own, and puts those on the pages. That way any language works.
A page that leaves its drawing state open is wrapped first, or it would move or hide what comes after it.

`SearchablePdf` writes the words of a scan with PdfBox itself, as invisible text (render mode 3) in Helvetica, each as wide as the word in the picture. That font has every letter of the four languages that can be read, so nothing is embedded. A language with other letters needs a font that goes along.

`PdfCompressor` only touches pictures. It never converts their numbers, compares how pages look before and after, and leaves a kind of
picture alone if that differs. Android cannot write grey JPEGs, so `GrayJpeg` does.

`PdfText` reads with PdfBox, which gets letters right but not the order of right-to-left words, nor Korean spaces. `LineOrder.kt` does
those. Scans are recognised as pages that a picture covers, and are named in the result.

`PdfRedactor` never edits a file to hide something. It writes a new one: a page with a box becomes a picture, and `PageKeeper` and `KeptNotes`
copy the others from lists of what may come along. Then `RedactionCheck` reads the new file, and if anything isn't certain nobody gets it.
When you add something to those lists, add a place to `SecretSample` in the tests too.

`PdfForm` reads forms and `FormFilling` fills them in, not PdfBox's own form code. Android draws each value (`FieldPaint`, `Drawings`),
so any language works. Android's reader shows form fields but no other notes, so a signature that is put on a field is saved as a button
that does nothing. Otherwise it would be hidden behind the field.
