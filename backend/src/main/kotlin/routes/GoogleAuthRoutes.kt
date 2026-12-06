package com.ecosuma.routes

import com.ecosuma.data.ActorOperacion
import com.ecosuma.data.GoogleAuthRepository
import com.ecosuma.data.PerfilRepository
import com.ecosuma.data.PostgresUser
import com.ecosuma.database.SecurityJdbc
import com.ecosuma.models.AuthLoginResponse
import com.ecosuma.models.AuthMessageResponse
import com.ecosuma.models.Role
import com.ecosuma.models.toAuthDto
import com.ecosuma.security.FirebaseIdentityVerifier
import com.ecosuma.security.IdentidadGoogleFirebase
import com.ecosuma.security.JwtService
import com.ecosuma.security.PasswordService
import com.ecosuma.security.ResultadoIdentidadFirebase
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.auth.authenticate
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import java.sql.SQLException
import java.time.Clock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

@Serializable
private class LoginGoogleRequest(val idToken: String)

@Serializable
private class RegistroGoogleRequest(val idToken: String, val nombre: String, val apellido: String)

@Serializable
private class VincularGoogleRequest(val idToken: String, val passwordActual: String)

internal fun Route.googleAuthRoutes(google: GoogleAuth) {
    route("/google") {
        post("/login") {
            google.responderSesion(call, HttpStatusCode.OK) {
                val datos = call.recibirJsonEstricto<LoginGoogleRequest>()
                google.iniciar(datos.idToken)
            }
        }
        post("/registro") {
            google.responderSesion(call, HttpStatusCode.Created) {
                val datos = call.recibirJsonEstricto<RegistroGoogleRequest>()
                google.registrar(datos.idToken, datos.nombre.trim(), datos.apellido.trim())
            }
        }
        authenticate("auth-jwt") {
            post("/vincular") {
                google.responderSesion(call, HttpStatusCode.OK, vinculacion = true) {
                    val sesion = call.sesionPerfil() ?: throw RechazoGoogle(HttpStatusCode.Unauthorized, sesionInvalida)
                    if (sesion.rol != Role.CIUDADANO) throw RechazoGoogle(HttpStatusCode.Forbidden, accesoDenegado)
                    val datos = call.recibirJsonEstricto<VincularGoogleRequest>()
                    google.vincular(sesion.actor, datos.idToken, datos.passwordActual)
                }
            }
        }
    }
}

internal class GoogleAuth(
    jdbc: SecurityJdbc = SecurityJdbc(),
    private val firebase: FirebaseIdentityVerifier = FirebaseIdentityVerifier(),
    private val reloj: Clock = Clock.systemUTC(),
    private val emitirJwt: (Long, Role, Long) -> String = JwtService::generateToken
) {
    private val repositorio = GoogleAuthRepository(jdbc)
    private val perfil = PerfilRepository(jdbc)

    suspend fun iniciar(token: String): PostgresUser = repositorio.iniciar(verificar(token))

    suspend fun registrar(token: String, nombre: String, apellido: String): PostgresUser {
        if (!nombre.valido() || !apellido.valido()) {
            throw RechazoGoogle(HttpStatusCode.BadRequest, "Ingresa un nombre y apellido válidos")
        }
        val identidad = verificar(token)
        if (identidad.correoVerificado.length > 150) throw RechazoGoogle(HttpStatusCode.BadRequest, datosInvalidos)
        val hash = withContext(Dispatchers.Default) { PasswordService.hashSecretoAleatorio() }
        return repositorio.registrar(identidad, nombre, apellido, hash)
    }

    suspend fun vincular(actor: ActorOperacion, token: String, passwordActual: String): PostgresUser {
        if (passwordActual.isBlank()) {
            throw RechazoGoogle(HttpStatusCode.BadRequest, "Escribe tu contraseña actual")
        }
        val identidad = verificar(token)
        val ahora = reloj.instant()
        if (identidad.autenticadaEn.isBefore(ahora.minusSeconds(300)) || identidad.autenticadaEn.isAfter(ahora)) {
            throw RechazoGoogle(HttpStatusCode.Unauthorized, "Vuelve a autenticarte con Google")
        }
        val hash = perfil.contextoPassword(actor.id, actor.version)
            ?: throw RechazoGoogle(HttpStatusCode.Unauthorized, sesionInvalida)
        if (!withContext(Dispatchers.Default) { PasswordService.verify(passwordActual, hash) }) {
            throw RechazoGoogle(HttpStatusCode.Forbidden, "La contraseña actual es incorrecta")
        }
        // La versión en SQL ata la prueba de contraseña a la sesión incluso si hubo un cambio concurrente.
        return repositorio.vincular(actor, identidad)
    }

    suspend fun responderSesion(
        call: ApplicationCall,
        estado: HttpStatusCode,
        vinculacion: Boolean = false,
        autenticar: suspend () -> PostgresUser
    ) {
        call.response.headers.append(HttpHeaders.CacheControl, "no-store")
        try {
            val usuario = autenticar()
            val token = emitirJwt(usuario.id, usuario.role, usuario.versionToken)
            call.respond(estado, AuthLoginResponse(true, "Bienvenido, ${usuario.nombre}", token, usuario.toAuthDto()))
        } catch (e: RechazoGoogle) {
            call.respond(e.estado, AuthMessageResponse(false, e.message))
        } catch (e: SQLException) {
            val rechazo = when (e.sqlState) {
                "P1401", "P1405" -> RechazoGoogle(HttpStatusCode.Unauthorized, googleDenegado)
                "P1406" -> if (vinculacion) RechazoGoogle(HttpStatusCode.Forbidden, accesoDenegado)
                    else RechazoGoogle(HttpStatusCode.Unauthorized, googleDenegado)
                "P1402", "P1403", "P1404" -> RechazoGoogle(HttpStatusCode.Conflict, "No se pudo completar la operación con Google")
                "42501" -> RechazoGoogle(HttpStatusCode.Unauthorized, sesionInvalida)
                "22023" -> RechazoGoogle(HttpStatusCode.BadRequest, datosInvalidos)
                "40001", "40P01", "55P03" -> RechazoGoogle(HttpStatusCode.ServiceUnavailable, googleIndisponible)
                else -> throw e
            }
            call.respond(rechazo.estado, AuthMessageResponse(false, rechazo.message))
        }
    }

    private suspend fun verificar(token: String): IdentidadGoogleFirebase = when (val resultado = firebase.verificar(token)) {
        is ResultadoIdentidadFirebase.Verificada -> resultado.identidad
        ResultadoIdentidadFirebase.TokenInvalido -> throw RechazoGoogle(HttpStatusCode.Unauthorized, googleDenegado)
        ResultadoIdentidadFirebase.NoDisponible -> throw RechazoGoogle(HttpStatusCode.ServiceUnavailable, googleIndisponible)
    }

    private fun String.valido(): Boolean = codePointCount(0, length) in 1..100 && none { it.isISOControl() }
}

private class RechazoGoogle(val estado: HttpStatusCode, override val message: String) : RuntimeException(message)
private const val googleDenegado = "No se pudo iniciar una sesión con Google"
private const val googleIndisponible = "Autenticación con Google temporalmente no disponible"
private const val sesionInvalida = "Sesión inválida o expirada"
private const val accesoDenegado = "Acceso denegado"
private const val datosInvalidos = "Datos inválidos"
