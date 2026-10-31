package app.aks.journal

// Semgrep gcm-detection is an audit rule that flags every AES-GCM call. Reviewed: each encryption
// uses a fresh 12-byte SecureRandom nonce or a Keystore-generated IV; decryption reads the stored one.

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.FileInputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.KeyStore
import java.security.SecureRandom
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Accountless encrypted journal storage.
 *
 * Journal metadata and original recordings are encrypted with AES-256-GCM using
 * a non-exportable Android Keystore key. Portable backups use a separate
 * passphrase-derived AES-256-GCM key so they can be restored on another device.
 */
data class RestoreResult(val entryCount: Int, val settings: JSONObject)

class EncryptedVault(context: Context) {
    private val appContext = context.applicationContext
    private val vaultDir = File(appContext.filesDir, "vault").apply { mkdirs() }
    private val audioDir = File(appContext.filesDir, "voice-notes").apply { mkdirs() }
    private val dataFile = AtomicFile(File(vaultDir, "journal.aks"))
    private val crypto = VaultCrypto()

    @Synchronized
    fun entries(): JSONArray = readRoot().optJSONArray("entries") ?: JSONArray()

    @Synchronized
    fun saveEntry(input: JSONObject): JSONObject {
        val now = System.currentTimeMillis()
        val requestedId = input.optString("id", "")
        val id = if (validId(requestedId)) requestedId else UUID.randomUUID().toString()
        val old = entries()
        val existing = (0 until old.length()).map { old.optJSONObject(it) }
            .firstOrNull { it?.optString("id") == id }
        val title = input.optString("title", "").take(160).trim()
        val body = input.optString("body", "").take(40_000)
        val createdAt = existing?.optLong("created_at")
            ?: input.optLong("created_at", now).coerceIn(0L, now + 86_400_000L)
        val audioName = if (File(audioDir, "$id.enc").isFile) "$id.enc" else ""
        val saved = JSONObject().apply {
            put("id", id)
            put("title", title)
            put("body", body)
            put("created_at", createdAt)
            put("updated_at", now)
            put("mood", input.optString("mood", "").take(24))
            put("tags", cleanTags(input.optJSONArray("tags")))
            put("audio_file", audioName)
            put("duration_ms", input.optLong("duration_ms", existing?.optLong("duration_ms") ?: 0L)
                .coerceIn(0L, 3_600_000L))
        }
        val result = JSONArray()
        var replaced = false
        for (i in 0 until old.length()) {
            val item = old.optJSONObject(i) ?: continue
            if (item.optString("id") == id) {
                result.put(saved)
                replaced = true
            } else result.put(item)
        }
        if (!replaced) result.put(saved)
        writeEntries(result)
        return JSONObject().put("ok", true).put("entry", saved)
    }

    @Synchronized
    fun deleteEntry(id: String): Boolean {
        if (!validId(id)) return false
        val old = entries()
        val result = JSONArray()
        var found = false
        for (i in 0 until old.length()) {
            val item = old.optJSONObject(i) ?: continue
            if (item.optString("id") == id) found = true else result.put(item)
        }
        if (!found) return false
        writeEntries(result)
        File(audioDir, "$id.enc").delete()
        return true
    }

    @Synchronized
    fun deleteAll() {
        writeEntries(JSONArray())
        audioDir.listFiles()?.forEach { it.delete() }
    }

    @Synchronized
    fun saveAudio(id: String, clearBytes: ByteArray) {
        require(validId(id)) { "Invalid entry identifier." }
        require(clearBytes.isNotEmpty() && clearBytes.size <= MAX_AUDIO_BYTES) {
            "Recording must be under 18 MB."
        }
        require(hasWebmHeader(clearBytes)) { "Recording format was not recognised." }
        val encrypted = crypto.encrypt(clearBytes)
        try { atomicWrite(AtomicFile(File(audioDir, "$id.enc")), encrypted) }
        finally { encrypted.fill(0) }
    }

