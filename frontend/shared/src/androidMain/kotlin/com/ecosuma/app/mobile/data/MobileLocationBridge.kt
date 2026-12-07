package com.ecosuma.app.mobile.data

import com.ecosuma.app.mobile.domain.MobileGeoPoint
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

enum class MobileLocationFailure {
    PermissionDenied,
    GpsDisabled,
    Unavailable,
    Unsupported
}

sealed interface MobileLocationOutcome {
    data class Success(val latitude: Double, val longitude: Double) : MobileLocationOutcome
    data class Failure(val reason: MobileLocationFailure) : MobileLocationOutcome
}

object MobileLocationBridge {
    var requestLocation: ((MobileLocationOutcome) -> Unit) -> (() -> Unit) = { onResult ->
        onResult(MobileLocationOutcome.Failure(MobileLocationFailure.Unsupported))
        val noop: () -> Unit = {}
        noop
    }

    internal suspend fun awaitCurrentLocation(): MobileLocationOutcome =
        suspendCancellableCoroutine { continuation ->
            val cancel = requestLocation { outcome ->
                if (continuation.isActive) {
                    val sanitized = when (outcome) {
                        is MobileLocationOutcome.Success -> {
                            val valid = MobileGeoPoint.of(outcome.latitude, outcome.longitude)
                            if (valid != null) {
                                MobileLocationOutcome.Success(valid.latitude, valid.longitude)
                            } else {
                                MobileLocationOutcome.Failure(MobileLocationFailure.Unavailable)
                            }
                        }
                        is MobileLocationOutcome.Failure -> outcome
                    }
                    continuation.resume(sanitized)
                }
            }
            continuation.invokeOnCancellation { cancel() }
        }
}
