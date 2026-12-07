package com.example.myapplication1

import android.Manifest
import android.content.Intent
import com.ecosuma.app.mobile.MobilePushEvents
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.ecosuma.app.MapaBridge
import com.ecosuma.app.UbicacionBridge
import com.ecosuma.app.mobile.MobileApp
import com.ecosuma.app.mobile.data.MobileLocationBridge
import com.ecosuma.app.mobile.data.MobileLocationFailure
import com.ecosuma.app.mobile.data.MobileLocationOutcome
import com.ecosuma.app.mobile.screens.MobileMapBridge

class MainActivity : ComponentActivity() {

    private var callbackUbicacion: ((Double, Double) -> Unit)? = null
    private var callbackErrorUbicacion: ((String) -> Unit)? = null
    private var pendingMobileLocation: ((MobileLocationOutcome) -> Unit)? = null
    private var activeLocationCancel: (() -> Unit)? = null

    private val solicitarPermisosUbicacion =
        registerForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions()
        ) { permisos ->
            val preciso = permisos[Manifest.permission.ACCESS_FINE_LOCATION] == true
            val aproximado = permisos[Manifest.permission.ACCESS_COARSE_LOCATION] == true

            if (preciso || aproximado) {
                consultarUbicacionLegacy()
                consultarUbicacionMobile()
            } else {
                callbackUbicacion = null
                callbackErrorUbicacion?.invoke("No se concedió permiso de ubicación.")
                callbackErrorUbicacion = null
                pendingMobileLocation?.invoke(
                    MobileLocationOutcome.Failure(MobileLocationFailure.PermissionDenied)
                )
                pendingMobileLocation = null
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge()

        // Compatibilidad con commonMain
        UbicacionBridge.solicitarUbicacion = { callback ->
            callbackUbicacion = callback
            callbackErrorUbicacion = null
            pedirPermisosUbicacion()
        }

        UbicacionBridge.solicitarUbicacionConError = { callback, onError ->
            callbackUbicacion = callback
            callbackErrorUbicacion = onError
            pedirPermisosUbicacion()
        }

        MapaBridge.mostrarMapa = {
            MapaOpenStreetMap()
        }

        // Integración definitiva del módulo móvil de EcoSuma
        MobileLocationBridge.requestLocation = { onOutcome ->
            activeLocationCancel?.invoke()
            var cancelled = false
            pendingMobileLocation = { outcome ->
                if (!cancelled) {
                    onOutcome(outcome)
                }
            }
            if (tienePermisoUbicacion()) {
                consultarUbicacionMobile()
            } else {
                solicitarPermisosUbicacion.launch(
                    arrayOf(
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION
                    )
                )
            }
            val cancel: () -> Unit = {
                cancelled = true
                pendingMobileLocation = null
                activeLocationCancel?.invoke()
                activeLocationCancel = null
            }
            cancel
        }

        MobileMapBridge.renderMap = { props ->
            MobileCentersOsmdroidMap(props = props)
        }

        setContent {
            MobileApp(mobileAndroidServices(applicationContext), MainActivity::class.java)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == MobilePushEvents.OPEN_ACTION || intent.hasExtra("google.message_id")) {
            intent.getStringExtra(MobilePushEvents.PUBLIC_ID)?.let(MobilePushEvents::onOpen)
            intent.removeExtra(MobilePushEvents.PUBLIC_ID)
        }
    }

    private fun tienePermisoUbicacion(): Boolean {
        val preciso = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val aproximado = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return preciso || aproximado
    }

    private fun pedirPermisosUbicacion() {
        if (tienePermisoUbicacion()) {
            consultarUbicacionLegacy()
        } else {
            solicitarPermisosUbicacion.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    private fun consultarUbicacionLegacy() {
        val okCallback = callbackUbicacion ?: return
        val errorCallback = callbackErrorUbicacion
        obtenerUbicacionConDiagnostico(this) { ubicacion, error ->
            if (ubicacion != null) {
                okCallback.invoke(ubicacion.latitud, ubicacion.longitud)
            } else {
                errorCallback?.invoke(
                    when (error) {
                        UbicacionError.SIN_PERMISO -> "No se concedió permiso de ubicación."
                        UbicacionError.GPS_DESACTIVADO -> "La ubicación del dispositivo está desactivada."
                        UbicacionError.NO_DISPONIBLE, null -> "No se pudo obtener la ubicación actual."
                    }
                )
            }
            callbackUbicacion = null
            callbackErrorUbicacion = null
        }
    }

    private fun consultarUbicacionMobile() {
        if (pendingMobileLocation == null) return
        activeLocationCancel = obtenerUbicacionConDiagnostico(this) { ubicacion, error ->
            activeLocationCancel = null
            val target = pendingMobileLocation
            pendingMobileLocation = null
            if (target == null) return@obtenerUbicacionConDiagnostico
            if (ubicacion != null) {
                target.invoke(MobileLocationOutcome.Success(ubicacion.latitud, ubicacion.longitud))
            } else {
                val reason = when (error) {
                    UbicacionError.SIN_PERMISO -> MobileLocationFailure.PermissionDenied
                    UbicacionError.GPS_DESACTIVADO -> MobileLocationFailure.GpsDisabled
                    UbicacionError.NO_DISPONIBLE, null -> MobileLocationFailure.Unavailable
                }
                target.invoke(MobileLocationOutcome.Failure(reason))
            }
        }
    }

    override fun onDestroy() {
        activeLocationCancel?.invoke()
        activeLocationCancel = null
        pendingMobileLocation = null
        callbackUbicacion = null
        callbackErrorUbicacion = null
        UbicacionBridge.solicitarUbicacion = null
        UbicacionBridge.solicitarUbicacionConError = null
        MapaBridge.mostrarMapa = null
        MobileMapBridge.renderMap = null
        MobileLocationBridge.requestLocation = { onResult ->
            onResult(MobileLocationOutcome.Failure(MobileLocationFailure.Unsupported))
            val noop: () -> Unit = {}
            noop
        }
        super.onDestroy()
    }
}