    @Synchronized
    fun audioBytes(id: String): ByteArray? {
        if (!validId(id)) return null
        val file = File(audioDir, "$id.enc")
        if (!file.isFile || file.length() > MAX_AUDIO_BYTES + 64) return null
        val encrypted = file.readBytes()
        return try { crypto.decrypt(encrypted) } finally { encrypted.fill(0) }
    }

    @Synchronized
    fun audioBase64(id: String): String? {
        val clear = audioBytes(id) ?: return null
        return try { Base64.encodeToString(clear, Base64.NO_WRAP) }
        finally { clear.fill(0) }
    }

    @Synchronized
    fun deleteAudio(id: String): Boolean {
        if (!validId(id)) return false
        val deleted = File(audioDir, "$id.enc").delete()
        if (deleted) {
            val old = entries()
            val updated = JSONArray()
            for (i in 0 until old.length()) {
                val item = old.optJSONObject(i) ?: continue
                if (item.optString("id") == id) {
                    item.put("audio_file", "")
                    item.put("duration_ms", 0)
                }
                updated.put(item)
            }
            writeEntries(updated)
        }
        return deleted
    }

    /** Write a passphrase-encrypted portable backup, including original audio. */
    @Synchronized
    fun backupEncryptedTo(output: OutputStream, settings: JSONObject, passphrase: CharArray) {
        require(passphrase.size in 8..128) { "Use a backup password between 8 and 128 characters." }
        val salt = ByteArray(BACKUP_SALT_BYTES).also { SecureRandom().nextBytes(it) }
        val iv = ByteArray(BACKUP_IV_BYTES).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding") // nosemgrep: gcm-detection
        cipher.init(Cipher.ENCRYPT_MODE, deriveBackupKey(passphrase, salt), GCMParameterSpec(128, iv)) // nosemgrep: gcm-detection
        val buffered = BufferedOutputStream(output)
        buffered.write(BACKUP_MAGIC)
        buffered.write(BACKUP_VERSION)
        buffered.write(salt)
        buffered.write(iv)
        buffered.flush()
        val encrypted = CipherOutputStream(buffered, cipher)
        writeBackupZip(encrypted, settings)
        encrypted.close() // writes the GCM authentication tag after the complete ZIP
    }

