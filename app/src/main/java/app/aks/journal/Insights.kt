package app.aks.journal

import java.util.Calendar
import java.util.TimeZone

/**
 * Your writing, at a glance. Worked out on the phone from your entries every time you look;
 * nothing is recorded about how you use AKS, and nothing is sent anywhere.
 */
data class Snapshot(
    val entries: Int,
    val words: Int,
    val daysWritten30: Int,
    val entries30: Int,
    val words30: Int,
    val currentStreak: Int,
    val longestStreak: Int,
    val averageWords: Int,
    val voiceShare: Int,               // percent of entries captured by voice
    val favouriteTime: String?,        // "Morning" | "Afternoon" | "Evening" | "Late night"
    val moods30: IntArray,             // counts for MOODS 1..5 in the last 30 days
    val topTags: List<Pair<String, Int>>,
    val weeks: IntArray,               // days written in each of the last 8 weeks, oldest first
    val firstEntry: Long?,
)

object Insights {
    private const val DAY = 86_400_000L

    fun words(text: String) = Regex("[\\p{L}\\p{M}\\p{N}']+").findAll(text).count()

    fun compute(entries: List<Entry>, now: Long = System.currentTimeMillis(), zone: TimeZone = TimeZone.getDefault()): Snapshot {
        fun dayIndex(t: Long) = Math.floorDiv(t + zone.getOffset(t), DAY)
        val today = dayIndex(now)
        val days = entries.map { dayIndex(it.createdAt) }.toSortedSet()
        val recent = entries.filter { dayIndex(it.createdAt) in (today - 29)..today }

        var current = 0
        var d = if (today in days) today else today - 1
        while (d in days) { current++; d-- }
        var longest = 0; var run = 0; var prev = Long.MIN_VALUE
        for (x in days) { run = if (x == prev + 1) run + 1 else 1; longest = maxOf(longest, run); prev = x }

        val counts = entries.map { words("${it.title} ${it.body}") }
        val written = counts.filter { it > 0 }
        val hours = entries.map { Calendar.getInstance(zone).apply { timeInMillis = it.createdAt }.get(Calendar.HOUR_OF_DAY) }
        val slot = hours.groupingBy { h -> when (h) { in 5..11 -> "Morning"; in 12..16 -> "Afternoon"; in 17..21 -> "Evening"; else -> "Late night" } }
            .eachCount().maxByOrNull { it.value }?.key
        val moods = IntArray(5).also { m -> recent.forEach { if (it.mood in 1..5) m[it.mood - 1]++ } }
        val tags = entries.flatMap { e -> e.tags.map { it.lowercase() } }.groupingBy { it }.eachCount()
            .entries.sortedByDescending { it.value }.take(3).map { it.key to it.value }
        val weeks = IntArray(8) { w ->
            val end = today - (7 - w) * 7L; ((end - 6)..end).count { it in days }
        }
        return Snapshot(
            entries = entries.size,
            words = counts.sum(),
            daysWritten30 = recent.map { dayIndex(it.createdAt) }.toSet().size,
            entries30 = recent.size,
            words30 = recent.sumOf { words("${it.title} ${it.body}") },
            currentStreak = current,
            longestStreak = longest,
            averageWords = if (written.isEmpty()) 0 else written.sum() / written.size,
            voiceShare = if (entries.isEmpty()) 0 else entries.count { it.fromVoice || it.hasAudio } * 100 / entries.size,
            favouriteTime = slot,
            moods30 = moods,
            topTags = tags,
            weeks = weeks,
            firstEntry = entries.minOfOrNull { it.createdAt },
        )
    }

    /** Numbers only, never a word of what you wrote: for when you choose to share your progress. */
    fun shareText(s: Snapshot) = buildString {
        appendLine("My journaling with AKS")
        appendLine("Entries: ${s.entries}")
        appendLine("Days written in the last 30: ${s.daysWritten30}")
        appendLine("Current streak: ${s.currentStreak} day${if (s.currentStreak == 1) "" else "s"} (longest ${s.longestStreak})")
        appendLine("Words in the last 30 days: ${s.words30}")
        s.favouriteTime?.let { appendLine("I usually write: ${it.lowercase()}") }
    }.trim()
}
