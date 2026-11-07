package app.aks.journal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.util.Calendar
import java.util.GregorianCalendar
import java.util.TimeZone

class CleanupTest {
    @Test fun tidiesSpokenEnglish() =
        assertEquals("So I went to the office, and it was fine.", Cleanup.suggest("umm so i i went to the the office ,and uh it was fine   hmm").text)
    @Test fun keepsHindiRepeats() =
        assertEquals("Aaj dheere dheere kaam hua kabhi kabhi aisa hota hai.", Cleanup.suggest("aaj dheere dheere kaam hua kabhi kabhi aisa hota hai").text)
    @Test fun devanagariGetsDanda() = assertEquals("आज अच्छा दिन था।", Cleanup.suggest("आज अच्छा दिन था").text)
    @Test fun cleanTextIsLeftAlone() = assertFalse(Cleanup.suggest("All good. Done.").changed)
    @Test fun numbersAndWordsSafe() {
        assertEquals("Version 1.5 shipped… finally.", Cleanup.suggest("Version 1.5 shipped... finally").text)
        assertEquals("Umami tastes great.", Cleanup.suggest("Umami tastes great").text)
    }
}

class InsightsTest {
    private val zone = TimeZone.getTimeZone("Asia/Kolkata")
    private val now = GregorianCalendar(zone).apply { set(2026, Calendar.NOVEMBER, 7, 21, 0) }.timeInMillis
    private val day = 86_400_000L
    private val entries = listOf(0, 1, 2, 5, 6, 7, 8, 40).map { Entry(createdAt = now - it * day, body = "one two three", mood = 4, tags = listOf("Work")) } +
        Entry(createdAt = now - day, body = "", audioBytes = 10)

    @Test fun streaksAndTotals() {
        val s = Insights.compute(entries, now, zone)
        assertEquals(3, s.currentStreak); assertEquals(4, s.longestStreak)
        assertEquals(7, s.daysWritten30); assertEquals(9, s.entries); assertEquals(24, s.words)
        assertEquals("work" to 8, s.topTags.first()); assertEquals(5, s.weeks.last())
    }
    @Test fun streakSurvivesUntilTonight() =
        assertEquals(2, Insights.compute(entries.filter { it.createdAt < now - day / 2 }, now, zone).currentStreak)
    @Test fun emptyJournal() = assertEquals(0, Insights.compute(emptyList(), now, zone).entries)
    @Test fun shareHasNoWords() = assertFalse(Insights.shareText(Insights.compute(entries, now, zone)).contains("one two"))
}

class EvidenceTest {
    private val body = "First line here. The board meeting was tense and I felt unprepared. Later we had chai."
    @Test fun marksTheSentence() {
        val (snip, hl) = Search.evidence(body, 17..66, 60)
        assertEquals("The board meeting was tense and I felt unprepared.", snip.substring(hl!!.first, hl.last + 1))
    }
    @Test fun findsSentenceWithWord() = assertEquals(17..66, Search.sentenceWith(body, Search.terms("meeting")))
    @Test fun meaningTextDropsQuestionWords() = assertEquals("team", Search.meaningText("pichhle hafte kya maine team ke baare mein likha"))
}
