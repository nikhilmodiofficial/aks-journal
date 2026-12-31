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

    @Test fun hinglishMergerRescuesDroppedEnglishStretch() {
        val hi = listOf(
            TimedWord("आज", 0.1f, 0.4f),
            TimedWord("meeting", 0.5f, 0.9f),
            TimedWord("अच्छी", 1.0f, 1.4f),
            TimedWord("थी।", 1.5f, 1.8f),
        )
        val en = listOf(
            TimedWord("meeting", 0.5f, 0.9f),
            TimedWord("We", 3.0f, 3.3f),
            TimedWord("shipped", 3.4f, 3.8f),
            TimedWord("the", 3.9f, 4.1f),
            TimedWord("release.", 4.2f, 4.7f),
        )
        assertEquals("आज meeting अच्छी थी। We shipped the release.", HinglishMerger.merge(hi, en))
    }
}
