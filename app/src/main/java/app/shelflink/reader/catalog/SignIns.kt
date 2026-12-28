package app.shelflink.reader.catalog

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Names and passwords for libraries that ask for them.
 *
 * They're encrypted with a key that never leaves the phone's secure storage, and each is only sent
 * to the server that it was entered for.
 */
class SignIns(context: Context) {

    private val preferences = context.getSharedPreferences("sign-ins", Context.MODE_PRIVATE)
    private val headers = ConcurrentHashMap<String, String>()

    /** The header to send to [url], or null if there is no sign-in for its server. */
    fun header(url: HttpUrl): String? {
        val server = url.server
        headers[server]?.let { return it }
        val saved = preferences.getString(server, null) ?: return null
        return decrypt(saved)?.also { headers[server] = it }
    }

    fun save(url: String, name: String, password: String) {
        val server = url.toHttpUrlOrNull()?.server ?: return
        val header = Credentials.basic(name, password, Charsets.UTF_8)
        headers[server] = header
        val encrypted = encrypt(header) ?: return
        preferences.edit { putString(server, encrypted) }
    }

    fun remove(url: String) {
        val server = url.toHttpUrlOrNull()?.server ?: return
        headers.remove(server)
        preferences.edit { remove(server) }
    }

    fun has(url: String): Boolean = url.toHttpUrlOrNull()?.let { header(it) } != null

    private val HttpUrl.server get() = "$scheme://$host:$port"

    private fun encrypt(text: String): String? = try {
        val cipher = Cipher.getInstance(CIPHER)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        Base64.encodeToString(cipher.iv + cipher.doFinal(text.toByteArray()), Base64.NO_WRAP)
    } catch (e: GeneralSecurityException) {
        // Without secure storage, the sign-in only lasts until the app closes.
        null
    }

    private fun decrypt(text: String): String? = try {
        val data = Base64.decode(text, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(CIPHER)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, data, 0, IV_SIZE))
        String(cipher.doFinal(data, IV_SIZE, data.size - IV_SIZE))
    } catch (e: GeneralSecurityException) {
        // The key is gone, for example because the app was moved to a new phone.
        null
    } catch (e: IllegalArgumentException) {
        null
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance(STORE).apply { load(null) }
        (store.getKey(KEY, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE).run {
            init(
                KeyGenParameterSpec.Builder(KEY, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build()
            )
            generateKey()
        }
    }

    private companion object {
        const val STORE = "AndroidKeyStore"
        const val KEY = "sign-ins"
        const val CIPHER = "AES/GCM/NoPadding"
        const val IV_SIZE = 12
    }
}
