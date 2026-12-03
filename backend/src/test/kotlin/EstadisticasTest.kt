package com.ecosuma

import com.ecosuma.data.*
import com.ecosuma.models.Role
import com.ecosuma.routes.estadisticasRoutes
import com.ecosuma.security.JwtService
import io.ktor.client.request.*
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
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
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import kotlin.test.*

class EstadisticasTest {
    private val inicio = OffsetDateTime.parse("2026-07-01T00:00:00-06:00")
    private val fin = inicio.plusMonths(6)
    private val pasos = mutableListOf<String>()
    private var conexiones = 0

    @Test
    fun rolesYFiltrosRestringenAlcance() = testApplication {
        configurar(EstadisticasRepository {
            jdbc { sql, args ->
                if ("reportar_reciclaje" in sql && args[0] == 3L && args[5] == 99L) {
                    throw SQLException("Centro ajeno", "42501")
                }
                error(sql)
            }
        })
        suspend fun consultar(base: String, ruta: String, rol: Role?) = client.get("$base/$ruta") {
            rol?.let { bearerAuth(token(it)) }
        }
        val movil = "/api/estadisticas"
        val acopio = "/api/web/acopio/estadisticas"
        assertEquals(HttpStatusCode.Unauthorized, consultar(movil, "reciclaje", null).status)
        assertEquals(HttpStatusCode.Unauthorized, consultar(movil, "reciclaje", Role.ADMINISTRADOR).status)
        assertEquals(HttpStatusCode.Forbidden, consultar(acopio, "reciclaje", Role.ADMINISTRADOR).status)
        assertEquals(HttpStatusCode.Forbidden, consultar(movil, "donaciones?idCiudadano=40", Role.CIUDADANO).status)
        assertEquals(HttpStatusCode.Forbidden, consultar(movil, "reciclaje?dimension=COLONIA", Role.CIUDADANO).status)
        assertEquals(HttpStatusCode.Forbidden, consultar(acopio, "series?dominio=ECOPUNTOS", Role.ACOPIO).status)
        assertEquals(HttpStatusCode.Forbidden, consultar(acopio, "reciclaje?idCentro=99", Role.ACOPIO).status)
        assertEquals(HttpStatusCode.BadRequest, consultar(movil, "series?dominio=CANJES&eje=RECEPCION", Role.CIUDADANO).status)
        assertEquals(HttpStatusCode.BadRequest, consultar(movil, "donaciones?fechaInicio=2026-01-01", Role.CIUDADANO).status)
        assertEquals(HttpStatusCode.BadRequest, consultar(movil, "donaciones?fechaInicio=2026-02-01&fechaFin=2026-01-01", Role.CIUDADANO).status)
        assertEquals(HttpStatusCode.BadRequest, consultar(movil, "reciclaje/unidad-desconocida?limite=201", Role.CIUDADANO).status)
    }

    @Test
    fun mapeaHistoricoNullableYUnidadesSeparadas() = testApplication {
        val cantidad = BigDecimal("12345678901234567890.1200")
        configurar(EstadisticasRepository {
            jdbc { sql, args ->
                when {
                    "reportar_reciclaje" in sql -> {
                        assertEquals(listOf(2L, null, null, "REGISTRO", "COLONIA_MATERIAL", null, null, "TODAS", null, null), args)
                        listOf(mapOf("dimension" to "COLONIA_MATERIAL", "id_material" to 4L,
                            "material" to "Papel", "colonia_sin_dato" to true, "kg" to BigDecimal.ZERO,
                            "piezas" to BigDecimal.ZERO, "etiqueta_colonia" to "Sin colonia registrada"))
                    }
                    "listar_reciclaje_unidad_desconocida" in sql -> {
                        assertEquals(90L, args[9])
                        assertEquals(50, args[10])
                        listOf(mapOf("id_registro" to 89L, "id_material" to 4L, "estado" to "VALIDADO",
                            "fecha_registro" to inicio, "cantidad" to cantidad))
                    }
                    "reportar_donaciones" in sql -> listOf(mapOf(
                        "dimension" to "TOTAL", "kg_recibidos" to BigDecimal("1.20"),
                        "piezas_recibidas" to BigDecimal("2"), "pares_recibidos" to BigDecimal("3"),
                        "kg_declarados" to BigDecimal("4"), "piezas_declaradas" to BigDecimal.ZERO,
                        "pares_declarados" to BigDecimal.ZERO))
                    else -> error(sql)
                }
            }
        })
        suspend fun leer(ruta: String) = client.get("/api/web/admin/estadisticas/$ruta") {
            bearerAuth(token(Role.ADMINISTRADOR))
        }.also { assertEquals(HttpStatusCode.OK, it.status) }.bodyAsText()
        val agrupado = leer("reciclaje?dimension=COLONIA_MATERIAL")
        assertContains(agrupado, """"unidadCatalogo": null""")
        assertContains(agrupado, """"coloniaSinDato": true""")
        val detalle = leer("reciclaje/unidad-desconocida?antesId=90&limite=50")
        assertContains(detalle, cantidad.toPlainString())
        assertContains(detalle, """"fechaResolucion": null""")
        val donacion = leer("donaciones")
        assertContains(donacion, "kgRecibidos")
        assertContains(donacion, "piezasRecibidas")
        assertContains(donacion, "paresRecibidos")
        assertFalse(donacion.contains("puntos", ignoreCase = true))
    }

