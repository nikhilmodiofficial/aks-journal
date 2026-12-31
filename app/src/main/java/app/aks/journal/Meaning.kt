package app.aks.journal

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.Normalizer
import kotlin.math.sqrt

/*
 * Meaning search, fully on the phone. No language model: a static embedding table
 * (potion-base-8M, MIT) turns a passage into 256 numbers by averaging the rows of its
 * word pieces. Passages that mean similar things land close together, even with no
 * word in common. Nothing is generated, so nothing can be invented.
 *
 * Everything in this file is plain Kotlin (no Android), so it is unit-tested on the JVM.
 */

/** BERT-style uncased WordPiece, matching the Hugging Face tokenizer the model was trained with. */
class WordPiece(vocab: List<String>) {
    private val ids = HashMap<String, Int>(vocab.size * 2).apply { vocab.forEachIndexed { i, w -> put(w, i) } }
    val unk = ids["[UNK]"] ?: -1

    fun ids(text: String, limit: Int = 512): IntArray {
        val out = ArrayList<Int>()
        for (word in words(normalize(text))) {
            if (out.size >= limit) break
            piece(word, out)
        }
        return out.take(limit).toIntArray()
    }

    /** Clean, isolate CJK, strip accents (NFD, drop non-spacing marks), lowercase. */
    internal fun normalize(text: String): String {
        val sb = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i); i += Character.charCount(cp)
            when {
                cp == 0 || cp == 0xFFFD -> Unit
                cp == '\t'.code || cp == '\n'.code || cp == '\r'.code || Character.getType(cp) == Character.SPACE_SEPARATOR.toInt() -> sb.append(' ')
                isControl(cp) -> Unit
                isCjk(cp) -> sb.append(' ').appendCodePoint(cp).append(' ')
                else -> sb.appendCodePoint(cp)
            }
        }
        val nfd = Normalizer.normalize(sb, Normalizer.Form.NFD)
        val stripped = StringBuilder(nfd.length)
        var j = 0
        while (j < nfd.length) {
            val cp = nfd.codePointAt(j); j += Character.charCount(cp)
            if (Character.getType(cp) != Character.NON_SPACING_MARK.toInt()) stripped.appendCodePoint(cp)
        }
        return stripped.toString().lowercase(java.util.Locale.ROOT)
    }

    /** Split on white space, and give every punctuation mark its own word. */
    internal fun words(text: String): List<String> {
        val out = ArrayList<String>(); val cur = StringBuilder()
        fun flush() { if (cur.isNotEmpty()) { out += cur.toString(); cur.setLength(0) } }
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i); i += Character.charCount(cp)
            when {
                Character.isWhitespace(cp) || Character.isSpaceChar(cp) -> flush()
                isPunctuation(cp) -> { flush(); out += String(Character.toChars(cp)) }
                else -> cur.appendCodePoint(cp)
            }
        }
        flush()
        return out
    }

    /** Greedy longest-match-first; a word that cannot be fully pieced becomes one unknown token. */
    private fun piece(word: String, out: MutableList<Int>) {
        val cps = word.codePoints().toArray()
        if (cps.size > 100) { out += unk; return }
        val found = ArrayList<Int>()
        var start = 0
        while (start < cps.size) {
            var end = cps.size; var id = -1
            while (start < end) {
                val sub = String(cps, start, end - start).let { if (start > 0) "##$it" else it }
                val hit = ids[sub]
                if (hit != null) { id = hit; break }
                end--
            }
            if (id < 0) { out += unk; return }
            found += id; start = end
        }
        out += found
    }

    private fun isControl(cp: Int) = when (Character.getType(cp)) {
        Character.CONTROL.toInt(), Character.FORMAT.toInt(), Character.UNASSIGNED.toInt(), Character.PRIVATE_USE.toInt() -> true
        else -> false
    }

    private fun isPunctuation(cp: Int): Boolean {
        if (cp in 33..47 || cp in 58..64 || cp in 91..96 || cp in 123..126) return true
        return when (Character.getType(cp)) {
            Character.CONNECTOR_PUNCTUATION.toInt(), Character.DASH_PUNCTUATION.toInt(), Character.START_PUNCTUATION.toInt(),
            Character.END_PUNCTUATION.toInt(), Character.INITIAL_QUOTE_PUNCTUATION.toInt(), Character.FINAL_QUOTE_PUNCTUATION.toInt(),
            Character.OTHER_PUNCTUATION.toInt() -> true
            else -> false
        }
    }

    private fun isCjk(cp: Int) = cp in 0x4E00..0x9FFF || cp in 0x3400..0x4DBF || cp in 0x20000..0x2A6DF || cp in 0x2A700..0x2B73F ||
        cp in 0x2B740..0x2B81F || cp in 0x2B820..0x2CEAF || cp in 0xF900..0xFAFF || cp in 0x2F800..0x2FA1F
}

