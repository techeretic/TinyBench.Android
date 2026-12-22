package tools.tinybench.android

import java.io.File

/**
 * Ported from the iOS app. Every kind of form field, on three pages: upright, turned right with a field that is turned back, and
 * cropped. Some have pictures of what they say, as most apps save them, and some don't. The second page also has a link, and
 * there is a bookmark for the third.
 */
class FormSample private constructor() {
    private val objects = MutableList(6) { "" }

    private fun add(value: String): Int { objects += value; return objects.size }
    private fun stream(about: String, text: String) = add("<< $about /Length ${text.length} >>\nstream\n$text\nendstream")

    /** The box is its left and bottom sides, width and height. */
    private fun widget(page: Int, left: Int, bottom: Int, width: Int, height: Int, about: String) = add(
        "<< /Type /Annot /Subtype /Widget /P $page 0 R /Rect [$left $bottom ${left + width} ${bottom + height}] ${if ("/F " in about) "" else "/F 4"} $about >>",
    )

    private fun make(signed: Boolean, form: String) {
        val font = add("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>")
        val words = stream("", "BT /Helv 20 Tf 120 360 Td (Form page) Tj ET")
        val ticked = stream("/Type /XObject /Subtype /Form /BBox [0 0 16 16]", "0 0.5 0 rg 3 3 10 10 re f")
        val off = stream("/Type /XObject /Subtype /Form /BBox [0 0 16 16]", "0.5 G 1 1 14 14 re S")
        val look = "/DA (/Helv 12 Tf 0 0 1 rg)"
        fun signs(state: String) = "/AP << /N << /$state $ticked 0 R /Off $off 0 R >> >>"
        fun list(numbers: List<Int>) = "[${numbers.joinToString(" ") { "$it 0 R" }}]"

        val first = mutableListOf(
            widget(3, 40, 320, 200, 20, "/FT /Tx /T (full_name) /TU (Your name) $look /Ff 2 /MK << /BC [0] /BG [1 1 0.8] >>"),
            widget(3, 40, 290, 200, 20, "/FT /Tx /T (city) /V (Utrecht) $look"),
            widget(3, 40, 220, 200, 60, "/FT /Tx /T (notes) /Ff 4096 /DA (/Helv 0 Tf 0 g)"),
            widget(3, 40, 190, 120, 20, "/FT /Tx /T (code) /Ff 16777216 /MaxLen 6 $look"),
            widget(3, 180, 190, 60, 20, "/FT /Tx /T (number) /Ff 1 /V (A-17) $look"),
            widget(3, 40, 160, 16, 16, "/FT /Btn /T (agree) ${signs("Yes")} /AS /Off"),
            widget(3, 80, 160, 16, 16, "/FT /Btn /T (plain) /MK << /CA (8) /BC [0] >>"),
            widget(3, 120, 160, 16, 16, "/FT /Btn /T (news) ${signs("On")} /AS /On /V /On"),
            widget(3, 180, 160, 60, 20, "/F 2 /FT /Tx /T (hidden) /V (Hidden) $look"),
        )
        val radio = objects.size + 3
        val sizes = listOf(
            widget(3, 40, 130, 16, 16, "/Parent $radio 0 R ${signs("0")} /AS /Off"),
            widget(3, 80, 130, 16, 16, "/Parent $radio 0 R ${signs("M#E4nn")} /AS /Off"),
        )
        add("<< /FT /Btn /Ff 49152 /T (size) /Kids ${list(sizes)} /Opt [(Small one) (Large one)] >>")
        first += sizes
        first += widget(3, 40, 100, 120, 20, "/FT /Ch /Ff 131072 /T (country) /Opt [[(nl) (Netherlands)] [(jp) <FEFF65E5672C>] (Other)] $look")
        first += widget(3, 180, 80, 80, 46, "/FT /Ch /Ff 2097152 /T (days) /Opt [(Monday) (Tuesday) (Friday)] $look")
        first += widget(
            3, 40, 30, 160, 40, "/FT /Sig /T (signature)" + if (signed) " /V << /Type /Sig /Filter /Adobe.PPKLite /ByteRange [0 1 2 3] /Contents <00> >>" else "",
        )
        // A group whose name is part of its fields' names, and that says what they are.
        val group = objects.size + 3
        val turned = widget(4, 100, 100, 20, 160, "/Parent $group 0 R /T (turned_field[0]) /MK << /R 90 >>")
        val cropped = widget(5, 120, 200, 160, 20, "/Parent $group 0 R /T (cropped)")
        add("<< /FT /Tx /T (group[0]) /Kids ${list(listOf(turned, cropped))} $look >>")
        val link = add("<< /Type /Annot /Subtype /Link /Rect [10 10 60 30] /Dest [5 0 R /Fit] >>")
        val marks = add("<< /Type /Outlines /First ${objects.size + 2} 0 R /Last ${objects.size + 2} 0 R /Count 1 >>")
        add("<< /Title (End) /Parent $marks 0 R /Dest [5 0 R /Fit] >>")

        val page = "/Type /Page /Parent 2 0 R /Contents $words 0 R"
        objects[0] = "<< /Type /Catalog /Pages 2 0 R /AcroForm 6 0 R /Outlines $marks 0 R /Lang (nl) >>"
        objects[1] = "<< /Type /Pages /Kids [3 0 R 4 0 R 5 0 R] /Count 3 /MediaBox [0 0 300 400] /Resources << /Font << /Helv $font 0 R >> >> >>"
        objects[2] = "<< $page /Annots ${list(first)} >>"
        objects[3] = "<< $page /Rotate 90 /Annots ${list(listOf(turned, link))} >>"
        objects[4] = "<< $page /CropBox [100 150 300 400] /Annots ${list(listOf(cropped))} >>"
        val top = first.filter { it !in sizes } + listOf(radio, group)
        objects[5] = "<< /Fields ${list(top)} /DA (/Helv 0 Tf 0 g) /DR << /Font << /Helv $font 0 R >> >> $form >>"
    }

    companion object {
        /** [signed] puts a digital signature in it. [form] is more for the form's own settings. */
        fun write(folder: File, signed: Boolean = false, form: String = "", name: String = "fields.pdf"): File =
            FormSample().let { it.make(signed, form); PdfSamples.write(it.objects, File(folder, name)) }
    }
}
