package com.ecosuma.routes

import com.ecosuma.data.AsignarCentroRequest
import com.ecosuma.data.BeneficioRepository
import com.ecosuma.data.CentroAcopioRepository
import com.ecosuma.data.CiudadanoBusquedaDto
import com.ecosuma.data.CorreoWebDuplicado
import com.ecosuma.data.CrearEntregaWebRequest
import com.ecosuma.data.CrearUsuarioWebRequest
import com.ecosuma.data.EntregasWebRepository
import com.ecosuma.data.ErrorEntregaWeb
import com.ecosuma.data.EstadoEntrega
import com.ecosuma.data.FiltrosEntregasWeb
import com.ecosuma.data.RechazarEntregaRequest
import com.ecosuma.data.MaterialRepository
import com.ecosuma.data.UsuariosWebRepository
import com.ecosuma.models.ActualizarCentroRequest
import com.ecosuma.models.Role
import com.ecosuma.security.PasswordService
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.auth.authenticate
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import java.math.BigDecimal
import java.sql.SQLException
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive

fun Route.operacionesWebRoutes() {
    val usuarios = UsuariosWebRepository()
    val centros = CentroAcopioRepository()
    val materiales = MaterialRepository()
    val beneficios = BeneficioRepository()
    val entregas = EntregasWebRepository()

    authenticate("auth-web-jwt") {
        route("/api/web/admin") {
            get("/centros-acopio") {
                call.operacionWeb(Role.ADMINISTRADOR) {
                    respond(withContext(Dispatchers.IO) { centros.obtenerTodos(soloActivos = false) })
                }
            }
            post("/centros-acopio") {
                call.operacionWeb(Role.ADMINISTRADOR) {
                    val datos = receive<ActualizarCentroRequest>()
                    if (!datos.validos()) entradaInvalida("Datos del centro inválidos")
                    respond(HttpStatusCode.Created, withContext(Dispatchers.IO) { centros.crear(datos) })
                }
            }
            get("/materiales") {
                call.operacionWeb(Role.ADMINISTRADOR) {
                    respond(withContext(Dispatchers.IO) { materiales.consultarParaAdministracion() })
                }
            }
            get("/ciudadanos") {
                call.operacionWeb(Role.ADMINISTRADOR) {
                    consultarUsuarios(usuarios, Role.CIUDADANO, soloActivos = false)
                }
            }
            get("/personal-acopio") {
                call.operacionWeb(Role.ADMINISTRADOR) {
                    consultarUsuarios(usuarios, Role.ACOPIO, soloActivos = false)
                }
            }
            post("/personal-acopio") {
                call.operacionWeb(Role.ADMINISTRADOR) { idAdministrador ->
                    crearUsuario(usuarios, Role.ACOPIO, idAdministrador)
                }
            }
            put("/personal-acopio/{id}/centro") {
                call.operacionWeb(Role.ADMINISTRADOR) {
                    val id = idPositivo(parameters["id"]) ?: entradaInvalida("Falta el ID del trabajador")
                    val datos = receive<AsignarCentroRequest>()
                    if (datos.idCentro <= 0) entradaInvalida("ID de centro inválido")
                    val usuario = usuarios.asignarCentro(id, datos.idCentro)
                    if (usuario == null) {
                        errorWeb(HttpStatusCode.NotFound, "Trabajador o centro activo no encontrado")
                    } else {
                        respond(usuario)
                    }
                }
            }
            get("/entregas") {
                call.operacionWeb(Role.ADMINISTRADOR) {
                    respond(checkNotNull(entregas.consultar(filtrosEntregas(administrador = true), null)))
                }
            }
        }

        route("/api/web/acopio") {
            get("/centros-acopio") {
                call.operacionWeb(Role.ACOPIO) {
                    respond(withContext(Dispatchers.IO) { centros.obtenerTodos() })
                }
            }
            get("/beneficios") {
                call.operacionWeb(Role.ACOPIO) {
                    listarBeneficios(beneficios, it, soloDisponibles = true)
                }
            }
            get("/ciudadanos") {
                call.operacionWeb(Role.ACOPIO) {
                    consultarUsuarios(usuarios, Role.CIUDADANO, soloActivos = true)
                }
            }
            post("/ciudadanos") {
                call.operacionWeb(Role.ACOPIO) { idTrabajador ->
                    crearUsuario(usuarios, Role.CIUDADANO, idTrabajador)
                }
            }
            get("/entregas") {
                call.operacionWeb(Role.ACOPIO) { idTrabajador ->
                    val resultado = entregas.consultar(filtrosEntregas(administrador = false), idTrabajador)
                    if (resultado == null) sinCentroAsignado() else respond(resultado)
                }
            }
            post("/entregas") {
                call.operacionWeb(Role.ACOPIO) { idTrabajador ->
                    val datos = receive<CrearEntregaWebRequest>()
                    if (datos.idCiudadano <= 0 || datos.idMaterial <= 0) {
                        entradaInvalida("ID de ciudadano o material inválido")
                    }
                    val cantidad = cantidadEntrega(datos.cantidad) ?: entradaInvalida("Cantidad decimal positiva requerida")
                    val entrega = entregas.registrar(idTrabajador, datos, cantidad)
                    if (entrega == null) sinCentroAsignado() else respond(HttpStatusCode.Created, entrega)
                }
            }
            put("/entregas/{id}/rechazar") {
                call.operacionWeb(Role.ACOPIO) { idTrabajador ->
                    val id = idPositivo(parameters["id"]) ?: entradaInvalida("Falta el ID de la entrega")
                    val datos = receive<RechazarEntregaRequest>()
                    respond(entregas.resolver(idTrabajador, id, motivoRequerido(datos.motivo)))
                }
            }
            put("/entregas/{id}/confirmar") {
                call.operacionWeb(Role.ACOPIO, restriccion = HttpStatusCode.UnprocessableEntity) { idTrabajador ->
                    val id = idPositivo(parameters["id"]) ?: entradaInvalida("Falta el ID de la entrega")
                    respond(entregas.resolver(idTrabajador, id))
                }
            }
        }
    }
}

