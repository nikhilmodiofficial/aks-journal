package app.aks.journal

/**
 * "Tidy up": careful, rule-based clean-up of text, mostly for entries typed from speech.
 * It only suggests; the person sees the result and decides. It never rewrites words or
 * guesses grammar, so Hindi and Hinglish are left as they are.
 */
object Cleanup {
    data class Result(val text: String, val changes: List<String>) { val changed get() = changes.isNotEmpty() }

    private val fillers = Regex("(?i)(?<![\\p{L}\\p{M}'])(u+m+|u+h+|u+h+m+|h+m+|e+r+m+)(?![\\p{L}\\p{M}'])[,.]?")
    // Only English helper words: Hindi repeats ("dheere dheere", "kabhi kabhi") are meaningful.
    private val repeatable = setOf("i", "the", "a", "an", "to", "and", "is", "it", "we", "that", "of", "in", "so", "but", "my", "was")

    fun suggest(input: String): Result {
        val changes = ArrayList<String>()
        var t = input

        val noFillers = fillers.replace(t, "")
        if (noFillers != t) { changes += "Removed filler sounds (um, uh, hmm)"; t = noFillers }

        val noRepeats = Regex("(?i)(?<![\\p{L}\\p{M}])(\\p{L}+)(\\s+\\1)+(?![\\p{L}\\p{M}])").replace(t) { m ->
            if (m.groupValues[1].lowercase() in repeatable) m.groupValues[1] else m.value
        }
        if (noRepeats != t) { changes += "Removed accidentally repeated words"; t = noRepeats }

        val spaced = t.replace(Regex("[ \\t]+"), " ")
            .replace(Regex(" +([,.!?;:।])"), "$1")
            .replace(Regex("([,!?;])(?=[\\p{L}])"), "$1 ")
            .replace(Regex("(?<=[\\p{Ll}])\\.(?=[\\p{Lu}])"), ". ")
            .replace(Regex(" *\\n *"), "\n")
            .replace(Regex("([,.!?]){2,}")) { m -> if (m.value.all { it == '.' } && m.value.length >= 3) "…" else m.value.last().toString() }
            .trim()
        if (spaced != t.trim()) changes += "Fixed spacing and punctuation"
        t = spaced

        val capped = capitalise(t)
        if (capped != t) { changes += "Capitalised the start of sentences"; t = capped }

        if (t.isNotEmpty() && (t.last().isLetterOrDigit() || Character.getType(t.last()) == Character.NON_SPACING_MARK.toInt() || Character.getType(t.last()) == Character.COMBINING_SPACING_MARK.toInt())) {
            t += if (t.any { it in 'ऀ'..'ॿ' } && !t.any { it in 'a'..'z' || it in 'A'..'Z' }) "।" else "."
            changes += "Added a full stop at the end"
        }
        return Result(t, changes)
    }

    /** Upper-case a Latin letter that starts the text or follows . ? ! or a new line; "i" on its own becomes "I". */
    private fun capitalise(text: String): String {
        val sb = StringBuilder(text)
        var start = true
        for (i in sb.indices) {
            val c = sb[i]
            if (start && c in 'a'..'z') { sb.setCharAt(i, c.uppercaseChar()); start = false }
            else if (c.isLetterOrDigit()) start = false
            else if (c in ".?!\n") start = true
        }
        return sb.toString().replace(Regex("(?<![\\p{L}'])i(?=[ ,.!?']|$)(?![\\p{L}])"), "I")
    }
}
