package cl.inacap.estacioniot.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import cl.inacap.estacioniot.datos.BaseDatos
import cl.inacap.estacioniot.datos.LecturaGuardada
import cl.inacap.estacioniot.datos.Validador
import cl.inacap.estacioniot.red.ArduinoApi
import cl.inacap.estacioniot.red.Comando
import cl.inacap.estacioniot.red.ErrorApi
import cl.inacap.estacioniot.red.Estado
import cl.inacap.estacioniot.seguridad.AlmacenSeguro
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

enum class Conexion { DESCONECTADO, CONECTANDO, CONECTADO, RECONECTANDO }

data class EstadoPanel(
    val direccion: String = "",
    val conexion: Conexion = Conexion.DESCONECTADO,
    val valor: Int? = null,
    val llama: Boolean = false,
    val led: Boolean = false,
    val modoAuto: Boolean = true,
    val pendientes: Int = 0,
    val historial: List<LecturaGuardada> = emptyList(),
    val eventos: List<String> = emptyList(),
    val mensaje: String? = null,
    val sesionExpirada: Boolean = false,
)

/**
 * ViewModel del panel (semana 7: la lógica va en un ViewModel, la pantalla solo dibuja).
 *  - Consulta /sensor cada 3 s mientras el panel está en pantalla y guarda las lecturas en SQLite.
 *  - Si se cae la conexión, reintenta solo con espera creciente (2, 4, 8... hasta 30 s).
 *  - Los comandos hechos sin conexión quedan en cola y se envían al reconectar; si tienen
 *    más de 60 s se descartan para no mover el actuador tarde (plan de contingencia).
 *  - Cada comando se confirma leyendo el estado que devuelve el Arduino.
 *  - Sesión de la app: 5 minutos sin uso cierra la sesión.
 */
class PanelViewModel(app: Application) : AndroidViewModel(app) {

    private val db = BaseDatos(app)
    private val almacen = AlmacenSeguro(app)
    private val envio = Mutex()

    var estado by mutableStateOf(EstadoPanel(direccion = almacen.leer("direccion") ?: ""))
        private set

    private var api: ArduinoApi? = null
    private var ciclo: Job? = null
    private var ultimaActividad = System.currentTimeMillis()
    private var ultimoComando = 0L
    private var llamaAnterior: Boolean? = null
    private var ultimaGuardada: Estado? = null
    private var ultimaGuardadaEn = 0L

    /** La app solo consulta al Arduino mientras el panel está en pantalla (ahorro de batería). */
    var enPrimerPlano = true

    /** La pantalla lo usa para la alarma sonora y la notificación cuando aparece una llama. */
    var alDetectarLlama: ((Int) -> Unit)? = null

    init {
        refrescarLocal()
        viewModelScope.launch {
            while (isActive) {
                delay(5_000)
                if (System.currentTimeMillis() - ultimaActividad > INACTIVIDAD_MS && !estado.sesionExpirada) {
                    cerrarSesion(expirada = true)
                }
            }
        }
    }

    fun registrarActividad() {
        ultimaActividad = System.currentTimeMillis()
    }

    fun conectar(texto: String) {
        registrarActividad()
        val direccion = Validador.direccion(texto)
        if (direccion == null) {
            estado = estado.copy(mensaje = "Dirección no válida (ejemplo: 192.168.1.50 o 192.168.1.20:8080)")
            return
        }
        almacen.guardar("direccion", direccion.toString())
        val nuevaApi = ArduinoApi(direccion.ip, direccion.puerto)
        api = nuevaApi
        ciclo?.cancel()
        llamaAnterior = null
        estado = estado.copy(direccion = direccion.toString(), mensaje = null)
        ciclo = viewModelScope.launch { cicloDeConexion(nuevaApi) }
    }

    fun desconectar() {
        ciclo?.cancel()
        ciclo = null
        estado = estado.copy(conexion = Conexion.DESCONECTADO)
    }

    fun comando(c: Comando) {
        registrarActividad()
        // Límite de frecuencia: un comando por segundo, para no saturar al Arduino
        val ahora = System.currentTimeMillis()
        if (ahora - ultimoComando < 1_000) {
            estado = estado.copy(mensaje = "Espera un segundo entre comandos")
            return
        }
        ultimoComando = ahora
        viewModelScope.launch {
            withContext(Dispatchers.IO) { db.encolarComando(c) }
            refrescarLocal()
            val actual = api
            if (actual != null && estado.conexion == Conexion.CONECTADO) {
                try {
                    enviarPendientes(actual)
                    estado = estado.copy(mensaje = null)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: ErrorApi) {
                    estado = estado.copy(mensaje = e.message + " - el comando queda en cola")
                }
            } else {
                estado = estado.copy(mensaje = "Sin conexión: el comando queda en cola y se envía al reconectar")
            }
        }
    }

