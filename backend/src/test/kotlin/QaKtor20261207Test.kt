package com.ecosuma

import com.ecosuma.data.EstadisticasRepository
import com.ecosuma.data.LoginChannel
import com.ecosuma.data.PostgresUserRepository
import com.ecosuma.database.DatabaseFactory
import com.ecosuma.database.JdbcPool
import com.ecosuma.database.SecurityJdbc
import com.ecosuma.database.fila
import com.ecosuma.email.EmailService
import com.ecosuma.models.AuthLoginRequest
import com.ecosuma.models.Role
import com.ecosuma.routes.authRoutes
import com.ecosuma.routes.beneficioRoutes
import com.ecosuma.routes.dashboardRoutes
import com.ecosuma.routes.estadisticasRoutes
import com.ecosuma.routes.miCentroRoutes
import com.ecosuma.routes.notificationRoutes
import com.ecosuma.routes.operacionesWebRoutes
import com.ecosuma.routes.perfilRoutes
import com.ecosuma.routes.programasAmbientalesRoutes
import com.ecosuma.routes.registroReciclajeRoutes
import com.ecosuma.security.JwtService
import com.ecosuma.security.PasswordService
import io.ktor.client.HttpClient
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import io.ktor.server.config.MapApplicationConfig
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import java.math.BigDecimal
import java.net.URI
import kotlin.coroutines.cancellation.CancellationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assume.assumeTrue

class QaKtor20261207Test {
    @Test
    fun integracionConDatosSinteticos() {
        assumeTrue(System.getenv("ECOSUMA_QA_SESSION") == "QA_KTOR_20261207")
        val modo = System.getenv("ECOSUMA_QA_MODE")
        check(modo == "auth" || modo == "continuar") { "ECOSUMA_QA_MODE debe ser auth o continuar" }
        verificarEntorno()

        try {
            DatabaseFactory.init()
            testApplication {
                // application.yaml activaría los programadores antes de la primera solicitud.
                environment { config = MapApplicationConfig() }
                application {
                    configureSerialization()
                    configureStatusPages()
                    configureSecurity()
                    routing {
                        authRoutes()
                        if (modo == "continuar") {
                            perfilRoutes()
                            miCentroRoutes()
                            operacionesWebRoutes()
                            registroReciclajeRoutes()
                            beneficioRoutes()
                            dashboardRoutes()
                            estadisticasRoutes()
                            notificationRoutes()
                            programasAmbientalesRoutes()
                        }
                    }
                }
                val qa = CasosQa(client)
                if (modo == "auth") {
                    for (cuenta in listOf(QaCuenta.CIUDADANO_01, QaCuenta.CIUDADANO_02, QaCuenta.ADMIN_01, QaCuenta.ACOPIO_02)) {
                        qa.caso("Login ${cuenta.name} y JWT") { qa.login(cuenta) }
                    }
                } else {
                    continuarCasos(qa)
                }
                qa.finalizar()
            }
        } finally {
            DatabaseFactory.close()
        }
    }

    private fun verificarEntorno() {
        check(System.getenv("ECOSUMA_DB_ENABLED") == "true")
        check(System.getenv("ECOSUMA_NOTIFICATIONS_ENABLED") == "true")
        check(System.getenv("ECOSUMA_FIREBASE_ENABLED") == "false")
        check(System.getenv("ECOSUMA_FIREBASE_PROJECT_ID").isNullOrBlank())
        check(!EmailService.estaHabilitado())
        for (pool in listOf("API", "WORKER", "CORREO")) {
            val prefijo = "ECOSUMA_${pool}_"
            val url = System.getenv(prefijo + "JDBC_URL").orEmpty()
            val destino = runCatching { URI(url.removePrefix("jdbc:")) }.getOrNull()
            check(url.startsWith("jdbc:postgresql://") && destino?.host in setOf("127.0.0.1", "localhost") &&
                destino?.port == 55436 && destino.rawPath == "/ecosuma_final_integral_prueba" &&
                destino.rawQuery == "sslmode=verify-full" && destino.userInfo == null && destino.fragment == null) {
                "Destino JDBC de QA inválido para $pool"
            }
            check(!System.getenv(prefijo + "DB_USER").isNullOrBlank()) { "Falta usuario JDBC de $pool" }
            check(!System.getenv(prefijo + "DB_PASSWORD").isNullOrBlank()) { "Falta contraseña JDBC de $pool" }
        }
    }

