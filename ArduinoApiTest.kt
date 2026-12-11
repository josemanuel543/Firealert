package cl.inacap.estacioniot

import cl.inacap.estacioniot.red.ArduinoApi
import cl.inacap.estacioniot.red.Comando
import cl.inacap.estacioniot.red.ErrorApi
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/**
 * Prueba la app contra un "Arduino simulado" que hace lo mismo que el programa de la Unidad 1:
 * misma lectura de la petición (indexOf de "GET /led/on " etc.), mismo umbral de 500, mismo
 * JSON en /sensor y la página HTML en las demás rutas. Así se prueba la conexión real por HTTP.
 */
class ArduinoApiTest {
    private lateinit var servidor: ServerSocket
    @Volatile private var valor = 880
    @Volatile private var automatico = true
    @Volatile private var ledManual = false
    @Volatile private var lento = false
    @Volatile private var ignoraComandos = false
    @Volatile private var otroPrograma = false   // una placa sin /sensor: siempre responde HTML

    @Before fun iniciar() {
        servidor = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        thread(isDaemon = true) {
            while (!servidor.isClosed) {
                val s = try { servidor.accept() } catch (e: Exception) { break }
                thread(isDaemon = true) { s.use { atender(it) } }
            }
        }
    }

    @After fun detener() = servidor.close()

    private fun api(timeout: Int = 3000) = ArduinoApi("127.0.0.1", servidor.localPort, timeout)

    private fun llama(v: Int) = v < 500

    private fun atender(socket: Socket) {
        val entrada = socket.getInputStream().bufferedReader()
        val linea = entrada.readLine() ?: return
        while (true) { val h = entrada.readLine() ?: break; if (h.isEmpty()) break }
        if (lento) Thread.sleep(1500)
        if (!ignoraComandos) {
            if (linea.contains("GET /led/on ")) { automatico = false; ledManual = true }
            else if (linea.contains("GET /led/off ")) { automatico = false; ledManual = false }
            else if (linea.contains("GET /mode/auto ")) automatico = true
        }
        val estado = if (llama(valor)) "llama_detectada" else "sin_llama"
        val led = if (if (automatico) llama(valor) else ledManual) "encendido" else "apagado"
        val (tipo, cuerpo) = if (!otroPrograma && linea.contains("GET /sensor ")) {
            "application/json; charset=utf-8" to
                """{"valor":$valor,"unidad":"cuentas ADC (0-1023)","estado":"$estado","modo":"${if (automatico) "automatico" else "manual"}","led":"$led"}"""
        } else {
            "text/html; charset=utf-8" to
                "<!doctype html><html lang='es'><head><meta charset='utf-8'><title>Estación IoT - Sensor de Llama</title></head><body><p>Lectura: $valor</p></body></html>"
        }
        val bytes = cuerpo.toByteArray(Charsets.UTF_8)
        val salida = socket.getOutputStream()
        salida.write("HTTP/1.1 200 OK\r\nContent-Type: $tipo\r\nConnection: close\r\nContent-Length: ${bytes.size}\r\n\r\n".toByteArray())
        salida.write(bytes)
        salida.flush()
    }

    @Test fun leeElSensorSinLlama() = runBlocking {
        val e = api().leer()
        assertEquals(880, e.valor)
        assertFalse(e.llama)
        assertTrue(e.modoAuto)
        assertFalse(e.ledEncendido)
    }

    @Test fun enAutomaticoLaLlamaEnciendeElLed() = runBlocking {
        valor = 250
        val e = api().leer()
        assertTrue(e.llama)
        assertTrue(e.ledEncendido)
    }

    @Test fun flujoCompletoEncenderApagarYVolverAAutomatico() = runBlocking {
        val a = api()
        var e = a.enviar(Comando.ENCENDER)
        assertFalse(e.modoAuto)
        assertTrue(e.ledEncendido)
        e = a.enviar(Comando.APAGAR)
        assertFalse(e.ledEncendido)
        valor = 250   // aparece una llama: en manual el LED sigue apagado
        assertFalse(a.leer().ledEncendido)
        e = a.enviar(Comando.AUTOMATICO)
        assertTrue(e.modoAuto)
        assertTrue(e.ledEncendido)   // de vuelta en automático, el LED sigue al sensor
    }

    @Test fun comandoQueElArduinoNoAplicaSeDetecta() = runBlocking {
        ignoraComandos = true
        try { api().enviar(Comando.ENCENDER); fail("debía detectar que no se aplicó") } catch (e: ErrorApi.NoConfirmado) { }
    }

    @Test fun placaConOtroProgramaSeRechaza() = runBlocking {
        otroPrograma = true
        try { api().leer(); fail("la página HTML no es el JSON de /sensor") } catch (e: ErrorApi.RespuestaInvalida) { }
    }

    @Test fun timeoutCuandoElArduinoNoResponde() = runBlocking {
        lento = true
        try { api(timeout = 500).leer(); fail("debía dar timeout") } catch (e: ErrorApi.Timeout) { }
    }

    @Test fun errorDeRedCuandoNoHayArduino() = runBlocking {
        val puerto = servidor.localPort
        servidor.close()
        try { ArduinoApi("127.0.0.1", puerto, 1000).leer(); fail("debía fallar") } catch (e: ErrorApi.Red) { }
    }
}
