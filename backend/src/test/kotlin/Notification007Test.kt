package com.ecosuma

import com.ecosuma.data.PostgresUser
import com.ecosuma.data.EntregasWebRepository
import com.ecosuma.data.FiltrosEntregasWeb
import java.math.BigDecimal
import com.ecosuma.models.Role
import com.ecosuma.notifications.*
import com.ecosuma.routes.notificationRoutes
import com.ecosuma.security.JwtService
import io.ktor.client.request.*
import io.ktor.client.statement.bodyAsText
import io.ktor.http.*
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import java.lang.reflect.Proxy
import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.SQLException
import java.time.OffsetDateTime
import java.util.Base64
import java.util.UUID
import kotlinx.coroutines.runBlocking
import kotlin.test.*

class Notification007Test {
    private val fecha = OffsetDateTime.parse("2026-01-02T03:04:05Z")
    private val publico = UUID.randomUUID()
    private val instalacion = UUID.randomUUID()
    private val credencial = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32) { 7 })
    private val eventos = mutableListOf<String>()

    @Test
    fun jwtMovilVigenteYAislaLecturaYAnuncios() = testApplication {
        val repo = NotificationRepository {
            jdbc { sql, args ->
                when {
                    "FROM public.usuarios" in sql -> mapOf(1 to 2L)
                    "FROM public.anuncios_destacados" in sql -> {
                        if ("ORDER BY id_anuncio DESC" in sql) {
                            assertEquals(mapOf(1 to false, 2 to false, 3 to 15L, 4 to 15L, 5 to 5), args)
                        } else if (args[1] != 9L) return@jdbc null
                        mapOf("id_anuncio" to 9L, "titulo" to "Borrador", "mensaje" to "Texto",
                            "activo" to false, "cancelado" to false, "prioridad" to 0,
                            "fecha_inicio" to fecha, "requiere_confirmacion" to false,
                            "version_confirmacion" to 1L, "revision" to 1L)
                    }
                    "obtener_notificacion" in sql -> {
                        assertEquals(publico, args[2])
                        if (args[1] != 1L) throw SQLException("privado", "P0002")
                        mapOf("id_notificacion" to 7L, "id_publico" to publico.toString(),
                            "tipo" to "AVISO_IMPORTANTE", "titulo" to "Aviso", "mensaje" to "Privado",
                            "modulo_destino" to "informacion", "fecha_creacion" to fecha)
                    }
                    "marcar_notificacion_leida" in sql -> {
                        if (args[1] != 1L) throw SQLException("privado", "P0002")
                        eventos.add("lectura")
                        mapOf(1 to fecha)
                    }
                    "confirmar_anuncio_destacado" in sql -> {
                        if (args[3] != 2L) throw SQLException("versión antigua", "P0705")
                        eventos.add("confirmación")
                        mapOf(1 to fecha)
                    }
                    else -> error(sql)
                }
            }
        }
        application {
            configureSerialization()
            configureStatusPages()
            configureSecurity { id -> usuario(id) }
            routing { notificationRoutes(repo) }
        }
        val detalle = "/api/notificaciones/$publico"
        assertEquals(HttpStatusCode.Unauthorized, client.get(detalle).status)
        assertEquals(HttpStatusCode.Unauthorized, client.get(detalle) { bearerAuth(token(1, version = 1)) }.status)
        assertEquals(HttpStatusCode.Unauthorized, client.get(detalle) { bearerAuth(token(3)) }.status)
        assertEquals(HttpStatusCode.Unauthorized, client.get(detalle) { bearerAuth(token(4, Role.ADMINISTRADOR)) }.status)
        val ajena = client.get(detalle) { bearerAuth(token(2)) }
        assertEquals(HttpStatusCode.NotFound, ajena.status)
        assertFalse(ajena.bodyAsText().contains("privado"))
        val propia = client.get(detalle) { bearerAuth(token(1)) }
        assertEquals(HttpStatusCode.OK, propia.status)
        assertEquals("no-store", propia.headers[HttpHeaders.CacheControl])
        assertTrue(propia.bodyAsText().contains("Privado"))
        assertEquals(HttpStatusCode.BadRequest, client.get("/api/notificaciones?antesDeId=2") {
            bearerAuth(token(1))
        }.status)
        assertEquals(HttpStatusCode.BadRequest, client.get("/api/anuncios-destacados?limite=101") {
            bearerAuth(token(1))
        }.status)
        assertEquals(HttpStatusCode.Forbidden, client.post("/api/web/admin/anuncios-destacados") {
            bearerAuth(token(5, Role.ACOPIO))
        }.status)
        val admin = "/api/web/admin/anuncios-destacados"
        assertEquals(HttpStatusCode.Unauthorized, client.get(admin) { bearerAuth(token(1)) }.status)
        assertEquals(HttpStatusCode.Forbidden, client.get(admin) { bearerAuth(token(5, Role.ACOPIO)) }.status)
        assertEquals(HttpStatusCode.BadRequest, client.get("$admin?activo=otro") {
            bearerAuth(token(4, Role.ADMINISTRADOR))
        }.status)
        val borradores = client.get("$admin?activo=false&antesDeId=15&limite=5") {
            bearerAuth(token(4, Role.ADMINISTRADOR))
        }
        assertEquals(HttpStatusCode.OK, borradores.status)
        assertTrue(borradores.bodyAsText().contains("Borrador"))
        val detalleAdmin = client.get("$admin/9") { bearerAuth(token(4, Role.ADMINISTRADOR)) }
        assertEquals(HttpStatusCode.OK, detalleAdmin.status)
        assertTrue(detalleAdmin.bodyAsText().contains("Borrador"))
        assertEquals(HttpStatusCode.NotFound, client.get("$admin/10") {
            bearerAuth(token(4, Role.ADMINISTRADOR))
        }.status)
        assertEquals(HttpStatusCode.NotFound, client.put("$detalle/leida") { bearerAuth(token(2)) }.status)
        val lectura = client.put("$detalle/leida") { bearerAuth(token(1)) }
        assertEquals(HttpStatusCode.OK, lectura.status)
        assertTrue(lectura.bodyAsText().contains("fechaLectura"))
        val anuncio = "/api/anuncios-destacados/9/confirmacion"
        suspend fun confirmar(version: Int) = client.put(anuncio) {
            bearerAuth(token(1))
            contentType(ContentType.Application.Json)
            setBody("""{"versionConfirmacion":$version}""")
        }
        assertEquals(HttpStatusCode.Conflict, confirmar(1).status)
        val confirmacion = confirmar(2)
        assertEquals(HttpStatusCode.OK, confirmacion.status)
        assertEquals(confirmacion.bodyAsText(), confirmar(2).bodyAsText())
        assertEquals(listOf("lectura", "confirmación", "confirmación"), eventos.filter { it != "commit" && it != "rollback" })
    }

    @Test
    fun dispositivosDeleganPruebaDeControlYVersionAMigracion() = runBlocking {
        var entradas = 0
        val repo = NotificationRepository {
            jdbc { sql, args ->
                entradas++
                assertEquals(9L, args[1])
                when {
                    "registrar_dispositivo" in sql -> {
                        assertEquals(instalacion, args[2])
                        assertContentEquals(ByteArray(32) { 7 }, args[3] as ByteArray)
                        assertEquals(2L, args[5])
                        assertEquals(false, args[6])
                        mapOf("id_dispositivo" to 45L, "version_vinculacion" to 1L, "primer_inicio" to false)
                    }
                    "reasignar_instalacion" in sql -> {
                        assertEquals(45L, args[6])
                        assertEquals(1L, args[7])
                        throw SQLException("detalle con credencial sensible", "P0702")
                    }
                    "rotar_token_dispositivo" in sql -> {
                        assertEquals(45L, args[2])
                        assertEquals(1L, args[3])
                        assertEquals(2L, args[4])
                        assertContentEquals(ByteArray(32) { 7 }, args[5] as ByteArray)
                        mapOf("id_dispositivo" to 45L, "version_vinculacion" to 2L)
                    }
                    "desvincular_dispositivo" in sql -> {
                        assertEquals(45L, args[2])
                        assertContentEquals(ByteArray(32) { 7 }, args[5] as ByteArray)
                        mapOf(1 to (args[3] == 2L))
                    }
                    else -> error(sql)
                }
            }
        }
        val sesion = SesionNotificaciones(9, 2)
        val registro = InstalacionRequest(instalacion.toString(), credencial, "fcm-simulado")
        assertFalse(repo.registrar(sesion, registro, false).primerInicio)
        assertFailsWith<Solicitud007Invalida> {
            repo.registrar(sesion, InstalacionRequest("1-1-1-1-1", credencial, "fcm"), false)
        }
        assertFailsWith<Solicitud007Invalida> {
            repo.registrar(sesion, InstalacionRequest(instalacion.toString(), "mal", "fcm"), false)
        }
        val error = assertFailsWith<SQLException> {
            repo.registrar(sesion, InstalacionRequest(instalacion.toString(), credencial, "fcm", 45, 1), true)
        }
        assertEquals("P0702", error.sqlState)
        assertFalse(error.message.orEmpty().contains("credencial"))
        assertEquals(2L, repo.rotar(sesion, 45, RotacionRequest(credencial, 1, "nuevo")).versionVinculacion)
        assertFalse(repo.desvincular(sesion, 45, BajaDispositivoRequest(credencial, 1)))
        assertTrue(repo.desvincular(sesion, 45, BajaDispositivoRequest(credencial, 2)))
        assertEquals(5, entradas)
    }

    @Test
    fun colaRespetaReservaDescartaObsoletasYPropagaReintento() = runBlocking {
        val reservas = (1L..3).map { ReservaEnvio(it, UUID.randomUUID()) }
        val enviados = mutableListOf<Long>()
        val resultados = mutableListOf<Pair<ReservaEnvio, ResultadoEnvioDispositivo>>()
        val cola = object : ColaNotificaciones {
            override suspend fun reclamar(limite: Int): List<ReservaEnvio> {
                assertEquals(3, limite)
                return reservas
            }
            override suspend fun iniciar(reserva: ReservaEnvio) = when (reserva.id) {
                1L -> null
                else -> DestinoEnvio("simulado", publico, "ecosuma_general")
            }
            override suspend fun resolver(reserva: ReservaEnvio, resultado: ResultadoEnvioDispositivo) {
                if (reserva.id == 2L) throw SQLException("reserva superada", "P0704")
                resultados.add(reserva to resultado)
            }
            override suspend fun recuperar() = Unit
            override suspend fun purgar() = Unit
        }
        procesarLote007(cola, enviar = { r, _ ->
            enviados.add(r.id)
            if (r.id == 2L) NotificationProcessor.clasificar(r.id, ResultadoNotificacion(true, "aceptado"))
            else NotificationProcessor.clasificar(r.id, ResultadoNotificacion(false,
                codigoError = "UNAVAILABLE", reintentar = true, noReintentarAntes = fecha))
        }) { error("SQLSTATE inesperado $it") }
        assertEquals(listOf(2L, 3L), enviados.sorted())
        assertEquals(reservas.last(), resultados.single().first)
        assertEquals(EstadoEnvioNotificacion.ERROR_TEMPORAL, resultados.single().second.estado)
        assertEquals(fecha, resultados.single().second.noReintentarAntes)
        assertEquals(EstadoEnvioNotificacion.TOKEN_INVALIDO,
            NotificationProcessor.clasificar(1, ResultadoNotificacion(false, tokenInvalido = true)).estado)
    }

    @Test
    fun transaccionConfirmaJuntaYRevierteCuandoFallaElAviso() {
        jdbc { _, _ -> mapOf(1 to 1L) }.use { c ->
            c.transaccion007 {
                eventos.add("operación")
                eventos.add("aviso")
            }
            assertFailsWith<SQLException> {
                c.transaccion007 {
                    eventos.add("operación")
                    throw SQLException("error de aviso", "P0703")
                }
            }
        }
        assertEquals(listOf("operación", "aviso", "commit", "operación", "rollback"), eventos)
    }

    @Test
    fun eventosSoloOmitenCiudadanoInactivoYConservanContenidoPrivado() {
        var rol: String? = "CIUDADANO"
        var activo = false
        var fallar = false
        val mensaje = "Tu entrega fue validada correctamente. EcoPuntos acreditados: 2.75."
        jdbc { sql, args ->
            when {
                "FROM public.usuarios" in sql -> rol?.let { mapOf("rol" to it, "activo" to activo) }
                "crear_notificacion" in sql -> {
                    assertEquals("RECICLAJE_CONFIRMADO", args[2])
                    assertEquals(mensaje, args[4])
                    assertEquals(23L, args[7])
                    assertEquals("RECICLAJE_CONFIRMADO:23", args[8])
                    assertEquals(fecha, args[9])
                    assertEquals(true, args[10])
                    eventos.add("aviso")
                    if (fallar) throw SQLException("creación fallida", "P0703")
                    mapOf(1 to 1L)
                }
                else -> error(sql)
            }
        }.use { c ->
            fun notificar() = c.transaccion007 {
                c.notificarEvento007(1, TipoNotificacion.RECICLAJE_CONFIRMADO, 23,
                    "RECICLAJE_CONFIRMADO:23", fecha, mensajePrivado = mensaje, habilitada = true)
            }
            notificar()
            rol = null
            assertEquals("P0002", assertFailsWith<SQLException> { notificar() }.sqlState)
            rol = "ACOPIO"
            assertEquals("23514", assertFailsWith<SQLException> { notificar() }.sqlState)
            rol = "CIUDADANO"
            activo = true
            notificar()
            fallar = true
            assertEquals("P0703", assertFailsWith<SQLException> { notificar() }.sqlState)
        }
        assertEquals(listOf("commit", "rollback", "rollback", "aviso", "commit", "aviso", "rollback"), eventos)
    }

    @Test
    fun listadoDeEntregasAdminLeeSoloLaColoniaHistoricaNullable() = runBlocking {
        var colonia: String? = "Centro histórico"
        val repo = EntregasWebRepository {
            jdbc { sql, _ ->
                assertTrue("to_jsonb(r)->>'colonia_registro' AS colonia_registro" in sql)
                assertFalse("public.usuarios" in sql)
                mapOf("id_registro" to 23L, "id_usuario" to 1L, "id_material" to 2L, "id_centro" to 3L,
                    "fecha_registro" to fecha, "estado" to "VALIDADO", "colonia_registro" to colonia,
                    "cantidad" to BigDecimal.ONE, "puntos_obtenidos" to BigDecimal("2.75"))
            }
        }
        val filtros = FiltrosEntregasWeb(null, null, null, null, null, null)
        assertEquals("Centro histórico", repo.consultar(filtros, null)?.single()?.coloniaRegistro)
        colonia = null
        assertNull(repo.consultar(filtros, null)?.single()?.coloniaRegistro)
    }

    private fun token(id: Long, role: Role = Role.CIUDADANO, version: Long = 2) =
        JwtService.generateToken(userId = id, role = role, versionToken = version)

    private fun usuario(id: Long) = PostgresUser(id, "Prueba", "Local", "test@example.invalid", "",
        when (id) { 4L -> Role.ADMINISTRADOR; 5L -> Role.ACOPIO; else -> Role.CIUDADANO },
        null, fecha, id != 3L, 2)

    private fun jdbc(responder: (String, Map<Int, Any?>) -> Map<Any, Any?>?): Connection = proxy { metodo, args ->
        when (metodo) {
            "prepareStatement" -> {
                val sql = args[0] as String
                val parametros = mutableMapOf<Int, Any?>()
                proxy<PreparedStatement> { operacion, valores ->
                    when (operacion) {
                        "setObject", "setBytes" -> { parametros[valores[0] as Int] = valores[1]; Unit }
                        "executeQuery" -> filas(responder(sql, parametros))
                        else -> null
                    }
                }
            }
            "commit", "rollback" -> { eventos.add(metodo); Unit }
            else -> null
        }
    }

    private fun filas(fila: Map<Any, Any?>?): ResultSet {
        var primera = fila != null
        var anterior: Any? = null
        return proxy { metodo, args ->
            when (metodo) {
                "next" -> primera.also { primera = false }
                "wasNull" -> anterior == null
                "getLong" -> (fila?.get(args[0]) as? Long ?: 0L).also { anterior = fila?.get(args[0]) }
                "getInt" -> (fila?.get(args[0]) as? Int ?: 0)
                "getBoolean", "getString", "getObject", "getBigDecimal" -> fila?.get(args[0]).also { anterior = it }
                else -> null
            }
        }
    }

    private inline fun <reified T> proxy(crossinline invocar: (String, Array<out Any?>) -> Any?): T =
        T::class.java.cast(Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, args ->
            invocar(method.name, args ?: emptyArray())
        })
}
