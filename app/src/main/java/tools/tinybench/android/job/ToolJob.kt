package tools.tinybench.android.job

import tools.tinybench.android.desk.HandOver
import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Build
import android.view.DragAndDropPermissions
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tools.tinybench.android.R
import tools.tinybench.android.core.NoiseMix
import tools.tinybench.android.core.ColorTable
import tools.tinybench.android.core.Collage
import tools.tinybench.android.core.BackgroundRemover
import tools.tinybench.android.core.FileName
import tools.tinybench.android.core.FormField
import tools.tinybench.android.core.ImageCompressor
import tools.tinybench.android.core.ImageDetails
import tools.tinybench.android.core.ImageFiles
import tools.tinybench.android.core.ImageFormat
import tools.tinybench.android.core.ImageProblem
import tools.tinybench.android.core.ImageResizer
import tools.tinybench.android.core.ImageTiles
import tools.tinybench.android.core.ImageSummary
import tools.tinybench.android.core.ImagesToPdf
import tools.tinybench.android.core.PageArrangement
import tools.tinybench.android.core.PageSize
import tools.tinybench.android.core.PdfCompressor
import tools.tinybench.android.core.PdfFiles
import tools.tinybench.android.core.PdfInfo
import tools.tinybench.android.core.PdfLocks
import tools.tinybench.android.core.PdfPages
import tools.tinybench.android.core.PdfProblem
import tools.tinybench.android.core.PdfRedactor
import tools.tinybench.android.core.PdfSearch
import tools.tinybench.android.core.PdfSummary
import tools.tinybench.android.core.PdfText
import tools.tinybench.android.core.PdfToImages
import tools.tinybench.android.core.PdfToImages.Resolution
import tools.tinybench.android.core.RangeProblem
import tools.tinybench.android.core.PhotoCrop
import tools.tinybench.android.core.PhotoText
import tools.tinybench.android.core.SearchablePdf
import tools.tinybench.android.core.SignablePdf
import tools.tinybench.android.core.TextSummary
import tools.tinybench.android.core.Watermark
import tools.tinybench.android.core.Workspace
import tools.tinybench.android.core.IdPhoto
import tools.tinybench.android.core.Model
import tools.tinybench.android.core.Spot
import tools.tinybench.android.core.SpotFinder
import tools.tinybench.android.core.Upscaler

/** A file to look at: something that was added, or a result with the photo it was made from. */
data class ViewedFile(
    val file: File, val name: String, val original: File? = null, val isPdf: Boolean = false, val page: Int = 0,
    val isText: Boolean = false,
    /** Starts with what the photo says about itself. */
    val showsDetails: Boolean = false,
    /** Opens it, if it was just protected. */
    val password: String? = null,
)

/** One job with one tool, from choosing files to the finished ones. */
class ToolJob(val kind: ToolKind, private val context: Context, parent: CoroutineScope) {
    private val say = Terms(context)
    sealed interface State {
        data object Reading : State
        data class Photo(val summary: ImageSummary) : State
        data class Pdf(val summary: PdfSummary) : State
        data class Failed(@param:StringRes val reason: Int) : State
    }

    data class Item(
        val name: String,
        val id: String = UUID.randomUUID().toString(),
        val file: File? = null,
        val state: State = State.Reading,
        val thumbnail: Bitmap? = null,
        /** Why the last run couldn't do this one. */
        @param:StringRes val trouble: Int? = null,
    ) {
        val isReady get() = state is State.Photo || state is State.Pdf
        /** Nobody can look at a PDF that still needs its password. */
        val isLocked get() = (state as? State.Pdf)?.summary?.isLocked == true
    }

    data class Output(
        val file: File,
        val mime: String,
        val thumbnail: Bitmap?,
        /** What it was made from, when that is one file. */
        val source: File? = null,
        val pages: Int? = null,
        val image: ImageSummary? = null,
        /** A photo that got another size, so the new one is worth telling. */
        val isResized: Boolean = false,
        val text: TextSummary? = null,
        /** The numbers of pages that are only pictures, so their text is missing. */
        val scans: List<Int> = emptyList(),
        @param:StringRes val note: Int? = null,
        /** Something to know before the original goes. */
        @param:StringRes val warning: Int? = null,
        /** What is gone, and what is still there. */
        val redaction: PdfRedactor.Result? = null,
        /** What was read to make it searchable. */
        val reading: SearchablePdf.Result? = null,
        val password: String? = null,
        val id: String = UUID.randomUUID().toString(),
    ) {
        val bytes = file.length()
        val sourceBytes = source?.length()
        /** Before Android 15, nothing in the system can show a PDF with a password. */
        val canBeViewed get() = password == null || Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM
    }

    /** What the choices come down to. */
    sealed interface Plan {
        /** Files to make, or pages to turn. */
        data class Count(val count: Int) : Plan
        data class Wrong(val problem: RangeProblem, val file: String) : Plan
    }

    /** [missed] is how many files could not be done, when others could. Then [text] is not shown. */
    data class Problem(@param:StringRes val text: Int, val missed: Int = 0)

    val items = mutableStateListOf<Item>()
    val outputs = mutableStateListOf<Output>()
    var options by mutableStateOf(ToolOptions(watermark = Watermark(text = say.of("CONFIDENTIAL"))))
    var problem by mutableStateOf<Problem?>(null)
    /** Kept here and not on the screen, which Android makes again when the phone turns. */
    var viewing by mutableStateOf<ViewedFile?>(null)
    /** What was opened, unless it is gone or done with. */
    val viewed get() = viewing?.takeIf { shown -> if (isFinished) outputs.any { it.file == shown.file } else items.any { it.file == shown.file } }
    /** On a wide screen something is always shown. */
    val viewedOrFirst get() = viewed ?: if (isFinished) outputs.firstOrNull { it.canBeViewed }?.let(::viewed) else items.firstNotNullOfOrNull(::viewed)

    fun viewed(output: Output) = ViewedFile(
        output.file, output.file.name, output.source, output.pages != null, isText = output.text != null, showsDetails = kind == ToolKind.DETAILS, password = output.password,
    )

    /** Null if it can't be shown. */
    fun viewed(item: Item) = item.file?.takeIf { item.isReady && !item.isLocked }
        ?.let { ViewedFile(it, item.name, isPdf = item.state is State.Pdf, showsDetails = kind == ToolKind.DETAILS) }

