package tools.tinybench.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tools.tinybench.android.core.QrCode
import tools.tinybench.android.core.security.NewPassword
import tools.tinybench.android.core.security.OneTimeCodes
import tools.tinybench.android.desk.CodeMaker
import tools.tinybench.android.desk.DeskJob
import tools.tinybench.android.desk.InfoFinder
import tools.tinybench.android.desk.PasswordMaker
import tools.tinybench.android.desk.QrMaker
import tools.tinybench.android.job.Terms
import tools.tinybench.android.R

/** How much of something there is. */
@Composable
private fun Bar(part: Float, color: androidx.compose.ui.graphics.Color = Theme.ink) =
    Box(Modifier.fillMaxWidth().height(10.dp).border(1.dp, Theme.ink)) { Box(Modifier.fillMaxWidth(part.coerceIn(0f, 1f)).fillMaxHeight().background(color)) }

@Composable
fun PasswordFace(job: DeskJob, made: NewPassword) = Column(Modifier.fillMaxWidth().border(Theme.rule, Theme.ink).background(Theme.surface).padding(16.dp), Arrangement.spacedBy(12.dp)) {
    Text(made.text, Modifier.testTag("password"), style = Theme.body.copy(fontFamily = FontFamily.Monospace, fontSize = 20.sp, lineHeight = 28.sp), color = Theme.ink)
    val color = when (made.strength) { NewPassword.Strength.WEAK -> Theme.danger; NewPassword.Strength.FAIR -> Theme.ink; else -> Theme.success }
    Bar((made.bits / 128).toFloat(), color)
    val strength = stringResource(when (made.strength) { NewPassword.Strength.WEAK -> R.string.weak; NewPassword.Strength.FAIR -> R.string.fair; NewPassword.Strength.STRONG -> R.string.strong; NewPassword.Strength.VERY_STRONG -> R.string.very_strong })
    Text(stringResource(R.string.strength_bits, strength, made.bits.roundToInt()), Modifier.testTag("strength"), style = Theme.smallStrong, color = color)
    BlockButton(stringResource(R.string.another_one), Modifier.testTag("another"), R.drawable.ic_again) { PasswordMaker.another(job) }
}

@Composable
fun CodeFace(face: CodeMaker.Face) = Column(Modifier.fillMaxWidth().border(Theme.rule, Theme.ink).background(Theme.surface).padding(16.dp), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
    Text(stringResource(R.string.current_code), style = Theme.smallStrong, color = Theme.muted)
    val current = OneTimeCodes.grouped(face.current)
    // Read out one by one, not as a large number.
    val spoken = face.current.toList().joinToString(" ")
    BasicText(current, Modifier.testTag("code").semantics { contentDescription = spoken }, style = Theme.display(60, -0.02).copy(color = Theme.ink), maxLines = 1, autoSize = TextAutoSize.StepBased(28.sp, 60.sp, 2.sp))
    Bar(face.left.toFloat() / face.codes.seconds, if (face.left <= 5) Theme.danger else Theme.ink)
    Text(pluralStringResource(R.plurals.seconds_left, face.left, face.left), style = Theme.small, color = Theme.muted)
    Text(stringResource(R.string.codes_around, OneTimeCodes.grouped(face.before), OneTimeCodes.grouped(face.next)), Modifier.testTag("codes-around"), style = Theme.small, color = Theme.muted)
}

/** A QR code of an address, for an authenticator app on another phone. */
@Composable
fun AddressCode(address: String) {
    val picture by produceState<android.graphics.Bitmap?>(null, address) { value = withContext(Dispatchers.Default) { try { QrMaker.draw(QrCode.of(address, QrCode.Level.M), 512) } catch (_: QrCode.TooLong) { null } } }
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
        Box(Modifier.size(224.dp).border(Theme.rule, Theme.ink)) { picture?.let { Image(it.asImageBitmap(), stringResource(R.string.totp_picture), Modifier.testTag("picture").fillMaxSize(), filterQuality = FilterQuality.Medium) } }
        Text(stringResource(R.string.scan_this), style = Theme.small, color = Theme.muted)
    }
}

/** The picture `ssh-keygen` draws of a key. */
@Composable
fun KeyDrawing(drawing: String) {
    val words = stringResource(R.string.key_drawing)
    Box(Modifier.horizontalScroll(rememberScrollState()).border(Theme.rule, Theme.ink).background(Theme.surface).padding(12.dp).semantics { contentDescription = words }) {
        Text(drawing, style = codeStyle.copy(lineHeight = 17.sp), color = Theme.ink, softWrap = false)
    }
}

private const val SHOWN = 40
private const val ALL = "all-findings"

/** What was found, to leave some of it as it is. */
@Composable
fun FindingsView(job: DeskJob, items: List<InfoFinder.Item>, fact: String, isPdf: Boolean) = Column {
    Label(R.string.found_here)
    Text(fact, Modifier.padding(vertical = 10.dp).testTag("findings-fact"), style = Theme.bodyStrong, color = Theme.ink)
    if (items.isNotEmpty()) Text(stringResource(R.string.tap_to_keep), Modifier.padding(bottom = 6.dp), style = Theme.small, color = Theme.muted)
    for (item in items.take(SHOWN)) FindingRow(job, item)
    if (items.size > SHOWN) BlockButton(stringResource(R.string.view_all), Modifier.padding(top = 12.dp).testTag("view-all-findings"), R.drawable.ic_eye) { job.open = ALL }
    if (job.open == ALL) FullScreen(R.string.found_here, { job.open = null }) { LazyColumn(Modifier.weight(1f).padding(horizontal = 20.dp)) { items(items, { it.id }) { FindingRow(job, it) } } }
    if (isPdf) {
        val scope = rememberCoroutineScope()
        var isPlacing by remember { mutableStateOf(false) }
        BlockButton(stringResource(if (isPlacing) R.string.one_moment else R.string.open_in_redact), Modifier.padding(top = 16.dp).testTag("open-in-redact"), R.drawable.tool_redact, primary = true, enabled = !isPlacing && items.any { !it.isKept }) {
            isPlacing = true
            scope.launch {
                try {
                    val over = withContext(Dispatchers.Default) { InfoFinder.handOver(job, items) { ensureActive() } }
                    job.handOver = over
                } catch (e: CancellationException) { throw e } catch (_: Exception) { job.problem = R.string.pdf_unreadable_here } finally { isPlacing = false } // PdfBox can fail in any way.
            }
        }
        Text(stringResource(R.string.about_redacting), Modifier.padding(top = 10.dp), style = Theme.small, color = Theme.muted)
    }
}

@Composable
private fun FindingRow(job: DeskJob, item: InfoFinder.Item) = Column(Modifier.toggleable(!item.isKept, role = Role.Checkbox) { InfoFinder.toggle(job, item) }.testTag("finding-${item.id}")) {
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Box(Modifier.size(24.dp).border(Theme.rule, Theme.ink).background(if (item.isKept) Theme.surface else Theme.ink), Alignment.Center) { if (!item.isKept) Icon(painterResource(R.drawable.ic_check), null, Modifier.size(16.dp), tint = Theme.background) }
        Column(Modifier.weight(1f)) {
            Text(item.words, style = Theme.bodyStrong, color = Theme.ink, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Text(listOfNotNull(Terms(LocalResources.current).of(item.finding.note), if (item.page > 0) stringResource(R.string.on_page, item.page) else null).joinToString(" · "), style = Theme.small, color = Theme.muted)
        }
    }
    Rule(1.dp, Theme.row)
}
