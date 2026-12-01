package com.ecosuma.models

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive

@Serializable
data class CentroMaterial(
    val idMaterial: Long,
    val nombre: String,
    val puntosPorUnidad: JsonPrimitive,
    val activo: Boolean,
    val materialActivo: Boolean
)

@Serializable
data class ActualizarCentroRequest(
    val nombre: String,
    val direccion: String,
    val latitud: Double? = null,
    val longitud: Double? = null,
    val horario: String,
    val telefono: String
)

@Serializable
data class AgregarCentroMaterialRequest(val idMaterial: Long)

@Serializable
data class ActualizarCentroMaterialRequest(val activo: Boolean)