    /** Validate the entire encrypted payload before merging any journal records. */
    @Synchronized
    fun restoreEncryptedBackup(input: InputStream, passphrase: CharArray): RestoreResult {
        require(passphrase.size in 8..128) { "Backup password is invalid." }
        val buffered = BufferedInputStream(input)
        var encryptedBytes = 0L
        val magic = ByteArray(BACKUP_MAGIC.size)
        readFully(buffered, magic)
        require(magic.contentEquals(BACKUP_MAGIC)) { "This is not an Aks encrypted backup." }
        require(buffered.read() == BACKUP_VERSION) { "This backup version is not supported." }
        val salt = ByteArray(BACKUP_SALT_BYTES).also { readFully(buffered, it) }
        val iv = ByteArray(BACKUP_IV_BYTES).also { readFully(buffered, it) }
        val outer = Cipher.getInstance("AES/GCM/NoPadding").apply { // nosemgrep: gcm-detection
            init(Cipher.DECRYPT_MODE, deriveBackupKey(passphrase, salt), GCMParameterSpec(128, iv)) // nosemgrep: gcm-detection
        }

        // The decrypted ZIP is never written to disk. A random process-only key encrypts
        // a temporary staging file; the outer GCM tag is verified before it is read.
        val stageKey = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val stageIv = ByteArray(BACKUP_IV_BYTES).also { SecureRandom().nextBytes(it) }
        val staged = File(appContext.cacheDir, "aks-restore-${UUID.randomUUID()}.tmp")
        return try {
            val stageCipher = Cipher.getInstance("AES/GCM/NoPadding").apply { // nosemgrep: gcm-detection
                init(Cipher.ENCRYPT_MODE, SecretKeySpec(stageKey, "AES"), GCMParameterSpec(128, stageIv)) // nosemgrep: gcm-detection
            }
            FileOutputStream(staged).use { output ->
                output.write(stageIv)
                val buffer = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    val count = buffered.read(buffer)
                    if (count < 0) break
                    encryptedBytes += count
                    require(encryptedBytes <= MAX_BACKUP_BYTES + 1_048_576L) { "Backup file is larger than the allowed size." }
                    val clear = outer.update(buffer, 0, count) ?: continue
                    try {
                        total += clear.size
                        require(total <= MAX_BACKUP_BYTES) { "Backup is larger than the allowed size." }
                        stageCipher.update(clear)?.let(output::write)
                    } finally { clear.fill(0) }
                }
                val finalClear = outer.doFinal() // authenticates the passphrase and complete backup
                try {
                    total += finalClear.size
                    require(total <= MAX_BACKUP_BYTES) { "Backup is larger than the allowed size." }
                    stageCipher.update(finalClear)?.let(output::write)
                } finally { finalClear.fill(0) }
                stageCipher.doFinal().let(output::write)
                output.fd.sync()
            }
            FileInputStream(staged).use { source ->
                val stageIvRead = ByteArray(BACKUP_IV_BYTES).also { readFully(source, it) }
                try {
                    val stageDecrypt = Cipher.getInstance("AES/GCM/NoPadding").apply { // nosemgrep: gcm-detection
                        init(Cipher.DECRYPT_MODE, SecretKeySpec(stageKey, "AES"), GCMParameterSpec(128, stageIvRead)) // nosemgrep: gcm-detection
                    }
                    CipherInputStream(source, stageDecrypt).use { restoreBackupZip(it) }
                } finally { stageIvRead.fill(0) }
            }
        } finally {
            stageKey.fill(0)
            stageIv.fill(0)
            staged.delete()
        }
    }

    private fun writeBackupZip(output: OutputStream, settings: JSONObject) {
        val list = entries()
        val root = JSONObject().put("schemaVersion", SCHEMA_VERSION).put("entries", list)
        val zipBuffer = BufferedOutputStream(output)
        val zip = ZipOutputStream(zipBuffer)

        val manifestBytes = JSONObject().apply {
            put("app", "Aks Journal")
            put("format", "aks-journal-backup-encrypted")
            put("schemaVersion", SCHEMA_VERSION)
            put("exportedAt", System.currentTimeMillis())
            put("includesOriginalAudio", true)
            put("encryption", "AES-256-GCM + PBKDF2-HMAC-SHA256")
        }.toString(2).toByteArray(Charsets.UTF_8)
        val journalBytes = root.toString().toByteArray(Charsets.UTF_8)
        val settingsBytes = settings.toString().toByteArray(Charsets.UTF_8)
        try {
            zip.putNextEntry(ZipEntry("manifest.json")); zip.write(manifestBytes); zip.closeEntry()
            zip.putNextEntry(ZipEntry("journals.json")); zip.write(journalBytes); zip.closeEntry()
            zip.putNextEntry(ZipEntry("settings.json")); zip.write(settingsBytes); zip.closeEntry()

            var expandedBytes = manifestBytes.size.toLong() + journalBytes.size + settingsBytes.size
            var audioBytesTotal = 0L
            var audioCount = 0
            require(expandedBytes <= MAX_BACKUP_BYTES) { "The complete backup is larger than the allowed size." }
            for (i in 0 until list.length()) {
                val entry = list.optJSONObject(i) ?: continue
                val id = entry.optString("id")
                if (!validId(id)) continue
                val clearAudio = audioBytes(id)
                    ?: if (entry.optString("audio_file").isNotBlank()) throw IllegalStateException("A recording is missing or could not be decrypted. The backup was not created.") else continue
                try {
                    audioBytesTotal += clearAudio.size
                    expandedBytes += clearAudio.size
                    audioCount++
                    require(audioBytesTotal <= MAX_BACKUP_AUDIO_BYTES && audioCount <= MAX_BACKUP_AUDIO_COUNT && expandedBytes <= MAX_BACKUP_BYTES) {
                        "The audio in this backup is larger than the supported limit. Export recordings separately or make a smaller backup."
                    }
                    zip.putNextEntry(ZipEntry("audio/$id.webm"))
                    zip.write(clearAudio)
                    zip.closeEntry()
                } finally { clearAudio.fill(0) }
            }
            zip.finish()
            zip.flush()
            zipBuffer.flush()
        } finally {
            manifestBytes.fill(0)
            journalBytes.fill(0)
            settingsBytes.fill(0)
        }
    }

    private fun restoreBackupZip(input: InputStream): RestoreResult {
        val audioItems = linkedMapOf<String, ByteArray>()
        var totalExpanded = 0L
        var audioBytesTotal = 0L
        var journalBytes: ByteArray? = null
        var settingsJson = JSONObject()
        var settingsSeen = false
        var manifestSeen = false
        try {
            ZipInputStream(BufferedInputStream(input)).use { zip ->
                while (true) {
                    val item = zip.nextEntry ?: break
                    val name = item.name
                    if (item.isDirectory) {
                        require(item.name == "audio/") { "Backup contains an unexpected folder." }
                        zip.closeEntry()
                        continue
                    }
                    val entryLimit = when {
                        name == "journals.json" -> MAX_STORE_BYTES.toLong()
                        name.startsWith("audio/") -> MAX_AUDIO_BYTES.toLong()
                        name == "settings.json" || name == "manifest.json" -> 64L * 1024L
                        else -> throw IllegalArgumentException("Backup contains an unexpected file.")
                    }
                    val bytes = readBounded(zip, minOf(MAX_BACKUP_BYTES - totalExpanded, entryLimit))
                    totalExpanded += bytes.size
                    require(totalExpanded <= MAX_BACKUP_BYTES) { "Backup is larger than the allowed size." }
                    when {
                        name == "journals.json" -> {
                            require(journalBytes == null) { "Backup contains duplicate journal data." }
                            journalBytes = bytes
                        }
                        name.startsWith("audio/") -> {
                            val fileName = name.removePrefix("audio/")
                            val match = Regex("^([A-Za-z0-9_-]{8,64})\\.webm$").matchEntire(fileName)
                            require(match != null && hasWebmHeader(bytes)) { "Backup contains an invalid audio file." }
                            audioBytesTotal += bytes.size
                            require(audioBytesTotal <= MAX_BACKUP_AUDIO_BYTES && audioItems.size < MAX_BACKUP_AUDIO_COUNT) {
                                "Backup contains too much audio."
                            }
                            val audioId = match.groupValues[1]
                            require(!audioItems.containsKey(audioId)) { "Backup contains duplicate audio files." }
                            audioItems[audioId] = bytes
                        }
                        name == "settings.json" -> {
                            require(!settingsSeen) { "Backup contains duplicate settings." }
                            try { settingsJson = JSONObject(String(bytes, Charsets.UTF_8)); settingsSeen = true }
                            finally { bytes.fill(0) }
                        }
                        name == "manifest.json" -> {
                            try {
                                val manifest = JSONObject(String(bytes, Charsets.UTF_8))
                                require(!manifestSeen && manifest.optString("app") == "Aks Journal" &&
                                    manifest.optString("format") == "aks-journal-backup-encrypted" &&
                                    manifest.optInt("schemaVersion", -1) in 1..SCHEMA_VERSION) {
                                    "This backup does not contain a valid Aks manifest."
                                }
                                manifestSeen = true
                            } finally { bytes.fill(0) }
                        }
                    }
                    zip.closeEntry()
                }
            }
            require(manifestSeen) { "Backup does not contain a valid manifest." }
            val bytes = journalBytes ?: throw IllegalArgumentException("Backup does not contain journal data.")
            val entriesJson = JSONObject(String(bytes, Charsets.UTF_8))
            require(entriesJson.optInt("schemaVersion", -1) in 1..SCHEMA_VERSION) { "This backup format is not supported." }
            val imported = entriesJson.optJSONArray("entries") ?: throw IllegalArgumentException("Backup has no entries.")
            require(imported.length() <= MAX_ENTRY_COUNT) { "The backup contains too many entries." }

            val current = entries()
            val byId = linkedMapOf<String, JSONObject>()
            for (i in 0 until current.length()) current.optJSONObject(i)?.let { byId[it.optString("id")] = it }
            var count = 0
            val importedIds = linkedSetOf<String>()
            for (i in 0 until imported.length()) {
                val item = imported.optJSONObject(i) ?: continue
                val rawId = item.optString("id")
                val id = if (validId(rawId)) rawId else UUID.randomUUID().toString()
                val importedEntry = JSONObject().apply {
                    put("id", id)
                    put("title", item.optString("title", "").take(160))
                    put("body", item.optString("body", "").take(40_000))
                    put("created_at", item.optLong("created_at", System.currentTimeMillis()).coerceAtLeast(0))
                    put("updated_at", item.optLong("updated_at", System.currentTimeMillis()).coerceAtLeast(0))
                    put("mood", item.optString("mood", "").take(24))
                    put("tags", cleanTags(item.optJSONArray("tags")))
                    put("audio_file", if (audioItems.containsKey(id)) "$id.enc" else "")
                    put("duration_ms", item.optLong("duration_ms", 0).coerceIn(0L, 3_600_000L))
                }
                byId[id] = importedEntry
                require(importedIds.add(id)) { "Backup contains duplicate journal identifiers." }
                count++
            }
            require(byId.size <= MAX_ENTRY_COUNT) { "Restoring this backup would exceed the local entry limit." }
            for ((id, bytesForAudio) in audioItems) if (id in importedIds) saveAudio(id, bytesForAudio)
            val merged = JSONArray()
            byId.values.forEach { merged.put(it) }
            writeEntries(merged)
            val retainedAudio = byId.values.filter { it.optString("audio_file").isNotBlank() }
                .map { it.optString("id") }.toSet()
            audioDir.listFiles()?.filter { it.isFile && it.name.endsWith(".enc") && it.name.removeSuffix(".enc") !in retainedAudio }
                ?.forEach { it.delete() }
            return RestoreResult(count, settingsJson)
        } finally {
            journalBytes?.fill(0)
            audioItems.values.forEach { it.fill(0) }
        }
    }

    private fun readRoot(): JSONObject {
        if (!dataFile.baseFile.exists()) return JSONObject().put("schemaVersion", SCHEMA_VERSION).put("entries", JSONArray())
        val encrypted = dataFile.openRead().use { it.readBytes() }
        require(encrypted.size <= MAX_STORE_BYTES + 64) { "Local journal data is larger than expected." }
        val clear = try { crypto.decrypt(encrypted) } finally { encrypted.fill(0) }
        return try {
            JSONObject(String(clear, Charsets.UTF_8)).also {
                require(it.optInt("schemaVersion", -1) in 1..SCHEMA_VERSION) {
                    "The local journal format is not supported."
                }
            }
        } finally { clear.fill(0) }
    }

    private fun writeEntries(entries: JSONArray) {
        val root = JSONObject().put("schemaVersion", SCHEMA_VERSION).put("entries", entries)
        val clear = root.toString().toByteArray(Charsets.UTF_8)
        try {
            require(clear.size <= MAX_STORE_BYTES) {
                "Journal storage limit reached. Export a backup before adding more."
            }
            val encrypted = crypto.encrypt(clear)
            try { atomicWrite(dataFile, encrypted) } finally { encrypted.fill(0) }
        } finally { clear.fill(0) }
    }

    private fun atomicWrite(file: AtomicFile, bytes: ByteArray) {
        var stream: java.io.FileOutputStream? = null
        try {
            stream = file.startWrite()
            stream.write(bytes)
            file.finishWrite(stream)
        } catch (error: Exception) {
            if (stream != null) file.failWrite(stream)
            throw error
        }
    }

    private fun cleanTags(input: JSONArray?): JSONArray {
        val result = JSONArray()
        if (input == null) return result
        val unique = linkedSetOf<String>()
        for (i in 0 until minOf(input.length(), 20)) {
            val tag = input.optString(i, "").trim().take(40)
            if (tag.isNotBlank()) unique.add(tag)
        }
        unique.forEach { result.put(it) }
        return result
    }

    private fun readBounded(input: ZipInputStream, remaining: Long): ByteArray {
        require(remaining >= 0) { "Backup is larger than the allowed size." }
        val buffer = ByteArray(16 * 1024)
        val output = ByteArrayOutputStream()
        var count = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            count += read
            require(count <= remaining && count <= MAX_AUDIO_BYTES.toLong().coerceAtLeast(MAX_STORE_BYTES.toLong())) {
                "Backup entry is too large."
            }
            output.write(buffer, 0, read)
        }
        return output.toByteArray()
    }

    private fun deriveBackupKey(passphrase: CharArray, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(passphrase, salt, BACKUP_ITERATIONS, 256)
        return try {
            val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            try { SecretKeySpec(bytes, "AES") } finally { bytes.fill(0) }
        } finally {
            spec.clearPassword()
        }
    }

    private fun readFully(input: InputStream, target: ByteArray) {
        var offset = 0
        while (offset < target.size) {
            val read = input.read(target, offset, target.size - offset)
            if (read < 0) throw IllegalArgumentException("Backup file is incomplete.")
            offset += read
        }
    }

    private fun validId(value: String): Boolean = Regex("^[A-Za-z0-9_-]{8,64}$").matches(value)
    private fun hasWebmHeader(bytes: ByteArray): Boolean = bytes.size >= 4 &&
        bytes[0] == 0x1A.toByte() && bytes[1] == 0x45.toByte() &&
        bytes[2] == 0xDF.toByte() && bytes[3] == 0xA3.toByte()

    companion object {
        const val SCHEMA_VERSION = 1
        const val MAX_AUDIO_BYTES = 18 * 1024 * 1024
        const val MAX_ENTRY_COUNT = 50_000
        const val MAX_STORE_BYTES = 64 * 1024 * 1024
        const val MAX_BACKUP_BYTES = 250L * 1024L * 1024L
        const val MAX_BACKUP_AUDIO_BYTES = 128L * 1024L * 1024L
        const val MAX_BACKUP_AUDIO_COUNT = 16
        private const val BACKUP_VERSION = 1
        private const val BACKUP_SALT_BYTES = 16
        private const val BACKUP_IV_BYTES = 12
        private const val BACKUP_ITERATIONS = 310_000
        private val BACKUP_MAGIC = byteArrayOf('A'.code.toByte(), 'K'.code.toByte(), 'S'.code.toByte(), 'B'.code.toByte())
    }
}

private class VaultCrypto {
    private val alias = "aks-journal-aes-256-v1"
    private val header = byteArrayOf('A'.code.toByte(), 'K'.code.toByte(), 'S'.code.toByte(), '1'.code.toByte())

    private fun secretKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = store.getEntry(alias, null)
        if (existing is KeyStore.SecretKeyEntry) return existing.secretKey
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .setUnlockedDeviceRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    fun encrypt(clear: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding") // nosemgrep: gcm-detection
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val sealed = cipher.doFinal(clear)
        return try { header + cipher.iv + sealed } finally { sealed.fill(0) }
    }

    fun decrypt(encrypted: ByteArray): ByteArray {
        require(encrypted.size > header.size + 12 + 16) { "Encrypted journal data is incomplete." }
        require(header.indices.all { encrypted[it] == header[it] }) { "Encrypted journal format is invalid." }
        val iv = encrypted.copyOfRange(header.size, header.size + 12)
        val cipherText = encrypted.copyOfRange(header.size + 12, encrypted.size)
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding") // nosemgrep: gcm-detection
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv)) // nosemgrep: gcm-detection
            cipher.doFinal(cipherText)
        } finally {
            iv.fill(0)
            cipherText.fill(0)
        }
    }
}
