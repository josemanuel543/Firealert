package cl.inacap.estacioniot.ui

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.input.KeyboardType
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import cl.inacap.estacioniot.red.Comando
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Panel de FireAlert. Recibe el usuario con getStringExtra (Intents, Unidad 2), pide el permiso
 * de notificaciones en tiempo de ejecución (proyecto Permisos de clase) y hace sonar una alarma
 * cuando el sensor informa una llama.
 */
class PanelActivity : ComponentActivity() {

    private val vm: PanelViewModel by viewModels()
    private var tono: ToneGenerator? = null

    override fun onStart() {
        super.onStart()
        vm.enPrimerPlano = true
    }

    override fun onStop() {
        super.onStop()
        vm.enPrimerPlano = false
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val usuario = intent.getStringExtra(EXTRA_USUARIO)
        if (usuario == null) {   // nadie entra al panel sin pasar por el login
            volverAlLogin()
            return
        }
        tono = try { ToneGenerator(AudioManager.STREAM_ALARM, 80) } catch (e: RuntimeException) { null }
        crearCanal()
        vm.alDetectarLlama = { valor -> avisarLlama(valor) }
        setContent {
            TemaEstacion {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    LaunchedEffect(vm.estado.sesionExpirada) {
                        if (vm.estado.sesionExpirada) volverAlLogin()
                    }
                    Panel(usuario, vm)
                }
            }
        }
    }

    override fun onDestroy() {
        vm.alDetectarLlama = null
        tono?.release()
        tono = null
        super.onDestroy()
    }

    private fun volverAlLogin() {
        startActivity(Intent(this, LoginActivity::class.java))
        finish()
    }

    private fun crearCanal() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val canal = NotificationChannel(CANAL, "Alertas de llama", NotificationManager.IMPORTANCE_HIGH)
            getSystemService(NotificationManager::class.java).createNotificationChannel(canal)
        }
    }

    private fun avisarLlama(valor: Int) {
        tono?.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 700)
        val permitido = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (!permitido) return
        val aviso = NotificationCompat.Builder(this, CANAL)
            .setSmallIcon(android.R.drawable.stat_sys_warning)
            .setContentTitle("FireAlert: ¡PELIGRO!")
            .setContentText("El sensor informa una llama (lectura $valor)")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(this).notify(1, aviso)
        } catch (e: SecurityException) {
            // el usuario quitó el permiso: la alerta igual se ve y se escucha en pantalla
        }
    }

    companion object {
        const val EXTRA_USUARIO = "usuario"
        private const val CANAL = "alertas"
    }
}

