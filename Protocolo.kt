package cl.inacap.estacioniot.red

import org.json.JSONException
import org.json.JSONObject

/**
 * Estado que entrega GET /sensor del Arduino UNO R4 WiFi (programa de la Unidad 1):
 * {"valor":875,"unidad":"cuentas ADC (0-1023)","estado":"sin_llama","modo":"automatico","led":"apagado"}
 */
data class Estado(
    val valor: Int,
    val llama: Boolean,
    val modoAuto: Boolean,
    val ledEncendido: Boolean,
)

/**
 * Lista blanca de comandos: la app solo puede pedir estas tres rutas. No hay texto libre,
 * así que nadie puede mandar al Arduino una ruta inventada desde la app.
 */
enum class Comando(val ruta: String, val texto: String) {
    ENCENDER("/led/on", "Encender LED"),
    APAGAR("/led/off", "Apagar LED"),
    AUTOMATICO("/mode/auto", "Volver a automático");

    /** Revisa en el estado que devuelve el Arduino que el comando de verdad se aplicó. */
    fun cumplido(e: Estado): Boolean = when (this) {
        ENCENDER -> !e.modoAuto && e.ledEncendido
        APAGAR -> !e.modoAuto && !e.ledEncendido
        AUTOMATICO -> e.modoAuto
    }

    companion object {
        /** Lo que se lee de la base de datos se vuelve a revisar contra la lista blanca. */
        fun desde(nombre: String): Comando? = entries.firstOrNull { it.name == nombre }
    }
}

/** Errores clasificados para decidir qué hacer en cada caso (semana 6: manejo de errores). */
sealed class ErrorApi(mensaje: String) : Exception(mensaje) {
    class NoConfirmado(comando: String) : ErrorApi("El Arduino no aplicó: $comando")
    class Timeout : ErrorApi("Sin respuesta del Arduino (timeout)")
    class Red(detalle: String?) : ErrorApi("Error de red: ${detalle ?: "desconocido"}")
    class RespuestaInvalida(detalle: String) : ErrorApi("Respuesta inválida: $detalle")
    class Http(codigo: Int) : ErrorApi("HTTP $codigo")
}

/**
 * Lectura y validación de la respuesta JSON del Arduino. Se revisa que vengan todos los
 * campos y que cada valor sea uno de los permitidos (integridad de los datos recibidos).
 */
object Protocolo {
    const val VALOR_MIN = 0
    const val VALOR_MAX = 1023

    fun estado(json: String): Estado = try {
        val o = JSONObject(json)
        val valor = o.getInt("valor")
        if (valor !in VALOR_MIN..VALOR_MAX) throw ErrorApi.RespuestaInvalida("lectura fuera de rango: $valor")
        Estado(
            valor = valor,
            llama = uno(o, "estado", "llama_detectada", "sin_llama"),
            modoAuto = uno(o, "modo", "automatico", "manual"),
            ledEncendido = uno(o, "led", "encendido", "apagado"),
        )
    } catch (e: JSONException) {
        throw ErrorApi.RespuestaInvalida(e.message ?: "no es el JSON de /sensor")
    }

    /** true si el campo vale [si], false si vale [no]; cualquier otro valor se rechaza. */
    private fun uno(o: JSONObject, campo: String, si: String, no: String): Boolean =
        when (val v = o.getString(campo)) {
            si -> true
            no -> false
            else -> throw ErrorApi.RespuestaInvalida("$campo desconocido: $v")
        }
}