    fun cerrarSesion(expirada: Boolean = false) {
        ciclo?.cancel()
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                db.registrarEvento(if (expirada) "Sesión cerrada por inactividad" else "Sesión cerrada por el usuario")
            }
            estado = estado.copy(conexion = Conexion.DESCONECTADO, sesionExpirada = true)
        }
    }

    private suspend fun cicloDeConexion(api: ArduinoApi) {
        var espera = 2_000L
        var primera = true
        while (viewModelScope.isActive) {
            try {
                estado = estado.copy(conexion = if (primera) Conexion.CONECTANDO else Conexion.RECONECTANDO)
                aplicar(api.leer())
                estado = estado.copy(conexion = Conexion.CONECTADO, mensaje = null)
                withContext(Dispatchers.IO) {
                    db.registrarEvento(if (primera) "Conectado a ${estado.direccion}" else "Reconectado a ${estado.direccion}")
                }
                espera = 2_000L
                primera = false
                enviarPendientes(api)   // al (re)conectar, primero lo que quedó en cola
                while (true) {
                    delay(INTERVALO_MS)
                    if (enPrimerPlano) {
                        enviarPendientes(api)
                        aplicar(api.leer())
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ErrorApi) {
                primera = false
                estado = estado.copy(conexion = Conexion.RECONECTANDO, mensaje = "${e.message}. Reintento en ${espera / 1000} s")
                withContext(Dispatchers.IO) { db.registrarEvento("Conexión perdida: ${e.message}") }
                delay(espera)
                espera = (espera * 2).coerceAtMost(30_000L)
            }
        }
    }

    /** Muestra el estado, avisa si aparece una llama y lo guarda en el historial local. */
    private suspend fun aplicar(e: Estado) {
        estado = estado.copy(valor = e.valor, llama = e.llama, led = e.ledEncendido, modoAuto = e.modoAuto)
        val anterior = llamaAnterior
        if (anterior != e.llama) {
            withContext(Dispatchers.IO) {
                db.registrarEvento(if (e.llama) "¡Llama detectada! (lectura ${e.valor})" else "Sin llama (lectura ${e.valor})")
            }
            if (e.llama) alDetectarLlama?.invoke(e.valor)
        }
        llamaAnterior = e.llama
        // Se guarda cuando cambia algo o cada 30 s (no cada 3 s: minimización de datos)
        val ahora = System.currentTimeMillis()
        val previa = ultimaGuardada
        val cambio = previa == null || previa.llama != e.llama || previa.ledEncendido != e.ledEncendido || previa.modoAuto != e.modoAuto
        if (cambio || ahora - ultimaGuardadaEn >= GUARDAR_CADA_MS) {
            withContext(Dispatchers.IO) { db.guardarLectura(e) }
            ultimaGuardada = e
            ultimaGuardadaEn = ahora
        }
        refrescarLocal()
    }

    private suspend fun enviarPendientes(api: ArduinoApi) = envio.withLock {
        val pendientes = withContext(Dispatchers.IO) { db.comandosPendientes() }
        for (c in pendientes) {
            val comando = c.comando
            if (comando == null) {   // no está en la lista blanca: no se envía
                withContext(Dispatchers.IO) { db.marcarComando(c.id, "descartado (comando no permitido)") }
                continue
            }
            if (System.currentTimeMillis() - c.creadoEn > VIGENCIA_COMANDO_MS) {
                withContext(Dispatchers.IO) { db.marcarComando(c.id, "descartado (más de 60 s en cola)") }
                continue
            }
            try {
                aplicar(api.enviar(comando))
                withContext(Dispatchers.IO) { db.marcarComando(c.id, "confirmado") }
            } catch (e: ErrorApi.NoConfirmado) {
                withContext(Dispatchers.IO) { db.marcarComando(c.id, "no confirmado por el Arduino") }
                estado = estado.copy(mensaje = e.message)
            }
        }
        refrescarLocal()
    }

    private fun refrescarLocal() {
        viewModelScope.launch {
            val (historial, pendientes, eventos) = withContext(Dispatchers.IO) {
                Triple(db.ultimasLecturas(8), db.contarPendientes(), db.ultimosEventos(5))
            }
            estado = estado.copy(historial = historial, pendientes = pendientes, eventos = eventos)
        }
    }

    companion object {
        const val INTERVALO_MS = 3_000L
        const val GUARDAR_CADA_MS = 30_000L
        const val VIGENCIA_COMANDO_MS = 60_000L
        const val INACTIVIDAD_MS = 5 * 60_000L
    }
}
