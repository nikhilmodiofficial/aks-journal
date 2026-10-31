package app.aks.journal

import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class BackupCodecTest {
    private val pw = "correct horse".toCharArray()

    private fun make(entries: Int): ByteArray {
        val out = ByteArrayOutputStream()
        BackupCodec.Writer(out, pw.copyOf(), iterations = 100_000).use { w ->
            w.settings(JSONObject().put("x", 1))
            repeat(entries) { i ->
                w.entry(BackupCodec.toJson(Entry(id = "entry-$i-0000", body = "note $i", audioBytes = 3)))
                w.audio("entry-$i-0000", byteArrayOf(i.toByte(), 2, 3))
            }
            w.finish()
        }
        return out.toByteArray()
    }

    private fun read(bytes: ByteArray, password: CharArray = pw.copyOf()): Pair<Int, Int> {
        var e = 0; var a = 0
        BackupCodec.read(ByteArrayInputStream(bytes), password, object : BackupCodec.Sink {
            override fun settings(json: JSONObject) = Unit
            override fun entry(json: JSONObject) { e++; assertEquals("note ${e - 1}", BackupCodec.fromJson(json).body) }
            override fun audio(id: String, bytes: ByteArray) { assertArrayEquals(byteArrayOf(a.toByte(), 2, 3), bytes); a++ }
        })
        return e to a
    }

    @Test fun hundredVoiceNotesRoundTrip() = assertEquals(100 to 100, read(make(100)))

    @Test fun wrongPasswordIsRejected() {
        val r = runCatching { read(make(1), "wrong password".toCharArray()) }
        assertTrue(r.exceptionOrNull()?.message.orEmpty().contains("Wrong password"))
    }

    @Test fun truncatedFileIsRejected() {
        val full = make(5)
        assertTrue(runCatching { read(full.copyOf(full.size - 40)) }.isFailure)
    }

    @Test fun tamperingIsRejected() {
        val bytes = make(3); bytes[bytes.size / 2] = (bytes[bytes.size / 2].toInt() xor 1).toByte()
        assertTrue(runCatching { read(bytes) }.isFailure)
    }

    @Test fun unfinishedBackupIsRejected() {
        val out = ByteArrayOutputStream()
        BackupCodec.Writer(out, pw.copyOf(), iterations = 100_000).use { w -> w.entry(BackupCodec.toJson(Entry(id = "entry-x-0000", body = "x"))) }
        assertTrue(runCatching { read(out.toByteArray()) }.isFailure)
    }

    @Test fun largeRecordingIsSplitAndRejoined() {
        val big = ByteArray(BackupCodec.AUDIO_PART * 2 + 123) { (it % 251).toByte() }
        val out = ByteArrayOutputStream()
        BackupCodec.Writer(out, pw.copyOf(), iterations = 100_000).use { w -> w.audio("entry-big-0000", big); w.finish() }
        var got: ByteArray? = null
        BackupCodec.read(ByteArrayInputStream(out.toByteArray()), pw.copyOf(), object : BackupCodec.Sink {
            override fun settings(json: JSONObject) = Unit
            override fun entry(json: JSONObject) = Unit
            override fun audio(id: String, bytes: ByteArray) { got = bytes }
        })
        assertArrayEquals(big, got)
    }

    @Test fun headerIsRecognised() = assertTrue(BackupCodec.isV2(make(0)))
}
