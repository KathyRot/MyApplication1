package com.ecosuma.app.mobile.ui

import androidx.annotation.MainThread
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ecosuma.app.mobile.data.MobileCitizenResult
import com.ecosuma.app.mobile.data.MobileCitizenResult.Failure
import com.ecosuma.app.mobile.data.MobileSessionManager
import com.ecosuma.app.mobile.domain.MobileCitizenActivityUseCase
import com.ecosuma.app.mobile.domain.MobileDashboard
import com.ecosuma.app.mobile.domain.MobileDelivery
import com.ecosuma.app.mobile.domain.MobileDeliveryStatus
import com.ecosuma.app.mobile.domain.MobileEcoPoints
import com.ecosuma.app.mobile.navigation.MobileCitizenNavigation
import com.ecosuma.app.mobile.navigation.MobileCitizenRoute
import com.ecosuma.app.mobile.navigation.MobileCitizenRoute.Page
import java.text.Normalizer
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal data class MobileCitizenLoad<T>(
    val content: T? = null,
    val loading: Boolean = false,
    val failure: MobileCitizenResult.Failure? = null
)

internal data class MobileCitizenUiState(
    val navigation: MobileCitizenNavigation = MobileCitizenNavigation(),
    val dashboard: MobileCitizenLoad<MobileDashboard> = MobileCitizenLoad(),
    val history: MobileCitizenLoad<List<MobileDelivery>> = MobileCitizenLoad(),
    val points: MobileCitizenLoad<MobileEcoPoints> = MobileCitizenLoad(),
    val details: Map<Long, MobileCitizenLoad<MobileDelivery>> = emptyMap(),
    val query: String = "",
    val statusFilter: MobileDeliveryStatus? = null
)

@MainThread
internal class MobileCitizenViewModel(
    private val activity: MobileCitizenActivityUseCase,
    sessionManager: MobileSessionManager,
    session: MobileSessionManager.Credentials,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
) : ViewModel(scope) {
    private val requests = CoroutineScope(viewModelScope.coroutineContext + SupervisorJob(viewModelScope.coroutineContext[Job]))
    private val mutableState = MutableStateFlow(MobileCitizenUiState())
    val state = mutableState.asStateFlow()

    init {
        viewModelScope.launch {
            sessionManager.activeCredentials.collect { current ->
                if (current !== session) {
                    requests.cancel()
                    mutableState.value = MobileCitizenUiState()
                }
            }
        }
        loadVisible(force = false)
    }

    fun selectDrawer(page: Page) = navigate { it.selectDrawer(page) }

    fun open(route: MobileCitizenRoute) = navigate { it.open(route) }

    fun openDelivery(delivery: MobileDelivery) {
        if (state.value.history.content.orEmpty().none { it.id == delivery.id }) return
        navigate { it.open(MobileCitizenRoute.Delivery(delivery.id)) }
    }

    fun back() = navigate(MobileCitizenNavigation::back)

    fun refresh() = loadVisible(force = true)

    fun onQueryChange(query: String) {
        if (activity.isSessionCurrent()) mutableState.update { it.copy(query = query) }
    }

    fun onFilterChange(filter: MobileDeliveryStatus?) {
        if (activity.isSessionCurrent()) mutableState.update { it.copy(statusFilter = filter) }
    }

    override fun onCleared() {
        mutableState.value = MobileCitizenUiState()
        super.onCleared()
    }

    private fun navigate(change: (MobileCitizenNavigation) -> MobileCitizenNavigation) {
        if (!activity.isSessionCurrent()) return
        mutableState.update { it.copy(navigation = change(it.navigation)) }
        loadVisible(force = false)
    }

    private fun loadVisible(force: Boolean) {
        if (!activity.isSessionCurrent()) return
        when (val route = state.value.navigation.current) {
            Page.Home -> {
                load(force, MobileCitizenUiState::dashboard, { copy(dashboard = it) }, activity::dashboard)
                loadHistory(force)
            }
            Page.History -> loadHistory(force)
            Page.Points -> load(force, MobileCitizenUiState::points, { copy(points = it) }, activity::points)
            is MobileCitizenRoute.Delivery -> {
                val entry = state.value.history.content.orEmpty().firstOrNull { it.id == route.id }
                if (entry != null) {
                    load(
                        force,
                        { it.details[route.id] ?: MobileCitizenLoad() },
                        { copy(details = details + (route.id to it)) },
                        { activity.delivery(entry) }
                    )
                }
            }
            else -> Unit
        }
    }

    private fun loadHistory(force: Boolean) =
        load(force, MobileCitizenUiState::history, { copy(history = it) }, activity::history)

    private fun <T : Any> load(
        force: Boolean,
        select: (MobileCitizenUiState) -> MobileCitizenLoad<T>,
        update: MobileCitizenUiState.(MobileCitizenLoad<T>) -> MobileCitizenUiState,
        read: suspend () -> MobileCitizenResult<T>
    ) {
        if (!activity.isSessionCurrent()) return
        val previous = select(state.value)
        if (previous.loading || (!force && previous.content != null)) return
        mutableState.update { it.update(previous.copy(loading = true, failure = null)) }

        requests.launch {
            var result: MobileCitizenResult<T>? = null
            try {
                result = read()
            } finally {
                if (activity.isSessionCurrent()) {
                    val next = when (val response = result) {
                        is MobileCitizenResult.Success -> MobileCitizenLoad(content = response.value)
                        is Failure -> if (response == Failure.NotFound || response == Failure.Forbidden) {
                            MobileCitizenLoad(failure = response)
                        } else {
                            previous.copy(loading = false, failure = response)
                        }
                        null -> previous.copy(loading = false)
                    }
                    mutableState.update { it.update(next) }
                }
            }
        }
    }
}

internal fun List<MobileDelivery>.filterMobileDeliveries(
    query: String,
    status: MobileDeliveryStatus?
): List<MobileDelivery> {
    val search = query.trim().searchable()
    return filter { delivery ->
        (status == null || status == delivery.status) &&
            (search.isEmpty() || listOfNotNull(
                delivery.id.toString(), delivery.material, delivery.center, delivery.date, delivery.status.label
            ).any { search in it.searchable() })
    }
}

private val combiningMarks = Regex("\\p{M}+")

private fun String.searchable(): String =
    Normalizer.normalize(this, Normalizer.Form.NFD).replace(combiningMarks, "").lowercase(Locale.ROOT)
