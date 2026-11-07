package app.aks.journal

// Semgrep gcm-detection is an audit rule that flags every AES-GCM call. Reviewed: each encryption
// uses a fresh 12-byte SecureRandom nonce or a Keystore-generated IV; decryption reads the stored one.

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Portable, password-encrypted backup. Each entry and each recording is its own AES-256-GCM
 * record, so there is no limit on how many voice notes a backup holds and memory stays flat.
 * Every record's position is authenticated and an end record proves the file is complete.
 */
object BackupCodec {
    private val MAGIC = "AKSB2\n".toByteArray()
    const val ITERATIONS = 600_000
    private const val T_SETTINGS = 1; private const val T_ENTRY = 2; private const val T_AUDIO = 3; private const val T_END = 9
    private const val MAX_RECORD = 64 * 1024 * 1024
    /** Recordings are split into parts so no single record is ever near [MAX_RECORD]. */
    internal const val AUDIO_PART = 8 * 1024 * 1024

    class Writer(out: OutputStream, password: CharArray, iterations: Int = ITERATIONS) : AutoCloseable {
        private val data = DataOutputStream(out.buffered())
        private val salt = ByteArray(16).also(SecureRandom()::nextBytes)
        private val key = derive(password, salt, iterations)
        private var index = 0L
        init { data.write(MAGIC); data.writeInt(iterations); data.write(salt) }

        fun settings(json: JSONObject) = record(T_SETTINGS, json.toString().toByteArray())
        fun entry(json: JSONObject) = record(T_ENTRY, json.toString().toByteArray())
        /** One recording, as one or more parts: [id length][id][1 if last part][bytes]. */
        fun audio(id: String, bytes: ByteArray) {
            val head = id.toByteArray().also { require(it.size in 1..255) }
            var at = 0
            do {
                val end = minOf(bytes.size, at + AUDIO_PART)
                val last = end == bytes.size
                record(T_AUDIO, byteArrayOf(head.size.toByte()) + head + byteArrayOf(if (last) 1 else 0) + bytes.copyOfRange(at, end))
                at = end
            } while (!last)
        }

