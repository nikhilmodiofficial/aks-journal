package app.aks.journal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class MeaningTest {
    private fun res(name: String) = javaClass.classLoader!!.getResource(name)!!.readText()

    /** Same ids as Hugging Face's own tokenizer on accents, Devanagari, CJK, emoji, control characters. */
    @Test fun wordPieceMatchesHuggingFace() {
        val wp = WordPiece(res("tokenizer/vocab.txt").split('\n'))
        res("tokenizer/cases.tsv").lines().filter(String::isNotBlank).forEach { line ->
            val (b, ids) = line.split('\t')
            val text = String(java.util.Base64.getDecoder().decode(b), Charsets.UTF_8)
            val expected = if (ids.isEmpty()) emptyList() else ids.split(',').map(String::toInt)
            assertEquals("for: $text", expected, wp.ids(text).toList())
        }
    }

    private fun table(rows: Int, dims: Int, fill: (Int, Int) -> Int): StaticTable {
        val b = ByteBuffer.allocate(16 + rows * 4 + rows * dims).order(ByteOrder.LITTLE_ENDIAN)
        b.put("AKSV".toByteArray()).putInt(1).putInt(rows).putInt(dims)
        repeat(rows) { b.putFloat(0.01f) }
        for (r in 0 until rows) for (d in 0 until dims) b.put(fill(r, d).toByte())
        return StaticTable.parse(b.array())
    }

    @Test fun embedsAverageOfKnownPieces() {
        val e = Embedder(WordPiece(listOf("[PAD]", "[UNK]", "sleep", "night")), table(4, 2) { r, d -> if (r == 2 && d == 0 || r == 3 && d == 1) 100 else 0 }, "t")
        val v = e.embed("Sleep night xyzzy")!!
        assertEquals(0.7071f, v[0], 0.001f); assertEquals(0.7071f, v[1], 0.001f)
        assertNull(e.embed("xyzzy"))
    }

    @Test fun vectorsSurviveStorage() {
        val v = Vectors.unit(floatArrayOf(3f, -4f, 0f))!!
        val back = Vectors.unpack(Vectors.pack(v))
        for (i in v.indices) assertEquals(v[i], back[i], 0.01f)
    }

    @Test fun passagesKeepOffsetsAndSize() {
        val body = "Aaj meeting thi. It went badly! Kya karun?\nNew line here. Five. Six seven. " + (1..120).joinToString(" ") { "w$it" }
        val ps = Passages.of("Title", body)
        assertEquals(-1, ps.first().start)
        assertEquals("Aaj meeting thi. It went badly! Kya karun?", ps[1].text)
        ps.drop(1).forEach { assertEquals(body.substring(it.start, it.end).trim(), it.text); assertTrue(it.text.length <= 320) }
        assertEquals(2, Passages.sentences("v1.5 is out. ok").size)
    }

    @Test fun indexAndFusion() {
        val idx = VectorIndex(listOf("a", "a", "b", "c"), listOf(0..1, 2..3, 0..1, 0..1),
            listOf(floatArrayOf(1f, 0f), floatArrayOf(0f, 1f), floatArrayOf(0.9f, 0.43f), floatArrayOf(-1f, 0f)))
        assertEquals(listOf("a", "b"), idx.search(floatArrayOf(1f, 0f), 0.5f).map { it.entryId })
        assertEquals(listOf("b"), idx.related("a", 0.3f).map { it.entryId })
        assertEquals("y", Fusion.fuse(listOf(listOf("x", "y", "z"), listOf("y", "w"))).first())
    }

    /**
     * Runs only where the real model was built (CI): checks meaning search actually works on it,
     * and prints the scores the thresholds in AksModel are based on.
     */
    @Test fun realModelSeparatesMeaning() {
        val dir = File("build/generated/aksModels/embed")
        val bin = File(dir, "potion-base-8m.aksv"); val vocab = File(dir, "potion-base-8m.vocab")
        if (!bin.isFile || !vocab.isFile) return // The real model is only built by Gradle (CI); plain JVM runs skip this.
        val report = StringBuilder("Cosine scores on potion-base-8M (see docs/meaning-search.md)\n")
        val e = Embedder(WordPiece(vocab.readText().split('\n')), StaticTable.parse(bin.readBytes()), "real")
        fun sim(a: String, b: String) = Vectors.dot(e.embed(a)!!, e.embed(b)!!)
        val pairs = listOf(
            Triple("I could not sleep last night", "I was awake till 3am staring at the ceiling.", "We closed the funding round today."),
            Triple("money worries", "Runway is down to 7 months, salaries are getting hard.", "We had dinner with mom and dad on Sunday."),
            Triple("family", "Spent the weekend with my parents and sister.", "Hired a new designer today."),
        )
        for ((q, near, far) in pairs) {
            val n = sim(q, near); val f = sim(q, far)
            report.append("'$q': related %.3f, unrelated %.3f\n".format(n, f))
            assertTrue("'$q' should be closer to '$near' than to '$far'", n > f)
        }
        val related = sim("Another sleepless night, kept thinking about the launch.", "Could not switch off my mind about the launch, awake till 3am.")
        report.append("entry-to-entry related: %.3f (RELATED_MIN ${AksModel.RELATED_MIN})\n".format(related))
        File("build/reports/tests").apply { mkdirs() }.resolve("meaning-scores.txt").writeText(report.toString())
        assertTrue("related entries scored $related", related >= AksModel.RELATED_MIN)
    }
}
