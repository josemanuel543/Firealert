package cl.inacap.estacioniot.red

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL

/**
 * Cliente HTTP del Arduino UNO R4 WiFi, igual que ArduinoApi.kt del laboratorio de la Unidad 2:
 * HttpURLConnection + corrutinas (Dispatchers.IO), timeouts de 3000 ms, revisa el código HTTP
 * y siempre cierra la conexión. Usa las rutas del programa de la Unidad 1 sin cambiarlo.
 */
class ArduinoApi(
    private val ip: String,
    private val puerto: Int = 80,
    private val timeoutMs: Int = 3000,
) {
    private val base: String get() = if (puerto == 80) "http://$ip" else "http://$ip:$puerto"

    suspend fun leer(): Estado = Protocolo.estado(pedir("/sensor"))

    /**
     * Manda el comando y después lee /sensor para confirmar que el Arduino lo aplicó
     * (las rutas de comando responden la página HTML, no un JSON).
     */
    suspend fun enviar(comando: Comando): Estado {
        pedir(comando.ruta)
        val e = leer()
        if (!comando.cumplido(e)) throw ErrorApi.NoConfirmado(comando.texto)
        return e
    }

    private suspend fun pedir(ruta: String): String = withContext(Dispatchers.IO) {
        val conexion = try {
            URL(base + ruta).openConnection() as HttpURLConnection
        } catch (e: IOException) {
            throw ErrorApi.Red(e.message)
        }
        try {
            conexion.requestMethod = "GET"
            conexion.connectTimeout = timeoutMs
            conexion.readTimeout = timeoutMs
            conexion.useCaches = false
            val codigo = conexion.responseCode
            if (codigo != 200) throw ErrorApi.Http(codigo)
            leerConLimite(conexion)
        } catch (e: SocketTimeoutException) {
            throw ErrorApi.Timeout()
        } catch (e: IOException) {
            throw ErrorApi.Red(e.message)
        } finally {
            conexion.disconnect()
        }
    }

    /** Se lee como máximo 8 KB: una respuesta más grande no viene del Arduino (validación). */
    private fun leerConLimite(conexion: HttpURLConnection): String {
        val datos = conexion.inputStream.use { it.readNBytesCompat(MAX_BYTES + 1) }
        if (datos.size > MAX_BYTES) throw ErrorApi.RespuestaInvalida("respuesta demasiado grande")
        return String(datos, Charsets.UTF_8)
    }

    private fun java.io.InputStream.readNBytesCompat(n: Int): ByteArray {
        val salida = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(1024)
        while (salida.size() < n) {
            val leidos = read(buffer, 0, minOf(buffer.size, n - salida.size()))
            if (leidos < 0) break
            salida.write(buffer, 0, leidos)
        }
        return salida.toByteArray()
    }

    companion object {
        const val MAX_BYTES = 8 * 1024
    }
}
