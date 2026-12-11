package cl.inacap.estacioniot.datos

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import cl.inacap.estacioniot.red.Comando
import cl.inacap.estacioniot.red.Estado
import cl.inacap.estacioniot.seguridad.HashClave

data class LecturaGuardada(val valor: Int, val llama: Boolean, val led: Boolean, val modoAuto: Boolean, val recibidaEn: Long)

data class ComandoPendiente(val id: Long, val comando: Comando?, val creadoEn: Long)

sealed class ResultadoLogin {
    object Ok : ResultadoLogin()
    object Incorrecto : ResultadoLogin()
    data class Bloqueado(val segundos: Long) : ResultadoLogin()
}

/**
 * Base de datos local SQLite (opción de la pauta para el login) con:
 *  - usuarios: usuario + hash PBKDF2 + sal (nunca la contraseña en texto plano)
 *  - lecturas: almacenamiento temporal de lo que manda el Arduino
 *  - comandos: cola de comandos hechos sin conexión, se envían al reconectar
 *  - eventos: registro para auditoría (login, comandos, reconexiones)
 */
class BaseDatos(contexto: Context) : SQLiteOpenHelper(contexto, "firealert.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE usuarios(
                usuario TEXT PRIMARY KEY,
                hash BLOB NOT NULL,
                sal BLOB NOT NULL,
                iteraciones INTEGER NOT NULL,
                intentos INTEGER NOT NULL DEFAULT 0,
                bloqueado_hasta INTEGER NOT NULL DEFAULT 0)"""
        )
        db.execSQL(
            """CREATE TABLE lecturas(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                valor INTEGER NOT NULL,
                llama INTEGER NOT NULL,
                led INTEGER NOT NULL,
                modo_auto INTEGER NOT NULL,
                recibida_en INTEGER NOT NULL)"""
        )
        db.execSQL(
            """CREATE TABLE comandos(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                comando TEXT NOT NULL,
                creado_en INTEGER NOT NULL,
                estado TEXT NOT NULL DEFAULT 'pendiente')"""
        )
        db.execSQL(
            """CREATE TABLE eventos(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                fecha INTEGER NOT NULL,
                texto TEXT NOT NULL)"""
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, anterior: Int, nueva: Int) = Unit

    // ---------- Usuarios ----------

    fun hayUsuarios(): Boolean =
        readableDatabase.rawQuery("SELECT COUNT(*) FROM usuarios", null).use { it.moveToFirst() && it.getLong(0) > 0 }

    fun crearUsuario(usuario: String, clave: String): Boolean {
        val sal = HashClave.generarSal()
        val hash = HashClave.hash(clave.toCharArray(), sal)
        val valores = ContentValues().apply {
            put("usuario", usuario)
            put("hash", hash)
            put("sal", sal)
            put("iteraciones", HashClave.ITERACIONES)
        }
        val ok = writableDatabase.insert("usuarios", null, valores) != -1L
        if (ok) registrarEvento("Cuenta creada: $usuario")
        return ok
    }

    /** Máximo 5 intentos fallidos; después la cuenta queda bloqueada 60 segundos. */
    fun verificar(usuario: String, clave: String, ahora: Long = System.currentTimeMillis()): ResultadoLogin {
        val db = writableDatabase
        db.rawQuery(
            "SELECT hash, sal, iteraciones, intentos, bloqueado_hasta FROM usuarios WHERE usuario = ?",
            arrayOf(usuario)
        ).use { c ->
            if (!c.moveToFirst()) {
                registrarEvento("Login fallido (usuario inexistente)")
                return ResultadoLogin.Incorrecto
            }
            val bloqueadoHasta = c.getLong(4)
            if (ahora < bloqueadoHasta) return ResultadoLogin.Bloqueado((bloqueadoHasta - ahora) / 1000 + 1)
            val correcto = HashClave.verificar(clave.toCharArray(), c.getBlob(1), c.getBlob(0), c.getInt(2))
            if (correcto) {
                db.execSQL("UPDATE usuarios SET intentos = 0, bloqueado_hasta = 0 WHERE usuario = ?", arrayOf<Any>(usuario))
                registrarEvento("Login correcto: $usuario")
                return ResultadoLogin.Ok
            }
            val intentos = c.getInt(3) + 1
            if (intentos >= MAX_INTENTOS) {
                db.execSQL(
                    "UPDATE usuarios SET intentos = 0, bloqueado_hasta = ? WHERE usuario = ?",
                    arrayOf<Any>(ahora + BLOQUEO_MS, usuario)
                )
                registrarEvento("Cuenta bloqueada 60 s por intentos fallidos: $usuario")
                return ResultadoLogin.Bloqueado(BLOQUEO_MS / 1000)
            }
            db.execSQL("UPDATE usuarios SET intentos = ? WHERE usuario = ?", arrayOf<Any>(intentos, usuario))
            registrarEvento("Login fallido: $usuario")
            return ResultadoLogin.Incorrecto
        }
    }

    // ---------- Lecturas (almacenamiento temporal) ----------

    fun guardarLectura(e: Estado) {
        val db = writableDatabase
        db.insert("lecturas", null, ContentValues().apply {
            put("valor", e.valor)
            put("llama", if (e.llama) 1 else 0)
            put("led", if (e.ledEncendido) 1 else 0)
            put("modo_auto", if (e.modoAuto) 1 else 0)
            put("recibida_en", System.currentTimeMillis())
        })
        // Minimización de datos: solo se guardan las últimas 500 lecturas
        db.execSQL("DELETE FROM lecturas WHERE id NOT IN (SELECT id FROM lecturas ORDER BY id DESC LIMIT 500)")
    }

    fun ultimasLecturas(cantidad: Int = 10): List<LecturaGuardada> =
        readableDatabase.rawQuery(
            "SELECT valor, llama, led, modo_auto, recibida_en FROM lecturas ORDER BY id DESC LIMIT ?",
            arrayOf(cantidad.toString())
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(LecturaGuardada(c.getInt(0), c.getInt(1) == 1, c.getInt(2) == 1, c.getInt(3) == 1, c.getLong(4)))
                }
            }
        }

    // ---------- Cola de comandos ----------

    fun encolarComando(comando: Comando): Long {
        val id = writableDatabase.insert("comandos", null, ContentValues().apply {
            put("comando", comando.name)
            put("creado_en", System.currentTimeMillis())
        })
        registrarEvento("Comando en cola #$id: ${comando.texto}")
        return id
    }

    fun comandosPendientes(): List<ComandoPendiente> =
        readableDatabase.rawQuery(
            "SELECT id, comando, creado_en FROM comandos WHERE estado = 'pendiente' ORDER BY id",
            null
        ).use { c ->
            buildList { while (c.moveToNext()) add(ComandoPendiente(c.getLong(0), Comando.desde(c.getString(1)), c.getLong(2))) }
        }

    fun marcarComando(id: Long, estado: String) {
        writableDatabase.execSQL("UPDATE comandos SET estado = ? WHERE id = ?", arrayOf<Any>(estado, id))
        registrarEvento("Comando #$id $estado")
    }

    fun contarPendientes(): Int =
        readableDatabase.rawQuery("SELECT COUNT(*) FROM comandos WHERE estado = 'pendiente'", null)
            .use { if (it.moveToFirst()) it.getInt(0) else 0 }

    // ---------- Eventos (auditoría) ----------

    fun registrarEvento(texto: String) {
        val db = writableDatabase
        db.insert("eventos", null, ContentValues().apply {
            put("fecha", System.currentTimeMillis())
            put("texto", texto)
        })
        db.execSQL("DELETE FROM eventos WHERE id NOT IN (SELECT id FROM eventos ORDER BY id DESC LIMIT 300)")
    }

    fun ultimosEventos(cantidad: Int = 5): List<String> =
        readableDatabase.rawQuery("SELECT texto FROM eventos ORDER BY id DESC LIMIT ?", arrayOf(cantidad.toString()))
            .use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }

    companion object {
        const val MAX_INTENTOS = 5
        const val BLOQUEO_MS = 60_000L
    }
}