/** The embedding table: int8 rows with one float scale per row ("aksv" format, written at build time). */
class StaticTable(val rows: Int, val dims: Int, private val scales: FloatArray, private val weights: ByteArray) {
    fun addRow(id: Int, into: FloatArray) {
        val s = scales[id]; val base = id * dims
        for (d in 0 until dims) into[d] += weights[base + d] * s
    }

    companion object {
        fun parse(bytes: ByteArray): StaticTable {
            val raw = if (bytes.size >= 6 && bytes[0] == 0xFD.toByte() && bytes[1] == 0x37.toByte() && bytes[2] == 0x7A.toByte() && bytes[3] == 0x58.toByte()) {
                org.tukaani.xz.XZInputStream(bytes.inputStream()).use { it.readBytes() }
            } else bytes
            val b = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
            val magic = ByteArray(4).also { b.get(it) }
            require(String(magic, Charsets.US_ASCII) == "AKSV" && b.int == 1) { "Unknown embedding file" }
            val rows = b.int; val dims = b.int
            require(rows > 0 && dims > 0 && raw.size == 16 + rows * 4 + rows * dims) { "Embedding file is damaged" }
            val scales = FloatArray(rows) { b.float }
            val weights = ByteArray(rows * dims).also { b.get(it) }
            return StaticTable(rows, dims, scales, weights)
        }
    }
}

class Embedder(private val tokens: WordPiece, private val table: StaticTable, val version: String) {
    val dims get() = table.dims

    /** A unit-length vector for [text], or null when it has no known word pieces at all. */
    fun embed(text: String): FloatArray? {
        val ids = tokens.ids(text).filter { it != tokens.unk && it in 0 until table.rows }
        if (ids.isEmpty()) return null
        val v = FloatArray(table.dims)
        for (id in ids) table.addRow(id, v)
        return Vectors.unit(v)
    }
}

object Vectors {
    fun unit(v: FloatArray): FloatArray? {
        var n = 0.0; for (x in v) n += x * x
        if (n <= 1e-12) return null
        val inv = (1.0 / sqrt(n)).toFloat()
        return FloatArray(v.size) { v[it] * inv }
    }

    fun dot(a: FloatArray, b: FloatArray): Float { var s = 0f; for (i in a.indices) s += a[i] * b[i]; return s }

    /** Stored form: float32 scale, then int8 values. A unit vector keeps ~3 significant digits. */
    fun pack(v: FloatArray): ByteArray {
        var max = 0f; for (x in v) max = maxOf(max, kotlin.math.abs(x))
        val scale = if (max == 0f) 1f else max / 127f
        val b = ByteBuffer.allocate(4 + v.size).order(ByteOrder.LITTLE_ENDIAN).putFloat(scale)
        for (x in v) b.put(Math.round(x / scale).coerceIn(-127, 127).toByte())
        return b.array()
    }

    fun unpack(bytes: ByteArray): FloatArray {
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val scale = b.float
        return FloatArray(bytes.size - 4) { b.get() * scale }
    }
}

/** A passage of an entry: the title (start = -1), or a span of 1 to 3 sentences of the body. */
data class Passage(val start: Int, val end: Int, val text: String)

object Passages {
    private const val MAX_CHARS = 320
    private const val MAX_SENTENCES = 3

