package com.ecosuma.app.mobile.ui

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ecosuma.app.mobile.data.MobileCitizenResult.Failure
import com.ecosuma.app.mobile.data.MobileGoogleOperation
import com.ecosuma.app.mobile.data.MobileGoogleOutcome
import com.ecosuma.app.mobile.data.MobileGoogleUseCase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal data class MobileGoogleState(val busy: Boolean = false, val message: String? = null)

internal class MobileGoogleViewModel(
    private val google: MobileGoogleUseCase,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
) : ViewModel(scope) {
    private val mutable = MutableStateFlow(MobileGoogleState())
    val state = mutable.asStateFlow()
    private var job: Job? = null
    private var generation = 0

    val available get() = google.available

    fun start(context: Context, operation: MobileGoogleOperation, success: () -> Unit = {}) {
        if (state.value.busy) return
        val epoch = ++generation
        mutable.value = MobileGoogleState(busy = true)
        job = viewModelScope.launch {
            try {
                val result = google.run(context, operation)
                ensureActive()
                if (epoch != generation) return@launch
                val message = when (result) {
                    MobileGoogleOutcome.Done, MobileGoogleOutcome.Canceled -> null
                    MobileGoogleOutcome.Unavailable -> "Google no está configurado para esta app."
                    is MobileGoogleOutcome.Error -> when (result.failure) {
                        Failure.InvalidRequest -> "Revisa los datos ingresados."
                        Failure.Connection -> "No se pudo conectar. Puedes volver a intentarlo."
                        Failure.Conflict -> "No se pudo completar la operación con Google. Si tienes una cuenta, inicia sesión con contraseña."
                        Failure.Unauthorized -> if (operation is MobileGoogleOperation.Link)
                            "Vuelve a autenticarte con Google y comprueba que tu sesión sigue activa."
                            else "EcoSuma no autorizó el acceso con esta cuenta de Google."
                        Failure.Forbidden -> if (operation is MobileGoogleOperation.Link)
                            "No se autorizó la vinculación. Revisa la contraseña actual."
                            else "Esta cuenta no tiene acceso autorizado."
                        Failure.Server -> "El servicio de autenticación no está disponible."
                        else -> "No se pudo confirmar la operación."
                    }
                }
                mutable.value = MobileGoogleState(message = message)
                if (result == MobileGoogleOutcome.Done) success()
            } finally {
                if (epoch == generation && state.value.busy) mutable.value = MobileGoogleState()
            }
        }
    }

    fun abandon() {
        generation++
        job?.cancel()
        job = null
        mutable.value = MobileGoogleState()
    }
}