    private suspend fun continuarCasos(qa: CasosQa) {
        val ciudadano = qa.prepararSesion(QaCuenta.CIUDADANO_01)
        val ciudadano2 = qa.prepararSesion(QaCuenta.CIUDADANO_02)
        val admin = qa.prepararSesion(QaCuenta.ADMIN_01)
        val acopio = qa.prepararSesion(QaCuenta.ACOPIO_01)
        val acopio2 = qa.prepararSesion(QaCuenta.ACOPIO_02)

        qa.caso("JWT version obsoleta y ruta sin sesion", ciudadano) { (actual) ->
            val version = JwtService.mobileVerifier().verify(actual).getClaim(JwtService.TOKEN_VERSION_CLAIM).asLong()
            val obsoleto = JwtService.generateToken(20, Role.CIUDADANO, version + 1)
            qa.get("/api/perfil", estado = 401)
            qa.get("/api/perfil", obsoleto, 401)
        }
        qa.caso("Roles y canales", ciudadano, admin, acopio) { (movil, webAdmin, webAcopio) ->
            qa.loginConEstado(QaCuenta.CIUDADANO_01, "/api/auth/web/login", 403)
            qa.loginConEstado(QaCuenta.ADMIN_01, "/api/auth/login", 403)
            qa.get("/api/web/admin/materiales", movil, 401)
            qa.get("/api/web/admin/materiales", webAcopio, 403)
            qa.get("/api/web/acopio/mi-centro", webAdmin, 403)
            qa.get("/api/beneficios", webAdmin, 401)
            assertEquals("6", qa.get("/api/web/acopio/mi-centro", webAcopio).campo("id"))
        }
        qa.caso("Historial, entrega propia y aislamiento entre ciudadanos", ciudadano, ciudadano2) { (uno, dos) ->
            check(setOf(2L, 3L, 4L).all(qa.get("/api/reciclaje/usuario/20", uno).ids()::contains))
            assertEquals("VALIDADO", qa.get("/api/reciclaje/2", uno).campo("estado"))
            assertEquals("RECHAZADO", qa.get("/api/reciclaje/6", dos).campo("estado"))
            qa.get("/api/reciclaje/2", dos, 404)
            qa.get("/api/reciclaje/usuario/20", dos, 403)
        }
        qa.caso("EcoPuntos, movimientos, beneficio y canjes", ciudadano, ciudadano2) { (uno, dos) ->
            val saldo = qa.get("/api/canjes/saldo", uno)
            saldo.decimal("acumulados", "150")
            saldo.decimal("disponibles", "50")
            saldo.decimal("devueltos", "50")
            qa.get("/api/reciclaje/usuario/20/puntos", uno).decimal("puntosDisponibles", "50")
            check(4L in qa.get("/api/beneficios", uno).ids())
            qa.get("/api/beneficios/4", uno).decimal("puntosRequeridos", "50")
            val historial = qa.get("/api/canjes/historial", uno).jsonArray.associate { it.campo("id") to it.campo("estado") }
            check(historial["1"] == "CONFIRMADO" && historial["2"] == "CANCELADO" && historial["3"] == "PENDIENTE")
            check(qa.get("/api/canjes/movimientos", uno).jsonArray.any { it.campo("tipo") == "DEVUELTO" })
            qa.get("/api/canjes/1", dos, 404)
        }
        qa.caso("Talleres y campañas, borradores restringidos", ciudadano, admin) { (movil, web) ->
            for ((programa, id) in listOf("talleres" to "idTaller", "campanas" to "idCampana")) {
                assertEquals("BORRADOR", qa.get("/api/web/admin/$programa/1", web).campo("estado"))
                check(qa.get("/api/web/admin/$programa?estado=BORRADOR", web).jsonArray.any {
                    it.jsonObject.getValue("datos").campo(id) == "1"
                })
                check(1L !in qa.get("/api/$programa", movil).ids(id))
                qa.get("/api/$programa/1", movil, 404)
            }
        }
        qa.caso("Notificaciones propias, anuncios y preferencias", ciudadano, ciudadano2, admin) { (uno, dos, web) ->
            val lista = qa.get("/api/notificaciones", uno).jsonArray
            val aviso = lista.first { it.campo("tipo") == "AVISO_IMPORTANTE" }.campo("idPublico")
            qa.get("/api/notificaciones/$aviso", uno)
            qa.get("/api/notificaciones/$aviso", dos, 404)
            check(qa.get("/api/notificaciones/no-leidas", uno).campo("noLeidas").toLong() >= 0)
            check(qa.get("/api/notificaciones/preferencias", uno).jsonArray.isNotEmpty())
            qa.get("/api/anuncios-destacados", uno).jsonArray
            qa.get("/api/web/admin/anuncios-destacados", web).jsonArray
        }
        qa.caso("Estadísticas, dashboards y reporte por centro", ciudadano, admin, acopio) { (movil, web, centro) ->
            check(EstadisticasRepository().disponible()) { "Contrato de compatibilidad estadística 011a" }
            qa.get("/api/dashboard", movil).jsonObject
            qa.get("/api/estadisticas/dashboard", movil).jsonObject
            qa.get("/api/web/admin/estadisticas/catalogos", web).jsonArray
            qa.get("/api/web/acopio/estadisticas/dashboard", centro).jsonObject
            qa.get("/api/web/admin/estadisticas/reciclaje?idCentro=6&dimension=MATERIAL", web).jsonArray
            qa.get("/api/estadisticas/reciclaje?dimension=COLONIA", movil, 403)
        }
        qa.caso("Perfil propio y personalización por ciudadano", ciudadano, ciudadano2) { (uno, dos) ->
            assertEquals("20", qa.get("/api/perfil", uno).campo("id"))
            assertEquals("21", qa.get("/api/perfil", dos).campo("id"))
            assertEquals("tortuga", qa.get(personalizacion, uno).campo("personajeId"))
            assertEquals("mapache", qa.get(personalizacion, dos).campo("personajeId"))
            qa.get("$personalizacion?idUsuario=21", uno, 400)
        }
        qa.caso("Google, entrada inválida y vinculación autenticada", ciudadano) { (movil) ->
            val vacio = buildJsonObject { put("idToken", "") }
            qa.enviar(HttpMethod.Post, "/api/auth/google/login", vacio, estado = 401)
            qa.enviar(HttpMethod.Post, "/api/auth/google/registro", buildJsonObject {
                put("idToken", "")
                put("nombre", "")
                put("apellido", "")
            }, estado = 400)
            qa.enviar(HttpMethod.Post, "/api/auth/google/vincular", vacio, estado = 401)
            qa.enviar(HttpMethod.Post, "/api/auth/google/vincular", buildJsonObject {
                put("idToken", "")
                put("passwordActual", "")
            }, movil, 400)
        }
        probarMutaciones(qa, ciudadano, ciudadano2, acopio, acopio2)
    }

