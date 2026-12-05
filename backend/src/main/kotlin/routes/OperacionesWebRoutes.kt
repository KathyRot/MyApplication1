package com.ecosuma.routes

import com.ecosuma.data.ActorOperacion
import com.ecosuma.data.AsignarCentroRequest
import com.ecosuma.data.CentroAcopioRepository
import com.ecosuma.data.CiudadanoBusquedaDto
import com.ecosuma.data.CorreoWebDuplicado
import com.ecosuma.data.CrearEntregaWebRequest
import com.ecosuma.data.CrearUsuarioWebRequest
import com.ecosuma.data.EntregasWebRepository
import com.ecosuma.data.EstadoEntrega
import com.ecosuma.data.FiltrosEntregasWeb
import com.ecosuma.data.GuardarMaterialRequest
import com.ecosuma.data.MaterialRepository
import com.ecosuma.data.RechazarEntregaRequest
import com.ecosuma.data.UsuariosWebRepository
import com.ecosuma.database.SecurityJdbc
import com.ecosuma.models.ActualizarCentroRequest
import com.ecosuma.models.Role
import com.ecosuma.security.BusquedaCiudadanosRateLimit
import com.ecosuma.security.JwtService
import com.ecosuma.security.PasswordService
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import io.ktor.server.request.receive
import io.ktor.server.response.header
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