@Composable
private fun Panel(usuario: String, vm: PanelViewModel) {
    val e = vm.estado
    var direccion by rememberSaveable { mutableStateOf(e.direccion) }

    // Permiso en tiempo de ejecución (Android 13+), igual que el proyecto Permisos de clase
    var permisoNotificaciones by rememberSaveable { mutableStateOf(false) }
    val lanzador = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { concedido ->
        permisoNotificaciones = concedido
    }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) lanzador.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("🔥 FireAlert", fontSize = 28.sp, fontWeight = FontWeight.Bold)
                Text("Hola, $usuario", color = ColoresFire.textoSuave)
            }
            TextButton(onClick = { vm.cerrarSesion() }) { Text("Cerrar sesión") }
        }
        Text(
            "SISTEMA DE DETECCIÓN DE LLAMAS",
            fontSize = 12.sp,
            letterSpacing = 1.5.sp,
            color = ColoresFire.textoSuave,
        )

        TarjetaEstado(e)

        // ----- Conexión -----
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = direccion,
                    onValueChange = { direccion = it; vm.registrarActividad() },
                    label = { Text("IP del Arduino (o IP:puerto del simulador)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = { vm.conectar(direccion) }) { Text("Conectar") }
                    OutlinedButton(onClick = { vm.desconectar() }) { Text("Desconectar") }
                }
                Text("Wi-Fi: " + textoConexion(e.conexion), color = colorConexion(e.conexion), fontWeight = FontWeight.Bold)
            }
        }

        // ----- Control remoto (lista blanca: solo estos tres comandos) -----
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Control del LED", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { vm.comando(Comando.ENCENDER) }) { Text("Encender LED") }
                    Button(onClick = { vm.comando(Comando.APAGAR) }) { Text("Apagar LED") }
                }
                OutlinedButton(onClick = { vm.comando(Comando.AUTOMATICO) }) { Text("Volver a automático") }
                if (e.pendientes > 0) Text("Comandos en cola (sin conexión): ${e.pendientes}", color = ColoresFire.textoSuave)
            }
        }

        e.mensaje?.let { Text(it, color = MaterialTheme.colorScheme.error) }

        // ----- Historial local (SQLite) -----
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                Text("Historial", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                if (e.historial.isEmpty()) Text("Todavía no hay registros", color = ColoresFire.textoSuave)
                val hora = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
                e.historial.forEach { l ->
                    Text(
                        hora.format(Date(l.recibidaEn)) + "  " + (if (l.llama) "PELIGRO" else "SEGURO") +
                            "  ${l.valor}  LED " + (if (l.led) "on" else "off") + (if (l.modoAuto) " · auto" else " · manual"),
                        color = if (l.llama) Color(0xFFFF8A80) else ColoresFire.texto,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Spacer(Modifier.height(8.dp))
                HorizontalDivider()
                Spacer(Modifier.height(8.dp))
                Text("Registro de eventos", style = MaterialTheme.typography.titleMedium)
                e.eventos.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall, color = ColoresFire.textoSuave) }
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !permisoNotificaciones) {
            Text(
                "Sin permiso de notificaciones: la alerta solo se ve y se escucha en esta pantalla.",
                style = MaterialTheme.typography.bodySmall,
                color = ColoresFire.textoSuave,
            )
        }
        Text(
            "FireAlert es un prototipo académico. No reemplaza alarmas ni detectores certificados.",
            style = MaterialTheme.typography.bodySmall,
            color = ColoresFire.textoSuave,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** Tarjeta grande: SEGURO (verde), ¡PELIGRO! (rojo) o SIN CONEXIÓN (gris). */
@Composable
private fun TarjetaEstado(e: EstadoPanel) {
    val conectado = e.conexion == Conexion.CONECTADO && e.valor != null
    val (fondo, icono, titulo, detalle) = when {
        !conectado -> Cuatro(ColoresFire.sinConexionFondo, "●", "SIN CONEXIÓN", "Escribe la IP y pulsa Conectar")
        e.llama -> Cuatro(ColoresFire.peligroFondo, "⚠", "¡PELIGRO!", "El sensor informa una llama")
        else -> Cuatro(ColoresFire.seguroFondo, "✓", "SEGURO", "No se detectan llamas")
    }
    Column(
        Modifier.fillMaxWidth().background(fondo, RoundedCornerShape(18.dp)).padding(vertical = 22.dp, horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(icono, fontSize = 44.sp, color = if (!conectado) ColoresFire.textoSuave else if (e.llama) Color.White else ColoresFire.seguroIcono)
        Text(titulo, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text(detalle, color = ColoresFire.texto)
        if (conectado) {
            Spacer(Modifier.height(8.dp))
            Text("Lectura A0: ${e.valor} cuentas ADC (0-1023)", style = MaterialTheme.typography.bodySmall)
            Text(
                "LED: " + (if (e.led) "encendido" else "apagado") + "  ·  Modo: " + if (e.modoAuto) "automático" else "manual",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

private data class Cuatro(val fondo: Color, val icono: String, val titulo: String, val detalle: String)

private fun textoConexion(c: Conexion) = when (c) {
    Conexion.DESCONECTADO -> "sin conexión"
    Conexion.CONECTANDO -> "conectando..."
    Conexion.CONECTADO -> "conectado"
    Conexion.RECONECTANDO -> "reconectando..."
}

private fun colorConexion(c: Conexion) = when (c) {
    Conexion.CONECTADO -> ColoresFire.seguroIcono
    Conexion.DESCONECTADO -> Color(0xFFFF8A80)
    else -> Color(0xFFFFB74D)
}
