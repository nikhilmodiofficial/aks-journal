package app.aks.journal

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
}