internal fun Route.operacionesWebRoutes(
    jdbc: SecurityJdbc = SecurityJdbc(),
    limiteBusqueda: BusquedaCiudadanosRateLimit = BusquedaCiudadanosRateLimit(
        System.getenv("ECOSUMA_BUSQUEDA_CIUDADANOS_POR_MINUTO")?.toInt() ?: 30
    )
) {
    val usuarios = UsuariosWebRepository(jdbc)
    val centros = CentroAcopioRepository(jdbc)
    val materiales = MaterialRepository(jdbc)
    val entregas = EntregasWebRepository(jdbc)

    authenticate("auth-web-jwt") {
        route("/api/web/admin") {
            get("/centros-acopio") {
                call.operacionAutenticada(Role.ADMINISTRADOR) { actor ->
                    respond(centros.consultarParaAdministracion(actor))
                }
            }
            post("/centros-acopio") {
                call.operacionAutenticada(Role.ADMINISTRADOR) { actor ->
                    val datos = receive<ActualizarCentroRequest>()
                    if (!datos.validos()) entradaInvalida("Datos del centro inválidos")
                    respond(HttpStatusCode.Created, centros.crear(actor, datos))
                }
            }
            get("/materiales") {
                call.operacionAutenticada(Role.ADMINISTRADOR) { actor ->
                    respond(materiales.consultarParaAdministracion(actor))
                }
            }
            post("/materiales") {
                call.operacionAutenticada(Role.ADMINISTRADOR) { actor ->
                    val datos = receive<GuardarMaterialRequest>()
                    respond(HttpStatusCode.Created, materiales.guardar(actor, null, datos, tarifaMaterial(datos)))
                }
            }
            put("/materiales/{id}") {
                call.operacionAutenticada(Role.ADMINISTRADOR) { actor ->
                    val id = idPositivo(parameters["id"]) ?: entradaInvalida("Falta el ID del material")
                    val datos = receive<GuardarMaterialRequest>()
                    respond(materiales.guardar(actor, id, datos, tarifaMaterial(datos)))
                }
            }
            get("/ciudadanos") {
                call.operacionAutenticada(Role.ADMINISTRADOR) { actor ->
                    consultarUsuarios(usuarios, actor, Role.CIUDADANO)
                }
            }
            get("/personal-acopio") {
                call.operacionAutenticada(Role.ADMINISTRADOR) { actor ->
                    consultarUsuarios(usuarios, actor, Role.ACOPIO)
                }
            }
            post("/personal-acopio") {
                call.operacionAutenticada(Role.ADMINISTRADOR) { actor ->
                    crearUsuario(usuarios, Role.ACOPIO, actor)
                }
            }
            put("/personal-acopio/{id}/centro") {
                call.operacionAutenticada(Role.ADMINISTRADOR) { actor ->
                    val id = idPositivo(parameters["id"]) ?: entradaInvalida("Falta el ID del trabajador")
                    val datos = receive<AsignarCentroRequest>()
                    if (datos.idCentro <= 0) entradaInvalida("ID de centro inválido")
                    respond(usuarios.asignarCentro(actor, id, datos.idCentro))
                }
            }
            get("/entregas") {
                call.operacionAutenticada(Role.ADMINISTRADOR) { actor ->
                    respond(entregas.consultar(actor, filtrosEntregas(administrador = true), incluirColonia = true))
                }
            }
        }

        route("/api/web/acopio") {
            get("/centros-acopio") {
                call.operacionAutenticada(Role.ACOPIO) {
                    respond(centros.obtenerTodos())
                }
            }
            get("/ciudadanos") {
                call.operacionAutenticada(Role.ACOPIO) { actor ->
                    val segundos = limiteBusqueda.segundosParaReintentar(actor.id)
                    if (segundos != null) {
                        response.header(HttpHeaders.RetryAfter, segundos.toString())
                        errorWeb(HttpStatusCode.TooManyRequests, "Límite de búsquedas alcanzado")
                        return@operacionAutenticada
                    }
                    val query = request.queryParameters
                    val id = idPositivo(query["id"])
                    val nombre = nombreBusqueda(query["nombre"])
                    if ((id == null) == (nombre == null)) entradaInvalida("Indica id o nombre")
                    if (nombre != null && nombre.codePointCount(0, nombre.length) < 3) {
                        entradaInvalida("Indica un nombre de al menos tres caracteres")
                    }
                    respond(usuarios.buscarCiudadanos(actor, id, nombre, idPositivo(query["despuesDeId"]),
                        limitePagina(query["limite"], predeterminado = 50)))
                }
            }
            post("/ciudadanos") {
                call.operacionAutenticada(Role.ACOPIO) { actor ->
                    crearUsuario(usuarios, Role.CIUDADANO, actor)
                }
            }
            get("/entregas") {
                call.operacionAutenticada(Role.ACOPIO, centroIndisponible = true) { actor ->
                    respond(entregas.consultar(actor, filtrosEntregas(administrador = false), incluirColonia = false))
                }
            }
            post("/entregas") {
                call.operacionAutenticada(Role.ACOPIO, HttpStatusCode.UnprocessableEntity) { actor ->
                    val datos = receive<CrearEntregaWebRequest>()
                    if (datos.idCiudadano <= 0 || datos.idMaterial <= 0) {
                        entradaInvalida("ID de ciudadano o material inválido")
                    }
                    val cantidad = cantidadEntrega(datos.cantidad) ?: entradaInvalida("Cantidad decimal positiva requerida")
                    respond(HttpStatusCode.Created, entregas.registrar(actor, datos, cantidad))
                }
            }
            put("/entregas/{id}/rechazar") {
                call.operacionAutenticada(Role.ACOPIO) { actor ->
                    val id = idPositivo(parameters["id"]) ?: entradaInvalida("Falta el ID de la entrega")
                    val datos = receive<RechazarEntregaRequest>()
                    respond(entregas.resolver(actor, id, motivoRequerido(datos.motivo)))
                }
            }
            put("/entregas/{id}/confirmar") {
                call.operacionAutenticada(Role.ACOPIO, HttpStatusCode.UnprocessableEntity) { actor ->
                    val id = idPositivo(parameters["id"]) ?: entradaInvalida("Falta el ID de la entrega")
                    respond(entregas.resolver(actor, id))
                }
            }
        }
    }
}

private fun nombreBusqueda(valor: String?): String? = valor?.trim()?.also {
    if (it.isEmpty() || it.length > 150) entradaInvalida("Nombre de búsqueda inválido")
}

