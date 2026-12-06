package com.ecosuma.models

import kotlinx.serialization.Serializable

@Serializable
internal data class Personalizacion(
    val personajeId: String,
    val nombre: String?,
    val tonoId: String,
    val fondoId: String,
    val equipadoIds: List<String>,
    val conjuntoId: String?,
    val revision: Long
)

@Serializable
internal class ActualizarPersonalizacionRequest(
    val personajeId: String,
    val nombre: String? = null,
    val tonoId: String,
    val fondoId: String,
    val equipadoIds: List<String>,
    val conjuntoId: String? = null,
    val revisionEsperada: Long
)
