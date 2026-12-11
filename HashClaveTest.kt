package cl.inacap.estacioniot

import cl.inacap.estacioniot.seguridad.HashClave
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HashClaveTest {
    @Test fun verificaLaClaveCorrectaYRechazaOtra() {
        val sal = HashClave.generarSal()
        val hash = HashClave.hash("clave1234".toCharArray(), sal)
        assertTrue(HashClave.verificar("clave1234".toCharArray(), sal, hash, HashClave.ITERACIONES))
        assertFalse(HashClave.verificar("clave1235".toCharArray(), sal, hash, HashClave.ITERACIONES))
    }

    @Test fun mismaClaveConDistintaSalDaDistintoHash() {
        val a = HashClave.hash("clave1234".toCharArray(), HashClave.generarSal())
        val b = HashClave.hash("clave1234".toCharArray(), HashClave.generarSal())
        assertNotEquals(a.toList(), b.toList())
    }

    @Test fun politicaDeContrasena() {
        assertTrue(HashClave.esRobusta("inacap2026"))
        assertFalse(HashClave.esRobusta("12345678"))
        assertFalse(HashClave.esRobusta("abc12"))
    }
}