    @Test
    fun dashboardUsaUnaTransaccionSoloLecturaConSaldoActualYMesesVacios() = testApplication {
        configurar(EstadisticasRepository {
            jdbc { sql, args ->
                when {
                    "limites_ultimos_seis_meses" in sql -> listOf(mapOf("desde" to inicio, "hasta" to fin))
                    "serie_estadistica" in sql -> {
                        assertEquals(inicio, args[2])
                        assertEquals(fin, args[3])
                        assertEquals("MES", args[4])
                        if (args[1] == "RECICLAJE") (0L..5L).map { mes ->
                            mapOf("periodo_inicio" to inicio.plusMonths(mes), "periodo_fin" to inicio.plusMonths(mes + 1),
                                "indicador" to "UNIDAD_DESCONOCIDA", "unidad" to "ENTREGA", "valor" to BigDecimal.ZERO)
                        } else emptyList()
                    }
                    "resumen_ecopuntos" in sql -> listOf(
                        puntos("ACTUAL", BigDecimal("500.12"), null), puntos("PERIODO", null, BigDecimal("-12.05"))
                    )
                    "reportar_reciclaje" in sql || "reportar_donaciones" in sql || "reportar_canjes" in sql -> emptyList()
                    else -> error(sql)
                }
            }
        })
        val respuesta = client.get("/api/estadisticas/dashboard") { bearerAuth(token(Role.CIUDADANO)) }
        assertEquals(HttpStatusCode.OK, respuesta.status)
        val json = Json.parseToJsonElement(respuesta.bodyAsText()).jsonObject
        val puntos = json.getValue("ecoPuntos").jsonArray
        assertEquals("500.12", puntos[0].jsonObject.getValue("disponibles").jsonPrimitive.content)
        assertEquals(JsonNull, puntos[1].jsonObject.getValue("disponibles"))
        assertEquals("-12.05", puntos[1].jsonObject.getValue("variacion").jsonPrimitive.content)
        assertEquals(6, json.getValue("series").jsonObject.getValue("RECICLAJE").jsonArray.size)
        assertEquals(1, conexiones)
        assertEquals(listOf("repeatable", "readonly", "begin", "commit"), pasos)
    }

    @Test
    fun dashboardAnteriorConservaContratoYUsaUnidadHistorica() = runBlocking {
        val repo = DashboardRepository {
            jdbc { sql, _ ->
                assertContains(sql, "unidad_medida_registro")
                assertFalse("m.unidad_medida" in sql)
                when {
                    "consultar_saldo" in sql -> listOf(mapOf("disponibles" to BigDecimal.TEN,
                        "acumulados" to BigDecimal.TEN, "canjeados_netos" to BigDecimal.ZERO,
                        "devueltos" to BigDecimal.ZERO, "kg_reciclados" to BigDecimal("1.25")))
                    "generate_series" in sql -> emptyList()
                    else -> listOf(mapOf("id_material" to 5L, "nombre" to "PET",
                        "unidad_medida_registro" to "pieza", "cantidad" to BigDecimal("2")),
                        mapOf("id_material" to 5L, "nombre" to "PET"))
                }
            }
        }
        val resultado = repo.obtenerDashboard(1)
        assertEquals("1.25", resultado.indicadores.kgReciclados.content)
        assertEquals("pieza", resultado.materialesReciclados[0].unidadMedida)
        assertNull(resultado.materialesReciclados[1].unidadMedida)
        assertNull(resultado.materialesReciclados[1].cantidad)
        assertEquals(listOf("repeatable", "readonly", "begin", "commit"), pasos)
    }

    private fun puntos(ambito: String, disponibles: BigDecimal?, variacion: BigDecimal?) = mapOf(
        "ambito" to ambito, "disponibles" to disponibles, "variacion" to variacion, "acumulados" to BigDecimal.TEN,
        "utilizados_brutos" to BigDecimal.TEN, "utilizados_netos" to BigDecimal.ONE, "devueltos" to BigDecimal("9")
    )

    private fun token(rol: Role): String = JwtService.generateToken(
        when (rol) { Role.CIUDADANO -> 1L; Role.ADMINISTRADOR -> 2L; Role.ACOPIO -> 3L }, rol, 1
    )

    private fun ApplicationTestBuilder.configurar(repo: EstadisticasRepository) {
        application {
            configureSerialization()
            configureStatusPages()
            configureSecurity { id ->
                val rol = when (id) { 1L -> Role.CIUDADANO; 2L -> Role.ADMINISTRADOR; else -> Role.ACOPIO }
                PostgresUser(id, "Prueba", "Local", "test@example.invalid", "", rol, null, inicio, true, 1)
            }
            routing { estadisticasRoutes(repo) }
        }
    }

    private fun jdbc(responder: (String, List<Any?>) -> List<Map<out Any, Any?>>): Connection {
        conexiones++
        return proxy { metodo, args ->
            when (metodo) {
                "setTransactionIsolation" -> { assertEquals(Connection.TRANSACTION_REPEATABLE_READ, args[0]); pasos.add("repeatable"); null }
                "setReadOnly" -> { assertEquals(true, args[0]); pasos.add("readonly"); null }
                "setAutoCommit" -> { assertEquals(false, args[0]); pasos.add("begin"); null }
                "commit", "rollback" -> { pasos.add(metodo); null }
                "prepareStatement" -> {
                    val sql = args[0] as String
                    assertTrue(sql.trimStart().startsWith("SELECT") || sql.trimStart().startsWith("WITH"))
                    assertFalse("FOR SHARE" in sql)
                    val params = sortedMapOf<Int, Any?>()
                    proxy<PreparedStatement> { op, p ->
                        when (op) {
                            "setObject", "setLong", "setInt" -> { params[p[0] as Int] = p[1]; null }
                            "executeQuery" -> filas(if ("version_token FROM public.usuarios" in sql)
                                listOf(mapOf(1 to 1L)) else responder(sql, params.values.toList()))
                            else -> null
                        }
                    }
                }
                else -> null
            }
        }
    }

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
