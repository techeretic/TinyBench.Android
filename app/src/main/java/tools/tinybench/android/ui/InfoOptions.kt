package tools.tinybench.android.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.text.format.DateFormat
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import tools.tinybench.android.R
import tools.tinybench.android.core.PdfInfo
import tools.tinybench.android.job.ToolJob

/** What a PDF says about itself, to change or to take out. */
@Composable
fun InfoOptions(job: ToolJob) {
    val info = job.info ?: return
    val found = job.foundInfo ?: return
    fun set(new: PdfInfo) { if (!job.isWorking) job.info = new }
    Column {
        TypedField(stringResource(R.string.info_title), "info-title", info.title, { set(info.copy(title = it)) }, hasNext = true)
        TypedField(stringResource(R.string.info_author), "info-author", info.author, { set(info.copy(author = it)) }, hasNext = true)
        TypedField(stringResource(R.string.info_subject), "info-subject", info.subject, { set(info.copy(subject = it)) }, hasNext = true)
        TypedField(stringResource(R.string.info_keywords), "info-keywords", info.keywords, { set(info.copy(keywords = it)) }, hasNext = true)
        TypedField(stringResource(R.string.info_creator), "info-creator", info.creator, { set(info.copy(creator = it)) }, hasNext = true)
        TypedField(stringResource(R.string.info_producer), "info-producer", info.producer, { set(info.copy(producer = it)) })
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Moment(R.string.info_created, "info-created", info.created) { set(info.copy(created = it)) }
            Moment(R.string.info_modified, "info-modified", info.modified) { set(info.copy(modified = it)) }
            if (found.hasCopy) Text(stringResource(R.string.info_copy), Modifier.testTag("info-copy"), style = Theme.small, color = Theme.muted)
            if (info != found.info) BlockButton(stringResource(R.string.info_reset), Modifier.testTag("info-reset"), R.drawable.ic_undo) { set(found.info) }
            BlockButton(stringResource(R.string.info_wipe), Modifier.testTag("info-wipe"), R.drawable.ic_delete, enabled = job.canWipe) { job.run(wiping = true) }
            Text(stringResource(if (found.isEmpty) R.string.info_nothing else R.string.info_wipe_note), style = Theme.small, color = Theme.muted)
        }
    }
}

/** A day, and then a time on it. */
@Composable
private fun Moment(@StringRes label: Int, tag: String, value: LocalDateTime?, change: (LocalDateTime) -> Unit) {
    val context = LocalContext.current
    PickerButton(stringResource(label), value?.format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)) ?: stringResource(R.string.not_set), tag) {
        val start = value ?: LocalDateTime.now().withSecond(0).withNano(0)
        DatePickerDialog(context, { _, year, month, day ->
            TimePickerDialog(context, { _, hour, minute -> change(LocalDateTime.of(year, month + 1, day, hour, minute)) }, start.hour, start.minute, DateFormat.is24HourFormat(context)).show()
        }, start.year, start.monthValue - 1, start.dayOfMonth).show()
    }
}
