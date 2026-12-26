package tools.tinybench.android

import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.ln
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tools.tinybench.android.core.Cover
import tools.tinybench.android.core.IdPhoto
import tools.tinybench.android.core.IdPhoto.Document
import tools.tinybench.android.core.ImageResizer
import tools.tinybench.android.core.Model
import tools.tinybench.android.core.Spot
import tools.tinybench.android.core.SpotFinder
import tools.tinybench.android.core.Upscaler

/** Many numbers are those of the website's own tests. */
class ModelToolsTest {
    private fun spot(x: Int, y: Int, width: Int, height: Int, score: Float = 1f, kind: Spot.Kind = Spot.Kind.FACE) =
        Spot(x.toFloat(), y.toFloat(), width.toFloat(), height.toFloat(), kind, score)

    @Test fun modelsComeFromOneFixedVersion() {
        for (model in Model.entries) {
            assertTrue(model.address, Regex("https://huggingface\\.co/pshetye/[\\w.-]+/resolve/[0-9a-f]{40}/[\\w.-]+\\.onnx\\?download=true").matches(model.address))
            assertEquals(64, model.sha256.length)
        }
        assertEquals(Model.entries.size, Model.entries.map { it.sha256 }.toSet().size)
    }

    @Test fun halvesOfOneFaceBecomeOne() {
        val made = Spot.merged(listOf(spot(0, 0, 50, 50, 0.8f), spot(10, 0, 50, 60, 0.9f), spot(200, 200, 20, 20, 0.7f), spot(20, 10, 10, 10, 0.75f)))
        assertEquals(listOf(spot(0, 0, 60, 60, 0.9f), spot(200, 200, 20, 20, 0.7f)), made)
    }

    @Test fun looksAtTheWholePhotoAndThenAtParts() {
        assertEquals(listOf(SpotFinder.Look(0f, 0f, 1f)), SpotFinder.looks(640, 640, 640, 640, 2400))
        val looks = SpotFinder.looks(2400, 1600, 640, 640, 2400)
        // Every pixel is in one of the parts.
        val parts = looks.drop(1)
        for (x in 0 until 2400 step 7) for (y in 0 until 1600 step 7) assertTrue("$x, $y", parts.any { x >= it.x && x < it.x + 640 && y >= it.y && y < it.y + 640 })
        assertTrue(parts.all { it.x <= 2400 - 640 && it.y <= 1600 - 640 })
    }

    @Test fun readsFacesFromWhatTheModelSays() {
        val made = listOf(8, 16, 32).flatMap { cell ->
            val all = (640 / cell) * (640 / cell)
            listOf("cls_$cell" to FloatArray(all), "obj_$cell" to FloatArray(all), "bbox_$cell" to FloatArray(all * 4), "kps_$cell" to FloatArray(all * 10))
        }.toMap()
        // In the grid of 16: the third column of the second row.
        val at = 640 / 16 + 2
        made.getValue("cls_16")[at] = 0.9f; made.getValue("obj_16")[at] = 0.9f
        floatArrayOf(0.5f, 0.5f, ln(4f), ln(6f)).copyInto(made.getValue("bbox_16"), at * 4)
        made.getValue("kps_16")[at * 10] = 1f
        made.getValue("cls_8")[0] = 0.5f; made.getValue("obj_8")[0] = 0.5f
        val face = SpotFinder.faces(made).single()
        assertEquals(8f, face.x, 0.01f); assertEquals(-24f, face.y, 0.01f)
        assertEquals(64f, face.width, 0.01f); assertEquals(96f, face.height, 0.01f)
        assertEquals(0.9f, face.score, 0.001f)
        assertEquals(listOf(48f, 16f, 32f, 16f), face.points.take(4))
    }

