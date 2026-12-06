package com.ecosuma.routes

import com.ecosuma.data.ActorOperacion
import com.ecosuma.data.CentroPersonalizacionInactivo
import com.ecosuma.data.PersonalizacionRepository
import com.ecosuma.data.PostgresUserRepository
import com.ecosuma.data.SesionPersonalizacionInvalida
import com.ecosuma.database.SecurityJdbc
import com.ecosuma.models.ActualizarPersonalizacionRequest
import com.ecosuma.models.AuthMessageResponse
import com.ecosuma.models.Personalizacion
import com.ecosuma.models.Role
import com.ecosuma.security.JwtService
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.put
import io.ktor.server.response.respond
import java.sql.SQLException

internal fun Route.personalizacionRoutes(jdbc: SecurityJdbc = SecurityJdbc()) {
    val repositorio = PersonalizacionRepository(jdbc)
    val usuarios = PostgresUserRepository(jdbc)
    authenticate("auth-jwt", "auth-web-jwt") {
        get("/api/perfil/personalizacion") {
            call.personalizacion(usuarios) { repositorio.obtener(it.actor, it.rol) }
        }
        put("/api/perfil/personalizacion") {
            call.personalizacion(usuarios) {
                repositorio.actualizar(it.actor, it.rol, call.recibirJsonEstricto<ActualizarPersonalizacionRequest>())
            }
        }
    }
}

internal data class SesionPerfil(val actor: ActorOperacion, val rol: Role)

internal fun ApplicationCall.sesionPerfil(): SesionPerfil? {
    val jwt = principal<JWTPrincipal>()?.payload ?: return null
    val id = jwt.subject?.toLongOrNull()?.takeIf { it > 0 } ?: return null
    val version = jwt.getClaim(JwtService.TOKEN_VERSION_CLAIM).asLong()?.takeIf { it >= 0 } ?: return null
    val rol = Role.entries.firstOrNull { it.name == jwt.getClaim("role").asString() } ?: return null
    return SesionPerfil(ActorOperacion(id, version), rol)
}

private suspend fun ApplicationCall.personalizacion(
    usuarios: PostgresUserRepository,
    operacion: suspend (SesionPerfil) -> Personalizacion
) {
    response.headers.append(HttpHeaders.CacheControl, "no-store")
    val sesion = sesionPerfil()
    if (sesion == null) {
        respond(HttpStatusCode.Unauthorized, AuthMessageResponse(false, "Sesión inválida o expirada"))
        return
    }
    if (!request.queryParameters.isEmpty()) {
        respond(HttpStatusCode.BadRequest, AuthMessageResponse(false, "Parámetros no admitidos"))
        return
    }
    try {
        respond(operacion(sesion))
    } catch (_: SesionPersonalizacionInvalida) {
        respond(HttpStatusCode.Unauthorized, AuthMessageResponse(false, "Sesión inválida o expirada"))
    } catch (_: CentroPersonalizacionInactivo) {
        respond(HttpStatusCode.Forbidden, AuthMessageResponse(false, "Se requiere un centro de acopio activo"))
    } catch (e: SQLException) {
        val (estado, mensaje) = when (e.sqlState) {
            "42501" -> if (usuarios.verificarSesion(sesion.actor.id, sesion.rol.name, sesion.actor.version)) {
                HttpStatusCode.Forbidden to "Acceso denegado"
            } else HttpStatusCode.Unauthorized to "Sesión inválida o expirada"
            "22023", "22021" -> HttpStatusCode.BadRequest to "Datos inválidos"
            "P1501" -> HttpStatusCode.Conflict to "La revisión cambió. Consulta la personalización nuevamente"
            "P1502" -> HttpStatusCode.BadRequest to "Equipamiento inválido"
            "40001", "40P01", "55P03" -> HttpStatusCode.ServiceUnavailable to "Operación temporalmente no disponible"
            else -> throw e
        }
        respond(estado, AuthMessageResponse(false, mensaje))
    }
}