private suspend fun ApplicationCall.consultarUsuarios(
    repository: UsuariosWebRepository,
    actor: ActorOperacion,
    rol: Role
) {
    val query = request.queryParameters
    respond(repository.consultar(actor, rol, idPositivo(query["id"]), nombreBusqueda(query["nombre"]),
        idPositivo(query["despuesDeId"]), limitePagina(query["limite"])))
}

private suspend fun ApplicationCall.crearUsuario(
    repository: UsuariosWebRepository,
    rol: Role,
    actor: ActorOperacion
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
    val usuario = try {
        repository.crear(actor, datos, hash, rol)
    } catch (error: SQLException) {
        if (error.sqlState != "P0002") throw error
        if (rol == Role.ACOPIO) errorWeb(HttpStatusCode.NotFound, "Centro activo no encontrado")
        else sinCentroAsignado()
        return
    }
    if (rol == Role.CIUDADANO) {
        respond(HttpStatusCode.Created, CiudadanoBusquedaDto(usuario.id, usuario.nombre, usuario.apellido))
    } else {
        respond(HttpStatusCode.Created, usuario)
    }
}

private fun tarifaMaterial(datos: GuardarMaterialRequest): BigDecimal {
    if (datos.nombre.isBlank() || datos.unidadMedida.isBlank()) entradaInvalida("Datos del material inválidos")
    return decimalPositivoOCero(datos.puntosPorUnidad)
        ?.takeIf { it.stripTrailingZeros().scale() <= 2 }
        ?: entradaInvalida("Tarifa decimal no negativa con hasta dos decimales requerida")
}

private val formatoCorreo = Regex("""[^\s@]+@[^\s@]+\.[^\s@]+""")
private val formatoCantidad = Regex("""[0-9]+(?:\.[0-9]+)?""")

private fun decimalPositivoOCero(valor: JsonPrimitive): BigDecimal? {
    if (valor.isString || valor.content.length > 128 || !formatoCantidad.matches(valor.content)) return null
    return valor.content.toBigDecimalOrNull()
}

internal fun cantidadEntrega(valor: JsonPrimitive): BigDecimal? =
    decimalPositivoOCero(valor)?.takeIf { it.signum() > 0 }

private fun ApplicationCall.filtrosEntregas(administrador: Boolean): FiltrosEntregasWeb {
    val query = request.queryParameters
    if (!administrador && "idCentro" in query.names()) entradaInvalida("El centro se obtiene de la cuenta autenticada")
    val desde = fecha(query["desde"])
    val hasta = fecha(query["hasta"])
    if (desde != null && hasta != null && !desde.isBefore(hasta)) entradaInvalida("Intervalo inválido")
    return FiltrosEntregasWeb(
        idPositivo(query["idCentro"]), idPositivo(query["idCiudadano"]), estadoEntrega(query["estado"]), desde, hasta,
        idPositivo(query["antesDeId"]), limitePagina(query["limite"])
    )
}

internal fun estadoEntrega(valor: String?): EstadoEntrega? = valor?.let {
    EstadoEntrega.entries.firstOrNull { estado -> estado.name == it } ?: entradaInvalida("Estado inválido")
}

internal fun limitePagina(valor: String?, predeterminado: Int = 100): Int = valor?.let {
    it.toIntOrNull()?.takeIf { limite -> limite in 1..100 } ?: entradaInvalida("Límite inválido")
} ?: predeterminado

internal suspend fun ApplicationCall.operacionAutenticada(
    rol: Role,
    restriccion: HttpStatusCode = HttpStatusCode.BadRequest,
    centroIndisponible: Boolean = false,
    operacion: suspend ApplicationCall.(ActorOperacion) -> Unit
) = operacionWeb(rol, restriccion) { id ->
    val version = requireNotNull(principal<JWTPrincipal>()?.payload?.getClaim(JwtService.TOKEN_VERSION_CLAIM)?.asLong())
    try {
        operacion(ActorOperacion(id, version))
    } catch (error: SQLException) {
        if (centroIndisponible && error.sqlState == "P0002") sinCentroAsignado() else throw error
    }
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
