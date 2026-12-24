package app.nochnik

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONException
import org.json.JSONObject

internal class Account(val key: String, val user: String, val password: String)

internal class AccountStore(context: Context, name: String = "account") {
    private val file = AtomicFile(File(context.noBackupFilesDir, "$name.enc"))
    private val alias = "app.nochnik.$name"

    fun load(): Account? = synchronized(lock) {
        val record = try {
            file.readFully()
        } catch (_: FileNotFoundException) {
            return@synchronized null
        }
        if (record.size < 1 + IV_BYTES + TAG_BITS / Byte.SIZE_BITS || record[0] != VERSION) {
            throw IOException("Invalid account record")
        }

        val key = openKeystore().getKey(alias, null) as? SecretKey
            ?: throw IOException("Account encryption key unavailable")
        val cipher = Cipher.getInstance(TRANSFORMATION)
        val iv = GCMParameterSpec(TAG_BITS, record, 1, IV_BYTES)
        cipher.init(Cipher.DECRYPT_MODE, key, iv)
        val plaintext = cipher.doFinal(record, 1 + IV_BYTES, record.size - 1 - IV_BYTES)
        try {
            val fields = JSONObject(plaintext.decodeToString())
            Account(fields.getString("key"), fields.getString("user"), fields.getString("password"))
        } catch (_: JSONException) {
            throw IOException("Invalid account fields")
        } finally {
            plaintext.fill(0)
        }
    }

    fun save(account: Account) = synchronized(lock) {
        val key = openKeystore().getKey(alias, null) as? SecretKey ?: generateKey()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        check(iv.size == IV_BYTES)
        val plaintext = JSONObject()
            .put("key", account.key)
            .put("user", account.user)
            .put("password", account.password)
            .toString()
            .encodeToByteArray()
        val encrypted = try {
            cipher.doFinal(plaintext)
        } finally {
            plaintext.fill(0)
        }

        val output = file.startWrite()
        try {
            output.write(VERSION.toInt())
            output.write(iv)
            output.write(encrypted)
        } catch (failure: Throwable) {
            file.failWrite(output)
            throw failure
        }
        file.finishWrite(output)
    }

    fun clear() = synchronized(lock) {
        file.delete()
        openKeystore().deleteEntry(alias)
    }

    private fun openKeystore() = KeyStore.getInstance(KEYSTORE).apply { load(null) }

    private fun generateKey(): SecretKey {
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        // AtomicFile requires callers to serialize access, including across store instances.
        val lock = Any()
        const val KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val VERSION: Byte = 1
        const val IV_BYTES = 12
        const val TAG_BITS = 128
    }
}