    @Test fun readsPlatesFromWhatTheModelSays() {
        val count = SpotFinder.starts.size / 4
        assertEquals(4385, count)
        val place = FloatArray(count * 14); val isPlate = FloatArray(count * 2); val fit = FloatArray(count)
        isPlate[1] = 1f; fit[0] = 0.81f
        // Its corners, 10 pixels to every side of the middle, which is 4, 4.
        for ((corner, at) in listOf(4, 6, 10, 12).withIndex()) { place[at] = if (corner % 2 == 0) -10f else 10f; place[at + 1] = if (corner < 2) -10f else 10f }
        // And one that is larger than the picture.
        isPlate[3] = 1f; fit[1] = 1f
        for ((corner, at) in listOf(4, 6, 10, 12).withIndex()) { place[14 + at] = if (corner % 2 == 0) -500f else 500f; place[14 + at + 1] = if (corner < 2) -90f else 90f }
        val plate = SpotFinder.plates(mapOf("loc" to place, "conf" to isPlate, "iou" to fit)).single()
        assertEquals(0.9f, plate.score, 0.001f)
        assertEquals(-6f, plate.x, 0.01f); assertEquals(-6f, plate.y, 0.01f); assertEquals(20f, plate.width, 0.01f); assertEquals(20f, plate.height, 0.01f)
    }

    @Test fun coversMoreThanTheFaceAndLeavesFewPixels() {
        assertEquals(spot(82, 82, 136, 136), Cover.around(spot(100, 100, 100, 100), 1000f, 1000f))
        assertEquals(0f, Cover.around(spot(5, 5, 100, 100), 1000f, 1000f).x)
        val own = spot(10, 10, 20, 20, kind = Spot.Kind.OWN)
        assertEquals(own, Cover.around(own, 1000f, 1000f))
        assertEquals(listOf(12, 6, 3), listOf(0, 70, 100).map { Cover(strength = it).cells(1000) })
        assertEquals(3, Cover(strength = 0).cells(9))
        assertEquals(1, Cover().cells(1))
    }

    @Test fun plansHowLargeAnImageBecomes() {
        val large = Upscaler.plan(6000, 4000, 2)
        assertTrue(large.isCapped)
        assertTrue(large.to.width * large.to.height <= Upscaler.MOST)
        assertEquals(ceil(large.to.width / 2.0).toInt(), large.from.width)
        assertEquals(Upscaler.Plan(ImageResizer.Size(1000, 1000), ImageResizer.Size(4000, 4000), false), Upscaler.plan(1000, 1000, 4))
        assertEquals(Upscaler.Plan(ImageResizer.Size(800, 600), ImageResizer.Size(1600, 1200), false), Upscaler.plan(800, 600, 2))
        assertEquals(1, Upscaler.plan(1, 1, 4).tiles)
    }

    @Test fun tilesRepeatTheEdgesAndGiveBackTheirOwnPart() {
        val colors = IntArray(6) { 0xFF shl 24 or (it * 10 shl 16) or (100 shl 8) or 200 }
        val tile = Upscaler.tile(colors, 3, 2, -Upscaler.EDGE, -Upscaler.EDGE)
        val all = Upscaler.TILE * Upscaler.TILE
        assertEquals(0f, tile[0], 0f)
        assertEquals(50 / 255f, tile[all - 1], 1e-6f)
        assertEquals(100 / 255f, tile[all], 1e-6f)
        assertEquals(200 / 255f, tile[2 * all], 1e-6f)
        val side = Upscaler.TILE * 4
        val made = FloatArray(3 * side * side)
        val first = Upscaler.EDGE * 4 * side + Upscaler.EDGE * 4
        made[first] = 1f; made[side * side + first] = 0.5f; made[2 * side * side + first] = 3f; made[first + side + 1] = -1f
        assertEquals(listOf(0xFFFF80FF.toInt(), 0xFF000000.toInt(), 0xFF000000.toInt(), 0xFF000000.toInt()), Upscaler.pixels(made, 2, 2).toList())
    }

    private val face = IdPhoto.Face(500.0, 400.0, 0.0, 550.0, 250.0)

