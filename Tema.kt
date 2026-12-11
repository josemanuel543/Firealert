package cl.inacap.estacioniot.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Colores de FireAlert: fondo azul noche, acento azul y estados verde / rojo / gris. */
object ColoresFire {
    val fondo = Color(0xFF101827)
    val tarjeta = Color(0xFF1F2937)
    val acento = Color(0xFF2563EB)
    val seguroFondo = Color(0xFF174C3A)
    val seguroIcono = Color(0xFF36D399)
    val peligroFondo = Color(0xFF821919)
    val sinConexionFondo = Color(0xFF41414B)
    val texto = Color.White
    val textoSuave = Color(0xFFC7CBD3)
}

private val Colores = darkColorScheme(
    primary = ColoresFire.acento,
    onPrimary = Color.White,
    secondary = ColoresFire.textoSuave,
    background = ColoresFire.fondo,
    onBackground = ColoresFire.texto,
    surface = ColoresFire.tarjeta,
    onSurface = ColoresFire.texto,
    error = Color(0xFFFF8A80),
)

@Composable
fun TemaEstacion(contenido: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Colores, content = contenido)
}
