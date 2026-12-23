package app.materialclock.core

/** One completed start of a timer, kept locally to learn repeat durations. */
data class TimerRun(
    val durationSeconds: Int,
    val startedAtMillis: Long,
)

/** A learned quick-fill chip surfaced only after repeated recent starts. */
data class TimerSuggestion(
    val durationSeconds: Int,
    val count: Int,
    val lastStartedAtMillis: Long,
)

/**
 * Pure local history for adaptive timer suggestion chips.
 *
 * Keeps Samay completely uncluttered on Day 1: a duration only earns a suggestion chip once the
 * user has actually started that exact duration at least [MIN_RECENT_USES] times within the last
 * [WINDOW_DAYS] days.
 */
object TimerHistory {
    const val WINDOW_DAYS = 30L
    const val WINDOW_MILLIS = WINDOW_DAYS * 24L * 60L * 60L * 1000L
    const val MIN_RECENT_USES = 3
    const val MAX_SUGGESTIONS = 4
    const val MAX_STORED_RUNS = 80

    fun record(existing: List<TimerRun>, durationSeconds: Int, nowMillis: Long): List<TimerRun> {
        val cutoff = nowMillis - WINDOW_MILLIS
        val pruned = existing.filter { it.durationSeconds > 0 && it.startedAtMillis >= cutoff }
        if (durationSeconds <= 0) return pruned.takeLast(MAX_STORED_RUNS)
        return (pruned + TimerRun(durationSeconds, nowMillis)).takeLast(MAX_STORED_RUNS)
    }

    fun forget(existing: List<TimerRun>, durationSeconds: Int): List<TimerRun> =
        existing.filterNot { it.durationSeconds == durationSeconds }

    fun suggestions(
        runs: List<TimerRun>,
        nowMillis: Long,
        minUses: Int = MIN_RECENT_USES,
        maxCount: Int = MAX_SUGGESTIONS,
    ): List<TimerSuggestion> {
        val cutoff = nowMillis - WINDOW_MILLIS
        return runs
            .asSequence()
            .filter { it.durationSeconds > 0 && it.startedAtMillis >= cutoff }
            .groupBy { it.durationSeconds }
            .mapNotNull { (secs, group) ->
                if (group.size < minUses) {
                    null
                } else {
                    TimerSuggestion(
                        durationSeconds = secs,
                        count = group.size,
                        lastStartedAtMillis = group.maxOf { it.startedAtMillis },
                    )
                }
            }
            .sortedWith(
                compareByDescending<TimerSuggestion> { it.count }
                    .thenByDescending { it.lastStartedAtMillis }
                    .thenBy { it.durationSeconds },
            )
            .take(maxCount)
            .toList()
    }

    /** Crisp chip label: `"45s"`, `"4m"`, `"1m 30s"`, `"25m"`, `"1h"`, `"1h 15m"`. */
    fun formatChip(seconds: Int): String {
        val s = seconds.coerceAtLeast(1)
        val h = s / 3600
        val m = (s % 3600) / 60
        val remS = s % 60
        return when {
            h > 0 && m > 0 && remS == 0 -> "${h}h ${m}m"
            h > 0 && m == 0 && remS == 0 -> "${h}h"
            h > 0 -> "${h}h ${m}m ${remS}s"
            m > 0 && remS == 0 -> "${m}m"
            m > 0 -> "${m}m ${remS}s"
            else -> "${remS}s"
        }
    }
}
