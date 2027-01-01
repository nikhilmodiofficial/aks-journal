package app.aks.journal

import java.util.Calendar

/**
 * Local "Ask": no model, so it can never invent anything. It finds your own entries by
 * meaning-light but spelling-tolerant matching (Hinglish has no fixed spelling) and by
 * date phrases in English and Hinglish.
 */
object Search {
    private val stop = setOf(
        "the", "and", "for", "with", "that", "this", "from", "have", "had", "was", "were", "what", "when", "where", "which",
        "about", "into", "your", "you", "are", "but", "not", "then", "there", "their", "they", "did", "does", "how", "why",
        "who", "did", "my", "me", "i", "a", "an", "of", "to", "in", "on", "it", "is", "find", "show", "entries", "entry",
        "wrote", "write", "written", "mention", "mentioned", "feel", "felt", "kya", "kab", "maine", "mujhe", "mera", "meri",
        "mere", "ke", "ki", "ka", "ko", "se", "me", "mein", "hai", "tha", "thi", "the", "aur", "bare", "baare", "likha",
        "और", "का", "की", "के", "है", "था", "थी", "में", "से", "को", "क्या", "कब", "मैंने", "मेरे", "मेरा",
    ).map(::fold).toSet()

    /** Lowercase, then fold common Roman-Hindi spelling variants onto one form.
     * For Devanagari words, emits both the Devanagari token and its folded Roman form so
     * Roman Hinglish queries ("papa ki tabiyat") find Devanagari transcripts and vice versa. */
    fun normalize(text: String): String = buildList {
        for (raw in Regex("[\\p{L}\\p{M}\\p{N}]+").findAll(text.lowercase(java.util.Locale.ROOT)).map { it.value }) {
            val f = fold(raw)
            add(f)
            if (raw.any { it in '\u0900'..'\u097F' }) {
                val rom = fold(HinglishScript.toRoman(raw).lowercase(java.util.Locale.ROOT))
                if (rom.isNotEmpty() && rom != f) add(rom)
            }
        }
    }.joinToString(" ")

    fun terms(query: String): List<String> = Regex("[\\p{L}\\p{M}\\p{N}]+")
        .findAll(query.lowercase(java.util.Locale.ROOT))
        .map { it.value }
        .map { raw ->
            if (raw.any { it in '\u0900'..'\u097F' }) {
                fold(HinglishScript.toRoman(raw).lowercase(java.util.Locale.ROOT)).ifEmpty { fold(raw) }
            } else fold(raw)
        }
        .filter { it !in stop && it !in dateWords && it.length >= 2 }
        .toList()

    internal fun fold(word: String): String {
        if (word.any { it in 'ऀ'..'ॿ' }) return word
        var w = word.replace("ee", "i").replace("oo", "u").replace("ph", "f").replace("w", "v").replace("z", "j").replace("q", "k")
        val doubles = Regex("(.)\\1+")
        w = w.replace(doubles, "$1")                         // kaam -> kam
        w = w.replace(Regex("(?<=[bcdfgjklmnprstv])h"), "")  // bhai/bai, kharab/karab
        return w.replace(doubles, "$1")                      // achchha -> acha -> aca, same as acha
    }

    private val dateWords = setOf(
        "today", "yesterday", "week", "month", "year", "last", "this", "aaj", "aj", "kal", "pichle", "pichhle", "pichhli",
        "pichli", "hafte", "hafta", "mahine", "mahina", "saal", "january", "february", "march", "april", "may", "june", "july",
        "august", "september", "october", "november", "december", "jan", "feb", "mar", "apr", "jun", "jul", "aug", "sep",
        "sept", "oct", "nov", "dec",
    ).map(::fold).toSet()

    private val months = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")

    /** A [from, to) millisecond range if the question names a time, else null. */
    fun dateRange(query: String, now: Long = System.currentTimeMillis()): LongRange? {
        val q = " ${query.lowercase()} "
        fun dayStart(offsetDays: Int) = Calendar.getInstance().apply {
            timeInMillis = now; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            add(Calendar.DAY_OF_YEAR, offsetDays)
        }.timeInMillis
        val day = 86_400_000L
        return when {
            Regex(" (today|aaj|aj) ").containsMatchIn(q) -> dayStart(0) until dayStart(1)
            Regex(" (yesterday|kal) ").containsMatchIn(q) -> dayStart(-1) until dayStart(0)
            Regex("(last|pichh?l[ei]) (week|hafte|hafta)").containsMatchIn(q) -> (dayStart(0) - 7 * day) until dayStart(1)
            Regex("(last|pichh?l[ei]) (month|mahine|mahina)").containsMatchIn(q) -> (dayStart(0) - 31 * day) until dayStart(1)
            Regex("(last|pichh?l[ei]) (year|saal)").containsMatchIn(q) -> (dayStart(0) - 365 * day) until dayStart(1)
            else -> monthRange(q, now)
        }
    }