private suspend fun ApplicationCall.consultarUsuarios(
    repository: UsuariosWebRepository,
    rol: Role,
    soloActivos: Boolean
) {
    val query = request.queryParameters
    val id = idPositivo(query["id"])
    val nombre = query["nombre"]?.trim()
    if (nombre != null && (nombre.isEmpty() || nombre.length > 150)) entradaInvalida("Nombre de búsqueda inválido")
    if (soloActivos && id == null && nombre == null) entradaInvalida("Indica id o nombre")
    val resultado = repository.consultar(rol, id, nombre, soloActivos, idPositivo(query["despuesDeId"]))
    if (soloActivos) {
        respond(resultado.map { CiudadanoBusquedaDto(it.id, it.nombre, it.apellido) })
    } else {
        respond(resultado)
    }
}

private suspend fun ApplicationCall.crearUsuario(
    repository: UsuariosWebRepository,
    rol: Role,
    idActor: Long
) {
    val datos = receive<CrearUsuarioWebRequest>()
    if (datos.nombre.isBlank() || datos.apellido.isBlank() ||
        datos.correo.trim().length > 254 || !formatoCorreo.matches(datos.correo.trim()) ||
        !PasswordService.isValidPassword(datos.password) ||
        (rol == Role.ACOPIO && (datos.idCentro == null || datos.idCentro <= 0)) ||
        (rol == Role.CIUDADANO && datos.idCentro != null)
    ) {
        entradaInvalida("Datos de usuario, contraseña o centro inválidos")
    }
    val hash = withContext(Dispatchers.Default) { PasswordService.hash(datos.password) }
    val usuario = repository.crear(datos, hash, rol, idActor)
    when {
        usuario != null && rol == Role.CIUDADANO ->
            respond(HttpStatusCode.Created, CiudadanoBusquedaDto(usuario.id, usuario.nombre, usuario.apellido))
        usuario != null -> respond(HttpStatusCode.Created, usuario)
        rol == Role.ACOPIO -> errorWeb(HttpStatusCode.NotFound, "Centro activo no encontrado")
        else -> sinCentroAsignado()
    }
}

private val formatoCorreo = Regex("""[^\s@]+@[^\s@]+\.[^\s@]+""")
private val formatoCantidad = Regex("""[0-9]+(?:\.[0-9]+)?""")

internal fun cantidadEntrega(valor: JsonPrimitive): BigDecimal? {
    if (valor.isString || valor.content.length > 128 || !formatoCantidad.matches(valor.content)) return null
    return valor.content.toBigDecimalOrNull()?.takeIf { it.signum() > 0 }
}

