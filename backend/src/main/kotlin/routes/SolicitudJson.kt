package com.ecosuma.routes

import io.ktor.server.application.ApplicationCall
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.request.receive
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement

internal suspend inline fun <reified T> ApplicationCall.recibirJsonEstricto(): T {
    val cuerpo = receive<JsonObject>()
    return try {
        Json.decodeFromJsonElement<T>(cuerpo)
    } catch (_: SerializationException) {
        throw BadRequestException("El cuerpo de la petición no es válido")
    }
}
