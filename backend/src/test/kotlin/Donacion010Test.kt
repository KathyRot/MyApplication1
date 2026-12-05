package com.ecosuma

import com.ecosuma.data.DonacionRepository
import com.ecosuma.data.PostgresUser
import com.ecosuma.database.JdbcPool
import com.ecosuma.database.SecurityJdbc
import com.ecosuma.models.Role
import com.ecosuma.routes.donacionRoutes
import com.ecosuma.security.JwtService
import io.ktor.client.request.*
import io.ktor.client.statement.bodyAsText
import io.ktor.http.*
import io.ktor.server.routing.routing
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import java.lang.reflect.Proxy
import java.math.BigDecimal
import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.SQLException
import java.time.OffsetDateTime
import java.util.UUID
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.postgresql.util.PSQLException
import org.postgresql.util.ServerErrorMessage
import kotlin.test.*

class Donacion010Test {
    private val fecha = OffsetDateTime.parse("2026-12-02T12:10:00-06:00")
    private val clave = UUID.randomUUID()
    private val pasos = mutableListOf<String>()
    private val ciudadano = "/api/donaciones"
    private val acopio = "/api/web/acopio/donaciones"
    private val admin = "/api/web/admin/donaciones"

    @Test
    fun altaPreservaCantidadUnidadHistoricaYUuidSinEcopuntos() = testApplication {
        var aplicado = true
        var intentar = 0
        configurar(repo { sql, args ->
            check("registrar_donacion" in sql) { sql }
            assertEquals(listOf(62L, 1L, 1L, 3L, 7L, null, "Alimentos", BigDecimal("1.20"), clave), args)
            if (++intentar == 1) throw SQLException("serialización", "40001")
            listOf(fila() + ("aplicado" to aplicado.also { aplicado = false }))
        })
        val solicitud = """{"idCiudadano":99,"idTipoDonacion":3,"idCentro":7,"descripcion":"Alimentos","cantidad":1.20,"claveIdempotencia":"$clave"}"""
        suspend fun registrar(cuerpo: String) = client.post(ciudadano) {
            bearerAuth(token(Role.CIUDADANO))
            contentType(ContentType.Application.Json)
            setBody(cuerpo)
        }
        for (valor in listOf("0", "-1", "100000000", "1.234", "\"1.20\"", "true")) {
            assertEquals(HttpStatusCode.BadRequest, registrar(solicitud.replace("1.20", valor)).status)
        }
        assertEquals(0, intentar)
        val creada = registrar(solicitud)
        val cuerpo = creada.bodyAsText()
        assertEquals(HttpStatusCode.Created, creada.status, "Intentos JDBC: $intentar. Respuesta: $cuerpo")
        val cantidad = Json.parseToJsonElement(cuerpo).jsonObject.getValue("donacion")
            .jsonObject.getValue("cantidad").jsonPrimitive
        assertFalse(cantidad.isString)
        assertEquals(0, BigDecimal("1.20").compareTo(cantidad.content.toBigDecimal()))
        assertContains(cuerpo, """"unidadMedida": "KG"""")
        assertFalse(cuerpo.contains("Puntos", ignoreCase = true))
        assertFalse(cuerpo.contains("idUsuarioRegistro"))
        val repetida = registrar(solicitud)
        assertEquals(HttpStatusCode.OK, repetida.status)
        assertContains(repetida.bodyAsText(), """"aplicado": false""")
        assertEquals(listOf("rollback", "commit", "commit"), pasos)
    }

    @Test
    fun precisionPorUnidadSeValidaEnSqlSinCambiarEscalaYRespetaCentro() = testApplication {
        configurar(repo { sql, args ->
            when {
                "registrar_donacion" in sql -> {
                    assertEquals(listOf(62L, 2L, 1L, 3L, 7L, 30L), args.take(6))
                    when (args[7]) {
                        BigDecimal("1.230") -> throw SQLException("Escala KG", "22023")
                        BigDecimal("1.50") -> throw SQLException("Unidad PAR no admite fracciones", "22023")
                        else -> throw errorSql("P1001", """{"motivo":"CENTRO_NO_PARTICIPANTE","privado":"dato sensible"}""")
                    }
                }
                "obtener_donacion" in sql -> throw SQLException("Fuera de centro", "P0002")
                "listar_donaciones" in sql -> {
                    assertEquals(listOf(62L, 2L, "PENDIENTE", 99L, null, null, fecha, null, fecha, 9L, 5), args)
                    emptyList()
                }
                else -> error(sql)
            }
        })
        suspend fun registrar(valor: String) = client.post(acopio) {
            bearerAuth(token(Role.ACOPIO))
            contentType(ContentType.Application.Json)
            setBody("""{"idCiudadano":1,"datos":{"idTipoDonacion":3,"idCentro":7,"idCampana":30,"descripcion":"Alimentos","cantidad":$valor,"claveIdempotencia":"$clave"}}""")
        }
        assertEquals(HttpStatusCode.BadRequest, registrar("1.230").status)
        assertEquals(HttpStatusCode.BadRequest, registrar("1.50").status)
        val inelegible = registrar("1.10")
        assertEquals(HttpStatusCode.Conflict, inelegible.status)
        assertContains(inelegible.bodyAsText(), "CENTRO_NO_PARTICIPANTE")
        assertFalse(inelegible.bodyAsText().contains("dato sensible"))
        assertEquals(HttpStatusCode.NotFound, client.get("$acopio/18") { bearerAuth(token(Role.ACOPIO)) }.status)
        val lista = client.get(acopio) {
            bearerAuth(token(Role.ACOPIO))
            parameter("estado", "PENDIENTE")
            parameter("idCentro", 99)
            parameter("desde", fecha.toString())
            parameter("antesDeFecha", fecha.toString())
            parameter("antesDeId", 9)
            parameter("limite", 5)
        }
        assertEquals(HttpStatusCode.OK, lista.status)
        assertEquals("[]", lista.bodyAsText())
    }

    @Test
    fun resolucionPersisteAvisosSoloCuandoSqlDevuelveEventoYRevierteCualquierFallo007() = testApplication {
        var activo = true
        var aplicada = true
        var conflicto = false
        var falloAviso: String? = null
        var avisos = 0
        configurar(repo { sql, args ->
            when {
                "confirmar_donacion" in sql || "rechazar_donacion" in sql -> {
                    assertEquals(listOf(62L, 2L, 15L), args.take(3))
                    if (conflicto) throw errorSql("P1003", """{"estado":"CONFIRMADA","privado":"dato sensible"}""")
                    val rechazada = "rechazar_donacion" in sql
                    val estado = if (rechazada) "RECHAZADA" else "CONFIRMADA"
                    assertFalse("tipo_notificacion" in sql)
                    if (activo && aplicada) {
                        pasos.add("aviso")
                        falloAviso?.let {
                            throw errorSql(it, "datos privados", "PL/pgSQL function public.crear_notificacion(bigint,text,text,text,text,text,bigint,text,timestamp with time zone,boolean) line 26")
                        }
                        avisos++
                    }
                    listOf(fila(estado) + mapOf("aplicado" to aplicada,
                        "motivo_resolucion" to if (rechazada) args[3] else null))
                }
                else -> error(sql)
            }
        })
        suspend fun confirmar() = client.put("$acopio/15/confirmar") { bearerAuth(token(Role.ACOPIO)) }
        suspend fun rechazar(motivo: String) = client.put("$acopio/15/rechazar") {
            bearerAuth(token(Role.ACOPIO))
            contentType(ContentType.Application.Json)
            setBody("""{"motivo":"$motivo"}""")
        }
        for (fallo in listOf("P0002", "23514")) {
            falloAviso = fallo
            val resultado = confirmar()
            assertEquals(HttpStatusCode.InternalServerError, resultado.status)
            assertFalse(resultado.bodyAsText().contains("datos privados"))
            assertEquals(listOf("aviso", "rollback"), pasos.takeLast(2))
        }
        falloAviso = null
        assertEquals(HttpStatusCode.OK, confirmar().status)
        assertEquals(listOf("aviso", "commit"), pasos.takeLast(2))
        assertEquals(HttpStatusCode.BadRequest, rechazar(" ").status)
        val rechazada = rechazar("Embalaje abierto")
        assertEquals(HttpStatusCode.OK, rechazada.status)
        assertContains(rechazada.bodyAsText(), "Embalaje abierto")
        activo = false
        assertEquals(HttpStatusCode.OK, confirmar().status)
        assertEquals(HttpStatusCode.OK, rechazar("Embalaje abierto").status)
        activo = true
        aplicada = false
        assertEquals(HttpStatusCode.OK, confirmar().status)
        assertEquals(HttpStatusCode.OK, rechazar("Embalaje abierto").status)
        assertEquals(2, avisos)
        conflicto = true
        val error = confirmar()
        assertEquals(HttpStatusCode.Conflict, error.status)
        assertContains(error.bodyAsText(), """"estado": "CONFIRMADA"""")
        assertFalse(error.bodyAsText().contains("dato sensible"))
    }

    @Test
    fun permisosCatalogoYCancelacionSinMotivo() = testApplication {
        configurar(repo { sql, args ->
            when {
                "listar_tipos_donacion" in sql -> {
                    assertEquals(listOf(62L, 3L, true), args)
                    listOf(tipo())
                }
                "crear_tipo_donacion" in sql -> {
                    assertEquals(listOf(62L, 3L, "CALZADO", "Calzado", "PAR"), args)
                    listOf(tipo() + ("aplicado" to true))
                }
                "editar_tipo_donacion" in sql -> throw SQLException("Revisión", "P1006")
                "cancelar_donacion" in sql -> {
                    assertEquals(listOf(62L, 1L, 15L, null), args)
                    listOf(fila("CANCELADA") + ("aplicado" to true))
                }
                "historial_donaciones_propio" in sql -> {
                    assertEquals(listOf<Any?>(1L, 62L, args[2], null, null, null, args[6]), args)
                    when (args[2]) {
                        null -> { assertEquals(20, args[6]); listOf(fila()) }
                        15L -> { assertEquals(1, args[6]); listOf(fila()) }
                        else -> emptyList()
                    }
                }
                else -> error(sql)
            }
        })
        assertEquals(HttpStatusCode.Unauthorized, client.get(ciudadano).status)
        assertEquals(HttpStatusCode.Unauthorized, client.get(ciudadano) { bearerAuth(token(Role.ADMINISTRADOR)) }.status)
        assertEquals(HttpStatusCode.Forbidden, client.get("$admin/tipos") { bearerAuth(token(Role.ACOPIO)) }.status)
        assertEquals(HttpStatusCode.Forbidden, client.get("$ciudadano/tipos?incluirInactivos=true") {
            bearerAuth(token(Role.CIUDADANO))
        }.status)
        assertEquals(HttpStatusCode.OK, client.get("$admin/tipos?incluirInactivos=true") {
            bearerAuth(token(Role.ADMINISTRADOR))
        }.status)
        assertEquals(HttpStatusCode.Created, client.post("$admin/tipos") {
            bearerAuth(token(Role.ADMINISTRADOR))
            contentType(ContentType.Application.Json)
            setBody("""{"codigo":"CALZADO","nombre":"Calzado","unidadMedida":"PAR"}""")
        }.status)
        assertEquals(HttpStatusCode.Conflict, client.put("$admin/tipos/3") {
            bearerAuth(token(Role.ADMINISTRADOR))
            contentType(ContentType.Application.Json)
            setBody("""{"revisionEsperada":1,"nombre":"Calzado","unidadMedida":"PAR"}""")
        }.status)
        assertEquals(HttpStatusCode.Forbidden, client.put("$acopio/15/confirmar") {
            bearerAuth(token(Role.ADMINISTRADOR))
        }.status)
        assertEquals(HttpStatusCode.OK, client.put("$ciudadano/15/cancelar") {
            bearerAuth(token(Role.CIUDADANO))
        }.status)
        val historial = client.get(ciudadano) { bearerAuth(token(Role.CIUDADANO)) }
        assertEquals(HttpStatusCode.OK, historial.status)
        assertFalse(historial.bodyAsText().contains("idUsuarioRegistro"))
        assertEquals(HttpStatusCode.OK, client.get("$ciudadano/15") { bearerAuth(token(Role.CIUDADANO)) }.status)
        assertEquals(HttpStatusCode.NotFound, client.get("$ciudadano/16") { bearerAuth(token(Role.CIUDADANO)) }.status)
    }

    private fun fila(estado: String = "PENDIENTE"): Map<String, Any?> = mapOf(
        "id_donacion" to 15L, "id_ciudadano" to 1L, "id_tipo_donacion" to 3L, "id_centro" to 7L,
        "id_usuario_registro" to 2L, "descripcion" to "Alimentos",
        "cantidad" to BigDecimal("1.20"), "unidad_medida" to "KG", "fecha_registro" to fecha, "estado" to estado,
        "fecha_resolucion" to fecha.takeIf { estado != "PENDIENTE" }
    )

    private fun tipo(): Map<String, Any?> = mapOf("id_tipo_donacion" to 3L, "codigo" to "CALZADO",
        "nombre" to "Calzado", "unidad_medida" to "PAR", "activo" to true, "revision" to 2L,
        "fecha_creacion" to fecha, "fecha_actualizacion" to fecha)

    private fun errorSql(estado: String, detalle: String, contexto: String = "") =
        PSQLException(ServerErrorMessage("SERROR\u0000C${estado}\u0000MConflicto\u0000D${detalle}\u0000W${contexto}\u0000\u0000"), false)

    private fun token(rol: Role): String = JwtService.generateToken(
        when (rol) { Role.CIUDADANO -> 1L; Role.ACOPIO -> 2L; Role.ADMINISTRADOR -> 3L }, rol, 62
    )

    private fun ApplicationTestBuilder.configurar(repo: DonacionRepository) {
        application {
            configureSerialization()
            configureStatusPages()
            configureSecurity { id ->
                val rol = when (id) { 1L -> Role.CIUDADANO; 2L -> Role.ACOPIO; else -> Role.ADMINISTRADOR }
                PostgresUser(id, "Prueba", "Local", "test@example.invalid", "", rol, null, fecha, true, 62)
            }
            routing { donacionRoutes(repo) }
        }
    }

    private fun repo(responder: (String, List<Any?>) -> List<Map<out Any, Any?>>) = DonacionRepository(SecurityJdbc { pool ->
        assertEquals(JdbcPool.API, pool)
        var transaccion = false
        proxy<Connection> { metodo, args ->
            when (metodo) {
                "setAutoCommit" -> { transaccion = args[0] == false; null }
                "commit", "rollback" -> { assertTrue(transaccion); pasos.add(metodo); null }
                "prepareStatement" -> {
                    val sql = args[0] as String
                    val esquema = if ("historial_donaciones_propio" in sql) "ecosuma_estadisticas" else "ecosuma_operacion"
                    assertTrue("FROM $esquema." in sql, sql)
                    assertFalse("public." in sql, sql)
                    val parametros = sortedMapOf<Int, Any?>()
                    proxy<PreparedStatement> { op, p ->
                        when (op) {
                            "setObject" -> { parametros[p[0] as Int] = p[1]; null }
                            "executeQuery" -> {
                                assertEquals(sql.count { it == '?' }, parametros.size)
                                filas(responder(sql, parametros.values.toList()))
                            }
                            else -> null
                        }
                    }
                }
                else -> null
            }
        }
    })

    private fun filas(filas: List<Map<out Any, Any?>>): ResultSet {
        var i = -1
        return proxy { op, args ->
            when (op) {
                "next" -> ++i < filas.size
                "getLong" -> filas[i][args[0]] ?: 0L
                "getBoolean" -> filas[i][args[0]] ?: false
                "getString", "getObject", "getBigDecimal" -> filas[i][args[0]]
                else -> null
            }
        }
    }

    private inline fun <reified T> proxy(crossinline invocar: (String, Array<out Any?>) -> Any?): T =
        T::class.java.cast(Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, metodo, args ->
            invocar(metodo.name, args ?: emptyArray())
        })
}
