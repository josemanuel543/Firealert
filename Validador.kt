package cl.inacap.estacioniot.datos

/** IP y puerto del Arduino (o del simulador) ya revisados. */
data class Direccion(val ip: String, val puerto: Int) {
    override fun toString() = if (puerto == 80) ip else "$ip:$puerto"
}

/** Validación de lo que escribe el usuario antes de usarlo (validación de entradas). */
object Validador {
    private val IPV4 = Regex("""^((25[0-5]|2[0-4]\d|1\d\d|[1-9]?\d)\.){3}(25[0-5]|2[0-4]\d|1\d\d|[1-9]?\d)$""")
    private val USUARIO = Regex("""^[a-zA-Z0-9._-]{3,20}$""")

    fun ipValida(ip: String): Boolean = IPV4.matches(ip.trim())

    /**
     * Acepta "192.168.1.50" (Arduino, puerto 80) o "192.168.1.20:8080" (simulador en el PC).
     * Solo IPv4 y un puerto numérico: no se puede escribir una ruta ni otra cosa en el campo.
     */
    fun direccion(texto: String): Direccion? {
        val partes = texto.trim().split(":")
        if (partes.size > 2 || !ipValida(partes[0])) return null
        val puerto = if (partes.size == 2) partes[1].toIntOrNull() ?: return null else 80
        if (puerto !in 1..65535) return null
        return Direccion(partes[0], puerto)
    }

    fun usuarioValido(usuario: String): Boolean = USUARIO.matches(usuario)
}
