package tools.tinybench.android.core

/** Work and breaks in turn. The time left always comes from the clock, so it is right after the app was away. */
data class FocusClock(val phase: Phase = Phase.WORK, /** Finished work sessions. */ val done: Int = 0, /** In milliseconds, while it runs. */ val endsAt: Long? = null, /** While it doesn't. */ val left: Long) {
    enum class Phase { WORK, SHORT, LONG }

    /** Lengths in minutes. A long break comes after [every] sessions. */
    data class Plan(val work: Int = 25, val short: Int = 5, val long: Int = 15, val every: Int = 4, val startsNext: Boolean = false) {
        fun length(phase: Phase) = when (phase) { Phase.WORK -> work; Phase.SHORT -> short; Phase.LONG -> long } * 60_000L
    }

    val isRunning get() = endsAt != null
    fun left(now: Long) = if (endsAt != null) maxOf(0, endsAt - now) else left
    fun start(now: Long) = if (isRunning) this else copy(endsAt = now + left)
    fun pause(now: Long) = if (isRunning) copy(endsAt = null, left = left(now)) else this

    /** What comes after this, from [at] on if it [runs]. */
    fun next(plan: Plan, at: Long, runs: Boolean): FocusClock {
        val done = if (phase == Phase.WORK) done + 1 else done
        val phase = if (phase != Phase.WORK) Phase.WORK else if (done % plan.every == 0) Phase.LONG else Phase.SHORT
        val length = plan.length(phase)
        return FocusClock(phase, done, if (runs) at + length else null, length)
    }

    /** Moves on through everything that ended by [now]. What starts by itself starts when the one before ended. */
    fun caughtUp(plan: Plan, now: Long): FocusClock {
        var clock = this
        var turns = 0
        while (clock.endsAt.let { it != null && now >= it } && turns++ < 1000) clock = clock.next(plan, clock.endsAt!!, plan.startsNext)
        return clock
    }

    /** From 1 on. */
    fun round(plan: Plan) = (if (phase == Phase.WORK) done else done - 1).coerceAtLeast(0) % plan.every + 1

    companion object {
        fun new(plan: Plan) = FocusClock(left = plan.length(Phase.WORK))

        fun say(milliseconds: Long): String {
            val all = (milliseconds + 999) / 1000
            fun two(number: Long) = number.toString().padStart(2, '0')
            return (if (all >= 3600) "${all / 3600}:" else "") + "${two(all / 60 % 60)}:${two(all % 60)}"
        }
    }
}