    /** Sentence spans of [text] as [start, end) offsets; ends at . ? ! । or a line break. */
    fun sentences(text: String): List<IntRange> {
        val out = ArrayList<IntRange>()
        var start = 0
        var i = 0
        fun close(end: Int) {
            var s = start; var e = end
            while (s < e && text[s].isWhitespace()) s++
            while (e > s && text[e - 1].isWhitespace()) e--
            if (e > s) out += s until e
            start = end
        }
        while (i < text.length) {
            val c = text[i]
            if (c == '\n') close(i + 1)
            else if (c in ".?!।" && (i + 1 == text.length || text[i + 1].isWhitespace())) close(i + 1)
            i++
        }
        close(text.length)
        return out
    }

    fun of(title: String, body: String): List<Passage> {
        val out = ArrayList<Passage>()
        if (title.isNotBlank()) out += Passage(-1, -1, title.trim())
        var group = ArrayList<IntRange>()
        fun flush() {
            if (group.isEmpty()) return
            val s = group.first().first; val e = group.last().last + 1
            out += Passage(s, e, body.substring(s, e)); group = ArrayList()
        }
        for (r in sentences(body)) {
            // A very long sentence (speech without full stops) is cut into pieces of whole words.
            if (r.last + 1 - r.first > MAX_CHARS) { flush(); out += longSpans(body, r) ; continue }
            val wouldBe = if (group.isEmpty()) 0 else r.last + 1 - group.first().first
            if (group.size >= MAX_SENTENCES || wouldBe > MAX_CHARS) flush()
            group += r
        }
        flush()
        return out
    }

    private fun longSpans(body: String, r: IntRange): List<Passage> {
        val out = ArrayList<Passage>()
        var s = r.first
        while (s <= r.last) {
            var e = minOf(r.last + 1, s + MAX_CHARS)
            if (e < r.last + 1) { val space = body.lastIndexOf(' ', e); if (space > s + MAX_CHARS / 2) e = space }
            out += Passage(s, e, body.substring(s, e).trim())
            s = e
            while (s <= r.last && body[s] == ' ') s++
        }
        return out
    }
}

/** Every stored passage vector of the journal, held in memory while searching. */
class VectorIndex(private val owners: List<String>, private val spans: List<IntRange>, private val vectors: List<FloatArray>) {
    val size get() = owners.size

    data class Match(val entryId: String, val span: IntRange, val score: Float)

    /** Best passage per entry, highest first, only those at or above [minScore]. */
    fun search(query: FloatArray, minScore: Float, limit: Int = 30, allowed: (String) -> Boolean = { true }): List<Match> {
        val best = HashMap<String, Match>()
        for (i in vectors.indices) {
            val id = owners[i]; if (!allowed(id)) continue
            val s = Vectors.dot(query, vectors[i])
            if (s >= minScore && (best[id]?.score ?: -2f) < s) best[id] = Match(id, spans[i], s)
        }
        return best.values.sortedByDescending { it.score }.take(limit)
    }

    /** Entries whose passages come closest to any passage of [entryId], excluding itself. */
    fun related(entryId: String, minScore: Float, limit: Int = 3): List<Match> {
        val mine = vectors.indices.filter { owners[it] == entryId }
        if (mine.isEmpty()) return emptyList()
        val best = HashMap<String, Match>()
        for (i in vectors.indices) {
            val id = owners[i]; if (id == entryId) continue
            var s = -2f; for (m in mine) s = maxOf(s, Vectors.dot(vectors[m], vectors[i]))
            if (s >= minScore && (best[id]?.score ?: -2f) < s) best[id] = Match(id, spans[i], s)
        }
        return best.values.sortedByDescending { it.score }.take(limit)
    }
}

/** Reciprocal rank fusion: an entry ranked well by both searches beats one ranked well by only one. */
object Fusion {
    fun fuse(lists: List<List<String>>, k: Int = 60): List<String> {
        val score = HashMap<String, Double>()
        for (list in lists) list.forEachIndexed { rank, id -> score[id] = (score[id] ?: 0.0) + 1.0 / (k + rank + 1) }
        return score.entries.sortedByDescending { it.value }.map { it.key }
    }
}
