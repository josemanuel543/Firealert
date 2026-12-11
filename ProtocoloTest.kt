package cl.inacap.estacioniot

import cl.inacap.estacioniot.red.Comando
import cl.inacap.estacioniot.red.ErrorApi
import cl.inacap.estacioniot.red.Estado
import cl.inacap.estacioniot.red.Protocolo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtocoloTest {
    @Test fun leeElJsonDelArduino() {
        val e = Protocolo.estado(
            """{"valor":250,"unidad":"cuentas ADC (0-1023)","estado":"llama_detectada","modo":"automatico","led":"encendido"}"""
        )
        assertEquals(250, e.valor)
        assertTrue(e.llama)
        assertTrue(e.modoAuto)
        assertTrue(e.ledEncendido)
    }

    @Test(expected = ErrorApi.RespuestaInvalida::class)
    fun rechazaLecturaFueraDeRango() {
        Protocolo.estado("""{"valor":5000,"estado":"sin_llama","modo":"automatico","led":"apagado"}""")
    }

    @Test(expected = ErrorApi.RespuestaInvalida::class)
    fun rechazaValoresDesconocidos() {
        Protocolo.estado("""{"valor":300,"estado":"fuego","modo":"automatico","led":"apagado"}""")
    }

    @Test(expected = ErrorApi.RespuestaInvalida::class)
    fun rechazaJsonIncompleto() {
        Protocolo.estado("""{"valor":300}""")
    }

    @Test(expected = ErrorApi.RespuestaInvalida::class)
    fun rechazaLaPaginaHtml() {
        Protocolo.estado("<!doctype html><html><body>Sensor de llama</body></html>")
    }

    @Test fun cadaComandoSeConfirmaConElEstado() {
        val manualEncendido = Estado(valor = 880, llama = false, modoAuto = false, ledEncendido = true)
        val automatico = Estado(valor = 880, llama = false, modoAuto = true, ledEncendido = false)
        assertTrue(Comando.ENCENDER.cumplido(manualEncendido))
        assertFalse(Comando.APAGAR.cumplido(manualEncendido))
        assertFalse(Comando.ENCENDER.cumplido(automatico))
        assertTrue(Comando.AUTOMATICO.cumplido(automatico))
    }

    @Test fun listaBlancaDeComandos() {
        assertEquals(Comando.ENCENDER, Comando.desde("ENCENDER"))
        assertNull(Comando.desde("/led/on?x=1"))
        assertNull(Comando.desde("BORRAR"))
        assertEquals(listOf("/led/on", "/led/off", "/mode/auto"), Comando.entries.map { it.ruta })
    }
}
