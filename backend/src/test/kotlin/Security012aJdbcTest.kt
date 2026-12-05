package com.ecosuma

import com.ecosuma.database.JdbcPool
import com.ecosuma.database.SecurityJdbc
import com.ecosuma.models.Role
import com.ecosuma.routes.centroAcopioRoutes
import com.ecosuma.routes.materialRoutes
import com.ecosuma.routes.miCentroRoutes
import com.ecosuma.routes.operacionesWebRoutes
import com.ecosuma.routes.registroReciclajeRoutes
import com.ecosuma.security.BusquedaCiudadanosRateLimit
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
import java.math.BigDecimal
import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.SQLException
import java.time.OffsetDateTime
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class Security012aJdbcTest {
    @Test
    fun busquedaLimitaPorActorYEnviaCriteriosLiteralesYCursor() = testApplication {
        var ahora = 0L
        val llamadas = mutableListOf<List<Any?>>()
        configurar(BusquedaCiudadanosRateLimit(2) { ahora }) { funcion, argumentos ->
            assertEquals("buscar_ciudadanos_acopio", funcion)
            llamadas.add(argumentos)
            listOf(mapOf("id_usuario" to 41L, "nombre" to "Ana", "apellido" to "López"))
        }
        val ruta = "/api/web/acopio/ciudadanos"
        val ana = token(8)
        assertEquals(HttpStatusCode.Unauthorized, client.get("$ruta?id=41").status)
        assertEquals(HttpStatusCode.Forbidden, client.get("$ruta?id=41") {
            bearerAuth(token(8, Role.ADMINISTRADOR))
        }.status)

        val texto = client.get("$ruta?nombre=Ana%25_%5C&despuesDeId=40&limite=2") { bearerAuth(ana) }
        assertEquals(HttpStatusCode.OK, texto.status)
        assertEquals(setOf("id", "nombre", "apellido"), Json.parseToJsonElement(texto.bodyAsText()).jsonArray.single().jsonObject.keys)
        assertEquals(HttpStatusCode.OK, client.get("$ruta?id=41") { bearerAuth(ana) }.status)
        val bloqueada = client.get("$ruta?id=42") { bearerAuth(token(8, version = 16)) }
        assertEquals(HttpStatusCode.TooManyRequests, bloqueada.status)
        assertEquals("60", bloqueada.headers[HttpHeaders.RetryAfter])
        assertEquals(HttpStatusCode.OK, client.get("$ruta?id=41") { bearerAuth(token(9)) }.status)
        ahora += TimeUnit.MINUTES.toNanos(1)
        assertEquals(HttpStatusCode.OK, client.get("$ruta?id=41") { bearerAuth(ana) }.status)
        assertEquals(listOf<List<Any?>>(
            listOf<Any?>(8L, 15L, null, "Ana%_\\", 40L, 2),
            listOf<Any?>(8L, 15L, 41L, null, null, 50),
            listOf<Any?>(9L, 15L, 41L, null, null, 50),
            listOf<Any?>(8L, 15L, 41L, null, null, 50)
        ), llamadas)
    }

    @Test
    fun busquedaRechazaFiltrosInvalidosYRespetaPermisosSql() = testApplication {
        configurar { funcion, argumentos ->
            assertEquals("buscar_ciudadanos_acopio", funcion)
            assertEquals(listOf<Any?>(8L, 15L, 41L, null, null, 50), argumentos)
            throw SQLException("centro inactivo", "42501")
        }
        val ruta = "/api/web/acopio/ciudadanos"
        for (consulta in listOf("id=1&nombre=Ana", "nombre=an", "id=1&limite=101", "id=1&despuesDeId=0")) {
            assertEquals(HttpStatusCode.BadRequest, client.get("$ruta?$consulta") { bearerAuth(token(8)) }.status)
        }
        val prohibida = client.get("$ruta?id=41") { bearerAuth(token(8)) }
        assertEquals(HttpStatusCode.Forbidden, prohibida.status)
        assertFalse(prohibida.bodyAsText().contains("centro inactivo"))
    }

    @Test
    fun registrarConfirmarYRechazarDeleganUnaSolaMutacionPorSolicitud() = testApplication {
        val llamadas = mutableListOf<String>()
        configurar { funcion, argumentos ->
            llamadas.add(funcion)
            when (funcion) {
                "registrar_entrega_acopio" -> {
                    assertEquals(listOf(8L, 15L, 41L, 5L, BigDecimal("2.750")), argumentos)
                    listOf(entrega("PENDIENTE"))
                }
                "resolver_entrega_acopio" -> {
                    val (actor, version, entregaId, validar, motivo) = argumentos
                    assertEquals(8L, actor)
                    assertEquals(15L, version)
                    when (entregaId) {
                        21L -> {
                            assertEquals(true, validar)
                            assertEquals(null, motivo)
                            listOf(entrega("VALIDADO", unidad = "kg"))
                        }
                        22L -> {
                            assertEquals(false, validar)
                            assertEquals("Material contaminado", motivo)
                            listOf(entrega("RECHAZADO", motivo = motivo as String))
                        }
                        23L -> throw SQLException("otro centro", "42501")
                        else -> throw SQLException("resuelta", "55000")
                    }
                }
                else -> error("Llamada inesperada: $funcion")
            }
        }
        val ruta = "/api/web/acopio/entregas"
        val jwt = token(8)
        assertEquals(HttpStatusCode.Created, client.post(ruta) {
            bearerAuth(jwt)
            contentType(ContentType.Application.Json)
            setBody("""{"idCiudadano":41,"idMaterial":5,"cantidad":2.750}""")
        }.status)
        val confirmada = client.put("$ruta/21/confirmar") { bearerAuth(jwt) }
        assertEquals(HttpStatusCode.OK, confirmada.status)
        val actual = Json.parseToJsonElement(confirmada.bodyAsText()).jsonObject
        assertEquals("2.75", actual.getValue("puntosObtenidos").toString())
        assertEquals("\"kg\"", actual.getValue("unidadMedidaRegistro").toString())
        val rechazada = client.put("$ruta/22/rechazar") {
            bearerAuth(jwt)
            contentType(ContentType.Application.Json)
            setBody("""{"motivo":"  Material contaminado  "}""")
        }
        assertEquals(HttpStatusCode.OK, rechazada.status)
        val rechazo = Json.parseToJsonElement(rechazada.bodyAsText()).jsonObject
        assertEquals("\"Material contaminado\"", rechazo.getValue("motivoRechazo").toString())
        assertEquals("null", rechazo.getValue("unidadMedidaRegistro").toString())
        assertEquals(HttpStatusCode.Forbidden, client.put("$ruta/23/confirmar") { bearerAuth(jwt) }.status)
        assertEquals(HttpStatusCode.Conflict, client.put("$ruta/24/confirmar") { bearerAuth(jwt) }.status)
        assertEquals(listOf("registrar_entrega_acopio") + List(4) { "resolver_entrega_acopio" }, llamadas)
    }

    @Test
    fun paginacionYAlcanceDeEntregasYSaldoSeDeleganAPostgres() = testApplication {
        configurar { funcion, argumentos ->
            if (funcion == "consultar_saldo_propio") {
                assertEquals(listOf(41L, 15L), argumentos)
                listOf(mapOf("disponibles" to BigDecimal("7.50"), "acumulados" to BigDecimal.TEN,
                    "canjeados_netos" to BigDecimal("2.50"), "devueltos" to BigDecimal.ZERO))
            } else {
                when (argumentos.first()) {
                    8L -> {
                        assertEquals("listar_entregas", funcion)
                        assertEquals(listOf<Any?>(8L, 15L, null, 41L, null, "VALIDADO", null, null, 30L, 2), argumentos)
                        listOf(entrega("VALIDADO"))
                    }
                    9L -> {
                        assertEquals("listar_entregas", funcion)
                        assertEquals(listOf<Any?>(9L, 15L, null, null, 4L, null, null, null, null, 100), argumentos)
                        listOf(entrega("VALIDADO"))
                    }
                    else -> {
                        assertEquals("historial_reciclaje_propio", funcion)
                        if (argumentos[2] == null) {
                            assertEquals(listOf<Any?>(41L, 15L, null, null, 31L, 1), argumentos)
                            listOf(entrega("VALIDADO"))
                        } else {
                            assertEquals(listOf<Any?>(41L, 15L, 56L, null, null, 1), argumentos)
                            emptyList()
                        }
                    }
                }
            }
        }
        val acopio = "/api/web/acopio/entregas"
        val movil = token(41, Role.CIUDADANO)
        assertEquals(HttpStatusCode.BadRequest, client.get("$acopio?idCentro=4") { bearerAuth(token(8)) }.status)
        val restringida = client.get("$acopio?idCiudadano=41&estado=VALIDADO&antesDeId=30&limite=2") {
            bearerAuth(token(8))
        }
        assertEquals(HttpStatusCode.OK, restringida.status)
        assertFalse("Histórica" in restringida.bodyAsText())
        val administracion = client.get("/api/web/admin/entregas?idCentro=4") {
            bearerAuth(token(9, Role.ADMINISTRADOR))
        }
        assertEquals(HttpStatusCode.OK, administracion.status)
        assertTrue("Histórica" in administracion.bodyAsText())

        assertEquals(HttpStatusCode.Forbidden, client.get("/api/reciclaje/usuario/42") { bearerAuth(movil) }.status)
        val historial = client.get("/api/reciclaje/usuario/41?antesDeId=31&limite=1") { bearerAuth(movil) }
        assertEquals(HttpStatusCode.OK, historial.status)
        val primera = Json.parseToJsonElement(historial.bodyAsText()).jsonArray.single().jsonObject
        assertEquals("null", primera.getValue("unidadMedida").toString())
        assertEquals(HttpStatusCode.NotFound, client.get("/api/reciclaje/56") { bearerAuth(movil) }.status)
        val saldo = client.get("/api/reciclaje/usuario/41/puntos") { bearerAuth(movil) }
        assertEquals(HttpStatusCode.OK, saldo.status)
        val disponibles = Json.parseToJsonElement(saldo.bodyAsText()).jsonObject.getValue("puntosDisponibles")
        assertFalse(disponibles.jsonPrimitive.isString)
        assertEquals(0, BigDecimal("7.50").compareTo(disponibles.jsonPrimitive.content.toBigDecimal()))
    }

    @Test
    fun catalogosYGestionRespetanElAmbitoYLosEstadosDeVinculacion() = testApplication {
        val material = mapOf<Any, Any?>("id_material" to 5L, "nombre" to "Cartón", "unidad_medida" to "kg",
            "puntos_por_unidad" to BigDecimal("1.25"), "activo" to true)
        configurar { funcion, argumentos ->
            when (funcion) {
                "listar_materiales_centro" -> {
                    assertEquals(listOf(4L), argumentos)
                    listOf(material)
                }
                "listar_centros_activos" -> {
                    assertEquals(listOf(null, 5L), argumentos)
                    listOf(mapOf("id_centro" to 4L, "nombre" to "Centro", "direccion" to "Calle", "activo" to true))
                }
                "listar_materiales_mi_centro" -> {
                    assertEquals(listOf(8L, 15L), argumentos)
                    listOf(material + mapOf("vinculo_activo" to false, "material_activo" to true))
                }
                "gestionar_material_mi_centro" -> {
                    assertEquals(listOf(8L, 15L, 5L), argumentos.take(3))
                    val crear = argumentos.last() as Boolean
                    assertEquals(crear, argumentos[3])
                    listOf(mapOf(1 to !crear))
                }
                "guardar_material" -> {
                    assertEquals(listOf(9L, 15L, null, "Cartón", null, "kg", BigDecimal("1.25"), true), argumentos)
                    listOf(material)
                }
                else -> error("Llamada inesperada: $funcion")
            }
        }
        assertEquals(HttpStatusCode.OK, client.get("/api/centros-acopio/4/materiales").status)
        assertEquals(HttpStatusCode.OK, client.get("/api/materiales/5/centros-acopio").status)
        val ruta = "/api/web/acopio/mi-centro/materiales"
        val aceptados = client.get(ruta) { bearerAuth(token(8)) }
        assertEquals(HttpStatusCode.OK, aceptados.status)
        assertEquals("false", Json.parseToJsonElement(aceptados.bodyAsText()).jsonArray.single().jsonObject
            .getValue("activo").toString())
        assertEquals(HttpStatusCode.Conflict, client.post(ruta) {
            bearerAuth(token(8))
            contentType(ContentType.Application.Json)
            setBody("""{"idMaterial":5}""")
        }.status)
        assertEquals(HttpStatusCode.NoContent, client.put("$ruta/5") {
            bearerAuth(token(8))
            contentType(ContentType.Application.Json)
            setBody("""{"activo":false}""")
        }.status)
        assertEquals(HttpStatusCode.Created, client.post("/api/web/admin/materiales") {
            bearerAuth(token(9, Role.ADMINISTRADOR))
            contentType(ContentType.Application.Json)
            setBody("""{"nombre":"Cartón","unidadMedida":"kg","puntosPorUnidad":1.25}""")
        }.status)
    }

    private fun ApplicationTestBuilder.configurar(
        limite: BusquedaCiudadanosRateLimit = BusquedaCiudadanosRateLimit(30),
        responder: (String, List<Any?>) -> List<Map<Any, Any?>>
    ) {
        environment { config = MapApplicationConfig() }
        val jdbc = SecurityJdbc { pool ->
            assertEquals(JdbcPool.API, pool)
            proxy<Connection> { metodo, args ->
                when (metodo) {
                    "prepareStatement" -> sentencia(args.single() as String, responder)
                    "close" -> null
                    else -> error("Operación JDBC inesperada: $metodo")
                }
            }
        }
        application {
            configureSerialization()
            configureStatusPages()
            instalarAutenticacion { _, _, _ -> true }
            routing {
                centroAcopioRoutes(jdbc)
                materialRoutes(jdbc)
                operacionesWebRoutes(jdbc, limite)
                miCentroRoutes(jdbc)
                registroReciclajeRoutes(jdbc)
            }
        }
    }

    private fun sentencia(sql: String, responder: (String, List<Any?>) -> List<Map<Any, Any?>>): PreparedStatement {
        val llamada = Regex("""SELECT (?:\* FROM )?ecosuma_(operacion|estadisticas)\.([a-z_]+)\([?,:\w\s]+\)""")
            .matchEntire(sql)
        val (esquema, funcion) = checkNotNull(llamada) { "SQL fuera de la fachada: $sql" }.destructured
        assertEquals(if (funcion == "historial_reciclaje_propio") "estadisticas" else "operacion", esquema)
        val argumentos = sortedMapOf<Int, Any?>()
        return proxy { metodo, args ->
            when (metodo) {
                "setObject" -> { argumentos[args[0] as Int] = args[1]; null }
                "executeQuery" -> {
                    assertEquals(sql.count { it == '?' }, argumentos.size)
                    filas(responder(funcion, argumentos.values.toList()))
                }
                "close" -> null
                else -> error("Método de sentencia inesperado: $metodo")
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
                else -> error("Método de resultado inesperado: $metodo")
            }
        }
    }

    private fun entrega(estado: String, motivo: String? = null, unidad: String? = null): Map<Any, Any?> = mapOf(
        "id_registro" to 21L,
        "id_usuario" to 41L,
        "id_centro" to 4L,
        "id_material" to 5L,
        "cantidad" to BigDecimal("2.750"),
        "puntos_obtenidos" to if (estado == "VALIDADO") BigDecimal("2.75") else BigDecimal.ZERO,
        "fecha_registro" to OffsetDateTime.parse("2026-12-04T12:00:00Z"),
        "estado" to estado,
        "motivo_rechazo" to motivo,
        "unidad_medida_registro" to unidad,
        "colonia_registro" to "Histórica",
        "nombre_material" to "Cartón",
        "nombre_centro" to "Centro"
    )

    private fun token(id: Long, rol: Role = Role.ACOPIO, version: Long = 15) =
        JwtService.generateToken(id, rol, version)

    private inline fun <reified T> proxy(crossinline invocar: (String, Array<out Any?>) -> Any?): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, metodo, args ->
            invocar(metodo.name, args ?: emptyArray())
        } as T
}
