package com.example.myapplication1

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import androidx.core.content.ContextCompat

data class Ubicacion(
    val latitud: Double,
    val longitud: Double
)

enum class UbicacionError {
    SIN_PERMISO,
    GPS_DESACTIVADO,
    NO_DISPONIBLE
}

fun obtenerUbicacionActual(
    context: Context,
    onResultado: (Ubicacion?) -> Unit
) {
    obtenerUbicacionConDiagnostico(context) { ubicacion, _ ->
        onResultado(ubicacion)
    }
}

fun obtenerUbicacionConDiagnostico(
    context: Context,
    onResultado: (Ubicacion?, UbicacionError?) -> Unit
): () -> Unit {
    val permisoPreciso = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.ACCESS_FINE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED

    val permisoAproximado = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.ACCESS_COARSE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED

    if (!permisoPreciso && !permisoAproximado) {
        onResultado(null, UbicacionError.SIN_PERMISO)
        return {}
    }

    val locationManager = context.getSystemService(
        Context.LOCATION_SERVICE
    ) as? LocationManager

    if (locationManager == null) {
        onResultado(null, UbicacionError.NO_DISPONIBLE)
        return {}
    }

    val proveedores = if (permisoPreciso) {
        listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER
        )
    } else {
        listOf(LocationManager.NETWORK_PROVIDER)
    }

    val habilitados = proveedores.filter { provider ->
        runCatching { locationManager.isProviderEnabled(provider) }.getOrDefault(false)
    }

    if (habilitados.isEmpty()) {
        onResultado(null, UbicacionError.GPS_DESACTIVADO)
        return {}
    }

    var cancelado = false
    var signalActivo: CancellationSignal? = null

    fun entregar(location: Location?) {
        if (cancelado) return
        val validada = location?.toUbicacionValida()
        if (validada != null) {
            onResultado(validada, null)
        } else {
            onResultado(null, UbicacionError.NO_DISPONIBLE)
        }
    }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        fun consultarIndice(index: Int) {
            if (cancelado) return
            if (index >= habilitados.size) {
                onResultado(null, UbicacionError.NO_DISPONIBLE)
                return
            }
            val signal = CancellationSignal()
            signalActivo = signal
            try {
                locationManager.getCurrentLocation(
                    habilitados[index],
                    signal,
                    context.mainExecutor
                ) { location ->
                    if (cancelado) return@getCurrentLocation
                    val validada = location?.toUbicacionValida()
                    if (validada != null) {
                        onResultado(validada, null)
                    } else {
                        consultarIndice(index + 1)
                    }
                }
            } catch (_: SecurityException) {
                onResultado(null, UbicacionError.SIN_PERMISO)
            } catch (_: IllegalArgumentException) {
                consultarIndice(index + 1)
            }
        }
        consultarIndice(0)
    } else {
        try {
            val location = habilitados.firstNotNullOfOrNull { provider ->
                locationManager.getLastKnownLocation(provider)?.takeIf { it.toUbicacionValida() != null }
            }
            entregar(location)
        } catch (_: SecurityException) {
            onResultado(null, UbicacionError.SIN_PERMISO)
        } catch (_: IllegalArgumentException) {
            onResultado(null, UbicacionError.NO_DISPONIBLE)
        }
    }

    return {
        cancelado = true
        signalActivo?.cancel()
    }
}

private fun Location.toUbicacionValida(): Ubicacion? {
    if (!latitude.isFinite() || !longitude.isFinite()) return null
    if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0) return null
    return Ubicacion(latitud = latitude, longitud = longitude)
}