    /** Files that were dragged here. The right to read them ends once they are copied. */
    fun drop(uris: List<Uri>, permissions: DragAndDropPermissions?) {
        val copies = add(uris)
        scope.launch { try { copies.joinAll() } finally { permissions?.release() } }
    }
    var isWorking by mutableStateOf(false)
        private set
    var done by mutableIntStateOf(0)
        private set
    /** How far it is with the file it is working on, from 0 to 1. */
    var part by mutableFloatStateOf(0f)
        private set
    val pages get() = items.sumOf { (it.state as? State.Pdf)?.summary?.pages ?: 0 }
    val isFinished get() = outputs.isNotEmpty()
    /** Other tools that can go on with the results. */
    val next get() = if (outputs.any { it.password != null }) emptyList() else ToolKind.fitting(outputs.map { it.mime }) - kind
    val canRun get() = !isWorking && items.size >= kind.fewest && items.all { it.isReady } && when (kind) {
        ToolKind.COVER_FACES -> covering?.isLooking == false
        ToolKind.UPSCALE -> missing.isEmpty()
        ToolKind.ID_PHOTO -> posing != null
        ToolKind.SPLIT, ToolKind.ROTATE, ToolKind.PDF_TO_IMAGES, ToolKind.NUMBERS, ToolKind.WATERMARK -> (plan as? Plan.Count)?.let { it.count > 0 } == true
        ToolKind.ORGANIZE -> arrangement != null
        ToolKind.REDACT -> redacting?.items?.all?.isNotEmpty() == true
        ToolKind.RESIZE -> items.all { item -> (item.state as? State.Photo)?.summary?.let { options.resized(it.width, it.height) } != null }
        ToolKind.FIT -> options.limits != null
        ToolKind.TILES -> if (isOrdered) items.size > 1 && options.tiling.joined(photoSizes) != null else photoSizes.any { (options.tiling.tiles(it.width, it.height)?.size ?: 0) in 1..ImageTiles.MOST }
        ToolKind.COLLAGE -> collage != null
        ToolKind.BEAUTIFY -> styling != null
        ToolKind.PICK_COLORS -> picking?.main?.isNotEmpty() == true
        ToolKind.MARK -> !options.mark.isEmpty(logo != null)
        ToolKind.COMPARE -> comparing?.let { it.found != null && it.ssim != null } == true
        ToolKind.PDF_INFO -> info != foundInfo?.info
        ToolKind.SIGN -> signing?.let { it.isChanged && it.undrawable == null } == true
        ToolKind.PROTECT -> PdfLocks.accepts(options.password) && options.password == options.repeated
        ToolKind.UNLOCK -> lock == Lock.LIMITS || (lock == Lock.PASSWORD && options.password.isNotEmpty())
        else -> true
    }

    val canWipe get() = !isWorking && foundInfo?.isEmpty == false
    private var isWiping = false

    /** What Unlock PDF has to undo. */
    enum class Lock { PASSWORD, LIMITS, NOTHING }

    /** Null before the file is read, and for other tools. */
    val lock: Lock? get() {
        val summary = (items.firstOrNull()?.state as? State.Pdf)?.summary
        return when {
            kind != ToolKind.UNLOCK || summary == null -> null
            summary.isLocked -> Lock.PASSWORD
            summary.isEncrypted -> Lock.LIMITS
            else -> Lock.NOTHING
        }
    }

    /** The last password that was typed didn't open the PDF. */
    var isWrongPassword by mutableStateOf(false)
        private set

    /** The first one that can be read, to show what a tool will do to it. */
    val firstPdf: Pair<File, Int>? get() = items.firstNotNullOfOrNull { item ->
        (item.state as? State.Pdf)?.let { state -> item.file?.let { it to state.summary.pages } }
    }

    /** The pages of the one file, while someone rearranges them. */
    var arrangement by mutableStateOf<PageArrangement?>(null)

    /** The boxes on the pages of the one file. */
    var redacting by mutableStateOf<Redacting?>(null)

    /** What is put on the pages of the one file, and in its form. */
    var signing by mutableStateOf<Signing?>(null)

    /** What is cut from the one photo. */
    var crop by mutableStateOf<PhotoCrop?>(null)

    /** The one face that becomes a passport photo. */
    var posing by mutableStateOf<Posing?>(null)
        private set

    /** The two photos that are compared. */
    var comparing by mutableStateOf<Comparing?>(null)
        private set

    private val collaging = if (kind == ToolKind.COLLAGE) Collaging() else null
    /** Null until two photos are there. */
    val collage get() = collaging?.takeIf { it.pieces.size > 1 }

    /** What Add Text & Watermark puts on photos, unless that is text. */
    var logo by mutableStateOf<Logo?>(null)
        private set
    class Logo(val name: String, val picture: Bitmap)

    suspend fun pickLogo(uri: Uri) {
        val file = bringIn(uri) ?: return
        val picture = withContext(Dispatchers.IO) { runCatching { ImageFiles.picture(file, WORKING) }.getOrNull() }
        if (picture == null) problem = Problem(R.string.cant_read) else logo = Logo(file.name, picture)
    }

    /** The one photo that colors are picked from. */
    var picking by mutableStateOf<Picking?>(null)
        private set

    /** The one screenshot that is made ready to share. */
    var styling by mutableStateOf<Styling?>(null)
        private set

    /** The one photo, small enough to work on. */
    var preview by mutableStateOf<Bitmap?>(null)
        private set

    /** What the one file says about itself, and what someone made of it. */
    var info by mutableStateOf<PdfInfo?>(null)
    var foundInfo by mutableStateOf<PdfInfo.Found?>(null)
        private set

    /** How many files or pages these choices come to, or what is wrong with them. Null before any file is read. */
    val plan: Plan? get() {
        var total: Int? = null
        for (item in items) {
            val summary = (item.state as? State.Pdf)?.summary ?: continue
            try {
                val count = when (kind) {
                    ToolKind.SPLIT -> options.split.parts(summary.pages).size
                    ToolKind.ROTATE -> options.turned.pages(summary).size
                    ToolKind.PDF_TO_IMAGES -> options.pictured(summary.pages).size
                    ToolKind.NUMBERS -> (options.numbering ?: return null).pages(summary.pages).size
                    ToolKind.WATERMARK -> if (options.watermark.problem == null) summary.pages else return null
                    else -> return null
                }
                total = (total ?: 0) + count
            } catch (e: RangeProblem) {
                return Plan.Wrong(e, item.name)
            }
        }
        return total?.let { Plan.Count(it) }
    }
    /** For Redact PDF, from Find Personal Info: what to box as soon as the PDF is read. */
    var boxes: HandOver? = null
    private val workspace = Workspace(context)
    private val scope = CoroutineScope(parent.coroutineContext + SupervisorJob(parent.coroutineContext.job))
    private val editor = if (kind == ToolKind.EDIT_PHOTO) Editing(scope, File(context.filesDir, "looks.txt")) { problem = Problem(describe(it)) } else null
    /** Photos whose light and colors are changed. */
    val editing get() = editor?.takeIf { it.photos.isNotEmpty() }
    private val cleaner = if (kind == ToolKind.REMOVE_NOISE) Cleaning(scope) { problem = Problem(describe(it)) } else null
    private val shelf = ModelShelf.of(context)
    private val coverer = if (kind == ToolKind.COVER_FACES) Covering(scope, shelf) { problem = Problem(describe(it)) } else null
    /** Photos in which faces are covered. */
    val covering get() = coverer?.takeIf { it.photos.isNotEmpty() }

    /** Models that this tool needs, and that nobody has given to the app yet. */
    val missing: List<Model> get() = when (kind) {
        ToolKind.COVER_FACES -> if (coverer?.findsPlates == true) listOf(Model.FACES, Model.PLATES) else listOf(Model.FACES)
        ToolKind.UPSCALE -> listOf(options.upscaler.model)
        ToolKind.ID_PHOTO -> listOf(Model.FACES)
        else -> emptyList()
    }.filter { it !in shelf.ready }

