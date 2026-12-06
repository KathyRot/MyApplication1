package com.ecosuma

import com.ecosuma.data.ActorOperacion
import com.ecosuma.data.BeneficioRepository
import com.ecosuma.data.CentroAcopioRepository
import com.ecosuma.data.VencimientoCanjesRepository
import com.ecosuma.database.JdbcPool
import com.ecosuma.database.SecurityJdbc
import com.ecosuma.models.ActualizarCentroRequest
import com.ecosuma.models.Role
import com.ecosuma.notifications.ColaPostgres
import com.ecosuma.notifications.EstadoEnvioNotificacion
import com.ecosuma.notifications.NotificationRepository
import com.ecosuma.notifications.OutboxDifusion
import com.ecosuma.notifications.ResultadoEnvioDispositivo
import com.ecosuma.notifications.SesionNotificaciones
import com.ecosuma.notifications.procesarLote007
import com.ecosuma.routes.beneficioRoutes
import com.ecosuma.security.JwtService
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.config.MapApplicationConfig
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import java.lang.reflect.Proxy
import java.math.BigDecimal
import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.SQLException
import java.time.OffsetDateTime
import java.util.UUID
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class Security012bJdbcTest {
    private val fecha = OffsetDateTime.parse("2026-11-01T13:00:00Z")
    private val clave = UUID.fromString("73660dd2-186c-4f94-8ce9-0835dea39dcd")

    @Test
    fun canjesDeleganIdempotenciaStockYDescuentosYExponenLaDevolucion() = testApplication {
        val jdbc = Jdbc(JdbcPool.API) { funcion, args ->
            when (funcion) {
                "listar_beneficios" -> {
                    assertEquals(listOf<Any?>(9L, true, 3L, 2, 71L), args)
                    listOf(mapOf("id_beneficio" to 4L, "nombre" to "Cupón", "stock" to 1, "activo" to true,
                        "puntos_requeridos" to BigDecimal("6.25"), "fecha_registro" to fecha))
                }
                "solicitar_canje" -> {
                    assertEquals(7L, args[0])
                    assertEquals(clave, args[2])
                    assertEquals(71L, args[3])
                    when (args[1]) {
                        4L -> listOf(canje("PENDIENTE"))
                        5L -> throw SQLException("clave repetida", "P0604")
                        6L -> throw SQLException("sin existencias", "P0602")
                        else -> throw SQLException("saldo insuficiente", "P0601")
                    }
                }
                "obtener_canje" -> {
                    assertEquals(listOf(8L, 71L, 30L), args)
                    emptyList()
                }
                "confirmar_canje" -> {
                    assertEquals(listOf(12L, 71L), listOf(args[0], args[2]))
                    if (args[1] == 31L) throw SQLException("vencido", "P0606")
                    assertEquals(32L, args[1])
                    listOf(canje("CONFIRMADO", 32))
                }
                "cancelar_canje" -> {
                    assertEquals(listOf(7L, 30L, "Cambio de planes", 71L), args)
                    listOf(canje("CANCELADO"))
                }
                "consultar_saldo_canje" -> {
                    assertEquals(listOf(7L, 71L, 7L), args)
                    listOf(mapOf("acumulados" to BigDecimal.TEN, "descontados" to BigDecimal("6.25"),
                        "devueltos" to BigDecimal("6.25"), "disponibles" to BigDecimal.TEN,
                        "canjeados_netos" to BigDecimal.ZERO, "beneficios_canjeados" to 0L))
                }
                "listar_movimientos_ecopuntos" -> {
                    assertEquals(listOf<Any?>(12L, 71L, 7L, fecha, 19L, 2), args)
                    listOf(mapOf("id_movimiento" to 18L, "id_canje" to 30L, "tipo" to "DEVOLUCION",
                        "puntos" to BigDecimal("6.25"), "fecha_movimiento" to fecha))
                }
                "historial_canjes_propio" -> {
                    assertEquals(listOf<Any?>(7L, 71L, "CANCELADO", null, null, 100), args)
                    listOf(canje("CANCELADO"))
                }
                "movimientos_ecopuntos_propios" -> {
                    assertEquals(listOf<Any?>(7L, 71L, null, null, 1), args)
                    listOf(mapOf("id_movimiento" to 18L, "id_canje" to 30L, "tipo" to "DEVOLUCION",
                        "puntos" to BigDecimal("6.25"), "fecha_movimiento" to fecha))
                }
                else -> error("Función inesperada: $funcion")
            }
        }
        environment { config = MapApplicationConfig() }
        application {
            configureSerialization()
            configureStatusPages()
            instalarAutenticacion { _, _, _ -> true }
            routing { beneficioRoutes(jdbc.seguridad) }
        }
        val ciudadano = token(7)
        assertEquals(HttpStatusCode.OK, client.get("/api/web/acopio/beneficios?despuesDeId=3&limite=2") {
            bearerAuth(token(9, Role.ACOPIO))
        }.status)
        suspend fun solicitar(id: Long, uuid: String = clave.toString()) = client.post("/api/canjes") {
            bearerAuth(ciudadano)
            contentType(ContentType.Application.Json)
            setBody("""{"idBeneficio":$id,"claveIdempotencia":"$uuid"}""")
        }
        assertEquals(HttpStatusCode.BadRequest, solicitar(4, "1-1-1-1-1").status)
        val primero = solicitar(4)
        assertEquals(HttpStatusCode.OK, primero.status)
        assertEquals(primero.bodyAsText(), solicitar(4).bodyAsText())
        for (id in listOf(5L, 6L, 7L)) {
            val conflicto = solicitar(id)
            assertEquals(HttpStatusCode.Conflict, conflicto.status)
            assertFalse("clave repetida" in conflicto.bodyAsText())
        }
        assertEquals(HttpStatusCode.NotFound, client.get("/api/canjes/30") { bearerAuth(token(8)) }.status)
        assertEquals(HttpStatusCode.Forbidden, client.put("/api/web/admin/canjes/30/confirmar") {
            bearerAuth(token(9, Role.ACOPIO))
        }.status)
        assertEquals(HttpStatusCode.Conflict, client.put("/api/web/admin/canjes/31/confirmar") {
            bearerAuth(token(12, Role.ADMINISTRADOR))
        }.status)
        val confirmado = client.put("/api/web/admin/canjes/32/confirmar") {
            bearerAuth(token(12, Role.ADMINISTRADOR))
        }
        assertEquals(HttpStatusCode.OK, confirmado.status)
        assertTrue("CONFIRMADO" in confirmado.bodyAsText())
        val cancelado = client.put("/api/canjes/30/cancelar") {
            bearerAuth(ciudadano)
            contentType(ContentType.Application.Json)
            setBody("""{"motivo":" Cambio de planes "}""")
        }
        assertEquals(HttpStatusCode.OK, cancelado.status)
        assertTrue("Cambio de planes" in cancelado.bodyAsText())
        val saldo = client.get("/api/canjes/saldo") { bearerAuth(ciudadano) }
        assertEquals(HttpStatusCode.OK, saldo.status)
        val campos = Json.parseToJsonElement(saldo.bodyAsText()).jsonObject
        assertEquals("6.25", campos.getValue("devueltos").jsonPrimitive.content)
        assertEquals("6.25", campos.getValue("descontados").jsonPrimitive.content)
        val movimientos = client.get("/api/web/admin/canjes/movimientos") {
            bearerAuth(token(12, Role.ADMINISTRADOR))
            parameter("idUsuario", 7)
            parameter("antesDeFecha", fecha.toString())
            parameter("antesDeId", 19)
            parameter("limite", 2)
        }
        assertEquals(HttpStatusCode.OK, movimientos.status)
        assertTrue("DEVOLUCION" in movimientos.bodyAsText())
        val historial = client.get("/api/canjes/historial?estado=CANCELADO") { bearerAuth(ciudadano) }
        assertEquals(HttpStatusCode.OK, historial.status)
        assertTrue("CANCELADO" in historial.bodyAsText())
        val propios = client.get("/api/canjes/movimientos?limite=1") { bearerAuth(ciudadano) }
        assertEquals(HttpStatusCode.OK, propios.status)
        assertTrue("DEVOLUCION" in propios.bodyAsText())
        assertEquals(14, jdbc.consultas.size)
    }

    @Test
    fun centrosYBeneficiosSoloUsanLasFachadasDeNegocio() = runBlocking {
        val centro = mapOf<Any, Any?>("id_centro" to 4L, "nombre" to "Centro",
            "direccion" to "Calle", "activo" to true)
        val beneficio = mapOf<Any, Any?>("id_beneficio" to 9L, "nombre" to "Cupón", "stock" to 1,
            "activo" to true, "puntos_requeridos" to BigDecimal.TEN, "fecha_registro" to fecha)
        val jdbc = Jdbc(JdbcPool.API) { funcion, _ ->
            when (funcion) {
                "crear_centro", "actualizar_mi_centro" -> listOf(centro)
                "crear_beneficio", "ajustar_stock_beneficio", "reactivar_beneficio" -> listOf(beneficio)
                else -> error("Función inesperada: $funcion")
            }
        }
        val actor = ActorOperacion(12, 71)
        val centros = CentroAcopioRepository(jdbc.seguridad)
        val datos = ActualizarCentroRequest("Centro", "Calle", horario = "8 a 16", telefono = "")
        centros.crear(actor, datos)
        centros.actualizarMiCentro(actor, datos)
        val beneficios = BeneficioRepository(jdbc.seguridad)
        beneficios.crear(actor, "Cupón", null, BigDecimal.TEN, 1)
        beneficios.ajustarStock(actor, 9, 1, "Reposición")
        beneficios.reactivar(actor, 9, "Reposición")
        assertEquals(listOf("crear_centro", "actualizar_mi_centro", "crear_beneficio",
            "ajustar_stock_beneficio", "reactivar_beneficio"), jdbc.consultas)
    }

    @Test
    fun outboxConfirmaCadaLoteAntesDeEnviarPorLaColaExistente() = runBlocking {
        val reservaEnvio = UUID.randomUUID()
        val publico = UUID.randomUUID()
        var lotes = 0
        var purgas = 0
        val jdbc = Jdbc(JdbcPool.WORKER) { funcion, args ->
            when (funcion) {
                "reclamar_eventos_outbox" -> {
                    assertEquals(listOf(3), args)
                    listOf(mapOf("id_evento" to 45L, "id_reserva" to clave, "intento" to 1.toShort()))
                }
                "procesar_evento_outbox" -> {
                    assertEquals(listOf(45L, clave, 500), args)
                    val estado = if (++lotes == 1) "PROCESANDO" else "COMPLETADO"
                    listOf(mapOf("estado" to estado))
                }
                "reclamar_envios_notificacion" -> listOf(mapOf("id_envio" to 18L, "id_reserva" to reservaEnvio))
                "iniciar_intento_envio" -> listOf(mapOf("estado" to "PROCESANDO", "token_fcm" to "simulado",
                    "id_publico" to publico, "canal_android" to "ecosuma_centros"))
                "registrar_resultado_envio" -> listOf(emptyMap())
                "recuperar_evento_outbox" -> {
                    assertEquals(listOf(46L, "Incidencia resuelta"), args)
                    listOf(emptyMap())
                }
                "purgar_outbox_completado" -> {
                    assertEquals(listOf(1000), args)
                    listOf(mapOf(1 to if (++purgas == 1) 1000 else 0))
                }
                else -> error("Función inesperada: $funcion")
            }
        }
        val outbox = OutboxDifusion(jdbc.seguridad)
        outbox.procesarLote { error("SQLSTATE inesperado: $it") }
        procesarLote007(ColaPostgres(jdbc.seguridad), enviar = { envio, destino ->
            assertEquals(publico, destino.idPublico)
            assertEquals(listOf("reclamar_eventos_outbox", "procesar_evento_outbox", "procesar_evento_outbox",
                "reclamar_envios_notificacion", "iniciar_intento_envio"), jdbc.commits)
            assertEquals(5, jdbc.cierres)
            ResultadoEnvioDispositivo(envio.id, EstadoEnvioNotificacion.ACEPTADO_FCM)
        }) { error("SQLSTATE inesperado: $it") }
        outbox.recuperar(46, "Incidencia resuelta")
        outbox.purgar()
        assertEquals(2, purgas)
        assertEquals(jdbc.consultas, jdbc.commits)
    }

    @Test
    fun outboxDescartaReservasObsoletasYRegistraErroresTrasRollback() = runBlocking {
        var evento = 0L
        val jdbc = Jdbc(JdbcPool.WORKER) { funcion, args ->
            when (funcion) {
                "reclamar_eventos_outbox" -> listOf(mapOf("id_evento" to ++evento, "id_reserva" to clave))
                "procesar_evento_outbox" -> {
                    val codigo = when (evento) {
                        1L -> "P1302"
                        2L, 4L -> "40001"
                        else -> "23514"
                    }
                    throw SQLException("dato sensible", codigo)
                }
                "registrar_error_evento_outbox" -> {
                    val permanente = evento == 3L
                    assertEquals(listOf(evento, clave, if (permanente) "23514" else "40001",
                        "Error al materializar el evento", permanente), args)
                    if (evento == 4L) throw SQLException("reserva vencida", "P1302")
                    listOf(mapOf(1 to if (permanente) "ERROR_PERMANENTE" else "REINTENTO"))
                }
                else -> error("Función inesperada: $funcion")
            }
        }
        val outbox = OutboxDifusion(jdbc.seguridad)
        repeat(4) { outbox.procesarLote { error("SQLSTATE inesperado: $it") } }
        val registro = "registrar_error_evento_outbox"
        val ciclo = listOf("reclamar_eventos_outbox", "commit", "close", "procesar_evento_outbox", "rollback", "close")
        val registrar = listOf(registro, "commit", "close")
        assertEquals(ciclo + ciclo + registrar + ciclo + registrar + ciclo + listOf(registro, "rollback", "close"),
            jdbc.eventos)
    }

    @Test
    fun workerConfirmaReservaEIntentoAntesDeFcmYDelegaReintentosYVencimientos() = runBlocking {
        val reserva = UUID.fromString("d9def6a6-23df-45b6-9c66-fd36b6514315")
        val destino = UUID.fromString("d3cf5aa1-0997-4b60-8e0e-3e6257a523c8")
        val reintentar = fecha.plusMinutes(5)
        var expirado = false
        val jdbc = Jdbc(JdbcPool.WORKER) { funcion, args ->
            when (funcion) {
                "reclamar_envios_notificacion" -> {
                    assertEquals(listOf(3), args)
                    listOf(mapOf("id_envio" to 8L, "id_reserva" to reserva))
                }
                "iniciar_intento_envio" -> {
                    assertEquals(listOf(8L, reserva), args)
                    listOf(mapOf("estado" to "PROCESANDO", "token_fcm" to "simulado",
                        "id_publico" to destino, "canal_android" to "ecosuma_beneficios"))
                }
                "registrar_resultado_envio" -> {
                    assertEquals(listOf(8L, reserva, "ERROR_TEMPORAL", null, "CUOTA", reintentar), args)
                    listOf(emptyMap())
                }
                "recuperar_reservas_envio_vencidas" -> {
                    assertEquals(listOf(50), args)
                    listOf(emptyMap())
                }
                "purgar_notificaciones_vencidas" -> {
                    assertEquals(listOf(1000), args)
                    listOf(mapOf("notificaciones_eliminadas" to 0, "envios_eliminados" to 0, "dispositivos_eliminados" to 0))
                }
                "listar_canjes_vencidos" -> {
                    assertEquals(listOf(100), args)
                    listOf(mapOf("id_canje" to 30L))
                }
                "procesar_canje_vencido" -> {
                    assertEquals(listOf(30L), args)
                    listOf(mapOf("procesado" to (!expirado).also { expirado = true }))
                }
                else -> error("Función inesperada: $funcion")
            }
        }
        val cola = ColaPostgres(jdbc.seguridad)
        procesarLote007(cola, enviar = { envio, dispositivo ->
            assertEquals(reserva, envio.reserva)
            assertEquals(destino, dispositivo.idPublico)
            assertEquals(listOf("reclamar_envios_notificacion", "iniciar_intento_envio"), jdbc.commits)
            assertEquals(2, jdbc.cierres)
            ResultadoEnvioDispositivo(envio.id, EstadoEnvioNotificacion.ERROR_TEMPORAL,
                codigoError = "CUOTA", noReintentarAntes = reintentar)
        }) { error("SQLSTATE inesperado: $it") }
        cola.recuperar()
        cola.purgar()
        val canjes = VencimientoCanjesRepository(jdbc.seguridad)
        assertEquals(listOf(30L), canjes.vencidos())
        assertTrue(canjes.procesar(30))
        assertFalse(canjes.procesar(30))
        assertEquals(jdbc.consultas, jdbc.commits)
        assertEquals(8, jdbc.cierres)
    }

    @Test
    fun anunciosAdministrativosConservanCursorPorIdEnVariasPaginasSql() = runBlocking {
        val fechas = fecha.minusDays(1)
        val jdbc = Jdbc(JdbcPool.API) { funcion, args ->
            assertEquals("listar_anuncios_gestion", funcion)
            assertEquals(listOf<Any?>(12L, 71L, false), args.take(3))
            assertEquals(100, args.last())
            if (args[3] == null) {
                assertEquals(null, args[4])
                (listOf(200L) + (197L downTo 99L)).map { anuncio(it, fecha) }
            } else {
                assertEquals(listOf(fecha, 99L), args.slice(3..4))
                listOf(anuncio(305, fechas), anuncio(199, fechas), anuncio(198, fechas))
            }
        }
        val pagina = NotificationRepository(jdbc.seguridad).listarAnunciosAdmin(SesionNotificaciones(12, 71), false, 200, 3)
        assertEquals(listOf(199L, 198L, 197L), pagina.map { it.idAnuncio })
        assertEquals(listOf("listar_anuncios_gestion", "listar_anuncios_gestion"), jdbc.consultas)
        assertEquals(1, jdbc.cierres)
    }

    private fun canje(estado: String, id: Long = 30): Map<Any, Any?> = mapOf(
        "id_canje" to id, "id_beneficio" to 4L, "nombre_beneficio" to "Cupón", "id_usuario" to 7L,
        "puntos_utilizados" to BigDecimal("6.25"), "fecha_canje" to fecha, "estado" to estado,
        "fecha_cancelacion" to fecha.takeIf { estado == "CANCELADO" },
        "motivo_cancelacion" to "Cambio de planes".takeIf { estado == "CANCELADO" }
    )

    private fun anuncio(id: Long, inicio: OffsetDateTime): Map<Any, Any?> = mapOf(
        "id_anuncio" to id, "titulo" to "Anuncio", "mensaje" to "Mensaje", "activo" to false,
        "cancelado" to false, "prioridad" to 0, "fecha_inicio" to inicio, "requiere_confirmacion" to false,
        "version_confirmacion" to 1L, "revision" to 1L
    )

    private fun token(id: Long, rol: Role = Role.CIUDADANO) = JwtService.generateToken(id, rol, 71)

    private class Jdbc(
        private val esperado: JdbcPool,
        private val responder: (String, List<Any?>) -> List<Map<Any, Any?>>
    ) {
        val consultas = mutableListOf<String>()
        val commits = mutableListOf<String>()
        val eventos = mutableListOf<String>()
        var cierres = 0
            private set

        val seguridad = SecurityJdbc { pool ->
            assertEquals(esperado, pool)
            var transaccion = false
            var ultima: String? = null
            proxy<Connection> { metodo, argumentos ->
                when (metodo) {
                    "setAutoCommit" -> { transaccion = argumentos[0] == false; null }
                    "setTransactionIsolation" -> {
                        assertTrue(transaccion)
                        assertEquals(Connection.TRANSACTION_REPEATABLE_READ, argumentos[0])
                        null
                    }
                    "prepareStatement" -> {
                        if (pool == JdbcPool.WORKER) assertTrue(transaccion)
                        sentencia(argumentos[0] as String) { ultima = it }
                    }
                    "commit" -> {
                        assertTrue(transaccion)
                        commits.add(requireNotNull(ultima))
                        eventos.add("commit")
                        null
                    }
                    "rollback" -> { eventos.add("rollback"); null }
                    "close" -> { cierres++; eventos.add("close"); null }
                    else -> error(metodo)
                }
            }
        }

        private fun sentencia(sql: String, ejecutada: (String) -> Unit): PreparedStatement {
            val schema = when {
                esperado == JdbcPool.WORKER -> "ecosuma_worker"
                "historial_canjes_propio" in sql || "movimientos_ecopuntos_propios" in sql -> "ecosuma_estadisticas"
                else -> "ecosuma_operacion"
            }
            val coincidencia = Regex("""SELECT (?:\* FROM |[a-z_]+ FROM )?$schema\.([a-z_]+)\([?,:\w\s]+\)""")
                .matchEntire(sql)
            val funcion = checkNotNull(coincidencia) { "SQL fuera de la fachada: $sql" }.groupValues[1]
            val parametros = sortedMapOf<Int, Any?>()
            return proxy { metodo, args ->
                when (metodo) {
                    "setObject" -> { parametros[args[0] as Int] = args[1]; null }
                    "executeQuery" -> {
                        assertEquals(sql.count { it == '?' }, parametros.size)
                        consultas.add(funcion)
                        eventos.add(funcion)
                        ejecutada(funcion)
                        filas(responder(funcion, parametros.values.toList()))
                    }
                    "close" -> null
                    else -> error(metodo)
                }
            }
        }

        private fun filas(filas: List<Map<Any, Any?>>): ResultSet {
            val iterador = filas.iterator()
            var actual = emptyMap<Any, Any?>()
            return proxy { metodo, args ->
                when (metodo) {
                    "next" -> iterador.hasNext().also { if (it) actual = iterador.next() }
                    "getLong", "getInt", "getString", "getObject", "getBigDecimal", "getBoolean" -> actual[args[0]]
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
