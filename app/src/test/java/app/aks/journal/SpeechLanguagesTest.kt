package app.aks.journal

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechLanguagesTest {
    @Test fun hindiChosenButNotInstalledFallsBackToEnglish() =
        assertEquals("en-IN", SpeechLanguages.pick("hi-IN", listOf("en-US", "en-IN")))

    @Test fun hindiUsedWhenInstalled() = assertEquals("hi-IN", SpeechLanguages.pick("hi-IN", listOf("en-IN", "hi-IN")))

    @Test fun matchesRegionVariantsAndUnderscores() {
        assertEquals("hi_IN", SpeechLanguages.pick("hi-IN", listOf("hi_IN")))
        assertEquals("en-US", SpeechLanguages.pick("en-IN", listOf("en-US", "fr-FR")))
    }

    @Test fun unknownListNeverStartsInHindi() {
        assertEquals("en-IN", SpeechLanguages.pick("hi-IN", null))
        assertEquals("en-IN", SpeechLanguages.pick("hi-IN", emptyList()))
        assertEquals("en-IN", SpeechLanguages.pick("en-IN", null))
    }

    @Test fun nothingUsableKeepsTheChoice() = assertEquals("en-IN", SpeechLanguages.pick("en-IN", listOf("fr-FR")))

    @Test fun hasLanguage() {
        assertTrue(SpeechLanguages.has(listOf("en-IN", "hi-IN"), "hi"))
        assertFalse(SpeechLanguages.has(listOf("en-IN"), "hi"))
        assertFalse(SpeechLanguages.has(null, "hi"))
    }

    @Test fun formatsTinyAsrWordsAndParagraphs() {
        val words = JSONArray(
            """[
                {"text":"Hello,","join":false},
                {"text":"world.","join":false},
                {"text":"\n\n","join":true},
                {"text":"Second","join":false},
                {"text":"paragraph.","join":false}
            ]"""
        )
        assertEquals("Hello, world.\n\nSecond paragraph.", TinyAsrEngine.formatWords(words))
        assertEquals("", TinyAsrEngine.formatWords(null))
        assertEquals("", TinyAsrEngine.formatWords(JSONArray()))
    }

    @Test fun arbitratorPicksEnglishOverDevanagariTransliterationWhenLidSaysEnglish() {
        val hiGarbled = listOf(
            TimedWord("ऑनेस्टली", 0.1f, 0.5f),
            TimedWord("आई", 0.6f, 0.8f),
            TimedWord("थिंक", 0.9f, 1.2f),
            TimedWord("वी", 1.3f, 1.5f),
            TimedWord("शुड", 1.6f, 1.9f),
            TimedWord("डिले", 2.0f, 2.4f),
        )
        val enClean = listOf(
            TimedWord("Honestly,", 0.1f, 0.5f),
            TimedWord("I", 0.6f, 0.8f),
            TimedWord("think", 0.9f, 1.2f),
            TimedWord("we", 1.3f, 1.5f),
            TimedWord("should", 1.6f, 1.9f),
            TimedWord("delay.", 2.0f, 2.4f),
        )
        val chosen = HinglishMerger.arbitrateTurn(hiGarbled, enClean, "en", 0.85f)
        assertEquals("Honestly, I think we should delay.", HinglishMerger.format(chosen))
    }

    @Test fun arbitratorPicksHindiOverEnglishHallucinationWhenLidSaysHindi() {
        val hiClean = listOf(
            TimedWord("आज", 0.1f, 0.4f),
            TimedWord("सुबह", 0.5f, 0.9f),
            TimedWord("बहुत", 1.0f, 1.4f),
            TimedWord("बारिश", 1.5f, 1.9f),
            TimedWord("हुई।", 2.0f, 2.4f),
        )
        val enHallucinated = listOf(
            TimedWord("Are", 0.1f, 0.4f),
            TimedWord("you", 0.5f, 0.9f),
            TimedWord("super", 1.0f, 1.4f),
            TimedWord("bored", 1.5f, 1.9f),
            TimedWord("here.", 2.0f, 2.4f),
        )
        val chosen = HinglishMerger.arbitrateTurn(hiClean, enHallucinated, "hi", 0.82f)
        assertEquals("आज सुबह बहुत बारिश हुई।", HinglishMerger.format(chosen))
    }

    @Test fun spliceGapsRescuesDroppedMidSentenceEnglishClause() {
        val hi = listOf(
            TimedWord("यार", 0.1f, 0.4f),
            TimedWord("मुझे", 0.5f, 0.8f),
            TimedWord("लगता", 0.9f, 1.3f),
            TimedWord("है", 1.4f, 1.6f),
            // 2.6 s silent drop by Hindi model while speaker switches to English
            TimedWord("क्योंकि", 4.2f, 4.6f),
            TimedWord("टाइम", 4.7f, 5.0f),
            TimedWord("कम", 5.1f, 5.3f),
            TimedWord("है।", 5.4f, 5.7f),
        )
        val en = listOf(
            TimedWord("we", 1.7f, 1.9f),
            TimedWord("should", 2.0f, 2.4f),
            TimedWord("redesign", 2.5f, 3.1f),
            TimedWord("the", 3.2f, 3.4f),
            TimedWord("onboarding", 3.5f, 4.1f),
        )
        val chosen = HinglishMerger.arbitrateTurn(hi, en, "hi", 0.65f)
        assertEquals(
            "यार मुझे लगता है we should redesign the onboarding क्योंकि टाइम कम है।",
            HinglishMerger.format(chosen),
        )
    }

    @Test fun uncertainLidStillRescuesSilentDrop() {
        val hi = listOf(TimedWord("ओके", 0.1f, 0.3f))
        val en = listOf(
            TimedWord("Sounds", 0.1f, 0.5f),
            TimedWord("good,", 0.6f, 0.9f),
            TimedWord("let's", 1.0f, 1.3f),
            TimedWord("ship", 1.4f, 1.7f),
            TimedWord("it.", 1.8f, 2.1f),
        )
        val chosen = HinglishMerger.arbitrateTurn(hi, en, null, 0f)
        assertEquals("Sounds good, let's ship it.", HinglishMerger.format(chosen))
    }

    @Test fun mergeSwitchesCleanlyAcrossMultiTurnVoiceNoteWithPerSpanLid() {
        val hi = listOf(
            TimedWord("आज", 0.1f, 0.4f),
            TimedWord("meeting", 0.5f, 0.9f),
            TimedWord("अच्छी", 1.0f, 1.4f),
            TimedWord("थी।", 1.5f, 1.8f),
            // Second span (pure English, garbled by hi)
            TimedWord("वी", 3.5f, 3.8f),
            TimedWord("शिप्ड", 3.9f, 4.3f),
            TimedWord("द", 4.4f, 4.6f),
            TimedWord("रिलीज", 4.7f, 5.1f),
        )
        val en = listOf(
            TimedWord("meeting", 0.5f, 0.9f),
            TimedWord("We", 3.5f, 3.8f),
            TimedWord("shipped", 3.9f, 4.3f),
            TimedWord("the", 4.4f, 4.6f),
            TimedWord("release.", 4.7f, 5.1f),
        )
        val result = HinglishMerger.merge(hi, en) { start, _ ->
            if (start < 2.5f) "hi" to 0.78f else "en" to 0.88f
        }
        assertEquals("आज meeting अच्छी थी। We shipped the release.", result)
    }
}