    /** Takes a model that someone downloaded, and goes on with what was waiting for it. */
    suspend fun takeModel(uri: Uri, wanted: Model) {
        try {
            val taken = shelf.take(uri, context.contentResolver)
            if (taken != wanted) problem = Problem(R.string.other_model)
            coverer?.look()
            if (kind == ToolKind.ID_PHOTO && posing == null && missing.isEmpty()) items.firstOrNull { it.state is State.Photo }?.let { pose(it) }
        } catch (e: ModelShelf.Problem) {
            problem = Problem(
                when (e.kind) {
                    ModelShelf.Problem.Kind.UNREADABLE -> R.string.cant_read
                    ModelShelf.Problem.Kind.WRONG_FILE -> R.string.wrong_model
                    ModelShelf.Problem.Kind.NO_ROOM -> R.string.no_room_for_model
                },
            )
        }
    }

    /** For a photo that was chosen before the model was there. */
    private fun pose(item: Item) {
        val file = item.file ?: return
        val state = item.state
        update(item.id) { it.copy(state = State.Reading) }
        scope.launch {
            try {
                val found = findFace(file)
                update(item.id) { it.copy(state = state) }
                if (items.any { it.id == item.id }) posing = Posing(found)
            } catch (e: ImageProblem) {
                update(item.id) { it.copy(state = State.Failed(describe(e))) }
            }
        }
    }

    private suspend fun findFace(file: File): IdPhoto.Found = withContext(Dispatchers.Default) {
        if (!ImageFiles.fits(ImageFiles.inspect(file), BackgroundRemover.LONGEST, memory())) throw ImageProblem(ImageProblem.Kind.TOO_BIG)
        val photo = ImageFiles.picture(file, BackgroundRemover.LONGEST)
        SpotFinder(shelf.file(Model.FACES), Spot.Kind.FACE).use { finder -> BackgroundRemover(context).use { IdPhoto.find(photo, finder, it) { ensureActive() } } }
    }

    /** Photos that lose their noise. */
    val cleaning get() = cleaner?.takeIf { it.photos.isNotEmpty() }
    private var running: Job? = null

    /** Ends the job. Its files go once nothing uses them any more. */
    fun close() {
        scope.coroutineContext.job.invokeOnCompletion { workspace.delete() }
        scope.cancel()
    }

    /** Copies the files in and reads them. Slow files don't hold up the others. */
    fun add(uris: List<Uri>): List<Job> {
        if (kind.takesOne && uris.isNotEmpty()) {
            items.clear()
            arrangement = null
            redacting = null
            signing = null
            info = null
            crop = null
            picking = null
            styling = null
            posing = null
            preview = null
            foundInfo = null
            forgetPassword()
        }
        val room = (kind.most - items.size).coerceAtLeast(0)
        if (uris.size > room) problem = Problem(R.string.too_many)
        return uris.take(room).map(::add)
    }