    private suspend fun probarMutaciones(qa: CasosQa, ciudadano: String?, ciudadano2: String?, acopio: String?, acopio2: String?) {
        qa.caso("Confirmar entrega #5 y acreditar 10 EcoPuntos", ciudadano2, acopio, acopio2) { (titular, centro, otroCentro) ->
            val detalle = qa.get("/api/reciclaje/5", titular)
            assertEquals("PENDIENTE", detalle.campo("estado"))
            assertEquals("6", detalle.campo("centroAcopioId"))
            assertEquals("21", detalle.campo("usuarioId"))
            qa.get("/api/canjes/saldo", titular).decimal("disponibles", "0")
            val ruta = "/api/web/acopio/entregas/5/confirmar"
            qa.enviar(HttpMethod.Put, ruta, token = otroCentro, estado = 403)
            println("QA DATOS intento de confirmar entrega 5 (ciudadano 21, centro 6)")
            val entrega = qa.enviar(HttpMethod.Put, ruta, token = centro)
            println("QA DATOS HTTP 200 al confirmar entrega 5")
            assertEquals("VALIDADO", entrega.campo("estado"))
            entrega.decimal("puntosObtenidos", "10")
            qa.get("/api/canjes/saldo", titular).decimal("disponibles", "10")
        }
        qa.caso("Nombre Unicode y revisión optimista en EcoPersonajes", ciudadano, ciudadano2) { (uno, dos) ->
            val inicial = qa.get(personalizacion, uno).jsonObject
            assertEquals("1", inicial.campo("revision"))
            assertEquals("tortuga", inicial.campo("personajeId"))
            val ajena = qa.get(personalizacion, dos)
            val nombre = "Luciérnaga Ñandú"
            val solicitud = JsonObject(inicial - "revision" + mapOf(
                "revisionEsperada" to JsonPrimitive(1), "nombre" to JsonPrimitive(nombre)
            ))
            println("QA DATOS intento de actualizar personalización del ciudadano 20, revisión 1")
            val actualizada = qa.enviar(HttpMethod.Put, personalizacion, solicitud, uno)
            println("QA DATOS HTTP 200 al actualizar personalización del ciudadano 20")
            assertEquals(nombre, actualizada.campo("nombre"))
            assertEquals("2", actualizada.campo("revision"))
            qa.enviar(HttpMethod.Put, personalizacion, solicitud, uno, 409)
            check(actualizada == qa.get(personalizacion, uno)) { "La lectura difiere de la actualización" }
            check(ajena == qa.get(personalizacion, dos)) { "Cambió la personalización del otro usuario" }
        }
    }

