package cl.inacap.estacioniot.seguridad

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Las contraseñas NUNCA se guardan en texto plano: se guarda un hash PBKDF2-HMAC-SHA256
 * con sal aleatoria de 16 bytes (almacenamiento de credenciales protegido, ISO 27002).
 */
object HashClave {
    const val ITERACIONES = 120_000

    fun generarSal(): ByteArray = ByteArray(16).also { SecureRandom().nextBytes(it) }

    fun hash(clave: CharArray, sal: ByteArray, iteraciones: Int = ITERACIONES): ByteArray {
        val spec = PBEKeySpec(clave, sal, iteraciones, 256)
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    fun verificar(clave: CharArray, sal: ByteArray, esperado: ByteArray, iteraciones: Int): Boolean =
        MessageDigest.isEqual(hash(clave, sal, iteraciones), esperado)

    /** Política de contraseña: mínimo 8 caracteres, con letras y números. */
    fun esRobusta(clave: String): Boolean =
        clave.length >= 8 && clave.any { it.isDigit() } && clave.any { it.isLetter() }
}
