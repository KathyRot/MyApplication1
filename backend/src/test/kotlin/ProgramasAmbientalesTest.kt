package com.ecosuma

import com.ecosuma.data.ProgramasAmbientalesRepository
import com.ecosuma.data.RecordatoriosCampanasRepository
import com.ecosuma.database.JdbcPool
import com.ecosuma.database.SecurityJdbc
import com.ecosuma.data.procesarLoteCampanas
import com.ecosuma.data.PostgresUser
import com.ecosuma.models.Role
import com.ecosuma.routes.programasAmbientalesRoutes
import com.ecosuma.security.JwtService
import io.ktor.client.request.*
import io.ktor.client.statement.bodyAsText
import io.ktor.http.*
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
import kotlinx.coroutines.runBlocking
import kotlin.test.*

class ProgramasAmbientalesTest {
    private val inicio = OffsetDateTime.parse("2026-12-05T09:30:00-06:00")
    private val fin = inicio.plusDays(5)
    private val operaciones = mutableListOf<String>()

    @Test
    fun ciudadanosUsanProyeccionVisibleYCursores() = testApplication {
        configurar(repo { sql, args ->
            when {
                "listar_talleres_visibles" in sql -> {
                    assertEquals(listOf(41L, 1L, inicio, 8L, 10), args)
                    listOf(datosTaller() + ("vigencia" to "CANCELADO"))
                }
                "obtener_taller_visible" in sql -> throw SQLException("Taller no visible", "P0002")
                "listar_centros_campana" in sql -> {
                    assertEquals(listOf(41L, 1L, 20L), args)
                    listOf(mapOf("id_centro" to 5L, "nombre" to "Centro", "participacion_activa" to true,
                        "centro_activo" to true))
                }
                else -> error(sql)
            }
        })
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/talleres").status)
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/talleres") { bearerAuth(token(Role.ADMINISTRADOR)) }.status)
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/talleres") { bearerAuth(token(version = 2)) }.status)
        assertEquals(HttpStatusCode.BadRequest, client.get("/api/talleres?despuesDeId=8") { bearerAuth(token()) }.status)
        assertEquals(HttpStatusCode.BadRequest, client.get("/api/campanas?limite=101") { bearerAuth(token()) }.status)
        val lista = client.get("/api/talleres") {
            bearerAuth(token())
            parameter("despuesDeInicio", inicio.toString())
            parameter("despuesDeId", 8)
            parameter("limite", 10)
        }
        assertEquals(HttpStatusCode.OK, lista.status)
        val json = lista.bodyAsText()
        assertTrue(json.contains("CANCELADO"))
        assertTrue(json.contains(""""urlInscripcion": null"""))
        assertFalse(json.contains("revision"))
        assertEquals(HttpStatusCode.NotFound, client.get("/api/talleres/10") { bearerAuth(token()) }.status)
        val centros = client.get("/api/campanas/20/centros") { bearerAuth(token()) }
        assertEquals(HttpStatusCode.OK, centros.status)
        assertTrue(centros.bodyAsText().contains("participacionActiva"))
    }

    @Test
    fun altaValidaFechasYEnlacesYReutilizaClaveSinDifusion() = testApplication {
        val clave = UUID.randomUUID()
        var alta = true
        configurar(repo { sql, args ->
            if ("crear_taller" !in sql) error(sql)
            assertEquals(listOf(41L, 2L), args.take(2))
            assertEquals(clave, args.last())
            assertEquals(inicio, args[7])
            assertEquals(fin, args[8])
            assertEquals("https://forms.gle/Ab123", args[10])
            listOf(datosTaller() + mapOf("estado" to "BORRADOR", "fecha_publicacion" to null,
                "aplicado" to alta.also { alta = false }))
        })
        val ruta = "/api/web/admin/talleres"
        val datos = """{"claveIdempotencia":"$clave","datos":{"titulo":"Taller","descripcion":"Texto","modalidad":"VIRTUAL","fechaInicio":"$inicio","fechaFin":"$fin","imagenUrl":"https://example.org/imagen.png","urlInscripcion":"https://forms.gle/Ab123"}}"""
        suspend fun alta(cuerpo: String, rol: Role = Role.ADMINISTRADOR) = client.post(ruta) {
            bearerAuth(token(rol))
            contentType(ContentType.Application.Json)
            setBody(cuerpo)
        }
        assertEquals(HttpStatusCode.Forbidden, alta(datos, Role.ACOPIO).status)
        assertEquals(HttpStatusCode.Unauthorized, alta(datos, Role.CIUDADANO).status)
        assertEquals(HttpStatusCode.BadRequest, alta(datos.replace(fin.toString(), inicio.toString())).status)
        assertEquals(HttpStatusCode.BadRequest, alta(datos.replace("https://forms.gle", "https://forms.gle.example.org")).status)
        assertEquals(HttpStatusCode.BadRequest, alta(datos.replace("https://example.org", "http://example.org")).status)
        assertEquals(HttpStatusCode.Created, alta(datos).status)
        assertEquals(HttpStatusCode.OK, alta(datos).status)
        assertEquals(listOf("commit", "commit"), operaciones)
    }

