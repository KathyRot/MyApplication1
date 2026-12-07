package com.ecosuma.app.mobile.ui

import androidx.annotation.MainThread
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ecosuma.app.mobile.data.MobileCitizenResult
import com.ecosuma.app.mobile.data.MobileCitizenResult.Failure
import com.ecosuma.app.mobile.data.MobileLocationBridge
import com.ecosuma.app.mobile.data.MobileLocationFailure
import com.ecosuma.app.mobile.data.MobileLocationOutcome
import com.ecosuma.app.mobile.data.MobileSessionManager
import com.ecosuma.app.mobile.domain.MobileCatalogUseCase
import com.ecosuma.app.mobile.domain.MobileCollectionCenter
import com.ecosuma.app.mobile.domain.MobileGeoPoint
import com.ecosuma.app.mobile.domain.MobileMaterial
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
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

internal sealed interface MobileLocationState {
    data object Idle : MobileLocationState
    data object Requesting : MobileLocationState
    data class Available(val point: MobileGeoPoint) : MobileLocationState
    data class Failed(val reason: MobileLocationFailure) : MobileLocationState
}

internal data class MobileCatalogUiState(
    val materials: MobileCitizenLoad<List<MobileMaterial>> = MobileCitizenLoad(),
    val materialDetails: Map<Long, MobileCitizenLoad<MobileMaterial>> = emptyMap(),
    val materialQuery: String = "",
    val selectedCategory: String? = null,
    val centers: MobileCitizenLoad<List<MobileCollectionCenter>> = MobileCitizenLoad(),
    val centerDetails: Map<Long, MobileCitizenLoad<MobileCollectionCenter>> = emptyMap(),
    val nearbyCenters: MobileCitizenLoad<List<MobileCollectionCenter>> = MobileCitizenLoad(),
    val showingNearby: Boolean = false,
    val centerQuery: String = "",
    val locationState: MobileLocationState = MobileLocationState.Idle,
    val selectedMapCenterId: Long? = null
)