    private fun add(uri: Uri): Job {
        val item = Item(name = "")
        items += item
        return scope.launch {
            try {
                val name = withContext(Dispatchers.IO) { workspace.nameOf(uri) }
                update(item.id) { it.copy(name = name) }
                val file = withContext(Dispatchers.IO) { workspace.bringIn(uri, name) }
                val state = withContext(Dispatchers.IO) {
                    when {
                        kind == ToolKind.UNLOCK -> State.Pdf(PdfLocks.inspect(file))
                        kind.takesPdfs -> State.Pdf(PdfFiles.inspect(file).also { if (kind == ToolKind.PROTECT && it.isEncrypted) throw PdfProblem(PdfProblem.Kind.PROTECTED) })
                        else -> State.Photo(ImageFiles.inspect(file))
                    }
                }
                val opened = if (kind == ToolKind.SIGN) withContext(Dispatchers.IO) { SignablePdf.open(file) } else null
                val large = if (kind == ToolKind.CROP) withContext(Dispatchers.IO) { ImageFiles.picture(file, WORKING) } else null
                val pointed = if (kind == ToolKind.PICK_COLORS) withContext(Dispatchers.IO) {
                    val photo = ImageFiles.inspect(file)
                    if (!ImageFiles.fits(photo, Picking.LONGEST, memory())) throw ImageProblem(ImageProblem.Kind.TOO_BIG)
                    Picking(name, ImageFiles.picture(file, Picking.LONGEST), maxOf(photo.width, photo.height) > Picking.LONGEST)
                } else null
                val shot = if (kind == ToolKind.BEAUTIFY) withContext(Dispatchers.IO) {
                    if (!fits(ImageFiles.inspect(file))) throw ImageProblem(ImageProblem.Kind.TOO_BIG)
                    ImageFiles.picture(file)
                } else null
                val face = if (kind == ToolKind.ID_PHOTO && missing.isEmpty()) findFace(file) else null
                val says = if (kind == ToolKind.PDF_INFO) withContext(Dispatchers.IO) { PdfInfo.read(file) } else null
                // Before the photo counts as read, or the others would go on without it.
                if (collaging != null && state is State.Photo) smallCopies[item.id] = withContext(Dispatchers.IO) { ImageFiles.picture(file, COLLAGED) }
                update(item.id) { it.copy(file = file, state = state) }
                if (kind == ToolKind.COMPARE) compare()
                if (shot != null && items.any { it.id == item.id }) styling = Styling(scope, name, shot) { problem = Problem(describe(it)) }
                if (face != null && items.any { it.id == item.id }) posing = Posing(face)
                if (pointed != null && items.any { it.id == item.id }) picking = pointed
                if (kind == ToolKind.RESIZE && state is State.Photo && options.wide.isEmpty() && options.tall.isEmpty()) {
                    options = options.copy(wide = "${(state.summary.width / 2).coerceAtLeast(1)}", tall = "${(state.summary.height / 2).coerceAtLeast(1)}")
                }
                if (large != null && state is State.Photo && items.any { it.id == item.id }) { preview = large; crop = PhotoCrop(state.summary.width, state.summary.height) }
                if (says != null && items.any { it.id == item.id }) { foundInfo = says; info = says.info }
                if (opened != null && items.any { it.id == item.id }) signing = Signing(opened)
                if (kind == ToolKind.ORGANIZE && state is State.Pdf && items.any { it.id == item.id }) {
                    arrangement = PageArrangement(state.summary.pages)
                }
                if (kind == ToolKind.REDACT && state is State.Pdf && items.any { it.id == item.id }) {
                    redacting = Redacting(state.summary.pages).let { new -> boxes?.let { new.add(it.found, it.words) } ?: new }
                    if ((boxes?.missing ?: 0) > 0) problem = Problem(R.string.some_not_boxed)
                    boxes = null
                }
                val small = withContext(Dispatchers.Default) {
                    runCatching { if (kind.takesPdfs) PdfFiles.firstPage(file, THUMBNAIL) else ImageFiles.picture(file, THUMBNAIL) }.getOrNull()
                }
                update(item.id) { it.copy(thumbnail = small) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: PdfProblem) {
                update(item.id) { it.copy(state = State.Failed(describe(e))) }
            } catch (e: ImageProblem) {
                val reason = if (kind == ToolKind.ID_PHOTO && e.kind != ImageProblem.Kind.UNREADABLE) describe(e) else R.string.cant_read
                update(item.id) { it.copy(state = State.Failed(reason)) }
            } catch (_: Exception) { // Other apps' files can fail in any way.
                update(item.id) { it.copy(state = State.Failed(R.string.cant_read)) }
            }
            collect()
            gather()
        }
    }

    /** Starts once both photos are there. */
    private fun compare() {
        if (comparing != null || items.size != 2) return
        val shots = items.map { item ->
            val photo = (item.state as? State.Photo)?.summary ?: return
            Comparing.Shot(item.file ?: return, item.name, photo.width, photo.height)
        }
        comparing = Comparing(scope, shots[0], shots[1]) { problem = Problem(describe(it)); comparing = null }
    }

    /** Photos that are not in the collage yet. */
    private val smallCopies = mutableMapOf<String, Bitmap>()

    /** Puts new photos in the collage once all are read, so that they stay in the order they were picked in. */
    /** Color grading from a .cube file. */
    suspend fun pickColors(uri: Uri) {
        val file = bringIn(uri) ?: return
        try {
            val table = withContext(Dispatchers.Default) { file.useLines { ColorTable.read(it, FileName.withoutExtension(file.name)) } }
            editor?.grade(table)
        } catch (e: ColorTable.Problem) {
            problem = Problem(e.text)
        } catch (_: IOException) {
            problem = Problem(R.string.cant_read)
        } catch (_: OutOfMemoryError) {
            problem = Problem(R.string.table_no_size)
        }
    }

    /** Shows all photos at once, in the order they were picked in. */
    private suspend fun gather() {
        if (editor == null && cleaner == null && coverer == null || items.any { it.state == State.Reading } || editing != null || cleaning != null || covering != null) return
        val ready = items.filter { it.state is State.Photo && it.file != null }
        if (ready.isEmpty()) return
        fun size(item: Item) = (item.state as State.Photo).summary
        editor?.add(ready.map { Editing.Photo(it.id, it.file!!, it.name, PhotoCrop(size(it).width, size(it).height)) })
        coverer?.add(ready.map { Covering.Photo(it.id, it.file!!, it.name, size(it).width, size(it).height) })
        val speeds = if (cleaner != null) withContext(Dispatchers.IO) { ready.map { NoiseMix.isoOf(it.file!!) } } else emptyList()
        cleaner?.takeIf { it.photos.isEmpty() }?.add(ready.mapIndexed { index, it -> Cleaning.Photo(it.id, it.file!!, it.name, size(it).width, size(it).height, speeds[index]) })
        // The list of files isn't seen any more, so a file that can't be read has to be told about.
        if (items.removeAll { it.state is State.Failed }) problem = Problem(R.string.some_left_out)
    }

    private fun collect() {
        val collage = collaging ?: return
        if (items.any { it.state == State.Reading }) return
        val new = items.mapNotNull { item ->
            val photo = (item.state as? State.Photo)?.summary ?: return@mapNotNull null
            Collaging.Piece(item.id, item.file ?: return@mapNotNull null, item.name, photo.width, photo.height, smallCopies.remove(item.id) ?: return@mapNotNull null)
        }
        smallCopies.clear()
        collage.add(new)
        // The list of files isn't seen any more, so a file that can't be read has to be told about.
        if (collage.pieces.size > 1 && items.removeAll { it.state is State.Failed }) problem = Problem(R.string.some_left_out)
    }

    private suspend fun saveColors() {
        val now = picking ?: return
        show(listOf(withContext(Dispatchers.IO) {
            val to = workspace.newFile("${FileName.adding(say.of("colors"), now.name)}.${now.code.ending}")
            Output(to, now.code.mime, null, text = PdfText.write(now.text, to))
        }))
    }

    suspend fun pickBackground(uri: Uri) {
        val file = bringIn(uri) ?: return
        val picture = withContext(Dispatchers.IO) { runCatching { ImageFiles.picture(file, WORKING) }.getOrNull() }
        if (picture == null) problem = Problem(R.string.cant_read) else styling?.place(picture)
    }

    private suspend fun saveScreenshot() {
        val now = styling ?: return
        val made = now.make()
        show(listOf(withContext(Dispatchers.IO) { try { picture(made, FileName.adding(say.of("styled"), now.name)) } finally { made.recycle() } }))
    }

    /** The photo at the size of the document, and copies of it on a sheet. Nothing else about the photo comes along. */
    private suspend fun saveIdPhoto() {
        val now = posing ?: return
        val (document, sheet) = now.document to now.sheet
        val made = withContext(Dispatchers.IO) {
            fun jpeg(picture: Bitmap, name: String) = picture(picture, name, ImageFormat.JPEG, 95) { file -> file.writeBytes(IdPhoto.withDensity(file.readBytes())) }
            val one = now.make()
            try {
                listOfNotNull(
                    jpeg(one, "${document.slug}-photo"),
                    if (sheet == IdPhoto.Sheet.NONE) null else IdPhoto.sheet(one, sheet).first.let { all -> try { jpeg(all, "${document.slug}-sheet-${sheet.slug}").copy(note = R.string.print_actual_size) } finally { all.recycle() } },
                )
            } finally { one.recycle() }
        }
        show(made)
    }

    private suspend fun saveCollage() {
        val plan = collage?.plan ?: return
        val made = withContext(Dispatchers.IO) {
            var started = 0
            val picture = Collage.write(plan.size, plan.cells, plan.pieces.map { it.placed }, plan.style, plan.isBlurred) { index, side ->
                ensureActive()
                done = started++.coerceAtMost(plan.pieces.size)
                ImageFiles.picture(plan.pieces[index].file, side)
            }
            try { picture(picture, "Collage", plan.format) } finally { picture.recycle() }
        }
        show(listOf(made))
    }

    /** A page with what its form says now, and its size. Null if it can't be shown. */
    suspend fun filledPage(page: Int, values: Map<Int, FormField.Value>, hasFields: Boolean): Pair<PageSize, Bitmap>? {
        val document = signing?.document ?: return null
        return withContext(Dispatchers.Default) {
            val alone = if (hasFields) workspace.newFile("page.pdf") else null
            try {
                val isMade = alone != null && runCatching { document.preview(page, values, alone) }.isSuccess
                runCatching {
                    PdfPages(if (isMade) alone else document.file).use { pages ->
                        val number = if (isMade) 0 else page - 1
                        pages.size(number).let { PageSize(it.first, it.second) } to pages.draw(number, 1600)
                    }
                }.getOrNull()
            } finally {
                alone?.parentFile?.deleteRecursively()
            }
        }
    }

    /** Copies in a photo that isn't one of the job's own files. */
    suspend fun bringIn(uri: Uri): File? = withContext(Dispatchers.IO) { runCatching { workspace.bringIn(uri, workspace.nameOf(uri)) }.getOrNull() }.also {
        if (it == null) problem = Problem(R.string.cant_read)
    }

    /** Boxes a word everywhere in the PDF. Null if it can't be searched. */
    suspend fun search(words: String, part: (Float) -> Unit): PdfSearch.Found? {
        val file = items.firstOrNull()?.file ?: return null
        return try {
            val found = withContext(Dispatchers.Default) { PdfSearch.find(words, file, workspace.newFile("search")) { ensureActive(); part(it) } }
            redacting = redacting?.add(found, words)
            found
        } catch (_: PdfProblem) { null }
    }

    fun move(id: String, by: Int) {
        val from = items.indexOfFirst { it.id == id }
        if (!isWorking && from >= 0 && from + by in items.indices) items.add(from + by, items.removeAt(from))
    }

    fun remove(id: String) {
        items.removeAll { it.id == id }
        collaging?.remove(id)
        if (items.isEmpty()) { arrangement = null; redacting = null; signing = null; info = null; foundInfo = null }
        forgetPassword()
    }

    private fun forgetPassword() {
        if (kind != ToolKind.UNLOCK) return
        options = options.copy(password = "")
        isWrongPassword = false
    }

    fun cancel() { running?.cancel() }

    /** Back to the files and options. */
    fun editAgain() = outputs.clear()

    /** [extracting] makes a PDF of only the selected pages, and [wiping] one that says nothing about itself. */
    fun run(extracting: Boolean = false, wiping: Boolean = false) {
        if (if (wiping) !canWipe else !canRun) return
        isWiping = wiping
        isWorking = true
        done = 0
        part = 0f
        items.indices.forEach { items[it] = items[it].copy(trouble = null) }
        val chosen = options
        cleaner?.rest()
        // Only this run still has the password, and it is gone when the run is over.
        forgetPassword()
        running = scope.launch {
            try {
                when {
                    kind == ToolKind.COMPARE -> saveComparison()
                    kind == ToolKind.BEAUTIFY -> saveScreenshot()
                    kind == ToolKind.ID_PHOTO -> saveIdPhoto()
                    kind == ToolKind.PICK_COLORS -> saveColors()
                    kind == ToolKind.COLLAGE -> saveCollage()
                    kind == ToolKind.TILES && chosen.tiling.mode == Tiling.Mode.JOIN -> joinPhotos(chosen.tiling)
                    kind.joins -> join(chosen)
                    else -> each(chosen, extracting)
                }
            } catch (e: PdfProblem) {
                problem = Problem(describe(e))
            } catch (e: ImageProblem) {
                problem = Problem(describe(e))
            } catch (_: IOException) {
                problem = Problem(R.string.cant_save)
            } finally {
                started?.close()
                started = null
                upscaler?.close()
                upscaler = null
                isWorking = false
                cleaning?.load()
            }
        }
    }

    /** The order of the files matters. */
    val isOrdered get() = kind.joins || (kind == ToolKind.TILES && options.tiling.mode == Tiling.Mode.JOIN)
    private val photoSizes get() = items.mapNotNull { (it.state as? State.Photo)?.summary?.let { photo -> ImageResizer.Size(photo.width, photo.height) } }

    private suspend fun joinPhotos(chosen: Tiling) {
        val joined = chosen.joined(photoSizes) ?: return
        val files = items.mapNotNull { it.file }
        val made = withContext(Dispatchers.IO) {
            var started = 0
            val picture = ImageTiles.write(files, joined, chosen.behind) { ensureActive(); done = started++ }
            try { picture(picture, FileName.adding(say.of("joined"), items[0].name), chosen.format) } finally { picture.recycle() }
        }
        show(listOf(made))
    }

    private fun tiles(item: Item, file: File, chosen: Tiling, taken: Set<String>, goOn: () -> Unit): List<Output> {
        val image = (item.state as State.Photo).summary
        if (!fits(image)) throw ImageProblem(ImageProblem.Kind.TOO_BIG)
        val tiles = chosen.tiles(image.width, image.height).orEmpty()
        if (tiles.isEmpty() || tiles.size > ImageTiles.MOST) throw ImageProblem(ImageProblem.Kind.NO_TILES)
        val photo = ImageFiles.picture(file)
        try {
            val made = mutableListOf<Output>()
            for ((index, tile) in tiles.withIndex()) {
                goOn()
                part = index.toFloat() / tiles.size
                val cut = ImageTiles.cut(photo, tile)
                try {
                    if (chosen.mode == Tiling.Mode.FRAMES && chosen.skipsEmpty && ImageTiles.isEmpty(cut)) continue
                    val name = FileName.adding(ImageTiles.name(tile, made.size + 1, tiles, chosen.byPlace, say), item.name)
                    val output = workspace.newFile(FileName.unique(name, chosen.format.extension, taken))
                    ImageFiles.save(cut, file, output, chosen.format, 92)
                    made += Output(output, chosen.format.mime, null, image = ImageSummary(cut.width, cut.height, output.length(), chosen.format.mime))
                } finally {
                    if (cut !== photo) cut.recycle()
                }
            }
            if (made.isEmpty()) throw ImageProblem(ImageProblem.Kind.ALL_EMPTY)
            return if (made.size == 1) listOf(made[0].copy(thumbnail = runCatching { ImageFiles.picture(made[0].file, PREVIEW) }.getOrNull())) else made
        } finally {
            photo.recycle()
        }
    }

    /** One picture with both photos, and one of what differs. */
    private suspend fun saveComparison() {
        val now = comparing ?: return
        val framed = now.framed ?: return
        val found = now.found ?: return
        val isHeat = now.style == Comparing.Style.HEAT
        show(
            withContext(Dispatchers.IO) {
                val both = Comparing.sideBySide(framed, now.first.name, now.second.name)
                try { listOf(picture(both, say.of("Side by side")), picture(if (isHeat) found.heat else found.marked, say.of(if (isHeat) "Difference, heat map" else "Difference, marked"))) } finally { both.recycle() }
            },
        )
    }

    /** Saves a picture that isn't made from one photo, so no details of a photo come along. */
    private fun picture(made: Bitmap, name: String, format: ImageFormat = ImageFormat.PNG, quality: Int = 92, finish: (File) -> Unit = {}): Output {
        val file = workspace.newFile("$name.${format.extension}")
        ImageFiles.write(made, file, format, quality)
        finish(file)
        return Output(file, format.mime, runCatching { ImageFiles.picture(file, PREVIEW) }.getOrNull(), image = ImageFiles.inspect(file))
    }

    private suspend fun join(chosen: ToolOptions) {
        val files = items.mapNotNull { it.file }
        val first = items[0].name
        val name = if (kind == ToolKind.MERGE) FileName.adding(say.of("merged"), first) else FileName.clean(FileName.withoutExtension(first), "pdf")
        val made = withContext(Dispatchers.IO) {
            val output = workspace.newFile("$name.pdf")
            var started = 0
            val goOn = {
                ensureActive()
                done = started++
            }
            val summary = if (kind == ToolKind.MERGE) PdfFiles.merge(files, output, goOn)
            else ImagesToPdf.write(files, output, chosen.paper, if (chosen.hasMargin) 36f else 0f, ::fits, goOn)
            Output(output, ToolKind.PDF, runCatching { PdfFiles.firstPage(output, PREVIEW) }.getOrNull(), pages = summary.pages)
        }
        show(listOf(made))
    }

    /** One file at a time: photos are big. */
    private suspend fun each(chosen: ToolOptions, extracting: Boolean) {
        val made = mutableListOf<Output>()
        for (item in items.toList()) {
            val file = item.file ?: continue
            try {
                val taken = made.mapTo(HashSet()) { it.file.name }
                made += withContext(Dispatchers.Default) {
                    if (kind.takesPdfs) pdfs(item, file, chosen, extracting, taken) { ensureActive() } else if (kind == ToolKind.TILES) tiles(item, file, chosen.tiling, taken) { ensureActive() } else listOf(if (kind == ToolKind.READ_TEXT) words(item, file, chosen) { ensureActive(); part = it } else photo(item, file, chosen, taken))
                }
            } catch (e: ImageProblem) {
                update(item.id) { it.copy(trouble = describe(e)) }
            } catch (e: PdfProblem) {
                if (e.kind == PdfProblem.Kind.WRONG_PASSWORD) { isWrongPassword = true; return }
                update(item.id) { it.copy(trouble = describe(e)) }
            } catch (_: IOException) {
                update(item.id) { it.copy(trouble = R.string.cant_save) }
            }
            currentCoroutineContext().ensureActive()
            done++
            part = 0f
        }
        show(made)
    }

    private fun pdfs(
        item: Item, file: File, options: ToolOptions, extracting: Boolean, taken: MutableSet<String>, goOn: () -> Unit,
    ): List<Output> {
        val summary = (item.state as State.Pdf).summary
        fun place(name: String) = FileName.unique(name, "pdf", taken).let { taken += it; workspace.newFile(it) }
        fun output(made: File, summary: PdfSummary, @StringRes note: Int? = null, isSigned: Boolean = false, password: String? = null) = Output(
            // A protected one can't be drawn everywhere, but it looks the same.
            made, ToolKind.PDF, runCatching { PdfFiles.firstPage(if (password == null) made else file, PREVIEW) }.getOrNull(),
            pages = summary.pages, note = note, warning = if (isSigned) R.string.broken_signature else null, password = password,
        )

        return when (kind) {
            ToolKind.SPLIT -> {
                val made = PdfFiles.split(
                    file, options.split.parts(summary.pages),
                    { part -> place(FileName.adding(FileName.pages(part, summary.pages, say), item.name)) }, goOn,
                )
                // There can be hundreds, so a list draws its pictures when they are needed.
                made.singleOrNull()?.let { listOf(output(it.first, it.second)) }
                    ?: made.map { Output(it.first, ToolKind.PDF, null, pages = it.second.pages) }
            }
            ToolKind.ROTATE -> {
                val pages = options.turned.pages(summary)
                // Among several files, some can have no page to turn.
                val plain = FileName.clean(FileName.withoutExtension(item.name), "pdf")
                val to = place(if (pages.isEmpty()) plain else FileName.adding(say.of("rotated"), item.name))
                val made = PdfFiles.rotate(file, pages, options.turn.degrees, to, goOn)
                listOf(output(to, made, if (pages.isEmpty()) R.string.none_sideways else null))
            }
            ToolKind.ORGANIZE -> {
                val arranged = arrangement ?: throw PdfProblem(PdfProblem.Kind.EMPTY)
                val to = place(FileName.adding(say.of(if (extracting) "extracted" else "organized"), item.name))
                listOf(output(to, PdfFiles.organize(file, if (extracting) arranged.selected else arranged.pages, to, goOn)))
            }
            ToolKind.NUMBERS -> {
                val numbers = options.numbering ?: error("no first number")
                val to = place(FileName.adding(say.of("numbered"), item.name))
                val made = numbers.add(file, to) { goOn(); part = it }
                listOf(output(to, made.summary, if (numbers.pages(summary.pages).isEmpty()) R.string.none_numbered else null, made.brokeSignature))
            }
            ToolKind.WATERMARK -> {
                val to = place(FileName.adding(say.of("watermark"), item.name))
                val made = options.watermark.add(file, to) { goOn(); part = it }
                listOf(output(to, made.summary, isSigned = made.brokeSignature))
            }
            ToolKind.COMPRESS_PDF -> {
                var to = place(FileName.adding(say.of("compressed"), item.name))
                val made = PdfCompressor.compress(file, to, options.level, ::memory) { goOn(); part = it }
                if (!made.isSmaller) {
                    // The name says whether it was compressed, which is only known now.
                    val original = place(FileName.clean(FileName.withoutExtension(item.name), "pdf"))
                    if (to.renameTo(original)) to = original
                }
                val note = when {
                    made.isSmaller -> null
                    options.level == PdfCompressor.Level.SMALLEST -> R.string.pdf_already_small
                    else -> R.string.pdf_not_smaller
                }
                listOf(output(to, made.summary, note, made.brokeSignature).copy(source = file))
            }
            ToolKind.REDACT -> {
                val marks = redacting ?: throw PdfProblem(PdfProblem.Kind.EMPTY)
                val to = place(FileName.adding(say.of("redacted"), item.name))
                val made = PdfRedactor.save(file, marks.items.all, marks.words, to, ::memory) { goOn(); part = it }
                listOf(output(to, made.summary, isSigned = made.brokeSignature).copy(redaction = made))
            }
            ToolKind.SIGN -> {
                val signing = signing ?: throw PdfProblem(PdfProblem.Kind.EMPTY)
                val to = place(FileName.adding(say.of(if (signing.items.all.isEmpty()) "filled" else "signed"), item.name))
                val made = signing.document.save(signing.items.all, signing.values, signing.isPermanent && signing.hasForm, to) { goOn(); part = it }
                listOf(output(to, made, if (signing.hasSignature) R.string.is_a_picture else null, signing.document.isSigned))
            }
            ToolKind.PDF_INFO -> {
                val to = place(FileName.adding(say.of(if (isWiping) "clean" else "edited"), item.name))
                val made = PdfInfo.write(file, if (isWiping) null else info, to)
                listOf(output(to, made.summary, isSigned = made.brokeSignature))
            }
            ToolKind.PROTECT -> {
                val to = place(FileName.adding(say.of("protected"), item.name))
                listOf(output(to, PdfLocks.protect(file, options.password, to), password = options.password))
            }
            ToolKind.UNLOCK -> {
                val to = place(FileName.adding(say.of("unlocked"), item.name))
                val made = PdfLocks.unlock(file, options.password, to)
                listOf(output(to, made.summary, if (made.hadLimits) R.string.had_limits else null, made.brokeSignature))
            }
            ToolKind.PDF_TO_TEXT -> {
                val first = PdfText.read(file, scratch = workspace.newFile("scratch")) { goOn(); part = it }
                val found = if (first.scans.isEmpty()) first else PhotoText(context, options.language) { goOn() }.use { reader ->
                    first.readingScans(file, { goOn(); part = it }, reader::read)
                }
                if (found.isEmpty) throw PdfProblem(PdfProblem.Kind.NO_TEXT)
                val to = FileName.unique(FileName.clean(FileName.withoutExtension(item.name), "txt"), "txt", taken).let { taken += it; workspace.newFile(it) }
                val text = PdfText.write(found.joined(options.marksPages), to)
                listOf(Output(to, "text/plain", null, text = text, scans = found.scans))
            }
            ToolKind.SEARCHABLE -> {
                val to = place(FileName.adding(say.of("searchable"), item.name))
                var page = 0f
                val made = PhotoText(context, options.language) { goOn(); part = page + it / summary.pages }.use { reader ->
                    SearchablePdf.make(file, to, options.skipsText, ::memory, { goOn(); page = it; part = it }, reader::words)
                }
                listOf(output(to, made.summary, isSigned = made.brokeSignature).copy(reading = made))
            }
            ToolKind.PDF_TO_IMAGES -> {
                val pages = options.pictured(summary.pages)
                val made = PdfToImages.write(
                    file, pages, options.pagesAs, options.resolution, ::memory, { goOn(); part = it.toFloat() / pages.size },
                ) { page ->
                    val name = FileName.adding(FileName.pages(listOf(page), summary.pages, say), item.name)
                    FileName.unique(name, options.pagesAs.extension, taken).let { taken += it; workspace.newFile(it) }
                }
                made.map {
                    Output(
                        it.file, it.image.mime, if (made.size == 1) runCatching { ImageFiles.picture(it.file, PREVIEW) }.getOrNull() else null,
                        image = it.image, note = if (it.isReduced) R.string.page_reduced else null,
                    )
                }
            }
            else -> error("not made one PDF at a time")
        }
    }

    // Starting it takes longer than using it, so it stays for the next photo.
    private var started: BackgroundRemover? = null
    private fun remover() = started ?: BackgroundRemover(context).also { started = it }
    private var upscaler: Upscaler? = null
    private fun upscaler(kind: Upscaler.Kind) = upscaler ?: Upscaler(kind, shelf.file(kind.model)).also { upscaler = it }

    private fun words(item: Item, file: File, options: ToolOptions, goOn: (Float) -> Unit): Output {
        if (!ImageFiles.fits((item.state as State.Photo).summary, PhotoText.LONGEST, memory())) throw ImageProblem(ImageProblem.Kind.TOO_BIG)
        val text = PhotoText(context, options.language, goOn).use { it.read(ImageFiles.picture(file, PhotoText.LONGEST)) }
        if (text.isEmpty()) throw ImageProblem(ImageProblem.Kind.NO_TEXT)
        val to = workspace.newFile("${FileName.clean(FileName.withoutExtension(item.name), "txt")}.txt")
        return Output(to, "text/plain", null, text = PdfText.write(text, to))
    }

    private suspend fun photo(item: Item, file: File, options: ToolOptions, taken: Set<String>): Output {
        val image = (item.state as State.Photo).summary
        val place = { ending: String ->
            val plain = FileName.clean(FileName.withoutExtension(item.name), ending)
            workspace.newFile(FileName.unique(plain, ending, taken))
        }
        val made: File
        val format: ImageFormat
        var note: Int? = null
        when (kind) {
            ToolKind.COMPRESS -> {
                if (!ImageFiles.fits(image, options.longest, memory())) throw ImageProblem(ImageProblem.Kind.TOO_BIG)
                val result = ImageCompressor.compress(file, options.compressTo, options.shrink.quality, options.longest, place)
                made = result.file
                format = result.format
                if (!result.isSmaller) note = R.string.already_small
            }
            ToolKind.CONVERT -> {
                if (!fits(image)) throw ImageProblem(ImageProblem.Kind.TOO_BIG)
                format = options.convertTo
                made = place(format.extension)
                ImageFiles.convert(file, made, format, 92)
            }
            ToolKind.RESIZE -> {
                val size = options.resized(image.width, image.height) ?: error("no size")
                if (size.width > ImageResizer.LONGEST || size.height > ImageResizer.LONGEST || !fits(image.copy(width = maxOf(size.width, minOf(image.width, size.width * 2)), height = maxOf(size.height, minOf(image.height, size.height * 2))))) throw ImageProblem(ImageProblem.Kind.TOO_BIG)
                val picture = ImageResizer.picture(file, size)
                format = options.resizeTo ?: ImageResizer.sameFormat(image.mime) { ImageFiles.isSeeThrough(picture) }
                val name = FileName.adding("${size.width}x${size.height}", item.name)
                made = workspace.newFile(FileName.unique(name, format.extension, taken))
                try { ImageFiles.save(picture, file, made, format, options.finish) } finally { picture.recycle() }
            }
            ToolKind.CROP -> {
                if (!fits(image)) throw ImageProblem(ImageProblem.Kind.TOO_BIG)
                val picture = (crop ?: error("no crop")).cut(file)
                format = options.resizeTo ?: ImageResizer.sameFormat(image.mime) { ImageFiles.isSeeThrough(picture) }
                made = workspace.newFile(FileName.unique(FileName.adding(say.of("cropped"), item.name), format.extension, taken))
                try { ImageFiles.save(picture, file, made, format, 92) } finally { picture.recycle() }
            }
            ToolKind.EDIT_PHOTO, ToolKind.REMOVE_NOISE -> {
                if (!fits(image)) throw ImageProblem(ImageProblem.Kind.TOO_BIG)
                val picture = editor?.let { all -> all.make(all.photos.first { it.id == item.id }) } ?: cleaner!!.let { all -> all.make(all.photos.first { it.id == item.id }) }
                format = options.resizeTo ?: ImageResizer.sameFormat(image.mime) { ImageFiles.isSeeThrough(picture) }
                made = workspace.newFile(FileName.unique(FileName.adding(say.of(if (editor != null) "edited" else "denoised"), item.name), format.extension, taken))
                try { ImageFiles.save(picture, file, made, format, options.finish) } finally { picture.recycle() }
            }
            ToolKind.COVER_FACES -> {
                if (!fits(image)) throw ImageProblem(ImageProblem.Kind.TOO_BIG)
                val picture = coverer!!.let { all -> all.make(all.photos.first { it.id == item.id }) }
                format = ImageResizer.sameFormat(image.mime) { ImageFiles.isSeeThrough(picture) }
                made = workspace.newFile(FileName.unique(FileName.adding(say.of("blurred"), item.name), format.extension, taken))
                // Who wants to hide a face doesn't want to say where it was.
                try { ImageFiles.write(picture, made, format, 92) } finally { picture.recycle() }
            }
            ToolKind.UPSCALE -> {
                val plan = Upscaler.plan(image.width, image.height, options.times)
                // Of a photo that is larger than that, only a smaller copy would be left.
                if (plan.isCapped && plan.to.width <= image.width) throw ImageProblem(ImageProblem.Kind.ALREADY_LARGE)
                if (!fits(image.copy(width = plan.to.width, height = plan.to.height))) throw ImageProblem(ImageProblem.Kind.TOO_BIG)
                val me = currentCoroutineContext()
                val photo = ImageFiles.picture(file)
                val picture = try { upscaler(options.upscaler).enlarge(photo, plan) { me.ensureActive(); part = it } } finally { photo.recycle() }
                format = options.resizeTo ?: ImageResizer.sameFormat(image.mime) { ImageFiles.isSeeThrough(picture) }
                made = workspace.newFile(FileName.unique(FileName.adding("${options.times}x", item.name), format.extension, taken))
                if (plan.isCapped) note = R.string.upscale_capped
                try { ImageFiles.save(picture, file, made, format, options.finish) } finally { picture.recycle() }
            }
            ToolKind.MARK -> {
                if (!fits(image)) throw ImageProblem(ImageProblem.Kind.TOO_BIG)
                val plain = ImageFiles.picture(file)
                format = ImageResizer.sameFormat(image.mime) { ImageFiles.isSeeThrough(plain) }
                val picture = try { plain.copy(Bitmap.Config.ARGB_8888, true) } catch (e: OutOfMemoryError) { throw ImageProblem(ImageProblem.Kind.TOO_BIG, e) } finally { plain.recycle() }
                try {
                    options.mark.draw(Canvas(picture), picture.width, picture.height, logo?.picture)
                    val name = if (options.keepsNames) FileName.withoutExtension(item.name) else FileName.adding(say.of("watermarked"), item.name)
                    made = workspace.newFile(FileName.unique(FileName.clean(name, format.extension), format.extension, taken))
                    ImageFiles.save(picture, file, made, format, 92)
                } finally { picture.recycle() }
            }
            ToolKind.CONVERT_IMAGE -> {
                if (!fits(image)) throw ImageProblem(ImageProblem.Kind.TOO_BIG)
                format = options.imageTo
                made = place(format.extension)
                var picture = ImageFiles.picture(file)
                if (format == ImageFormat.JPEG && picture.hasAlpha()) picture = ImageResizer.on(options.behind, picture).also { picture.recycle() }
                try { ImageFiles.save(picture, file, made, format, options.finish) } finally { picture.recycle() }
            }
            ToolKind.FIT -> {
                val limits = options.limits ?: error("no limits")
                if (!ImageFiles.fits(image, 2 * maxOf(limits.wide, limits.tall ?: limits.wide), memory())) throw ImageProblem(ImageProblem.Kind.TOO_BIG)
                format = ImageFormat.JPEG
                made = workspace.newFile(FileName.unique(FileName.adding(say.of("upload"), item.name), format.extension, taken))
                note = if (ImageResizer.fit(file, limits, options.keepsDetails, made).hasLocation) R.string.fit_location else R.string.fit_no_location
            }
            ToolKind.CUT_OUT -> {
                if (!ImageFiles.fits(image, BackgroundRemover.LONGEST, memory())) throw ImageProblem(ImageProblem.Kind.TOO_BIG)
                format = if (options.backdrop.color == null) ImageFormat.PNG else ImageFormat.JPEG
                val photo = ImageFiles.picture(file, BackgroundRemover.LONGEST)
                val cut = remover().remove(photo, options.backdrop.color)
                photo.recycle()
                made = place(format.extension)
                ImageFiles.save(cut, file, made, format, 92)
                cut.recycle()
            }
            ToolKind.DETAILS -> {
                val result = ImageDetails.remove(options.removal, file, ::fits, place)
                made = result.file
                format = result.format
                if (!result.isSameKind) note = if (format == ImageFormat.PNG) R.string.saved_as_png else R.string.saved_as_jpeg
            }
            else -> error("not made one photo at a time")
        }
        val new = runCatching { ImageFiles.inspect(made) }.getOrNull()
        return Output(
            made, format.mime, runCatching { ImageFiles.picture(made, PREVIEW) }.getOrNull(), file,
            image = new, isResized = new != null && (new.width != image.width || new.height != image.height), note = note,
        )
    }

    private fun fits(image: ImageSummary) = ImageFiles.fits(image, null, memory())

    private fun show(made: List<Output>) {
        outputs.clear()
        outputs += made
        val missed = items.count { it.trouble != null }
        problem = when {
            made.isEmpty() -> Problem(items.singleOrNull()?.trouble ?: R.string.none_done)
            missed > 0 -> Problem(R.string.none_done, missed)
            else -> null
        }
    }

    /** Gives a finished file the name someone typed, so sharing and saving both use it. */
    fun rename(id: String, typed: String): String? {
        val index = outputs.indexOfFirst { it.id == id }
        if (index < 0) return null
        val file = outputs[index].file
        val target = File(file.parentFile, "${FileName.clean(typed, file.extension)}.${file.extension}")
        if (target != file) {
            // Its folder holds only this file, so nothing can be overwritten.
            if (file.renameTo(target)) outputs[index] = outputs[index].copy(file = target) else problem = Problem(R.string.bad_name)
        }
        return FileName.withoutExtension(outputs[index].file.name)
    }

    private fun update(id: String, change: (Item) -> Item) {
        val index = items.indexOfFirst { it.id == id }
        if (index >= 0) items[index] = change(items[index])
    }

    /** What Android can give before it starts closing apps. */
    private fun memory(): Long = ActivityManager.MemoryInfo()
        .also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }.run { availMem - threshold }