    @Test
    fun publicacionYVinculoDeleganTransicionYReviertenSiFallaAudiencia() = testApplication {
        var aplicado = true
        var fallo = false
        var avisos = 0
        configurar(repo { sql, args ->
            when {
                "publicar_taller" in sql -> {
                    assertEquals(listOf(41L, 2L, 8L), args.take(3))
                    if (args[3] == 99L) throw SQLException("revisión", "P0802")
                    if (args[3] == 98L) throw SQLException("datos", "P0803")
                    if (fallo) throw SQLException("falló la difusión de la fachada", "40001")
                    if (aplicado) avisos += 2
                    listOf(datosTaller() + mapOf("aplicado" to aplicado, "url_inscripcion" to "https://forms.gle/Ab123"))
                }
                "vincular_anuncio_taller" in sql -> {
                    if (args[4] == 31L) throw SQLException("anuncio", "P0804")
                    assertEquals(listOf(41L, 2L, 8L, 2L, 30L), args)
                    listOf(datosTaller() + mapOf("aplicado" to true, "id_anuncio" to 30L))
                }
                "cancelar_taller" in sql -> {
                    assertEquals(listOf(41L, 2L, 8L, 2L, "Clima", null), args)
                    listOf(datosTaller() + mapOf("aplicado" to true, "estado" to "CANCELADO",
                        "motivo_cancelacion" to "Clima", "fecha_cancelacion" to inicio))
                }
                else -> error(sql)
            }
        })
        val ruta = "/api/web/admin/talleres/8"
        suspend fun put(sufijo: String, cuerpo: String) = client.put("$ruta/$sufijo") {
            bearerAuth(token(Role.ADMINISTRADOR))
            contentType(ContentType.Application.Json)
            setBody(cuerpo)
        }
        assertEquals(HttpStatusCode.Conflict, put("publicar", """{"revisionEsperada":99}""").status)
        assertEquals(HttpStatusCode.UnprocessableEntity, put("publicar", """{"revisionEsperada":98}""").status)
        fallo = true
        val antesDelFallo = operaciones.size
        assertEquals(HttpStatusCode.ServiceUnavailable, put("publicar", """{"revisionEsperada":1}""").status)
        assertEquals(List(3) { "rollback" }, operaciones.drop(antesDelFallo))
        fallo = false
        val publicada = put("publicar", """{"revisionEsperada":1}""")
        assertEquals(HttpStatusCode.OK, publicada.status)
        assertTrue(publicada.bodyAsText().contains("EN_CURSO"))
        assertTrue(publicada.bodyAsText().contains("https://forms.gle/Ab123"))
        assertEquals("commit", operaciones.last())
        aplicado = false
        assertEquals(HttpStatusCode.OK, put("publicar", """{"revisionEsperada":1}""").status)
        assertEquals(2, avisos)
        assertEquals(HttpStatusCode.OK, put("anuncio", """{"revisionEsperada":2,"idAnuncio":30}""").status)
        assertEquals(HttpStatusCode.Conflict, put("anuncio", """{"revisionEsperada":2,"idAnuncio":31}""").status)
        val cancelado = put("cancelar", """{"revisionEsperada":2,"motivo":"Clima"}""")
        assertEquals(HttpStatusCode.OK, cancelado.status)
        assertTrue(cancelado.bodyAsText().contains("CANCELADO"))
    }

    @Test
    fun centroPublicadoUsaRevisionYEventoDeSql() = testApplication {
        configurar(repo { sql, args ->
            when {
                "asignar_centro_a_campana" in sql -> {
                    assertEquals(listOf(41L, 2L, 20L, 2L, 5L), args)
                    listOf(datosCampana() + mapOf("centro" to 5L, "centro_asignado" to true,
                        "fecha_asignacion" to inicio, "actor_centro" to 2L, "aplicado" to true,
                        "tipo_notificacion" to "CAMPANA_MODIFICADA_CANCELADA",
                        "clave_evento" to "CAMPANA_MODIFICADA_CANCELADA:20:3", "fecha_evento" to inicio))
                }
                "desactivar_centro_de_campana" in sql -> throw SQLException("último centro", "P0906")
                else -> error(sql)
            }
        })
        suspend fun cambiar(accion: String) = client.put("/api/web/admin/campanas/20/centros/5/$accion") {
            bearerAuth(token(Role.ADMINISTRADOR))
            contentType(ContentType.Application.Json)
            setBody("""{"revisionEsperada":2}""")
        }
        val asignada = cambiar("asignar")
        assertEquals(HttpStatusCode.OK, asignada.status)
        assertTrue(asignada.bodyAsText().contains("participacion"))
        assertEquals(HttpStatusCode.UnprocessableEntity, cambiar("desactivar").status)
        assertEquals("rollback", operaciones.last())
    }

