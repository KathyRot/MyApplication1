package com.ecosuma

import com.ecosuma.data.*
import com.ecosuma.database.JdbcPool
import com.ecosuma.database.SecurityJdbc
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
import java.time.LocalDate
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
        configurar(repositorio { sql, args ->
                if ("reportar_reciclaje" in sql && args.take(2) == listOf(42L, 3L) && args[6] == 99L) {
                    throw SQLException("Centro ajeno", "42501")
                }
                error(sql)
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
        configurar(repositorio { sql, args ->
                when {
                    "reportar_reciclaje" in sql -> {
                        assertEquals(listOf(42L, 2L, null, null, "REGISTRO", "COLONIA_MATERIAL", null, null, "TODAS", null, null), args)
                        listOf(mapOf("dimension" to "COLONIA_MATERIAL", "id_material" to 4L,
                            "material" to "Papel", "colonia_sin_dato" to true, "kg" to BigDecimal.ZERO,
                            "piezas" to BigDecimal.ZERO, "etiqueta_colonia" to "Sin colonia registrada",
                            "id_usuario" to 195L, "nombre" to "Identidad privada", "correo" to "privado@example.invalid"))
                    }
                    "listar_reciclaje_unidad_desconocida" in sql -> {
                        assertEquals(listOf(42L, 2L), args.take(2))
                        assertEquals(90L, args[10])
                        assertEquals(50, args[11])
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
        })
        suspend fun leer(ruta: String) = client.get("/api/web/admin/estadisticas/$ruta") {
            bearerAuth(token(Role.ADMINISTRADOR))
        }.also { assertEquals(HttpStatusCode.OK, it.status) }.bodyAsText()
        val agrupado = leer("reciclaje?dimension=COLONIA_MATERIAL")
        assertContains(agrupado, """"unidadCatalogo": null""")
        assertContains(agrupado, """"coloniaSinDato": true""")
        assertFalse(agrupado.contains("Identidad privada") || agrupado.contains("privado@example.invalid") ||
            agrupado.contains("idUsuario") || agrupado.contains("195"))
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
        configurar(repositorio { sql, args ->
                when {
                    "limites_ultimos_seis_meses" in sql -> listOf(mapOf("desde" to inicio, "hasta" to fin))
                    "serie_estadistica" in sql -> {
                        assertEquals(listOf(42L, 1L), args.take(2))
                        assertEquals(inicio, args[3])
                        assertEquals(fin, args[4])
                        assertEquals("MES", args[5])
                        if (args[2] == "RECICLAJE") (0L..5L).map { mes ->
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
        val cursores = mutableListOf<Any?>()
        val repo = DashboardRepository(repositorio { sql, args ->
            when {
                "limites_ultimos_seis_meses" in sql -> listOf(mapOf("desde" to inicio, "hasta" to fin))
                "periodos_estadisticos_011" in sql -> {
                    assertEquals(listOf(inicio, fin), args)
                    assertContains(sql, "'America/Mexico_City'")
                    (7..12).map { mapOf("mes" to "2026-${it.toString().padStart(2, '0')}") }
                }
                "resumen_ecopuntos" in sql -> listOf(puntos("ACTUAL", BigDecimal.TEN, null))
                "reportar_canjes" in sql -> {
                    assertEquals(listOf(42L, 1L, null, null, "SOLICITUD", null, "CONFIRMADO", false), args)
                    listOf(mapOf("confirmados" to 2L, "confirmados_sin_fecha" to 1L))
                }
                "reportar_reciclaje" in sql -> {
                    assertEquals(listOf(42L, 1L, null, null, "REGISTRO", args[5], null, null, "TODAS", null, "VALIDADO"), args)
                    val total = mapOf("dimension" to "TOTAL", "kg" to BigDecimal("1.25"),
                        "piezas" to BigDecimal("2"), "validadas" to 101L)
                    if (args[5] == "TOTAL") listOf(total) else listOf(
                        total + mapOf("dimension" to "MATERIAL", "id_material" to 5L, "material" to "PET",
                            "unidad_catalogo" to "pieza", "validadas" to 1L),
                        total + mapOf("dimension" to "MATERIAL", "id_material" to 5L, "material" to "PET",
                            "unidad_catalogo" to null, "validadas" to 99L),
                        total + mapOf("dimension" to "MATERIAL", "id_material" to 7L, "material" to "Cartón",
                            "unidad_catalogo" to "kg", "validadas" to 1L)
                    )
                }
                "historial_reciclaje_propio" in sql -> {
                    assertContains(sql, "unidad_medida_registro")
                    assertFalse("m.unidad_medida" in sql)
                    assertContains(sql, "fecha_registro AT TIME ZONE 'America/Mexico_City'")
                    assertEquals(listOf<Any?>(inicio, fin, 1L, 42L, args[4], 100), args)
                    cursores.add(args[4])
                    if (args[4] == null) (110L downTo 11L).map { id ->
                        when (id) {
                            110L -> actividad(id, "2026-07", "kg", "1.25", "2.50")
                            109L -> actividad(id, "2026-07", "pieza", "2", "3")
                            108L -> actividad(id, "2026-07", null, "100", "1")
                            else -> actividad(id, null, null, "47", "500")
                        }
                    } else listOf(actividad(10L, "2026-08", null, "200", "0.5"))
                }
                else -> error(sql)
            }
        })
        val resultado = repo.obtenerDashboard(ActorOperacion(1, 42))
        assertEquals(listOf<Any?>(null, 11L), cursores)
        assertEquals("1.25", resultado.indicadores.kgReciclados.content)
        assertEquals(101L, resultado.indicadores.entregasRealizadas)
        assertEquals(2L, resultado.indicadores.beneficiosCanjeados)
        assertEquals("2", resultado.materialesReciclados.single { it.unidadMedida == "pieza" }.cantidad?.content)
        val desconocida = resultado.materialesReciclados.single { it.unidadMedida == null }
        assertNull(desconocida.unidadMedida)
        assertNull(desconocida.cantidad)
        assertEquals(99L, desconocida.entregas)
        assertEquals(6, resultado.actividadMensual.size)
        val julio = resultado.actividadMensual.first()
        assertEquals("1.25", julio.kgReciclados.content)
        assertEquals(3L, julio.entregas)
        assertEquals("6.50", julio.puntos.content)
        assertEquals("0", resultado.actividadMensual[1].kgReciclados.content)
        assertEquals("0.5", resultado.actividadMensual[1].puntos.content)
        assertEquals("0", resultado.actividadMensual.last().puntos.content)
        assertEquals(1, conexiones)
        assertEquals(listOf("repeatable", "readonly", "begin", "commit"), pasos)
    }

    @Test
    fun dashboardsWebYFechasCivilesMantienenElAlcance() = testApplication {
        configurar(repositorio { sql, args ->
            if ("limites_reporte_011" in sql) {
                assertEquals(listOf(LocalDate.parse("2026-07-01"), LocalDate.parse("2026-07-01")), args)
                return@repositorio listOf(mapOf("desde" to inicio, "hasta" to inicio.plusDays(1)))
            }
            if ("limites_ultimos_seis_meses" in sql) return@repositorio listOf(mapOf("desde" to inicio, "hasta" to fin))
            assertEquals(42L, args[0])
            when {
                "resumen_catalogos" in sql -> {
                    assertEquals(2L, args[1])
                    listOf(mapOf("indicador" to "CENTROS_ACTIVOS", "valor" to 3L))
                }
                "listar_materiales_acopio" in sql -> {
                    assertEquals(listOf(42L, 3L, null), args)
                    listOf(mapOf("id_centro" to 5L, "centro_activo" to true, "id_material" to 4L,
                        "material" to "Papel", "unidad_catalogo" to "kg"))
                }
                "reportar_publicaciones" in sql -> {
                    if (args[2] == "TALLERES") assertEquals(2L, args[1])
                    listOf(mapOf("estado" to "PUBLICADA", "vigencia" to "VIGENTE", "total" to 1L))
                }
                "serie_estadistica" in sql -> {
                    if (args[1] == 3L) assertTrue(args[2] in listOf("RECICLAJE", "DONACIONES"))
                    emptyList()
                }
                "reportar_reciclaje" in sql -> {
                    if (args[1] == 3L) assertEquals("MATERIAL", args[5])
                    else if (args[5] == "COLONIA") {
                        assertEquals(listOf(42L, 2L, inicio, inicio.plusDays(1), "REGISTRO", "COLONIA",
                            null, null, "EXACTA", "Centro", null), args)
                    }
                    emptyList()
                }
                "reportar_donaciones" in sql -> emptyList()
                "resumen_ecopuntos" in sql || "reportar_canjes" in sql -> {
                    assertEquals(2L, args[1])
                    emptyList()
                }
                else -> error(sql)
            }
        })
        suspend fun consultar(path: String, rol: Role) = client.get("/api/web/$path") { bearerAuth(token(rol)) }
            .also { assertEquals(HttpStatusCode.OK, it.status) }.bodyAsText()
        val admin = consultar("admin/estadisticas/dashboard", Role.ADMINISTRADOR)
        assertContains(admin, "CENTROS_ACTIVOS")
        assertContains(admin, "talleres")
        val acopio = consultar("acopio/estadisticas/dashboard", Role.ACOPIO)
        assertContains(acopio, "Papel")
        assertFalse(acopio.contains("ecoPuntos") || acopio.contains("talleres"))
        consultar("admin/estadisticas/reciclaje?dimension=COLONIA&filtroColonia=EXACTA&colonia=Centro" +
            "&fechaInicio=2026-07-01&fechaFin=2026-07-01", Role.ADMINISTRADOR)
        assertEquals(3, conexiones)
        assertEquals(List(3) { listOf("repeatable", "readonly", "begin", "commit") }.flatten(), pasos)
    }

    @Test
    fun compatibilidadExigeLasTresCapacidadesSinLeerCatalogosDirectamente() = runBlocking {
        var detalle = false
        val repo = repositorio { sql, args ->
            assertEquals("SELECT * FROM ecosuma_estadisticas.compatibilidad()", sql)
            assertTrue(args.isEmpty())
            listOf(mapOf("unidad_historica" to true, "estadisticas" to true, "detalle_unidad_historica" to detalle))
        }
        assertFalse(repo.disponible())
        detalle = true
        assertTrue(repo.disponible())
    }

    private fun actividad(id: Long, mes: String?, unidad: String?, cantidad: String, puntos: String) = mapOf(
        "id_registro" to id, "mes" to mes, "unidad_medida_registro" to unidad, "cantidad" to BigDecimal(cantidad),
        "puntos_obtenidos" to BigDecimal(puntos)
    )

    private fun puntos(ambito: String, disponibles: BigDecimal?, variacion: BigDecimal?) = mapOf(
        "ambito" to ambito, "disponibles" to disponibles, "variacion" to variacion, "acumulados" to BigDecimal.TEN,
        "utilizados_brutos" to BigDecimal.TEN, "utilizados_netos" to BigDecimal.ONE, "devueltos" to BigDecimal("9")
    )

    private fun token(rol: Role): String = JwtService.generateToken(
        when (rol) { Role.CIUDADANO -> 1L; Role.ADMINISTRADOR -> 2L; Role.ACOPIO -> 3L }, rol, 42
    )

    private fun ApplicationTestBuilder.configurar(repo: EstadisticasRepository) {
        application {
            configureSerialization()
            configureStatusPages()
            configureSecurity { id ->
                val rol = when (id) { 1L -> Role.CIUDADANO; 2L -> Role.ADMINISTRADOR; else -> Role.ACOPIO }
                PostgresUser(id, "Prueba", "Local", "test@example.invalid", "", rol, null, inicio, true, 42)
            }
            routing { estadisticasRoutes(repo) }
        }
    }

    private fun repositorio(responder: (String, List<Any?>) -> List<Map<out Any, Any?>>)=
        EstadisticasRepository(SecurityJdbc { pool ->
            assertEquals(JdbcPool.API, pool)
            jdbc(responder)
        })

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
                    assertTrue(sql.trimStart().startsWith("SELECT"))
                    assertTrue("FROM ecosuma_estadisticas." in sql, sql)
                    assertFalse("public." in sql, sql)
                    assertFalse("FOR SHARE" in sql)
                    val params = sortedMapOf<Int, Any?>()
                    proxy<PreparedStatement> { op, p ->
                        when (op) {
                            "setObject", "setLong", "setInt" -> { params[p[0] as Int] = p[1]; null }
                            "executeQuery" -> {
                                assertEquals(sql.count { it == '?' }, params.size)
                                if ("compatibilidad()" !in sql) assertEquals(listOf("repeatable", "readonly", "begin"), pasos.takeLast(3))
                                filas(responder(sql, params.values.toList()))
                            }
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