    private fun monthRange(q: String, now: Long): LongRange? {
        val name = Regex(" (jan(uary)?|feb(ruary)?|mar(ch)?|apr(il)?|may|june?|july?|aug(ust)?|sept?(ember)?|oct(ober)?|nov(ember)?|dec(ember)?) ")
            .find(q)?.groupValues?.get(1) ?: return null
        val index = months.indexOf(name.take(3))
        val cal = Calendar.getInstance().apply { timeInMillis = now }
        var year = cal.get(Calendar.YEAR)
        if (index > cal.get(Calendar.MONTH)) year -= 1 // "March" in October means this March; in February, last March.
        Regex(" (20\\d\\d) ").find(q)?.groupValues?.get(1)?.toInt()?.let { year = it }
        val start = Calendar.getInstance().apply { clear(); set(year, index, 1) }
        val end = (start.clone() as Calendar).apply { add(Calendar.MONTH, 1) }
        return start.timeInMillis until end.timeInMillis
    }

    /**
     * One answer card. [highlight] marks the sentence that best answers the question, inside [snippet].
     * [why]: "words" (your words appear), "meaning" (similar in meaning), "both", or "date".
     */
    data class Hit(val entry: Entry, val snippet: String, val highlight: IntRange? = null, val why: String = "words")

    /** The question without date phrases and question words, in its original spelling, for meaning search. */
    fun meaningText(query: String): String = Regex("[\\p{L}\\p{M}\\p{N}']+").findAll(query).map { it.value }
        .filter { w -> fold(w.lowercase()).let { it !in stop && it !in dateWords } }.joinToString(" ")

    /** A short excerpt of [text] around the sentence [focus] (offsets in [text]), with that sentence marked. */
    fun evidence(text: String, focus: IntRange, width: Int = 240): Pair<String, IntRange?> {
        if (text.isBlank()) return "" to null
        val f = focus.first.coerceIn(0, text.length - 1)..focus.last.coerceIn(0, text.length - 1)
        var from = f.first; var to = f.last + 1
        // Grow by whole sentences either side while it fits.
        val sentences = Passages.sentences(text)
        val at = sentences.indexOfFirst { f.first in it || it.first >= f.first }.coerceAtLeast(0)
        var lo = at; var hi = at
        while (true) {
            val grew = when {
                lo > 0 && sentences[hi].last + 1 - sentences[lo - 1].first <= width -> { lo--; true }
                hi < sentences.lastIndex && sentences[hi + 1].last + 1 - sentences[lo].first <= width -> { hi++; true }
                else -> false
            }
            if (!grew) break
        }
        if (sentences.isNotEmpty()) { from = minOf(from, sentences[lo].first); to = maxOf(to, sentences[hi].last + 1) }
        if (to - from > width + 80) { from = f.first; to = minOf(text.length, f.first + width) }
        val raw = text.substring(from, to)
        val prefix = if (from > 0) "…" else ""
        val suffix = if (to < text.length) "…" else ""
        val start = (f.first - from).coerceAtLeast(0) + prefix.length
        val end = (minOf(f.last + 1, to) - from) + prefix.length
        val flat = (prefix + raw + suffix).replace('\n', ' ')
        return flat to (start until end).takeIf { end > start }
    }

    /** The sentence of [body] holding the first of [terms] (spelling-tolerant), if any. */
    fun sentenceWith(body: String, terms: List<String>): IntRange? = Passages.sentences(body).firstOrNull { r ->
        val norm = normalize(body.substring(r.first, r.last + 1)).split(' ')
        terms.any { t -> norm.any { it.startsWith(t) } }
    }

    /** Rank: more distinct terms matched first, title hits weigh more, then newest. */
    fun rank(entries: List<Entry>, terms: List<String>): List<Hit> = entries.map { e ->
        val title = normalize(e.title); val body = normalize("${e.body} ${e.tags.joinToString(" ")}")
        val score = terms.sumOf { t -> (if (title.contains(t)) 3 else 0) + (if (body.contains(t)) 2 else 0) }
        e to score
    }.sortedWith(compareByDescending<Pair<Entry, Int>> { it.second }.thenByDescending { it.first.createdAt })
        .map { (e, _) -> Hit(e, snippet(e.body, terms)) }

    fun snippet(body: String, terms: List<String>, width: Int = 180): String {
        val flat = body.replace(Regex("\\s+"), " ").trim()
        if (flat.length <= width) return flat
        val words = flat.split(' ')
        val hit = words.indexOfFirst { w ->
            val normed = normalize(w).split(' ')
            terms.any { t -> normed.any { it.startsWith(t) } }
        }.coerceAtLeast(0)
        val from = (hit - 8).coerceAtLeast(0)
        val text = words.drop(from).joinToString(" ").take(width)
        return (if (from > 0) "…" else "") + text + "…"
    }
}