    @Test
    fun gestionConservaEstadoPersistidoYAuditoriaDeCancelacion() = testApplication {
        configurar(repo { sql, args ->
            when {
                "listar_campanas_gestion" in sql -> {
                    assertEquals(listOf(41L, 2L, "PUBLICADA", fin, 21L, 20), args)
                    listOf(datosCampana() + ("ahora" to fin))
                }
                "listar_auditoria_campana" in sql -> {
                    assertEquals(listOf<Any>(41L, 2L, 20L, 5L, 20), args)
                    listOf(mapOf("revision" to 4L, "id_administrador_actor" to 2L,
                        "operacion" to "CANCELACION", "fecha_operacion" to inicio, "datos_anteriores" to "{}",
                        "datos_nuevos" to """{"estado":"CANCELADA"}"""))
                }
                "cancelar_campana" in sql -> {
                    assertEquals(listOf(41L, 2L, 20L, 3L, "Clima", fin), args)
                    listOf(datosCampana() + mapOf("aplicado" to true, "estado" to "CANCELADA",
                        "fecha_cancelacion" to inicio, "fecha_fin_aviso_cancelacion" to fin))
                }
                else -> error(sql)
            }
        })
        val base = "/api/web/admin/campanas"
        val lista = client.get(base) {
            bearerAuth(token(Role.ADMINISTRADOR))
            parameter("estado", "PUBLICADA")
            parameter("antesDeActualizacion", fin.toString())
            parameter("antesDeId", 21)
        }
        assertEquals(HttpStatusCode.OK, lista.status)
        assertTrue(lista.bodyAsText().contains("FINALIZADA"))
        assertTrue(lista.bodyAsText().contains("PUBLICADA"))
        val auditoria = client.get("$base/20/auditoria?antesDeRevision=5") { bearerAuth(token(Role.ADMINISTRADOR)) }
        assertEquals(HttpStatusCode.OK, auditoria.status)
        assertTrue(auditoria.bodyAsText().contains("CANCELACION"))
        val cancelacion = client.put("$base/20/cancelar") {
            bearerAuth(token(Role.ADMINISTRADOR))
            contentType(ContentType.Application.Json)
            setBody("""{"revisionEsperada":3,"motivo":"Clima","fechaFinAvisoCancelacion":"$fin"}""")
        }
        assertEquals(HttpStatusCode.OK, cancelacion.status)
        assertTrue(cancelacion.bodyAsText().contains("CANCELADA"))
    }

    @Test
    fun consultasDeCampanaDeleganAmbitoTerritorialYFecha() = testApplication {
        configurar(repo { sql, args ->
            when {
                "listar_campanas_por_centro" in sql -> {
                    assertEquals(listOf<Any?>(3L, 41L, 5L, inicio, 20L, 3), args)
                    listOf(datosCampana() + ("vigencia" to "VIGENTE"))
                }
                "verificar_elegibilidad_donacion_campana" in sql -> {
                    assertEquals(listOf(3L, 41L, 20L, 6L), args)
                    throw SQLException("centro fuera de ámbito", "42501")
                }
                else -> error(sql)
            }
        })
        val ruta = "/api/web/acopio/campanas"
        assertEquals(HttpStatusCode.Forbidden, client.get("$ruta/por-centro?idCentro=5") {
            bearerAuth(token(Role.ADMINISTRADOR))
        }.status)
        assertEquals(HttpStatusCode.BadRequest, client.get("$ruta/por-centro?idCentro=5&despuesDeId=20") {
            bearerAuth(token(Role.ACOPIO))
        }.status)
        val pagina = client.get("$ruta/por-centro") {
            bearerAuth(token(Role.ACOPIO))
            parameter("idCentro", 5)
            parameter("despuesDeId", 20)
            parameter("despuesDeInicio", inicio.toString())
            parameter("limite", 3)
        }
        assertEquals(HttpStatusCode.OK, pagina.status)
        assertTrue(pagina.bodyAsText().contains("VIGENTE"))
        assertEquals(HttpStatusCode.Forbidden, client.get("$ruta/20/elegibilidad-donacion?idCentro=6") {
            bearerAuth(token(Role.ACOPIO))
        }.status)
    }

