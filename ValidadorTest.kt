package cl.inacap.estacioniot

import cl.inacap.estacioniot.datos.Direccion
import cl.inacap.estacioniot.datos.Validador
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ValidadorTest {
    @Test fun ipCorrecta() {
        assertTrue(Validador.ipValida("192.168.1.50"))
        assertTrue(Validador.ipValida(" 10.0.0.1 "))
    }

    @Test fun ipIncorrecta() {
        assertFalse(Validador.ipValida("192.168.1.300"))
        assertFalse(Validador.ipValida("192.168.1"))
        assertFalse(Validador.ipValida("arduino.local/../"))
        assertFalse(Validador.ipValida(""))
    }

    @Test fun direccionConYSinPuerto() {
        assertEquals(Direccion("192.168.1.50", 80), Validador.direccion("192.168.1.50"))
        assertEquals(Direccion("10.0.2.2", 8080), Validador.direccion("10.0.2.2:8080"))
        assertNull(Validador.direccion("192.168.1.50:0"))
        assertNull(Validador.direccion("192.168.1.50:70000"))
        assertNull(Validador.direccion("192.168.1.50:80:1"))
        assertNull(Validador.direccion("192.168.1.50/led/on"))
        assertNull(Validador.direccion("192.168.1.50:abc"))
    }

    @Test fun usuario() {
        assertTrue(Validador.usuarioValido("esteban.r"))
        assertFalse(Validador.usuarioValido("ab"))
        assertFalse(Validador.usuarioValido("x' OR 1=1 --"))
    }
}
