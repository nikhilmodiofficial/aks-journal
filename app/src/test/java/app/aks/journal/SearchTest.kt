package app.aks.journal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class SearchTest {
    @Test fun hinglishSpellingsMeet() {
        assertEquals(Search.fold("kaam"), Search.fold("kam"))
        assertEquals(Search.fold("achchha"), Search.fold("acha"))
        assertEquals(Search.fold("bhai"), Search.fold("bai"))
        assertEquals(Search.fold("zindagi"), Search.fold("jindagi"))
        assertEquals("काम", Search.fold("काम"))
    }

    @Test fun questionWordsAreDropped() {
        assertEquals(listOf("kam"), Search.terms("kya maine kaam ke baare mein likha?"))
    }

    @Test fun datePhrases() {
        val now = Calendar.getInstance().apply { set(2026, Calendar.OCTOBER, 31, 12, 0) }.timeInMillis
        val week = Search.dateRange("pichhle hafte kya hua", now)!!
        assertTrue(now in week && now - 6L * 86_400_000 in week)
        val march = Search.dateRange("what did I write in March", now)!!
        val mid = Calendar.getInstance().apply { set(2026, Calendar.MARCH, 15) }.timeInMillis
        assertTrue(mid in march)
        val december = Search.dateRange("december", now)!! // a future month means last year's
        assertTrue(Calendar.getInstance().apply { set(2025, Calendar.DECEMBER, 10) }.timeInMillis in december)
        assertNotNull(Search.dateRange("kal", now))
        assertNull(Search.dateRange("family dinner", now))
    }

    @Test fun rankingPrefersTitleThenRecency() {
        val a = Entry(id = "aaaaaaaa1", createdAt = 1, title = "Work", body = "")
        val b = Entry(id = "bbbbbbbb2", createdAt = 2, title = "", body = "work stuff")
        assertEquals(listOf(a, b), Search.rank(listOf(b, a), listOf("vork")).map { it.entry })
    }

    @Test fun hinglishTransliterationPreservesEnglishAndPunctuation() {
        assertEquals("Aaj meeting achchhi thi.", HinglishScript.toRoman("आज meeting अच्छी थी।"))
        assertEquals("Karna", HinglishScript.toRoman("करना"))
        assertEquals("Namaste duniya", HinglishScript.toRoman("नमस्ते दुनिया"))
    }

    @Test fun romanQueryMatchesDevanagariTranscriptAndViceVersa() {
        val devEntry = "पापा की तबीयत ठीक नहीं थी, आज सुबह बहुत बारिश हुई।"
        val normDev = Search.normalize(devEntry)
        val romanTerms = Search.terms("papa ki tabiyat")
        assertTrue(romanTerms.isNotEmpty())
        assertTrue(romanTerms.all { normDev.contains(it) })

        val morningTerms = Search.terms("aaj subah barish")
        assertTrue(morningTerms.all { normDev.contains(it) })
        assertNotNull(Search.sentenceWith(devEntry, romanTerms))

        val romanEntry = "papa ne subah call kiya"
        val normRoman = Search.normalize(romanEntry)
        val devTerms = Search.terms("पापा सुबह")
        assertTrue(devTerms.isNotEmpty())
        assertTrue(devTerms.all { normRoman.contains(it) })
    }
}

class TidyTest {
    @org.junit.Test fun dropsWordsRepeatedAcrossChunks() =
        org.junit.Assert.assertEquals("aaj office mein meeting thi", Tidy.join("aaj office mein", "mein meeting thi"))
    @org.junit.Test fun capitalisesAfterFullStop() =
        org.junit.Assert.assertEquals("It went well. Then we left", Tidy.join("It went well.", "then we left"))
    @org.junit.Test fun emptySidesAreFine() {
        org.junit.Assert.assertEquals("Hello", Tidy.join("", "hello"))
        org.junit.Assert.assertEquals("hello", Tidy.join("hello", "  "))
    }
}
