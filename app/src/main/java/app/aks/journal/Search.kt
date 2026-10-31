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

    /** Lowercase, then fold common Roman-Hindi spelling variants onto one form. */
    fun normalize(text: String): String = tokensOf(text).joinToString(" ")

    fun terms(query: String): List<String> = tokensOf(query).filter { it !in stop && it !in dateWords && it.length >= 2 }

    private fun tokensOf(text: String): List<String> =
        Regex("[\\p{L}\\p{M}\\p{N}]+").findAll(text.lowercase()).map { fold(it.value) }.toList()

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

    data class Hit(val entry: Entry, val snippet: String)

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
        val hit = words.indexOfFirst { w -> terms.any { fold(w.lowercase().filter(Char::isLetterOrDigit)).startsWith(it) } }.coerceAtLeast(0)
        val from = (hit - 8).coerceAtLeast(0)
        val text = words.drop(from).joinToString(" ").take(width)
        return (if (from > 0) "…" else "") + text + "…"
    }
}
