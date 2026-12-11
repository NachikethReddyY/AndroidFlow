package app.androidflow.service

/** Pure helpers for the recording length cap and its last-30-seconds countdown. */
object RecordingLimit {
    const val COUNTDOWN_SECONDS = 30
    const val ABSOLUTE_MAX_SECONDS = 600
    const val MIN_SECONDS = 10

    fun maxSeconds(maxRecordingMinutes: Int): Int =
        (maxRecordingMinutes * 60).coerceIn(MIN_SECONDS, ABSOLUTE_MAX_SECONDS)

    /** Whole seconds left when inside the countdown window, otherwise null. */
    fun countdown(maxSeconds: Int, elapsedSeconds: Float): Int? {
        val left = kotlin.math.ceil(maxSeconds - elapsedSeconds.toDouble()).toInt()
        return if (left in 0..COUNTDOWN_SECONDS) left else null
    }
}