    @Test fun documentsHaveTheirExactSizes() {
        assertEquals(
            listOf(600 to 600, 413 to 531, 413 to 531, 413 to 531, 600 to 600, 591 to 827, 390 to 567), Document.entries.map { it.wide to it.tall },
        )
        for (one in Document.entries) assertTrue(one.slug, one.head.endInclusive < one.height && (one.eyes != null || one.top != null))
    }

    @Test fun putsTheHeadWhereTheDocumentWantsIt() {
        val us = IdPhoto.place(face, Document.US)
        assertEquals(30.16, us.headMm, 0.05); assertEquals(31.75, us.eyesMm, 0.05); assertEquals(300.0, us.eyeX, 0.0)
        val uk = IdPhoto.place(face.copy(angle = 0.05), Document.UK, 100, 1.0)
        assertEquals(5.5, uk.topMm, 0.05); assertEquals(-0.05, uk.rotate, 0.0)
        for (one in Document.entries) assertTrue(one.slug, IdPhoto.checks(IdPhoto.place(face, one), one, face, IdPhoto.Facts(0.0, 0.0, false)).none { it.isRight == false })
    }

    @Test fun findsTheEyesAndTheTopOfTheHead() {
        val points = listOf(60f, 52f, 20f, 48f, 40f, 70f, 25f, 90f, 55f, 90f)
        assertEquals(IdPhoto.Eyes(40.0, 50.0, atan2(4.0, 40.0), hypot(40.0, 4.0)), IdPhoto.eyes(spot(0, 0, 80, 100).copy(points = points)))
        // One hair above the head doesn't count.
        val head = { x: Int, y: Int -> if (y >= 10 && x in 30 until 70 || x == 50 && y > 3) 255 else 0 }
        assertEquals(10, IdPhoto.crown(head, 35, 65, 90))
        assertNull(IdPhoto.crown(head, 35, 65, 5))
    }

    @Test fun saysWhatIsWrongWithAPhoto() {
        val tilted = face.copy(angle = Math.toRadians(12.0))
        val placed = IdPhoto.place(tilted, Document.US).copy(scale = 2.5)
        val wrong = IdPhoto.checks(placed, Document.US, tilted, IdPhoto.Facts(0.3, 0.4, true)).filter { it.isRight == false }.map { it.text }
        assertEquals(listOf(R.string.check_tilted, R.string.check_turned, R.string.check_shadow, R.string.check_small, R.string.check_crown), wrong)
    }

    @Test fun fillsASheet() {
        val gaps = listOf(47, 24, 0)
        val square = IdPhoto.layout(1800, 1200, 600, 600, gaps)
        assertEquals(6 to 0, square.places.size to square.gap)
        val small = IdPhoto.layout(1800, 1200, 413, 531, gaps)
        assertEquals(8, small.places.size)
        assertTrue(small.places.all { (x, y) -> x >= 0 && y >= 0 && x + 413 <= 1800 && y + 531 <= 1200 })
    }

    @Test fun writesTheSizeOnPaperInAJpeg() {
        fun bytes(vararg all: Int) = ByteArray(all.size) { all[it].toByte() }
        val with = IdPhoto.withDensity(bytes(0xFF, 0xD8, 0xFF, 0xE0, 0, 16, 0x4A, 0x46, 0x49, 0x46, 0, 1, 1, 0, 0, 1, 0, 1, 0, 0, 0xFF, 0xD9))
        assertEquals(bytes(1, 1, 44, 1, 44).toList(), with.slice(13..17))
        val without = IdPhoto.withDensity(bytes(0xFF, 0xD8, 0xFF, 0xDB, 0, 2, 0xFF, 0xD9))
        assertEquals(bytes(1, 1, 44, 1, 44).toList(), without.slice(13..17))
        assertEquals(bytes(0xFF, 0xDB, 0, 2, 0xFF, 0xD9).toList(), without.drop(20))
        assertFalse(without.size != 8 + 18)
    }
}