        private fun record(type: Int, clear: ByteArray) {
            val nonce = ByteArray(12).also(SecureRandom()::nextBytes)
            val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, nonce)); updateAAD(aad(index, type)) } // nosemgrep: gcm-detection
            val ct = c.doFinal(clear)
            data.writeByte(type); data.write(nonce); data.writeInt(ct.size); data.write(ct)
            index++
        }
        private var finished = false
        /** Seals the backup. Only a backup that reached this call can ever be restored. */
        fun finish() { record(T_END, ByteBuffer.allocate(8).putLong(index).array()); data.flush(); finished = true }
        /** Closing without [finish] (an error midway) leaves a file that restore rejects as incomplete. */
        override fun close() { data.flush() }
    }

    interface Sink { fun settings(json: JSONObject); fun entry(json: JSONObject); fun audio(id: String, bytes: ByteArray) }

    fun isV2(head: ByteArray) = head.size >= MAGIC.size && head.copyOf(MAGIC.size).contentEquals(MAGIC)

    /** Reads and authenticates every record; throws on a wrong password, tampering or truncation. */
    fun read(input: InputStream, password: CharArray, sink: Sink) {
        val data = DataInputStream(input.buffered())
        val magic = ByteArray(MAGIC.size).also(data::readFully)
        require(magic.contentEquals(MAGIC)) { "This is not an AKS backup." }
        val iterations = data.readInt().also { require(it in 100_000..5_000_000) { "Backup header is damaged." } }
        val salt = ByteArray(16).also(data::readFully)
        val key = derive(password, salt, iterations)
        var index = 0L
        val part = java.io.ByteArrayOutputStream(); var partId: String? = null
        while (true) {
            val type = try { data.readUnsignedByte() } catch (_: EOFException) { error("This backup is incomplete.") }
            val nonce = ByteArray(12).also(data::readFully)
            val len = data.readInt().also { require(it in 16..MAX_RECORD) { "Backup record is damaged." } }
            val ct = ByteArray(len).also(data::readFully)
            val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, nonce)); updateAAD(aad(index, type)) } // nosemgrep: gcm-detection
            val clear = try { c.doFinal(ct) } catch (_: javax.crypto.AEADBadTagException) {
                error(if (index == 0L) "Wrong password, or this backup is damaged." else "This backup has been altered or damaged.")
            }
            when (type) {
                T_SETTINGS -> sink.settings(JSONObject(String(clear)))
                T_ENTRY -> sink.entry(JSONObject(String(clear)))
                T_AUDIO -> {
                    val n = clear[0].toInt() and 0xff; val id = String(clear, 1, n); val last = clear[1 + n].toInt() == 1
                    require(partId == null || partId == id) { "Backup record is damaged." }
                    partId = id; part.write(clear, 2 + n, clear.size - 2 - n); clear.fill(0)
                    if (last) { val bytes = part.toByteArray(); part.reset(); partId = null; sink.audio(id, bytes) }
                }
                T_END -> { require(partId == null && ByteBuffer.wrap(clear).long == index) { "This backup is incomplete." }; return }
                else -> error("Unknown backup record.")
            }
            index++
        }
    }

    private fun aad(index: Long, type: Int) = ByteBuffer.allocate(9).putLong(index).put(type.toByte()).array()

    private fun derive(password: CharArray, salt: ByteArray, iterations: Int): SecretKeySpec {
        require(password.size in 8..128) { "Use a password of 8 to 128 characters." }
        val spec = PBEKeySpec(password, salt, iterations, 256)
        return try { SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded, "AES") }
        finally { spec.clearPassword() }
    }

    fun toJson(e: Entry) = JSONObject().apply {
        put("id", e.id); put("created_at", e.createdAt); put("updated_at", e.updatedAt); put("title", e.title); put("body", e.body)
        put("mood", e.mood); put("tags", JSONArray(e.tags)); put("audio_ms", e.audioMs); put("audio_bytes", e.audioBytes)
        put("audio_mime", e.audioMime); put("from_voice", e.fromVoice)
    }

    fun fromJson(j: JSONObject): Entry {
        val id = j.optString("id").takeIf { Regex("^[A-Za-z0-9-]{8,64}$").matches(it) } ?: java.util.UUID.randomUUID().toString()
        val tags = j.optJSONArray("tags")?.let { a -> (0 until a.length()).map { a.optString(it).take(40) }.filter(String::isNotBlank) }.orEmpty()
        return Entry(
            id = id, createdAt = j.optLong("created_at", System.currentTimeMillis()), updatedAt = j.optLong("updated_at", System.currentTimeMillis()),
            title = j.optString("title").take(200), body = j.optString("body").take(200_000), mood = j.optInt("mood", 0).coerceIn(0, 5),
            tags = tags.take(20), audioMs = j.optLong("audio_ms", 0), audioBytes = j.optLong("audio_bytes", 0),
            audioMime = j.optString("audio_mime"), fromVoice = j.optBoolean("from_voice", false),
        )
    }
}

/** Moves data from the first version of AKS (encrypted JSON vault) into the new database. */
object Legacy {
    fun hasLocalVault(context: Context) = File(context.filesDir, "vault/journal.aks").isFile

    /** Imports everything in the old vault, then removes it. Returns the number of entries moved. */
    fun migrate(context: Context, db: JournalDb, audio: AudioStore): Int {
        val vault = EncryptedVault(context)
        val old = vault.entries()
        for (i in 0 until old.length()) {
            val j = old.optJSONObject(i) ?: continue
            val id = j.optString("id")
            // If a recording can't be read, stop here and keep the old vault rather than lose it.
            val clip = if (j.optString("audio_file").isNotBlank()) vault.audioBytes(id) else null
            val size = clip?.let { audio.save(id, it) } ?: 0L
            val tags = j.optJSONArray("tags")?.let { a -> (0 until a.length()).map(a::optString) }.orEmpty()
            db.save(Entry(
                id = id, createdAt = j.optLong("created_at"), updatedAt = j.optLong("updated_at"), title = j.optString("title"),
                body = j.optString("body"), tags = tags, audioMs = if (size > 0) j.optLong("duration_ms") else 0,
                audioBytes = size, audioMime = if (size > 0) "audio/webm" else "",
            ))
            clip?.fill(0)
        }
        vault.deleteAll()
        File(context.filesDir, "vault").deleteRecursively(); File(context.filesDir, "voice-notes").deleteRecursively()
        return old.length()
    }

    /** Restores a backup made by the first version of AKS, via its own reader, then migrates it. */
    fun restoreOldBackup(context: Context, input: InputStream, password: CharArray, db: JournalDb, audio: AudioStore): Int {
        EncryptedVault(context).restoreEncryptedBackup(input, password)
        return migrate(context, db, audio)
    }
}
