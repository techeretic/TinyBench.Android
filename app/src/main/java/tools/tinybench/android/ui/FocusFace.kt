package tools.tinybench.android.ui

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import tools.tinybench.android.R
import tools.tinybench.android.core.FocusClock
import tools.tinybench.android.desk.DeskJob
import tools.tinybench.android.desk.FocusTimer

/** The time that is left, and the buttons for it. */
@Composable
fun FocusFace(job: DeskJob) {
    val answers = job.answers
    val plan = FocusTimer.plan(answers)
    val clock = FocusTimer.clock(answers)
    // Each result is a new second.
    val now = remember(job.number, answers) { System.currentTimeMillis() }
    val left = clock.left(now)
    val length = plan.length(clock.phase)
    val ended = answers[FocusTimer.ended]
    var heard by remember { mutableLongStateOf(ended) }
    LaunchedEffect(ended) { if (ended > heard) { heard = ended; if (answers[FocusTimer.hasSound]) chime() } }
    val view = LocalView.current
    val staysOn = clock.isRunning && answers[FocusTimer.keepsScreenOn]
    DisposableEffect(staysOn) { view.keepScreenOn = staysOn; onDispose { view.keepScreenOn = false } }

    Column(Modifier.fillMaxWidth().border(Theme.rule, Theme.ink).background(Theme.surface).padding(20.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
        Text(stringResource(clock.phase.title), Modifier.testTag("focus-phase"), style = Theme.bodyStrong, color = Theme.ink)
        val time = FocusClock.say(left)
        val spoken = stringResource(R.string.time_left, time)
        BasicText(time, Modifier.testTag("focus-time").semantics { contentDescription = spoken }, style = Theme.display(76, -0.04).copy(color = Theme.ink), maxLines = 1, autoSize = TextAutoSize.StepBased(32.sp, 76.sp, 2.sp))
        Box(Modifier.fillMaxWidth().height(10.dp).border(1.dp, Theme.ink)) { Box(Modifier.fillMaxWidth(1 - (left.toFloat() / length).coerceIn(0f, 1f)).fillMaxHeight().background(Theme.ink)) }
        Text(
            stringResource(R.string.round_of, clock.round(plan), plan.every) + " · " + pluralStringResource(R.plurals.sessions_done, clock.done, clock.done),
            Modifier.testTag("focus-round"), style = Theme.small, color = Theme.muted,
        )
        val isNew = FocusTimer.isNew(answers) && clock.done > 0
        if (isNew || (ended > 0 && clock.isRunning)) {
            Text(
                stringResource(clock.phase.call) + if (isNew) " ${stringResource(R.string.press_start)}" else "",
                Modifier.testTag("focus-call").semantics { liveRegion = LiveRegionMode.Assertive }, style = Theme.bodyStrong, color = Theme.success,
            )
        }
        if (clock.isRunning) BlockButton(stringResource(R.string.pause), Modifier.testTag("focus-pause"), primary = true) { FocusTimer.pause(job, System.currentTimeMillis()) }
        else BlockButton(stringResource(if (left < length) R.string.resume else R.string.start), Modifier.testTag("focus-start"), primary = true) { FocusTimer.start(job, System.currentTimeMillis()) }
        Pair(
            { BlockButton(stringResource(R.string.skip), it.testTag("focus-skip"), R.drawable.ic_next) { FocusTimer.skip(job, System.currentTimeMillis()) } },
            { BlockButton(stringResource(R.string.reset), it.testTag("focus-reset"), R.drawable.ic_again, enabled = clock.isRunning || left < length || clock.done > 0 || clock.phase != FocusClock.Phase.WORK) { FocusTimer.reset(job) } },
        )
    }
}

private val FocusClock.Phase.title get() = when (this) { FocusClock.Phase.WORK -> R.string.focus; FocusClock.Phase.SHORT -> R.string.short_break; FocusClock.Phase.LONG -> R.string.long_break }
private val FocusClock.Phase.call get() = when (this) { FocusClock.Phase.WORK -> R.string.time_to_focus; FocusClock.Phase.SHORT -> R.string.time_for_short; FocusClock.Phase.LONG -> R.string.time_for_long }

/** Two notes, one after the other. */
private suspend fun chime() = withContext(Dispatchers.Default) {
    val rate = 44_100
    val sound = ShortArray(rate)
    for ((index, pitch) in listOf(660, 880).withIndex()) {
        val start = (index * 0.22 * rate).toInt()
        for (i in 0 until min(sound.size - start, (rate * 0.55).toInt())) {
            val t = i / rate.toDouble()
            val loud = min(1.0, t / 0.02) * exp(-t * 9) * 0.3
            sound[start + i] = (sound[start + i] + sin(2 * PI * pitch * t) * loud * Short.MAX_VALUE).toInt().coerceIn(-32768, 32767).toShort()
        }
    }
    val track = AudioTrack.Builder()
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
        .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
        .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(sound.size * 2).build()
    try { track.write(sound, 0, sound.size); track.play(); delay(1100) } catch (_: IllegalStateException) { } finally { track.release() } // A phone without sound still shows it.
}
