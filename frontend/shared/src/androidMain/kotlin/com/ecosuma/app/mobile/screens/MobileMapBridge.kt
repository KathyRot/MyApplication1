package com.ecosuma.app.mobile.screens

import androidx.compose.runtime.Composable

data class MobileMapCenter(
    val id: Long,
    val name: String,
    val address: String,
    val latitude: Double,
    val longitude: Double,
    val distanceKm: Double? = null
)

data class MobileMapProps(
    val centers: List<MobileMapCenter>,
    val selectedCenterId: Long?,
    val userLatitude: Double?,
    val userLongitude: Double?,
    val onSelectCenter: (Long) -> Unit
)

object MobileMapBridge {
    var renderMap: (@Composable (MobileMapProps) -> Unit)? = null
}
