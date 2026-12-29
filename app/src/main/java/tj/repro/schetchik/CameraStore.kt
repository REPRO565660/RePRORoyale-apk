package tj.repro.schetchik

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Хранит настройки. Пароль шифруется ключом из защищённого хранилища Android. */
class CameraStore(context: Context) {
    private val prefs = context.getSharedPreferences("camera", Context.MODE_PRIVATE)

    fun load() = CameraConfig(
        host = prefs.getString("host", "").orEmpty(),
        port = prefs.getInt("port", 554),
        user = prefs.getString("user", "admin").orEmpty(),
        password = decrypt(prefs.getString("password", "").orEmpty()),
        channel = prefs.getInt("channel", 1),
        lightStream = prefs.getBoolean("light", true),
        customPath = prefs.getString("path", "").orEmpty(),
    )

    fun save(c: CameraConfig) {
        prefs.edit()
            .putString("host", c.host.trim())
            .putInt("port", c.port)
            .putString("user", c.user.trim())
            .putString("password", encrypt(c.password))
            .putInt("channel", c.channel)
            .putBoolean("light", c.lightStream)
            .putString("path", c.customPath.trim())
            .apply()
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build(),
        )
        return generator.generateKey()
    }

    private fun encrypt(text: String): String {
        if (text.isEmpty()) return ""
        val cipher = Cipher.getInstance(ALGORITHM)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val data = cipher.doFinal(text.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(cipher.iv + data, Base64.NO_WRAP)
    }

    private fun decrypt(text: String): String {
        if (text.isEmpty()) return ""
        return try {
            val bytes = Base64.decode(text, Base64.NO_WRAP)
            val cipher = Cipher.getInstance(ALGORITHM)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, IV))
            String(cipher.doFinal(bytes, IV, bytes.size - IV), Charsets.UTF_8)
        } catch (e: Exception) {
            "" // Ключ потерян: пользователь введёт пароль заново.
        }
    }

    private companion object {
        const val ALIAS = "camera_password"
        const val ALGORITHM = "AES/GCM/NoPadding"
        const val IV = 12
    }
}
