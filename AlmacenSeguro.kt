package cl.inacap.estacioniot.seguridad

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Guarda la dirección del Arduino cifrada con AES-256-GCM (cifrado AES de datos
 * sensibles, semana 7). La llave vive en el Android Keystore y no sale del teléfono.
 */
class AlmacenSeguro(contexto: Context) {
    private val prefs = contexto.getSharedPreferences("ajustes_cifrados", Context.MODE_PRIVATE)

    private fun llave(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generador = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generador.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generador.generateKey()
    }

    fun guardar(nombre: String, valor: String) {
        val cifrador = Cipher.getInstance("AES/GCM/NoPadding")
        cifrador.init(Cipher.ENCRYPT_MODE, llave())
        val datos = cifrador.iv + cifrador.doFinal(valor.toByteArray(Charsets.UTF_8))
        prefs.edit().putString(nombre, Base64.encodeToString(datos, Base64.NO_WRAP)).apply()
    }

    fun leer(nombre: String): String? {
        val b64 = prefs.getString(nombre, null) ?: return null
        return try {
            val datos = Base64.decode(b64, Base64.NO_WRAP)
            val cifrador = Cipher.getInstance("AES/GCM/NoPadding")
            cifrador.init(Cipher.DECRYPT_MODE, llave(), GCMParameterSpec(128, datos, 0, 12))
            String(cifrador.doFinal(datos, 12, datos.size - 12), Charsets.UTF_8)
        } catch (e: Exception) {
            null
        }
    }

    private companion object {
        const val ALIAS = "estacioniot_llave_ajustes"
    }
}
