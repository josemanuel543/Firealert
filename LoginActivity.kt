package cl.inacap.estacioniot.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import cl.inacap.estacioniot.datos.BaseDatos
import cl.inacap.estacioniot.datos.ResultadoLogin
import cl.inacap.estacioniot.datos.Validador
import cl.inacap.estacioniot.seguridad.HashClave
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Pantalla de login con usuario y contraseña (SQLite local, opción de la pauta).
 * Si no hay cuentas, la primera vez pide crear una. Al ingresar abre el panel con un
 * Intent y putExtra, igual que MainActivity -> ResumenActivity del proyecto de clase.
 */
class LoginActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val db = BaseDatos(this)
        setContent {
            TemaEstacion {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    PantallaLogin(db) { usuario ->
                        startActivity(Intent(this, PanelActivity::class.java).putExtra(PanelActivity.EXTRA_USUARIO, usuario))
                        finish()
                    }
                }
            }
        }
    }
}

@Composable
private fun PantallaLogin(db: BaseDatos, alIngresar: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var crearCuenta by remember { mutableStateOf(!db.hayUsuarios()) }
    var usuario by rememberSaveable { mutableStateOf("") }
    var clave by remember { mutableStateOf("") }
    var repetir by remember { mutableStateOf("") }
    var mensaje by remember { mutableStateOf<String?>(null) }
    var cargando by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("🔥 FireAlert", style = MaterialTheme.typography.headlineMedium)
        Text("Sistema de detección de llamas", style = MaterialTheme.typography.bodySmall)
        Text(
            if (crearCuenta) "Primera vez: crea tu cuenta" else "Ingresa con tu usuario",
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.height(24.dp))
        OutlinedTextField(
            value = usuario,
            onValueChange = { usuario = it.trim() },
            label = { Text("Usuario") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = clave,
            onValueChange = { clave = it },
            label = { Text("Contraseña") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth(),
        )
        if (crearCuenta) {
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = repetir,
                onValueChange = { repetir = it },
                label = { Text("Repetir contraseña") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth(),
            )
            Text("Mínimo 8 caracteres, con letras y números.", style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.height(16.dp))
        if (cargando) {
            CircularProgressIndicator()
        } else {
            Button(
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    mensaje = null
                    if (!Validador.usuarioValido(usuario)) {
                        mensaje = "Usuario: 3 a 20 caracteres (letras, números, punto, guion)"
                        return@Button
                    }
                    if (crearCuenta) {
                        if (!HashClave.esRobusta(clave)) {
                            mensaje = "La contraseña debe tener 8 caracteres o más, con letras y números"
                            return@Button
                        }
                        if (clave != repetir) {
                            mensaje = "Las contraseñas no coinciden"
                            return@Button
                        }
                    }
                    cargando = true
                    scope.launch {
                        // PBKDF2 es lento a propósito: se calcula fuera del hilo principal
                        val resultado = withContext(Dispatchers.Default) {
                            if (crearCuenta) {
                                if (db.crearUsuario(usuario, clave)) ResultadoLogin.Ok else ResultadoLogin.Incorrecto
                            } else {
                                db.verificar(usuario, clave)
                            }
                        }
                        cargando = false
                        clave = ""
                        repetir = ""
                        when (resultado) {
                            is ResultadoLogin.Ok -> alIngresar(usuario)
                            is ResultadoLogin.Incorrecto ->
                                mensaje = if (crearCuenta) "No se pudo crear la cuenta" else "Usuario o contraseña incorrectos"
                            is ResultadoLogin.Bloqueado ->
                                mensaje = "Demasiados intentos. Espera ${resultado.segundos} s"
                        }
                    }
                },
            ) { Text(if (crearCuenta) "Crear cuenta" else "Ingresar") }
        }
        mensaje?.let {
            Spacer(Modifier.height(12.dp))
            Text(it, color = MaterialTheme.colorScheme.error)
        }
    }
}
