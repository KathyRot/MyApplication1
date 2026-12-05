package com.ecosuma.routes

import com.ecosuma.data.MaterialRepository
import com.ecosuma.data.CentroMaterialRepository
import com.ecosuma.database.SecurityJdbc
import io.ktor.http.HttpStatusCode
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.route

internal fun Route.materialRoutes(jdbc: SecurityJdbc = SecurityJdbc()) {

    val repository = MaterialRepository(jdbc)
    val centroMateriales = CentroMaterialRepository(jdbc)

    route("/api/materiales") {

        // Consultar todos los materiales disponibles
        get {
            call.respond(
                HttpStatusCode.OK,
                repository.obtenerTodos()
            )
        }

        // Consultar un material por su ID
        get("/{id}") {

            val id = call.parameters["id"]?.toIntOrNull()

            if (id == null) {
                call.respond(
                    HttpStatusCode.BadRequest,
                    mapOf("error" to "El ID debe ser un número válido")
                )
                return@get
            }

            val material = repository.buscarPorId(id)

            if (material == null) {
                call.respond(
                    HttpStatusCode.NotFound,
                    mapOf("error" to "Material no encontrado")
                )
                return@get
            }

            call.respond(HttpStatusCode.OK, material)
        }

        get("/{id}/centros-acopio") {
            val id = call.parameters["id"]?.toLongOrNull()
            if (id == null || id <= 0) {
                call.respond(HttpStatusCode.BadRequest, mapOf("error" to "ID de material inválido"))
                return@get
            }
            val centros = centroMateriales.centrosPublicos(id)
            if (centros == null) {
                call.respond(HttpStatusCode.NotFound, mapOf("error" to "Material no encontrado"))
                return@get
            }
            call.respond(centros)
        }
    }
}