private fun ApplicationCall.filtrosEntregas(administrador: Boolean): FiltrosEntregasWeb {
    val query = request.queryParameters
    if (!administrador && "idCentro" in query.names()) entradaInvalida("El centro se obtiene de la cuenta autenticada")
    val estado = query["estado"]?.let { valor ->
        EstadoEntrega.entries.firstOrNull { it.name == valor } ?: entradaInvalida("Estado inválido")
    }
    val desde = fecha(query["desde"])
    val hasta = fecha(query["hasta"])
    if (desde != null && hasta != null && !desde.isBefore(hasta)) entradaInvalida("Intervalo inválido")
    return FiltrosEntregasWeb(
        idPositivo(query["idCentro"]), idPositivo(query["idCiudadano"]), estado, desde, hasta,
        idPositivo(query["antesDeId"])
    )
}

internal fun fecha(valor: String?): OffsetDateTime? = valor?.let {
    try {
        OffsetDateTime.parse(it)
    } catch (_: DateTimeParseException) {
        entradaInvalida("Fecha inválida. Usa ISO 8601 con desplazamiento horario")
    }
}

internal fun idPositivo(valor: String?): Long? = valor?.let {
    it.toLongOrNull()?.takeIf { id -> id > 0 } ?: entradaInvalida("Identificador inválido")
}

private class EntradaWebInvalida(message: String) : RuntimeException(message)

internal fun entradaInvalida(mensaje: String): Nothing = throw EntradaWebInvalida(mensaje)

internal suspend fun ApplicationCall.errorWeb(status: HttpStatusCode, mensaje: String) {
    respond(status, mapOf("error" to mensaje))
}

internal suspend fun ApplicationCall.operacionWeb(
    rol: Role,
    restriccion: HttpStatusCode = HttpStatusCode.BadRequest,
    operacion: suspend ApplicationCall.(Long) -> Unit
) {
    val idUsuario = usuarioWeb(rol) ?: return
    try {
        operacion(idUsuario)
    } catch (e: EntradaWebInvalida) {
        errorWeb(HttpStatusCode.BadRequest, requireNotNull(e.message))
    } catch (_: CorreoWebDuplicado) {
        errorWeb(HttpStatusCode.Conflict, "El correo ya está registrado")
    } catch (e: ErrorEntregaWeb) {
        when (e.motivo) {
            ErrorEntregaWeb.Motivo.CIUDADANO -> errorWeb(HttpStatusCode.NotFound, "Ciudadano activo no encontrado")
            ErrorEntregaWeb.Motivo.MATERIAL -> errorWeb(HttpStatusCode.UnprocessableEntity, "Material no aceptado por el centro")
            ErrorEntregaWeb.Motivo.CANTIDAD -> errorWeb(HttpStatusCode.BadRequest, "Cantidad con precisión no admitida")
        }
    } catch (e: SQLException) {
        when (e.sqlState) {
            "42501" -> errorWeb(HttpStatusCode.Forbidden, "Operación fuera de tu ámbito autorizado")
            "P0002" -> errorWeb(HttpStatusCode.NotFound, "Recurso no encontrado")
            "P0501" -> errorWeb(HttpStatusCode.Conflict, "La entrega histórica no tiene tarifa verificable")
            "55000" -> errorWeb(HttpStatusCode.Conflict, "La entrega ya fue resuelta")
            "P0601" -> errorWeb(HttpStatusCode.Conflict, "Saldo de EcoPuntos insuficiente")
            "P0602" -> errorWeb(HttpStatusCode.Conflict, "Existencias insuficientes")
            "P0603" -> errorWeb(HttpStatusCode.Conflict, "Beneficio inactivo")
            "P0604" -> errorWeb(HttpStatusCode.Conflict, "La clave de idempotencia corresponde a otro beneficio")
            "P0605" -> errorWeb(HttpStatusCode.Conflict, "Estado del canje incompatible")
            "P0606" -> errorWeb(HttpStatusCode.Conflict, "El canje ya venció")
            "23505", "23503" -> errorWeb(HttpStatusCode.Conflict, "La operación entra en conflicto con datos existentes")
            "23514" -> errorWeb(restriccion, "La operación no cumple las condiciones requeridas")
            "22001", "22003", "22008", "22023" ->
                errorWeb(HttpStatusCode.BadRequest, "Datos o condiciones fuera de los límites admitidos")
            else -> {
                application.environment.log.error("Operación web de PostgreSQL fallida. SQLSTATE={}", e.sqlState)
                errorWeb(HttpStatusCode.InternalServerError, "No se pudo completar la operación")
            }
        }
    }
}
