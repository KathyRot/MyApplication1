package com.ecosuma

import com.ecosuma.data.PostgresUserRepository
import com.ecosuma.database.JdbcPool
import com.ecosuma.database.SecurityJdbc
import com.ecosuma.models.Role
import com.ecosuma.routes.GoogleAuth
import com.ecosuma.routes.authRoutes
import com.ecosuma.routes.personalizacionRoutes
import com.ecosuma.security.FirebaseIdentityVerifier
import com.ecosuma.security.JwtService
import com.ecosuma.security.PasswordService
import com.google.firebase.ErrorCode
import com.google.firebase.auth.AuthErrorCode
import com.google.firebase.auth.FirebaseAuthException
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.config.MapApplicationConfig
import io.ktor.server.routing.routing
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import java.lang.reflect.Proxy
import java.sql.Array as SqlArray
import java.sql.Connection
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.SQLException
import java.time.Clock
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class GooglePersonalizacionJdbcTest {
    private val google = "/api/auth/google"
    private val ruta = "/api/perfil/personalizacion"
    private val actor = 3_000_000_001L
    private val version = 3_000_000_002L
    private val sub = "identidad-google-123"
    private val correo = "titular@example.invalid"
    private val ahora = Instant.parse("2026-12-05T12:00:00Z")
    private val reloj = Clock.fixed(ahora, ZoneOffset.UTC)
    private val credencial = """{"idToken":"valido"}"""
    private val registro = """{"idToken":"valido","nombre":" Luz ","apellido":" Sol "}"""
    private val vinculo = """{"idToken":"valido","passwordActual":"Secreto123"}"""
    private val predeterminada =
        """{"personajeId":"tortuga","nombre":null,"tonoId":"natural","fondoId":"bosque","equipadoIds":[],"conjuntoId":null,"revision":0}"""

    @Test
    fun loginRechazaTokenInvalidoYBuscaSoloLaIdentidadEstable() = testApplication {
        var vinculada = false
        val db = doble { funcion, args ->
            when (funcion) {
                "iniciar_sesion_google" -> {
                    assertEquals(listOf(sub, correo), args)
                    if (!vinculada) throw SQLException("correo ya existe", "P1401")
                    identidad()
                }
                "consultar_perfil_propio" -> perfil(args)
                else -> error(funcion)
            }
        }
        configurar(db)
        for (token in listOf("firma-invalida", "expirado", "otro-proyecto", "otro-proveedor", "sin-verificar")) {
            val invalido = enviar("$google/login", """{"idToken":"$token"}""")
            assertEquals(HttpStatusCode.Unauthorized, invalido.status, token)
            assertFalse("detalle SDK" in invalido.bodyAsText())
        }
        assertEquals(HttpStatusCode.ServiceUnavailable, enviar("$google/login", """{"idToken":"sin-sdk"}""").status)
        assertEquals(HttpStatusCode.BadRequest, enviar("$google/login",
            """{"idToken":"valido","email":"falso@example.invalid","googleSub":"inyectado"}""").status)
        assertTrue(db.eventos.isEmpty())

        val noVinculada = enviar("$google/login", credencial)
        assertEquals(HttpStatusCode.Unauthorized, noVinculada.status)
        assertFalse("correo ya existe" in noVinculada.bodyAsText())
        assertEquals(listOf("begin", "iniciar_sesion_google", "rollback"), db.eventos)
        vinculada = true
        val respuesta = enviar("$google/login", credencial)
        assertEquals(HttpStatusCode.OK, respuesta.status)
        assertEquals("no-store", respuesta.headers[HttpHeaders.CacheControl])
        val sesion = JwtService.mobileVerifier().verify(jwt(respuesta.bodyAsText()))
        assertEquals(actor.toString(), sesion.subject)
        assertEquals(version, sesion.getClaim(JwtService.TOKEN_VERSION_CLAIM).asLong())
    }

    @Test
    fun registroCiudadanoRequiereNombreYApellidoYEmiteSoloTrasCommit() = testApplication {
        var rolSql = "CIUDADANO"
        val hashes = mutableListOf<String>()
        val db = doble { funcion, args ->
            when (funcion) {
                "registrar_ciudadano_google" -> {
                    assertEquals(listOf(sub, correo, "Luz", "Sol"), args.take(4))
                    val hash = args[4] as String
                    assertTrue(hash.matches(Regex("""\$2y\$12\$[./A-Za-z0-9]{53}""")))
                    hashes.add(hash)
                    identidad(rol = rolSql)
                }
                "consultar_perfil_propio" -> perfil(args)
                else -> error(funcion)
            }
        }
        configurar(db)
        assertEquals(HttpStatusCode.BadRequest, enviar("$google/registro", """{"idToken":"valido","nombre":"Luz"}""").status)
        assertEquals(HttpStatusCode.BadRequest, enviar("$google/registro", registro.replace(" Sol ", " ")).status)
        assertEquals(HttpStatusCode.BadRequest, enviar("$google/registro", registro.dropLast(1) + ""","role":"ADMINISTRADOR"}""").status)
        assertTrue(db.eventos.isEmpty())

        val alta = enviar("$google/registro", registro)
        assertEquals(HttpStatusCode.Created, alta.status)
        assertFalse(hashes.single() in alta.bodyAsText())
        assertEquals(listOf("begin", "registrar_ciudadano_google", "consultar_perfil_propio", "commit", "jwt"), db.eventos)
        db.fallarCommit = true
        val fallo = enviar("$google/registro", registro)
        assertEquals(HttpStatusCode.InternalServerError, fallo.status)
        assertFalse("token" in fallo.bodyAsText())
        assertEquals(listOf("commit fallido", "rollback"), db.eventos.takeLast(2))
        assertNotEquals(hashes[0], hashes[1])
        db.fallarCommit = false
        rolSql = "ADMINISTRADOR"
        assertEquals(HttpStatusCode.Unauthorized, enviar("$google/registro", registro).status)
        assertEquals("rollback", db.eventos.last())
        assertEquals(1, db.eventos.count { it == "jwt" })
    }

    @Test
    fun vinculoExigeContraseñaActualYVersionYUsaLaNuevaSesion() = testApplication {
        val hash = PasswordService.hash("Secreto123")
        var vigente = version
        var nueva = version
        var estadoVinculo: String? = "22023"
        val db = doble { funcion, args ->
            when (funcion) {
                "contexto_password_propia" -> {
                    assertEquals(listOf(actor, vigente), args)
                    mapOf("password_hash" to hash)
                }
                "vincular_google" -> {
                    assertEquals(listOf(actor, sub, correo, version), args)
                    estadoVinculo?.let { throw SQLException("dato privado", it) }
                    nueva = version + 1
                    identidad(nueva)
                }
                "consultar_perfil_propio" -> perfil(args, nueva)
                "verificar_sesion" -> {
                    assertEquals(listOf(actor, "CIUDADANO", vigente), args)
                    mapOf(1 to true)
                }
                "obtener_personalizacion" -> personalizacion()
                else -> error(funcion)
            }
        }
        configurar(db, validar = { id, _, ver -> id == actor && ver == vigente })
        assertEquals(HttpStatusCode.Unauthorized, enviar("$google/vincular", vinculo).status)
        assertEquals(HttpStatusCode.Unauthorized, enviar("$google/vincular", vinculo, token(rol = Role.ADMINISTRADOR)).status)
        assertEquals(HttpStatusCode.BadRequest, enviar("$google/vincular", credencial, token()).status)
        assertEquals(HttpStatusCode.Unauthorized, enviar("$google/vincular", vinculo.replace("valido", "antiguo"), token()).status)
        assertTrue(db.eventos.isEmpty())
        assertEquals(HttpStatusCode.Forbidden, enviar("$google/vincular", vinculo.replace("Secreto123", "incorrecta"), token()).status)
        assertEquals(listOf("contexto_password_propia"), db.eventos)

        for ((sql, http) in mapOf("22023" to HttpStatusCode.BadRequest, "P1404" to HttpStatusCode.Conflict,
            "P1406" to HttpStatusCode.Forbidden, "42501" to HttpStatusCode.Unauthorized)) {
            estadoVinculo = sql
            val rechazo = enviar("$google/vincular", vinculo, token())
            assertEquals(http, rechazo.status, sql)
            assertFalse("dato privado" in rechazo.bodyAsText())
            assertEquals("rollback", db.eventos.last())
        }
        estadoVinculo = null
        val vinculado = enviar("$google/vincular", vinculo, token())
        assertEquals(HttpStatusCode.OK, vinculado.status)
        assertEquals(listOf("commit", "jwt"), db.eventos.takeLast(2))
        vigente = nueva
        val nuevoJwt = jwt(vinculado.bodyAsText())
        assertEquals(nueva, JwtService.mobileVerifier().verify(nuevoJwt).getClaim(JwtService.TOKEN_VERSION_CLAIM).asLong())
        assertEquals(HttpStatusCode.Unauthorized, enviar(ruta, jwt = token()).status)
        assertEquals(HttpStatusCode.OK, enviar(ruta, jwt = nuevoJwt).status)
    }

    @Test
    fun erroresGooglePublicosNoDistinguenCuentasOConflictos() = testApplication {
        var sql = "P1401"
        val db = doble { _, _ -> throw SQLException("dato privado", sql) }
        configurar(db)
        val login = enviar("$google/login", credencial).bodyAsText()
        for (estado in listOf("P1405", "P1406")) {
            sql = estado
            val error = enviar("$google/login", credencial)
            assertEquals(HttpStatusCode.Unauthorized, error.status)
            assertEquals(login, error.bodyAsText())
        }
        sql = "P1402"
        val correoEnConflicto = enviar("$google/registro", registro)
        assertEquals(HttpStatusCode.Conflict, correoEnConflicto.status)
        sql = "P1403"
        val identidadEnConflicto = enviar("$google/registro", registro)
        assertEquals(HttpStatusCode.Conflict, identidadEnConflicto.status)
        assertEquals(correoEnConflicto.bodyAsText(), identidadEnConflicto.bodyAsText())
        assertFalse("dato privado" in identidadEnConflicto.bodyAsText())
        assertFalse("jwt" in db.eventos)
    }

    @Test
    fun personalizacionRespetaContratoCatalogoRevisionYAislamientoDelegadosAlSql() = testApplication {
        val guardadas = mutableMapOf<Long, Map<Any, Any?>>()
        val db = doble { funcion, args ->
            val id = args[0] as Long
            assertEquals(version, if (funcion == "verificar_sesion") args[2] else args[1])
            when (funcion) {
                "verificar_sesion" -> mapOf(1 to true)
                "obtener_personalizacion" -> guardadas[id] ?: personalizacion()
                "actualizar_personalizacion" -> {
                    assertEquals(id, actor)
                    assertEquals(listOf("Eco", "calido", "huerto"), args.subList(3, 6))
                    assertEquals("explorador", args[7])
                    val ids = (args[6] as SqlArray).array as Array<*>
                    if (args[2] != "ajolote") throw SQLException("privado", "22023")
                    if (ids.toList() != listOf("lentes", "libro")) throw SQLException("privado", "P1502")
                    val revision = guardadas.getValue(id).getValue("revision") as Long
                    if (args[8] != revision) throw SQLException("privado", "P1501")
                    personalizacion("ajolote", "Eco", "calido", "huerto", arrayOf("lentes", "libro"),
                        "explorador", revision + 1).also { guardadas[id] = it }
                }
                else -> error(funcion)
            }
        }
        configurar(db)
        val inicial = enviar(ruta, jwt = token())
        assertEquals(HttpStatusCode.OK, inicial.status)
        assertEquals("no-store", inicial.headers[HttpHeaders.CacheControl])
        assertEquals(Json.parseToJsonElement(predeterminada), Json.parseToJsonElement(inicial.bodyAsText()))
        guardadas[actor] = personalizacion(revision = 3_000_000_000L)
        val entrada = """{"personajeId":"ajolote","nombre":"Eco","tonoId":"calido","fondoId":"huerto","equipadoIds":["lentes","libro"],"conjuntoId":"explorador","revisionEsperada":3000000000}"""
        val actualizado = enviar(ruta, entrada, token())
        assertEquals(HttpStatusCode.OK, actualizado.status)
        assertEquals(Json.parseToJsonElement(entrada.replace("revisionEsperada", "revision").replace("3000000000", "3000000001")),
            Json.parseToJsonElement(actualizado.bodyAsText()))
        assertEquals(actualizado.bodyAsText(), enviar(ruta, jwt = token()).bodyAsText())
        assertEquals(inicial.bodyAsText(), enviar(ruta, jwt = token(id = actor + 1)).bodyAsText())
        assertEquals(HttpStatusCode.BadRequest, enviar(ruta, entrada.replace("ajolote", "inexistente"), token()).status)
        for (invalido in listOf("sol", "inexistente", "lentes")) {
            val respuesta = enviar(ruta, entrada.replace("libro", invalido), token())
            assertEquals(HttpStatusCode.BadRequest, respuesta.status)
            assertTrue("Equipamiento inválido" in respuesta.bodyAsText())
        }
        assertEquals(HttpStatusCode.Conflict, enviar(ruta, entrada.replace("3000000000", "0"), token()).status)
        val llamadas = db.eventos.size
        assertEquals(HttpStatusCode.BadRequest, enviar(ruta, entrada.dropLast(1) + ""","usuarioId":42}""", token()).status)
        assertEquals(HttpStatusCode.BadRequest, enviar("$ruta?idUsuario=42", jwt = token()).status)
        assertEquals(llamadas, db.eventos.size)
    }

    @Test
    fun personalizacionAutorizaRolesYRevierteEscrituraDeAcopioSinCentroActivo() = testApplication {
        var centroActivo = false
        var denegarSql = false
        var sesionValida = true
        val db = doble { funcion, args ->
            assertEquals(actor, args[0])
            assertEquals(version, if (funcion == "verificar_sesion") args[2] else args[1])
            when (funcion) {
                "obtener_mi_centro" -> if (centroActivo) mapOf("id_centro" to 15L) else null
                "obtener_personalizacion", "actualizar_personalizacion" -> {
                    if (denegarSql) throw SQLException("privado", "42501")
                    personalizacion()
                }
                "verificar_sesion" -> mapOf(1 to sesionValida)
                else -> error(funcion)
            }
        }
        configurar(db)
        val entrada = predeterminada.replace("revision", "revisionEsperada")
        val acopio = token(rol = Role.ACOPIO)
        assertEquals(HttpStatusCode.Unauthorized, enviar(ruta).status)
        assertEquals(HttpStatusCode.Unauthorized, enviar(ruta, jwt = token(ver = version - 1)).status)
        assertTrue(db.eventos.isEmpty())
        assertEquals(HttpStatusCode.OK, enviar(ruta, entrada, token(rol = Role.ADMINISTRADOR)).status)
        assertEquals(HttpStatusCode.Forbidden, enviar(ruta, jwt = acopio).status)
        assertEquals(HttpStatusCode.Forbidden, enviar(ruta, entrada, acopio).status)
        assertEquals(listOf("begin", "actualizar_personalizacion", "verificar_sesion", "obtener_mi_centro", "rollback"),
            db.eventos.takeLast(5))
        centroActivo = true
        assertEquals(HttpStatusCode.OK, enviar(ruta, jwt = acopio).status)
        assertEquals(HttpStatusCode.OK, enviar(ruta, entrada, acopio).status)
        sesionValida = false
        assertEquals(HttpStatusCode.Unauthorized, enviar(ruta, entrada, token(rol = Role.ADMINISTRADOR)).status)
        assertEquals(listOf("begin", "actualizar_personalizacion", "verificar_sesion", "rollback"), db.eventos.takeLast(4))
        denegarSql = true
        assertEquals(HttpStatusCode.Unauthorized, enviar(ruta, jwt = token()).status)
        sesionValida = true
        assertEquals(HttpStatusCode.Forbidden, enviar(ruta, jwt = token()).status)
    }

    private fun ApplicationTestBuilder.configurar(
        db: Doble, validar: suspend (Long, String, Long) -> Boolean = { _, _, ver -> ver == version }
    ) {
        environment { config = MapApplicationConfig() }
        val verificador = FirebaseIdentityVerifier("prueba", reloj) { recibido, revocacion ->
            assertTrue(revocacion)
            if (recibido == "firma-invalida") {
                throw FirebaseAuthException(ErrorCode.INVALID_ARGUMENT, "detalle SDK", null, null, AuthErrorCode.INVALID_ID_TOKEN)
            }
            if (recibido == "sin-sdk") throw java.io.IOException("detalle SDK")
            mapOf(
                "iss" to "https://securetoken.google.com/prueba",
                "aud" to if (recibido == "otro-proyecto") "otro" else "prueba",
                "sub" to "firebase-uid-distinto",
                "exp" to if (recibido == "expirado") ahora.epochSecond else ahora.plusSeconds(600).epochSecond,
                "auth_time" to ahora.minusSeconds(if (recibido == "antiguo") 301 else 30).epochSecond,
                "email" to correo, "email_verified" to (recibido != "sin-verificar"),
                "firebase" to mapOf(
                    "sign_in_provider" to if (recibido == "otro-proveedor") "password" else "google.com",
                    "identities" to mapOf("google.com" to listOf(sub))
                )
            )
        }
        application {
            configureSerialization()
            configureStatusPages()
            instalarAutenticacion(validar)
            val auth = GoogleAuth(db.jdbc, verificador, reloj) { id, role, ver ->
                assertEquals("commit", db.eventos.last())
                db.eventos.add("jwt")
                JwtService.generateToken(id, role, ver)
            }
            routing {
                authRoutes(PostgresUserRepository(db.jdbc), auth)
                personalizacionRoutes(db.jdbc)
            }
        }
    }

    private suspend fun ApplicationTestBuilder.enviar(url: String, cuerpo: String? = null, jwt: String? = null) =
        client.request(url) {
            method = when {
                url.startsWith(google) -> HttpMethod.Post
                cuerpo != null -> HttpMethod.Put
                else -> HttpMethod.Get
            }
            jwt?.let { bearerAuth(it) }
            cuerpo?.let {
                contentType(ContentType.Application.Json)
                setBody(it)
            }
        }

    private fun token(id: Long = actor, ver: Long = version, rol: Role = Role.CIUDADANO) =
        JwtService.generateToken(id, rol, ver)

    private fun jwt(cuerpo: String) = Json.parseToJsonElement(cuerpo).jsonObject.getValue("token").jsonPrimitive.content

    private fun identidad(ver: Long = version, rol: String = "CIUDADANO"): Map<Any, Any?> =
        mapOf("id_usuario" to actor, "rol" to rol, "version_token" to ver)

    private fun perfil(args: List<Any?>, ver: Long = version): Map<Any, Any?> {
        assertEquals(listOf(actor, ver), args)
        return identidad(ver) + mapOf(
            "nombre" to "Luz", "apellido" to "Sol", "correo" to correo, "activo" to true,
            "fecha_registro" to OffsetDateTime.ofInstant(ahora, ZoneOffset.UTC)
        )
    }

    private fun personalizacion(
        personaje: String = "tortuga", nombre: String? = null, tono: String = "natural", fondo: String = "bosque",
        ids: Array<String> = emptyArray(), conjunto: String? = null, revision: Long = 0
    ): Map<Any, Any?> = mapOf("personaje_id" to personaje, "nombre" to nombre, "tono_id" to tono,
        "fondo_id" to fondo, "equipado_ids" to arreglo(ids), "conjunto_id" to conjunto, "revision" to revision)

    private fun doble(respuesta: (String, List<Any?>) -> Map<Any, Any?>?) = Doble(respuesta)

    private class Doble(private val respuesta: (String, List<Any?>) -> Map<Any, Any?>?) {
        val eventos = mutableListOf<String>()
        var fallarCommit = false
        val jdbc = SecurityJdbc { pool ->
            assertEquals(JdbcPool.API, pool)
            var transaccion = false
            proxy<Connection> { metodo, args ->
                when (metodo) {
                    "setAutoCommit" -> { assertEquals(false, args[0]); transaccion = true; eventos.add("begin"); null }
                    "commit" -> {
                        assertTrue(transaccion)
                        if (fallarCommit) {
                            eventos.add("commit fallido")
                            throw SQLException("detalle privado", "08007")
                        }
                        eventos.add("commit")
                        null
                    }
                    "rollback" -> { assertTrue(transaccion); eventos.add("rollback"); null }
                    "close" -> null
                    "createArrayOf" -> { assertEquals("text", args[0]); arreglo(args[1] as Array<*>) }
                    "prepareStatement" -> sentencia(args[0] as String, transaccion)
                    else -> error(metodo)
                }
            }
        }

        private fun sentencia(sql: String, transaccion: Boolean): PreparedStatement {
            val funcion = Regex("""SELECT (?:\* FROM |id_centro FROM )?ecosuma_(?:api|operacion)\.([a-z_]+)\([?, ]+\)""")
                .matchEntire(sql)?.groupValues?.get(1) ?: error(sql)
            if (funcion != "verificar_sesion") assertEquals(funcion != "contexto_password_propia", transaccion)
            val params = sortedMapOf<Int, Any?>()
            return proxy { metodo, args ->
                when (metodo) {
                    "setObject" -> { params[args[0] as Int] = args[1]; null }
                    "executeQuery" -> {
                        assertEquals(sql.count { it == '?' }, params.size)
                        eventos.add(funcion)
                        fila(respuesta(funcion, params.values.toList()))
                    }
                    "close" -> null
                    else -> error(metodo)
                }
            }
        }

        private fun fila(datos: Map<Any, Any?>?): ResultSet {
            var leida = false
            var eraNulo = false
            return proxy { metodo, args ->
                when (metodo) {
                    "next" -> (!leida && datos != null).also { leida = true }
                    "getLong" -> (datos?.get(args[0]) as? Long ?: 0L).also { eraNulo = datos?.get(args[0]) == null }
                    "wasNull" -> eraNulo
                    "getString", "getBoolean", "getObject", "getArray" -> datos?.get(args[0])
                    "close" -> null
                    else -> error(metodo)
                }
            }
        }
    }

    companion object {
        private fun arreglo(ids: Array<*>): SqlArray = proxy { metodo, _ ->
            when (metodo) {
                "getArray" -> ids
                "free" -> null
                else -> error(metodo)
            }
        }

        private inline fun <reified T> proxy(crossinline funcion: (String, Array<out Any?>) -> Any?): T =
            Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, metodo, args ->
                funcion(metodo.name, args ?: emptyArray())
            } as T
    }
}