    @Test
    fun trabajadorConservaFinYNoRepiteDifusionAlRevisarCandidatoObsoleto() = runBlocking {
        var aplicado = true
        var avisos = 0
        val repo = RecordatoriosCampanasRepository(jdbc(JdbcPool.WORKER) { sql, args ->
            when {
                "listar_recordatorios_campana_pendientes" in sql -> {
                    assertEquals(listOf(50), args)
                    listOf(mapOf("id_campana" to 20L, "fecha_fin" to fin))
                }
                "procesar_recordatorio_campana" in sql -> {
                    assertEquals(listOf(20L, fin), args)
                    if (aplicado) avisos++
                    listOf(mapOf("aplicado" to aplicado))
                }
                else -> error(sql)
            }
        })
        procesarLoteCampanas(repo) { error(it.orEmpty()) }
        aplicado = false
        procesarLoteCampanas(repo) { error(it.orEmpty()) }
        assertEquals(1, avisos)
        assertEquals(List(4) { "commit" }, operaciones)
    }

    private fun datosTaller(): Map<Any, Any?> = mapOf("id_taller" to 8L, "titulo" to "Taller",
        "descripcion" to "Texto", "modalidad" to "VIRTUAL", "estado" to "PUBLICADO", "revision" to 2L,
        "fecha_inicio" to inicio, "fecha_fin" to fin, "fecha_creacion" to inicio.minusDays(1),
        "fecha_publicacion" to inicio, "fecha_actualizacion" to inicio, "ahora" to inicio)

    private fun datosCampana(): Map<Any, Any?> = datosTaller() + mapOf("id_campana" to 20L, "titulo" to "Campaña",
        "objetivo_ambiental" to "Reutilizar", "admite_donaciones" to true, "estado" to "PUBLICADA", "revision" to 3L)

    private fun token(rol: Role = Role.CIUDADANO, version: Long = 41) =
        JwtService.generateToken(id(rol), rol, version)

    private fun id(rol: Role) = when (rol) {
        Role.CIUDADANO -> 1L
        Role.ADMINISTRADOR -> 2L
        Role.ACOPIO -> 3L
    }

    private fun ApplicationTestBuilder.configurar(repo: ProgramasAmbientalesRepository) {
        application {
            configureSerialization()
            configureStatusPages()
            configureSecurity { id ->
                val rol = when (id) {
                    1L -> Role.CIUDADANO
                    2L -> Role.ADMINISTRADOR
                    else -> Role.ACOPIO
                }
                PostgresUser(id, "Prueba", "Local", "test@example.invalid", "", rol, null, inicio, true, 41)
            }
            routing { programasAmbientalesRoutes(repo) }
        }
    }

    private fun repo(responder: (String, List<Any?>) -> List<Map<Any, Any?>>): ProgramasAmbientalesRepository =
        ProgramasAmbientalesRepository(jdbc(JdbcPool.API, responder))

    private fun jdbc(poolEsperado: JdbcPool, responder: (String, List<Any?>) -> List<Map<Any, Any?>>) =
        SecurityJdbc { pool ->
            assertEquals(poolEsperado, pool)
            val esquema = if (pool == JdbcPool.API) "ecosuma_operacion" else "ecosuma_worker"
            var transaccion = false
            proxy<Connection> { accion, args ->
                when (accion) {
                    "setAutoCommit" -> { transaccion = args[0] == false; null }
                    "commit", "rollback" -> { assertTrue(transaccion); operaciones.add(accion); null }
                    "prepareStatement" -> {
                        val sql = args[0] as String
                        assertTrue("FROM $esquema." in sql, sql)
                        assertFalse("public." in sql, sql)
                        if (pool == JdbcPool.WORKER) assertTrue(transaccion)
                        val params = sortedMapOf<Int, Any?>()
                        proxy<PreparedStatement> { op, datos ->
                            when (op) {
                                "setObject" -> { params[datos[0] as Int] = datos[1]; null }
                                "executeQuery" -> {
                                    assertEquals(sql.count { it == '?' }, params.size)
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

    private fun filas(filas: List<Map<Any, Any?>>): ResultSet {
        var indice = -1
        return proxy { op, datos ->
            when (op) {
                "next" -> ++indice < filas.size
                "getLong" -> filas[indice][datos[0]] ?: 0L
                "getBoolean" -> filas[indice][datos[0]] ?: false
                "getObject", "getString" -> filas[indice][datos[0]]
                else -> null
            }
        }
    }

    private inline fun <reified T> proxy(crossinline invocar: (String, Array<out Any?>) -> Any?): T =
        T::class.java.cast(Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, metodo, args ->
            invocar(metodo.name, args ?: emptyArray())
        })
}
