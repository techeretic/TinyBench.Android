package tools.tinybench.android.desk

import android.content.res.Resources
import tools.tinybench.android.R
import tools.tinybench.android.core.FocusClock
import tools.tinybench.android.ui.FocusFace

object FocusTimer : Desk() {
    enum class Preset(val plan: FocusClock.Plan?) { SHORT(FocusClock.Plan()), LONG(FocusClock.Plan(50, 10, 30, 3)), OWN(null) }

    private val preset = Choice("preset", R.string.lengths, Preset.entries, Preset.SHORT) { one -> one.plan?.let { "${it.work} / ${it.short}" } ?: getString(R.string.own_lengths) }
    private val minutes: Resources.(Int) -> String = { getQuantityString(R.plurals.minutes_count, it, it) }
    private val work = Amount("work", R.string.focus, 1..240, 25, words = minutes)
    private val short = Amount("short", R.string.short_break, 1..120, 5, words = minutes)
    private val long = Amount("long", R.string.long_break, 1..240, 15, words = minutes)
    private val every = Amount("every", R.string.long_break_every, 1..12, 4) { getQuantityString(R.plurals.rounds_count, it, it) }
    private val startsNext = Switch("starts-next", R.string.starts_next)
    val hasSound = Switch("sound", R.string.play_sound, true)
    val keepsScreenOn = Switch("screen-on", R.string.keep_screen_on)

    private val phase = HiddenNumber("phase")
    private val done = HiddenNumber("done")
    private val endsAt = HiddenNumber("ends-at")
    /** Below 0 while the phase hasn't begun: then it takes the length that is chosen. */
    private val left = HiddenNumber("left", -1)
    /** Goes up whenever time ran out, for the sound. */
    val ended: Hidden<Long> = HiddenNumber("ended")

    override fun parts(answers: Answers) = listOf(Drawn { FocusFace(it) }, Section(R.string.settings), preset) +
        (if (answers[preset] == Preset.OWN) listOf(work, short, long, every) else emptyList()) + listOf(startsNext, hasSound, keepsScreenOn, Hint(R.string.focus_note))

    override fun make(answers: Answers, work: Work) = Made()

    fun plan(answers: Answers) = (answers[preset].plan ?: FocusClock.Plan(answers[work], answers[short], answers[long], answers[every])).copy(startsNext = answers[startsNext])

    fun clock(answers: Answers): FocusClock {
        val phase = FocusClock.Phase.entries.getOrElse(answers[phase].toInt()) { FocusClock.Phase.WORK }
        return FocusClock(phase, answers[done].toInt().coerceAtLeast(0), answers[endsAt].takeIf { it > 0 }, answers[left].takeIf { it >= 0 } ?: plan(answers).length(phase))
    }
    fun isNew(answers: Answers) = answers[left] < 0 && answers[endsAt] <= 0

    private fun Answers.with(clock: FocusClock) = with(phase, clock.phase.ordinal.toLong()).with(done, clock.done.toLong()).with(endsAt, clock.endsAt ?: 0)
        .with(left, if (clock.isRunning || clock.left == plan(this).length(clock.phase)) -1 else clock.left)

    fun start(job: DeskJob, now: Long) = job.change { it.with(clock(it).start(now)) }
    fun pause(job: DeskJob, now: Long) = job.change { it.with(clock(it).pause(now)) }
    fun skip(job: DeskJob, now: Long) = job.change { answers -> clock(answers).let { answers.with(it.next(plan(answers), now, it.isRunning)) } }
    fun reset(job: DeskJob) = job.change { it.with(FocusClock.new(plan(it))) }

    override fun isTicking(answers: Answers) = answers[endsAt] > 0
    override fun ticked(answers: Answers): Answers {
        val before = clock(answers)
        val now = before.caughtUp(plan(answers), System.currentTimeMillis())
        return if (now === before) answers else answers.with(now).with(ended, answers[ended] + 1)
    }

    private val all = listOf(preset, work, short, long, every, startsNext, hasSound, keepsScreenOn, phase, done, endsAt, left)
    override fun toKeep(answers: Answers) = answers.pack(all)
    override fun fromKept(text: String) = ticked(unpack(text, all)).with(ended, 0)
    /** There is a button to reset the time, and settings are kept on purpose. */
    override fun canStartOver(answers: Answers) = false
}
