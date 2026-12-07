package com.ecosuma

import com.ecosuma.database.JdbcPool
import com.ecosuma.database.SecurityJdbc
import com.ecosuma.database.configuracionesJdbc
import com.ecosuma.models.Role
import com.ecosuma.notifications.NotificationRepository
import com.ecosuma.routes.notificationRoutes
import com.ecosuma.security.JwtService
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.config.MapApplicationConfig
import io.ktor.server.routing.routing
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import java.lang.reflect.Proxy
import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.SQLException
import java.time.OffsetDateTime
import java.util.UUID
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class Security013JdbcTest {
    private val base = "/api/notificaciones"
    private val fecha = OffsetDateTime.parse("2026-12-05T12:00:00Z")
    private val operacion = UUID.fromString("2ca4458c-8381-4cc8-89ba-ca06448d05f8")
    private val categorias = listOf("RECICLAJE", "CENTROS_MATERIALES", "BENEFICIOS_CANJES",
        "TALLERES_CAMPANAS", "DONACIONES", "INFORMACION", "SEGURIDAD")

    @Test
    fun preferenciasRespetanRevisionYCategoriaDeSeguridadInmutable() = testApplication {
        var habilitada = true
        var revision = 0L
        val jdbc = configurar { funcion, args ->
            assertEquals(listOf(8L, 71L), args.take(2))
            when (funcion) {
                "consultar_preferencias_notificaciones" -> {
                    assertEquals(2, args.size)
                    categorias.map { categoria ->
                        val reciclaje = categoria == "RECICLAJE"
                        preferencia(categoria, !reciclaje || habilitada, if (reciclaje) revision else 0)
                    }
                }
                "actualizar_preferencia_notificacion" -> {
                    val categoria = args[2] as String
                    val nuevoValor = args[3] as Boolean
                    assertEquals(5, args.size)
                    if (categoria !in categorias || categoria == "SEGURIDAD") throw SQLException("privado", "22023")
                    assertEquals("RECICLAJE", categoria)
                    if (args[4] != revision) throw SQLException("privado", "P1301")
                    if (nuevoValor != habilitada) {
                        habilitada = nuevoValor
                        revision++
                    }
                    listOf(preferencia(categoria, habilitada, revision))
                }
                else -> error(funcion)
            }
        }
        val anterior = client.get("$base/preferencias") { bearerAuth(token()) }
        assertEquals(HttpStatusCode.OK, anterior.status)
        assertEquals("no-store", anterior.headers[HttpHeaders.CacheControl])
        assertEquals(categorias.map { Json.parseToJsonElement("""{"categoria":"$it","habilitada":true,"revision":0}""") },
            Json.parseToJsonElement(anterior.bodyAsText()).jsonArray)

        suspend fun actualizar(categoria: String, valor: Boolean, esperada: Long) =
            client.put("$base/preferencias/$categoria") {
                bearerAuth(token())
                contentType(ContentType.Application.Json)
                setBody("""{"habilitada":$valor,"revisionEsperada":$esperada}""")
            }

        val deshabilitada = actualizar("RECICLAJE", false, 0)
        assertEquals(HttpStatusCode.OK, deshabilitada.status)
        assertEquals(Json.parseToJsonElement("""{"categoria":"RECICLAJE","habilitada":false,"revision":1}"""),
            Json.parseToJsonElement(deshabilitada.bodyAsText()))
        val conflicto = actualizar("RECICLAJE", false, 0)
        assertEquals(HttpStatusCode.Conflict, conflicto.status)
        assertTrue("revisión" in conflicto.bodyAsText())
        assertFalse("privado" in conflicto.bodyAsText())

        val mismoValor = actualizar("RECICLAJE", false, 1)
        assertEquals(HttpStatusCode.OK, mismoValor.status)
        assertEquals(deshabilitada.bodyAsText(), mismoValor.bodyAsText())
        assertEquals(HttpStatusCode.BadRequest, actualizar("SEGURIDAD", false, 0).status)
        assertEquals(HttpStatusCode.BadRequest, actualizar("SEGURIDAD", true, 0).status)
        assertEquals(HttpStatusCode.BadRequest, actualizar("DESCONOCIDA", false, 0).status)
        val antesDeValidar = jdbc.llamadas.size
        assertEquals(HttpStatusCode.BadRequest, actualizar("RECICLAJE", false, -1).status)
        assertEquals(antesDeValidar, jdbc.llamadas.size)

        val reactivada = actualizar("RECICLAJE", true, 1)
        assertEquals(HttpStatusCode.OK, reactivada.status)
        assertEquals(Json.parseToJsonElement("""{"categoria":"RECICLAJE","habilitada":true,"revision":2}"""),
            Json.parseToJsonElement(reactivada.bodyAsText()))
        val seguridad = client.get("$base/preferencias") { bearerAuth(token()) }
        assertEquals(Json.parseToJsonElement("""{"categoria":"SEGURIDAD","habilitada":true,"revision":0}"""),
            Json.parseToJsonElement(seguridad.bodyAsText()).jsonArray.last())
    }

    @Test
    fun lecturaMasivaConservaComprobanteAislamientoYEstadoDeAnunciosYPreferencias() = testApplication {
        val antigua = fecha.minusDays(1)
        val notas = mutableMapOf(8L to linkedMapOf<Long, OffsetDateTime?>(1L to antigua, 2L to null),
            9L to linkedMapOf<Long, OffsetDateTime?>(3L to null))
        val comprobantes = mutableMapOf<Pair<Long, UUID>, Map<Any, Any?>>()
        val confirmacion = fecha.minusHours(1)
        var pushReciclaje = true
        val segundaOperacion = UUID.fromString("ffed28de-1c9b-4fcb-8dd8-298344f1d93c")
        val terceraOperacion = UUID.fromString("9185b54c-ff46-4faa-afbe-bf79baf146d1")
        configurar { funcion, args ->
            val actor = args[0] as Long
            val bandeja = notas.getValue(actor)
            when (funcion) {
                "marcar_notificaciones_leidas" -> {
                    assertEquals(71L, args[1])
                    val recibo = comprobantes.getOrPut(actor to (args[2] as UUID)) {
                        val instante = fecha.plusMinutes(comprobantes.size.toLong())
                        val pendientes = bandeja.filterValues { it == null }.keys
                        for (id in pendientes) bandeja[id] = instante
                        mapOf("fecha_operacion" to instante, "cantidad_marcadas" to pendientes.size.toLong())
                    }
                    listOf(recibo)
                }
                "contar_notificaciones_no_leidas" -> {
                    assertEquals(listOf(actor, 71L), args)
                    listOf(mapOf(1 to bandeja.values.count { it == null }.toLong()))
                }
                "listar_notificaciones" -> {
                    assertEquals(listOf<Any?>(actor, false, null, null, 20, 71L), args)
                    bandeja.map { (id, lectura) ->
                        mapOf("id_notificacion" to id, "id_publico" to UUID(0, id).toString(),
                            "tipo" to "RECICLAJE_RECIBIDO", "titulo" to "Entrega", "mensaje" to "Recibida",
                            "modulo_destino" to "reciclaje", "fecha_creacion" to antigua, "fecha_lectura" to lectura)
                    }
                }
                "actualizar_preferencia_notificacion" -> {
                    assertEquals(listOf(8L, 71L, "RECICLAJE", false, 0L), args)
                    pushReciclaje = false
                    listOf(preferencia("RECICLAJE", pushReciclaje, 1))
                }
                "consultar_preferencias_notificaciones" -> {
                    assertEquals(listOf(8L, 71L), args)
                    listOf(preferencia("RECICLAJE", pushReciclaje, 1))
                }
                "listar_anuncios_destacados" -> {
                    assertEquals(listOf<Any?>(8L, true, null, null, null, 20, 71L), args)
                    listOf(mapOf("id_anuncio" to 90L, "titulo" to "Anuncio", "mensaje" to "Mensaje",
                        "cancelado" to false, "prioridad" to 1, "fecha_inicio" to antigua,
                        "requiere_confirmacion" to true, "version_confirmacion" to 3L,
                        "fecha_confirmacion" to confirmacion))
                }
                else -> error(funcion)
            }
        }
        val desactivada = client.put("$base/preferencias/RECICLAJE") {
            bearerAuth(token())
            contentType(ContentType.Application.Json)
            setBody("""{"habilitada":false,"revisionEsperada":0}""")
        }
        assertEquals(HttpStatusCode.OK, desactivada.status)
        suspend fun marcar(id: UUID, actor: Long = 8L) = client.post("$base/leer-todas") {
            bearerAuth(token(actor))
            contentType(ContentType.Application.Json)
            setBody("""{"idOperacion":"$id"}""")
        }.also { assertEquals(HttpStatusCode.OK, it.status) }.bodyAsText()

        val original = marcar(operacion)
        assertEquals(Json.parseToJsonElement("""{"fechaOperacion":"$fecha","cantidadMarcadas":1}"""),
            Json.parseToJsonElement(original))
        notas.getValue(8L)[4L] = null
        assertEquals(original, marcar(operacion))
        assertEquals(Json.parseToJsonElement("""{"noLeidas":1}"""), Json.parseToJsonElement(
            client.get("$base/no-leidas") { bearerAuth(token()) }.bodyAsText()))
        assertFalse(original == marcar(operacion, actor = 9))
        assertEquals(fecha.plusMinutes(1), notas.getValue(9L)[3L])

        marcar(segundaOperacion)
        val sinCambios = marcar(terceraOperacion)
        assertEquals(Json.parseToJsonElement("""{"fechaOperacion":"${fecha.plusMinutes(3)}","cantidadMarcadas":0}"""),
            Json.parseToJsonElement(sinCambios))
        notas.getValue(8L)[5L] = null
        assertEquals(sinCambios, marcar(terceraOperacion))

        val bandeja = client.get(base) { bearerAuth(token()) }
        assertEquals(HttpStatusCode.OK, bandeja.status)
        val filas = Json.parseToJsonElement(bandeja.bodyAsText()).jsonArray
        assertEquals(4, filas.size)
        assertEquals(Json.parseToJsonElement("\"$antigua\""), filas.first().jsonObject["fechaLectura"])
        assertEquals(Json.parseToJsonElement("\"$fecha\""), filas[1].jsonObject["fechaLectura"])
        assertEquals(Json.parseToJsonElement("null"), filas.last().jsonObject["fechaLectura"])
        val preferencias = client.get("$base/preferencias") { bearerAuth(token()) }
        assertEquals(HttpStatusCode.OK, preferencias.status)
        assertEquals(Json.parseToJsonElement(desactivada.bodyAsText()),
            Json.parseToJsonElement(preferencias.bodyAsText()).jsonArray.single())
        val anuncio = client.get("/api/anuncios-destacados?incluirConfirmados=true") { bearerAuth(token()) }
        assertEquals(HttpStatusCode.OK, anuncio.status)
        assertEquals(Json.parseToJsonElement("\"$confirmacion\""),
            Json.parseToJsonElement(anuncio.bodyAsText()).jsonArray.single().jsonObject["fechaConfirmacion"])
    }

    @Test
    fun autenticacionDistingueSesionObsoletaDeDenegacionYValidaUuidAntesDeSql() = testApplication {
        var sesionVigente = false
        val jdbc = configurar { funcion, args ->
            when (funcion) {
                "marcar_notificaciones_leidas" -> {
                    assertEquals(listOf(8L, 71L, operacion), args)
                    throw SQLException("privado", "42501")
                }
                "verificar_sesion" -> {
                    assertEquals(listOf(8L, "CIUDADANO", 71L), args)
                    listOf(mapOf(1 to sesionVigente))
                }
                else -> error(funcion)
            }
        }
        suspend fun marcar(cuerpo: String, jwt: String? = token()) = client.post("$base/leer-todas") {
            jwt?.let { bearerAuth(it) }
            contentType(ContentType.Application.Json)
            setBody(cuerpo)
        }
        val cuerpo = """{"idOperacion":"$operacion"}"""
        assertEquals(HttpStatusCode.Unauthorized, marcar(cuerpo, null).status)
        assertEquals(HttpStatusCode.Unauthorized, marcar(cuerpo, token(version = 70)).status)
        assertEquals(HttpStatusCode.Unauthorized, marcar(cuerpo, token(rol = Role.ADMINISTRADOR)).status)
        assertEquals(HttpStatusCode.BadRequest, marcar("{}").status)
        assertEquals(HttpStatusCode.BadRequest, marcar("""{"idOperacion":"1-1-1-1-1"}""").status)
        assertTrue(jdbc.llamadas.isEmpty())
        assertEquals(HttpStatusCode.Unauthorized, marcar(cuerpo).status)
        sesionVigente = true
        val denegada = marcar(cuerpo)
        assertEquals(HttpStatusCode.Forbidden, denegada.status)
        assertFalse("privado" in denegada.bodyAsText())
        assertEquals(List(2) { listOf("marcar_notificaciones_leidas", "verificar_sesion") }.flatten(), jdbc.llamadas)
    }

    @Test
    fun lecturaMasivaReintentaTodaLaTransaccionConElMismoUuidYLimite() = testApplication {
        var intento = 0
        var agotar = false
        val jdbc = configurar { funcion, args ->
            assertEquals("marcar_notificaciones_leidas", funcion)
            assertEquals(listOf(8L, 71L, operacion), args)
            when {
                ++intento == 1 -> throw SQLException("serialización", "40001")
                intento == 2 || agotar -> throw SQLException("interbloqueo", "40P01")
                else -> listOf(mapOf("fecha_operacion" to fecha, "cantidad_marcadas" to 3_000_000_000L))
            }
        }
        suspend fun marcar() = client.post("$base/leer-todas") {
            bearerAuth(token())
            contentType(ContentType.Application.Json)
            setBody("""{"idOperacion":"$operacion"}""")
        }
        val ok = marcar()
        assertEquals(HttpStatusCode.OK, ok.status)
        assertEquals(Json.parseToJsonElement("""{"fechaOperacion":"$fecha","cantidadMarcadas":3000000000}"""),
            Json.parseToJsonElement(ok.bodyAsText()))
        val reversion = listOf("begin", "marcar_notificaciones_leidas", "rollback", "close")
        assertEquals(reversion + reversion + listOf("begin", "marcar_notificaciones_leidas", "commit", "close"), jdbc.eventos)
        agotar = true
        assertEquals(HttpStatusCode.ServiceUnavailable, marcar().status)
        assertEquals(6, intento)
        assertEquals(reversion + reversion + reversion, jdbc.eventos.drop(12))
    }

    @Test
    fun configuracionConservaCapacidadesYSesionReadCommittedParaApiYWorker() {
        val variables = JdbcPool.entries.flatMap { pool ->
            val prefijo = "ECOSUMA_${pool.name}"
            listOf("${prefijo}_JDBC_URL" to "jdbc:postgresql://prueba.invalid/prueba?sslmode=verify-full",
                "${prefijo}_DB_USER" to pool.name, "${prefijo}_DB_PASSWORD" to "simulado")
        }.toMap()
        val configuraciones = configuracionesJdbc(variables::get)
        assertEquals("TRANSACTION_READ_COMMITTED", configuraciones.getValue(JdbcPool.API).transactionIsolation)
        assertEquals("TRANSACTION_READ_COMMITTED", configuraciones.getValue(JdbcPool.WORKER).transactionIsolation)
        assertEquals(119, JdbcPool.API.signatures)
        assertEquals(14, JdbcPool.WORKER.signatures)
        assertEquals(3, JdbcPool.CORREO.signatures)
    }

    @Test
    fun configuracionTlsRailwaySegura() {
        val base = "jdbc:postgresql://postgres.railway.internal:5432/railway?"
        val segura = base + "sslmode=verify-full&sslrootcert=/app/certs/railway-postgres-root-ca.crt"

        fun variables(url: String) = JdbcPool.entries.flatMap { pool ->
            val prefijo = "ECOSUMA_${pool.name}"
            listOf(
                "${prefijo}_JDBC_URL" to url,
                "${prefijo}_DB_USER" to pool.name,
                "${prefijo}_DB_PASSWORD" to "simulado"
            )
        }.toMap()

        val configs = configuracionesJdbc(variables(segura)::get)

        assertEquals(3, configs.size)
        configs.values.forEach {
            assertEquals(segura, it.jdbcUrl)
        }

        val inseguras = listOf(
            base + "sslmode=require",
            base + "sslmode=disable",
            segura + "&sslmode=disable",
            segura + "&user=otro",
            base + "sslmode=verify-full&sslrootcert=/otro.crt"
        )

        inseguras.forEach { url ->
            kotlin.test.assertFailsWith<IllegalArgumentException> {
                configuracionesJdbc(variables(url)::get)
            }
        }
    }

    private fun ApplicationTestBuilder.configurar(responder: (String, List<Any?>) -> List<Map<Any, Any?>>): JdbcDoble {
        environment { config = MapApplicationConfig() }
        val jdbc = JdbcDoble(responder)
        application {
            configureSerialization()
            configureStatusPages()
            instalarAutenticacion { _, _, version -> version == 71L }
            routing { notificationRoutes(NotificationRepository(jdbc.seguridad)) }
        }
        return jdbc
    }

    private fun preferencia(categoria: String, habilitada: Boolean, revision: Long): Map<Any, Any?> =
        mapOf("categoria" to categoria, "habilitada" to habilitada, "revision" to revision)

    private fun token(actor: Long = 8L, version: Long = 71L, rol: Role = Role.CIUDADANO) =
        JwtService.generateToken(actor, rol, version)

    private class JdbcDoble(private val responder: (String, List<Any?>) -> List<Map<Any, Any?>>) {
        val llamadas = mutableListOf<String>()
        val eventos = mutableListOf<String>()
        private val transaccionales = setOf("actualizar_preferencia_notificacion", "marcar_notificaciones_leidas")
        val seguridad = SecurityJdbc { pool ->
            assertEquals(JdbcPool.API, pool)
            var transaccion = false
            proxy<Connection> { metodo, args ->
                when (metodo) {
                    "setAutoCommit" -> { assertEquals(false, args[0]); transaccion = true; eventos.add("begin"); null }
                    "commit", "rollback" -> { assertTrue(transaccion); eventos.add(metodo); null }
                    "close" -> { eventos.add("close"); null }
                    "prepareStatement" -> sentencia(args[0] as String, transaccion)
                    else -> error(metodo)
                }
            }
        }

        private fun sentencia(sql: String, transaccion: Boolean): PreparedStatement {
            val coincidencia = Regex("""SELECT (?:\* FROM )?(ecosuma_[a-z_]+)\.([a-z_]+)\([?,:\w\s]+\)""").matchEntire(sql)
            val (esquema, funcion) = checkNotNull(coincidencia) { "Consulta fuera de fachada: $sql" }.destructured
            assertEquals(if (funcion == "verificar_sesion") "ecosuma_api" else "ecosuma_operacion", esquema)
            assertEquals(funcion in transaccionales, transaccion)
            val args = sortedMapOf<Int, Any?>()
            return proxy { metodo, valores ->
                when (metodo) {
                    "setObject" -> { args[valores[0] as Int] = valores[1]; null }
                    "executeQuery" -> {
                        assertEquals(sql.count { it == '?' }, args.size)
                        llamadas.add(funcion)
                        eventos.add(funcion)
                        filas(responder(funcion, args.values.toList()))
                    }
                    "close" -> null
                    else -> error(metodo)
                }
            }
        }

        private fun filas(filas: List<Map<Any, Any?>>): ResultSet {
            val iterador = filas.iterator()
            var fila = emptyMap<Any, Any?>()
            var eraNulo = false
            return proxy { metodo, args ->
                when (metodo) {
                    "next" -> iterador.hasNext().also { if (it) fila = iterador.next() }
                    "getLong" -> (fila[args[0]] as? Long ?: 0L).also { eraNulo = fila[args[0]] == null }
                    "getString", "getObject", "getBoolean", "getInt" -> fila[args[0]]
                    "wasNull" -> eraNulo
                    "close" -> null
                    else -> error(metodo)
                }
            }
        }

        private inline fun <reified T> proxy(crossinline invocar: (String, Array<out Any?>) -> Any?): T =
            Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, metodo, args ->
                invocar(metodo.name, args ?: emptyArray())
            } as T
    }
}