    private fun describe(e: ImageProblem) = when (e.kind) {
        ImageProblem.Kind.UNREADABLE -> R.string.cant_read_short
        ImageProblem.Kind.TOO_BIG -> if (kind == ToolKind.COMPRESS) R.string.photo_too_big else R.string.photo_too_big_whole
        ImageProblem.Kind.COULD_NOT_SAVE -> R.string.cant_save
        ImageProblem.Kind.NO_TEXT -> R.string.no_text_in_photo
        ImageProblem.Kind.NO_SUBJECT -> R.string.no_subject
        ImageProblem.Kind.LIMIT_TOO_LOW -> R.string.limit_too_low
        ImageProblem.Kind.NO_TILES -> R.string.no_tiles
        ImageProblem.Kind.ALL_EMPTY -> R.string.all_empty
        ImageProblem.Kind.NO_GRAPHICS -> R.string.no_graphics
        ImageProblem.Kind.NO_FACE -> R.string.no_face
        ImageProblem.Kind.MODEL_FAILED -> R.string.model_failed
        ImageProblem.Kind.ALREADY_LARGE -> R.string.already_large
    }

    private fun describe(e: PdfProblem) = when (e.kind) {
        PdfProblem.Kind.UNREADABLE -> if (kind == ToolKind.NUMBERS || kind == ToolKind.WATERMARK || (kind == ToolKind.REDACT && isWorking)) R.string.pdf_damaged else R.string.cant_read
        PdfProblem.Kind.PROTECTED -> R.string.pdf_protected
        PdfProblem.Kind.UNKNOWN_LOCK -> R.string.no_password
        PdfProblem.Kind.WRONG_PASSWORD -> R.string.wrong_password
        PdfProblem.Kind.NO_TEXT -> if (kind == ToolKind.SEARCHABLE) R.string.nothing_readable else R.string.no_text
        PdfProblem.Kind.HAS_TEXT -> R.string.all_have_text
        PdfProblem.Kind.NOT_SAFE -> R.string.not_safe
        PdfProblem.Kind.EMPTY -> R.string.pdf_empty
        PdfProblem.Kind.TOO_BIG -> when {
            kind == ToolKind.COMPRESS_PDF -> R.string.pdf_too_big_compress
            kind != ToolKind.PDF_TO_IMAGES -> R.string.pdf_too_big
            options.resolution == Resolution.HIGH -> R.string.pdf_too_big_high
            else -> R.string.pdf_too_big_page
        }
        PdfProblem.Kind.COULD_NOT_SAVE -> R.string.cant_save
    }

    private companion object {
        const val THUMBNAIL = 200
        const val PREVIEW = 900
        /** For a photo that someone works on, which fills the screen. */
        const val WORKING = 1600
        /** How large a photo is shown in a collage. */
        const val COLLAGED = 1000
    }
}