@MainThread
internal class MobileCatalogViewModel(
    private val catalog: MobileCatalogUseCase,
    sessionManager: MobileSessionManager,
    session: MobileSessionManager.Credentials,
    private val fetchLocation: suspend () -> MobileLocationOutcome = MobileLocationBridge::awaitCurrentLocation,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
) : ViewModel(scope) {
    private val requests = CoroutineScope(viewModelScope.coroutineContext + SupervisorJob(viewModelScope.coroutineContext[Job]))
    private var locationJob: Job? = null
    private val mutableState = MutableStateFlow(MobileCatalogUiState())
    val state = mutableState.asStateFlow()

    init {
        viewModelScope.launch {
            sessionManager.activeCredentials.collect { current ->
                if (current !== session) {
                    locationJob?.cancel()
                    requests.cancel()
                    mutableState.value = MobileCatalogUiState()
                }
            }
        }
    }

    fun onRouteVisible(route: MobileCitizenRoute) = loadForRoute(route, force = false)

    fun refresh(route: MobileCitizenRoute) = loadForRoute(route, force = true)

    fun onMaterialQueryChange(query: String) {
        if (catalog.isSessionCurrent()) mutableState.update { it.copy(materialQuery = query) }
    }

    fun onCategoryChange(category: String?) {
        if (catalog.isSessionCurrent()) mutableState.update { it.copy(selectedCategory = category) }
    }

    fun onCenterQueryChange(query: String) {
        if (catalog.isSessionCurrent()) mutableState.update { it.copy(centerQuery = query) }
    }

    fun showAllCenters() {
        if (!catalog.isSessionCurrent()) return
        locationJob?.cancel()
        val resetLocation = if (state.value.locationState is MobileLocationState.Requesting) {
            MobileLocationState.Idle
        } else {
            state.value.locationState
        }
        mutableState.update { it.copy(showingNearby = false, locationState = resetLocation) }
    }

    fun selectMapCenter(centerId: Long?) {
        if (catalog.isSessionCurrent()) mutableState.update { it.copy(selectedMapCenterId = centerId) }
    }

    fun searchNearbyCenters() {
        if (!catalog.isSessionCurrent()) return
        locationJob?.cancel()
        locationJob = requests.launch {
            mutableState.update { it.copy(locationState = MobileLocationState.Requesting) }
            val outcome = fetchLocation()
            if (!isActive || !catalog.isSessionCurrent()) return@launch
            when (outcome) {
                is MobileLocationOutcome.Failure -> {
                    mutableState.update {
                        it.copy(locationState = MobileLocationState.Failed(outcome.reason))
                    }
                }
                is MobileLocationOutcome.Success -> {
                    val point = MobileGeoPoint.of(outcome.latitude, outcome.longitude)
                    if (point == null) {
                        mutableState.update {
                            it.copy(locationState = MobileLocationState.Failed(MobileLocationFailure.Unavailable))
                        }
                        return@launch
                    }
                    mutableState.update {
                        it.copy(
                            locationState = MobileLocationState.Available(point),
                            showingNearby = true
                        )
                    }
                    loadNearby(point, force = true)
                }
            }
        }
    }

    fun centerMapOnUser() {
        if (!catalog.isSessionCurrent()) return
        locationJob?.cancel()
        locationJob = requests.launch {
            mutableState.update { it.copy(locationState = MobileLocationState.Requesting) }
            val outcome = fetchLocation()
            if (!isActive || !catalog.isSessionCurrent()) return@launch
            when (outcome) {
                is MobileLocationOutcome.Failure -> {
                    mutableState.update {
                        it.copy(locationState = MobileLocationState.Failed(outcome.reason))
                    }
                }
                is MobileLocationOutcome.Success -> {
                    val point = MobileGeoPoint.of(outcome.latitude, outcome.longitude)
                    mutableState.update {
                        it.copy(
                            locationState = if (point != null) {
                                MobileLocationState.Available(point)
                            } else {
                                MobileLocationState.Failed(MobileLocationFailure.Unavailable)
                            }
                        )
                    }
                }
            }
        }
    }

    fun cancelLocationRequest() {
        locationJob?.cancel()
        locationJob = null
        if (catalog.isSessionCurrent() && state.value.locationState is MobileLocationState.Requesting) {
            mutableState.update { it.copy(locationState = MobileLocationState.Idle) }
        }
    }

    override fun onCleared() {
        locationJob?.cancel()
        mutableState.value = MobileCatalogUiState()
        super.onCleared()
    }

    private fun loadForRoute(route: MobileCitizenRoute, force: Boolean) {
        if (!catalog.isSessionCurrent()) return
        when (route) {
            Page.Materials -> load(force, MobileCatalogUiState::materials, { copy(materials = it) }, catalog::materials)
            is MobileCitizenRoute.Material -> load(
                force,
                { it.materialDetails[route.id] ?: MobileCitizenLoad() },
                { copy(materialDetails = materialDetails + (route.id to it)) },
                { catalog.material(route.id) }
            )
            Page.Centers -> {
                load(force, MobileCatalogUiState::centers, { copy(centers = it) }, catalog::centers)
                val location = (state.value.locationState as? MobileLocationState.Available)?.point
                if (force && state.value.showingNearby && location != null) {
                    loadNearby(location, force = true)
                }
            }
            is MobileCitizenRoute.Center -> load(
                force,
                { it.centerDetails[route.id] ?: MobileCitizenLoad() },
                { copy(centerDetails = centerDetails + (route.id to it)) },
                { catalog.center(route.id) }
            )
            MobileCitizenRoute.CentersMap -> {
                load(force, MobileCatalogUiState::centers, { copy(centers = it) }, catalog::centers)
            }
            else -> Unit
        }
    }

    private fun loadNearby(point: MobileGeoPoint, force: Boolean) = load(
        force,
        MobileCatalogUiState::nearbyCenters,
        { copy(nearbyCenters = it) },
        { catalog.nearbyCenters(point) }
    )

    private fun <T : Any> load(
        force: Boolean,
        select: (MobileCatalogUiState) -> MobileCitizenLoad<T>,
        update: MobileCatalogUiState.(MobileCitizenLoad<T>) -> MobileCatalogUiState,
        read: suspend () -> MobileCitizenResult<T>
    ) {
        if (!catalog.isSessionCurrent()) return
        val previous = select(state.value)
        if (previous.loading || (!force && previous.content != null)) return
        mutableState.update { it.update(previous.copy(loading = true, failure = null)) }

        requests.launch {
            var result: MobileCitizenResult<T>? = null
            try {
                result = read()
            } finally {
                if (catalog.isSessionCurrent()) {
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

internal fun List<MobileMaterial>.availableCategories(): List<String> =
    mapNotNull { it.category?.takeIf(String::isNotBlank) }
        .distinctBy { it.searchableCatalog() }
        .sorted()

internal fun List<MobileMaterial>.filterMobileMaterials(
    query: String,
    category: String?
): List<MobileMaterial> {
    val search = query.trim().searchableCatalog()
    val categoryKey = category?.trim()?.takeIf(String::isNotEmpty)?.searchableCatalog()
    return filter { material ->
        val matchesCategory = categoryKey == null ||
            material.category?.searchableCatalog() == categoryKey
        val matchesQuery = search.isEmpty() ||
            listOfNotNull(material.name, material.category, material.description)
                .any { search in it.searchableCatalog() }
        matchesCategory && matchesQuery
    }
}

internal fun List<MobileCollectionCenter>.filterMobileCenters(query: String): List<MobileCollectionCenter> {
    val search = query.trim().searchableCatalog()
    if (search.isEmpty()) return this
    return filter { center ->
        listOfNotNull(center.name, center.address, center.schedule)
            .any { search in it.searchableCatalog() }
    }
}

private val catalogCombiningMarks = Regex("\\p{M}+")

private fun String.searchableCatalog(): String =
    Normalizer.normalize(this, Normalizer.Form.NFD).replace(catalogCombiningMarks, "").lowercase(Locale.ROOT)