    private companion object {
        const val personalizacion = "/api/perfil/personalizacion"
    }
}

private enum class QaCuenta(val id: Long, val rol: Role) {
    CIUDADANO_01(20, Role.CIUDADANO),
    CIUDADANO_02(21, Role.CIUDADANO),
    ADMIN_01(15, Role.ADMINISTRADOR),
    ACOPIO_01(16, Role.ACOPIO),
    ACOPIO_02(17, Role.ACOPIO);

    val correo get() = "qa_${name.lowercase()}.ktor20261207@example.invalid"
    val canal get() = if (rol == Role.CIUDADANO) LoginChannel.MOBILE else LoginChannel.WEB
    val ruta get() = if (canal == LoginChannel.MOBILE) "/api/auth/login" else "/api/auth/web/login"
    fun password(): String = checkNotNull(System.getenv("ECOSUMA_QA_PASSWORD_$name")?.takeIf { it.isNotBlank() }) {
        "Falta la contraseña temporal de la cuenta QA $name"
    }

    fun solicitud(password: String): JsonObject = buildJsonObject {
        put("email", correo)
        put("password", password)
    }
}

private class CasosQa(private val cliente: HttpClient) {
    private var aprobados = 0
    private var fallidos = 0
    private var omitidos = 0

    suspend fun <T> caso(nombre: String, vararg sesiones: String?, prueba: suspend (List<String>) -> T): T? {
        if (sesiones.any { it == null }) {
            omitir("$nombre (sesión requerida no disponible)")
            return null
        }
        return try {
            prueba(sesiones.filterNotNull()).also {
                aprobados++
                println("QA APROBADO $nombre")
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: AssertionError) {
            fallidos++
            println("QA FALLIDO $nombre: ${error.message}")
            null
        } catch (error: Exception) {
            fallidos++
            println("QA FALLIDO $nombre: ${error.javaClass.simpleName}")
            null
        }
    }

    private fun omitir(nombre: String) {
        omitidos++
        println("QA OMITIDO $nombre")
    }

    fun finalizar() {
        println("QA TOTAL aprobados=$aprobados fallidos=$fallidos omitidos=$omitidos")
        assertEquals(0, fallidos, "Casos QA fallidos")
        assertEquals(0, omitidos, "Casos QA omitidos por falta de sesión")
    }

    suspend fun prepararSesion(cuenta: QaCuenta): String? = try {
        login(cuenta).also { println("QA SESION ${cuenta.name} disponible") }
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        println("QA SESION ${cuenta.name} no disponible (${error.javaClass.simpleName})")
        null
    }

    suspend fun login(cuenta: QaCuenta): String {
        val password = cuenta.password()
        val cuerpo = cuenta.solicitud(password)
        val respuesta = solicitar(HttpMethod.Post, cuenta.ruta, cuerpo)
        val estado = respuesta.status.value
        println("QA AUTH ${cuenta.name} canal=${cuenta.canal} HTTP=$estado")
        if (estado == 401) diagnosticar401(cuenta, password, cuerpo)
        check(estado == 200) { "Se esperaba HTTP 200 y se obtuvo $estado" }
        val sesion = Json.parseToJsonElement(respuesta.bodyAsText())
        val usuario = sesion.jsonObject.getValue("user")
        check(usuario.campo("role") == cuenta.rol.name && usuario.campo("id") == cuenta.id.toString()) {
            "Identidad de la respuesta distinta de la cuenta QA"
        }
        val token = sesion.campo("token")
        val verificador = if (cuenta.canal == LoginChannel.MOBILE) JwtService.mobileVerifier() else JwtService.webVerifier()
        check(verificador.verify(token).subject == cuenta.id.toString()) { "JWT emitido para otro sujeto" }
        return token
    }

    private suspend fun diagnosticar401(cuenta: QaCuenta, password: String, cuerpo: JsonObject) {
        // Comprobar la representación del request con el DTO real, sin exponer valores.
        val dto = runCatching { Json.decodeFromString<AuthLoginRequest>(cuerpo.toString()) }.getOrNull()
        val jsonCoincide = dto?.email == cuenta.correo && dto.password == password && dto.instalacion == null
        val aptaBcrypt = password.isNotBlank() && password.toByteArray(Charsets.UTF_8).let { bytes ->
            (bytes.size <= 72).also { bytes.fill(0) }
        }
        println("QA DIAG ${cuenta.name} json_coincide=$jsonCoincide entrada_apta_bcrypt=$aptaBcrypt")

        // Usar la misma fachada JDBC que Ktor. El hash queda dentro de la comprobación.
        val resultado = SecurityJdbc().run(JdbcPool.API) { conexion ->
            conexion.fila("SELECT * FROM ecosuma_api.buscar_identidad_login(?, ?)", cuenta.correo, cuenta.canal.name) { fila ->
                when {
                    fila.getLong("id_usuario") != cuenta.id || fila.getString("rol") != cuenta.rol.name ||
                        !fila.getBoolean("activo") -> "identidad_inesperada"
                    PasswordService.verify(password, fila.getString("password_hash")) -> "bcrypt_coincide"
                    else -> "bcrypt_no_coincide"
                }
            } ?: "sin_identidad"
        }
        println("QA DIAG ${cuenta.name} jdbc=$resultado")
        if (resultado == "bcrypt_coincide") {
            val repositorio = PostgresUserRepository().authenticate(cuenta.correo, password, cuenta.canal)
            println("QA DIAG ${cuenta.name} repositorio_acepta=${repositorio?.id == cuenta.id}")
        }
    }

    suspend fun loginConEstado(cuenta: QaCuenta, ruta: String, estado: Int): JsonElement =
        enviar(HttpMethod.Post, ruta, cuenta.solicitud(cuenta.password()), estado = estado)

    suspend fun get(ruta: String, token: String? = null, estado: Int = 200): JsonElement =
        enviar(HttpMethod.Get, ruta, token = token, estado = estado)

    suspend fun enviar(
        metodo: HttpMethod, ruta: String, cuerpo: JsonObject? = null, token: String? = null, estado: Int = 200
    ): JsonElement {
        val respuesta = solicitar(metodo, ruta, cuerpo, token)
        assertEquals(estado, respuesta.status.value, "$metodo $ruta")
        val texto = respuesta.bodyAsText()
        return if (texto.isBlank()) JsonObject(emptyMap()) else Json.parseToJsonElement(texto)
    }

    private suspend fun solicitar(
        metodo: HttpMethod, ruta: String, cuerpo: JsonObject? = null, token: String? = null
    ) = cliente.request(ruta) {
        method = metodo
        token?.let { bearerAuth(it) }
        if (cuerpo != null) {
            contentType(ContentType.Application.Json)
            setBody(cuerpo.toString())
        }
    }
}

private fun JsonElement.campo(nombre: String): String = jsonObject.getValue(nombre).jsonPrimitive.content
private fun JsonElement.ids(campo: String = "id"): Set<Long> = jsonArray.map { it.campo(campo).toLong() }.toSet()
private fun JsonElement.decimal(campo: String, esperado: String) {
    assertEquals(0, BigDecimal(campo(campo)).compareTo(BigDecimal(esperado)), "Valor de $campo")
}
