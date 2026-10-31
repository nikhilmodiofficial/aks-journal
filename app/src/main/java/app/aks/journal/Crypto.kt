package app.aks.journal

// Semgrep gcm-detection is an audit rule that flags every AES-GCM call. Reviewed: each encryption
// uses a fresh 12-byte SecureRandom nonce or a Keystore-generated IV; decryption reads the stored one.

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * AES-256-GCM with a non-exportable Android Keystore key. Used for audio files and
 * to wrap the random database passphrase. The key never leaves secure hardware.
 */
object KeyBox {
    private const val ALIAS = "aks-master-v2"
    private const val IV = 12

    @Synchronized private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    fun encrypt(clear: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) } // nosemgrep: gcm-detection
        return cipher.iv + cipher.doFinal(clear)
    }

    fun decrypt(data: ByteArray): ByteArray {
        require(data.size > IV + 16) { "Encrypted data is damaged." }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding") // nosemgrep: gcm-detection
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, data, 0, IV)) // nosemgrep: gcm-detection
        return cipher.doFinal(data, IV, data.size - IV)
    }

    /** Random 32-byte database passphrase, stored only in wrapped form. */
    @Synchronized fun databasePassphrase(context: Context): ByteArray {
        val file = AtomicFile(File(context.noBackupFilesDir, "db.key"))
        if (file.baseFile.exists()) return decrypt(file.readFully())
        val fresh = ByteArray(32).also(SecureRandom()::nextBytes)
        writeAtomic(file, encrypt(fresh))
        return fresh
    }

    fun writeAtomic(file: AtomicFile, bytes: ByteArray) {
        val out = file.startWrite()
        try { out.write(bytes); out.flush(); file.finishWrite(out) }
        catch (e: Exception) { file.failWrite(out); throw e }
    }
}
