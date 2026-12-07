package com.ecosuma.app.mobile.ui

import androidx.annotation.MainThread
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ecosuma.app.mobile.data.MobileCitizenResult
import com.ecosuma.app.mobile.data.MobileCitizenResult.Failure
import com.ecosuma.app.mobile.data.MobileSessionManager
import com.ecosuma.app.mobile.domain.MobileBenefit
import com.ecosuma.app.mobile.domain.MobileCampaign
import com.ecosuma.app.mobile.data.MOBILE_PROGRAM_PAGE_SIZE
import com.ecosuma.app.mobile.data.MobileCreateDonationRequestDto
import com.ecosuma.app.mobile.data.MobilePendingOperations
import com.ecosuma.app.mobile.domain.MobileCampaignCenter
import com.ecosuma.app.mobile.domain.MobileDonationStatus
import com.ecosuma.app.mobile.domain.MobileRedemptionStatus
import com.ecosuma.app.mobile.domain.MobileDonation
import com.ecosuma.app.mobile.domain.MobileDonationType
import com.ecosuma.app.mobile.domain.MobileDonationUnit
import com.ecosuma.app.mobile.domain.MobileFeatureUseCase
import com.ecosuma.app.mobile.domain.MobileRedemption
import com.ecosuma.app.mobile.domain.MobileWorkshop
import com.ecosuma.app.mobile.navigation.MobileCitizenRoute
import com.ecosuma.app.mobile.navigation.MobileCitizenRoute.Page
import java.math.BigDecimal
import com.ecosuma.app.mobile.domain.MobileOffsetTimestamp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal data class MobileFeatureUiState(
    // Beneficios y Canjes
    val benefits: MobileCitizenLoad<List<MobileBenefit>> = MobileCitizenLoad(),
    val benefitDetails: Map<Long, MobileCitizenLoad<MobileBenefit>> = emptyMap(),
    val redemptionsHistory: MobileCitizenLoad<List<MobileRedemption>> = MobileCitizenLoad(),
    val redemptionDetails: Map<Long, MobileCitizenLoad<MobileRedemption>> = emptyMap(),
    val pendingRedemptions: Set<Long> = emptySet(),
    val redemptionSubmitting: Boolean = false,
    val redemptionFeedbackBenefit: Long? = null,
    val redemptionMessage: String? = null,
    val redemptionError: String? = null,
    val cancelRedemptionSubmitting: Boolean = false,
    val cancelRedemptionError: String? = null,

    // Talleres
    val workshops: MobileCitizenLoad<List<MobileWorkshop>> = MobileCitizenLoad(),
    val workshopsCursor: MobileProgramCursor? = null,
    val workshopDetails: Map<Long, MobileCitizenLoad<MobileWorkshop>> = emptyMap(),

    // Campañas
    val campaigns: MobileCitizenLoad<List<MobileCampaign>> = MobileCitizenLoad(),
    val campaignsCursor: MobileProgramCursor? = null,
    val campaignDetails: Map<Long, MobileCitizenLoad<MobileCampaign>> = emptyMap(),
    val campaignCenters: Map<Long, MobileCitizenLoad<List<MobileCampaignCenter>>> = emptyMap(),

    // Donaciones
    val donations: MobileCitizenLoad<List<MobileDonation>> = MobileCitizenLoad(),
    val donationDetails: Map<Long, MobileCitizenLoad<MobileDonation>> = emptyMap(),
    val donationTypes: MobileCitizenLoad<List<MobileDonationType>> = MobileCitizenLoad(),
    val pendingDonation: MobileCreateDonationRequestDto? = null,
    val pendingDonationLoading: Boolean = false,
    val donationSubmitting: Boolean = false,
    val donationReceipt: MobileDonation? = null,
    val donationError: String? = null,
    val cancelDonationSubmitting: Boolean = false,
    val cancelDonationError: String? = null
) {
    val donationSuccess: Boolean get() = donationReceipt != null
}

@MainThread
internal class MobileFeatureViewModel(
    private val feature: MobileFeatureUseCase,
    sessionManager: MobileSessionManager,
    session: MobileSessionManager.Credentials,
    private val pending: MobilePendingOperations,
    private val onPointsUpdated: () -> Unit = {},
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    private val storageDispatcher: CoroutineDispatcher = Dispatchers.IO
) : ViewModel(scope) {
    private val requests = CoroutineScope(viewModelScope.coroutineContext + SupervisorJob(viewModelScope.coroutineContext[Job]))
    private val account = session.user.id
    private var loadedPendingRedemptions = false
    private val mutableState = MutableStateFlow(MobileFeatureUiState())
    val state = mutableState.asStateFlow()

    init {
        viewModelScope.launch {
            sessionManager.activeCredentials.collect { current ->
                if (current !== session) {
                    requests.cancel()
                    mutableState.value = MobileFeatureUiState()
                }
            }
        }
    }

    fun onRouteVisible(route: MobileCitizenRoute) = loadForRoute(route, force = false)

    fun refresh(route: MobileCitizenRoute) = loadForRoute(route, force = true)

    private fun loadPendingRedemptions(force: Boolean) {
        if ((!force && loadedPendingRedemptions) || state.value.redemptionSubmitting) return
        requests.launch {
            val saved = readStorage { pending.redemptions(account) } ?: return@launch
            if (!feature.isSessionCurrent() || state.value.redemptionSubmitting) return@launch
            loadedPendingRedemptions = true
            mutableState.update { it.copy(pendingRedemptions = saved) }
        }
    }

    private fun checkPendingRedemption(benefitId: Long) {
        requests.launch {
            val key = readStorage { pending.redemption(account, benefitId) }
            if (feature.isSessionCurrent() && key != null) {
                mutableState.update { it.copy(pendingRedemptions = it.pendingRedemptions + benefitId) }
            }
        }
    }

    fun submitRedemption(benefitId: Long) {
        if (!feature.isSessionCurrent() || state.value.redemptionSubmitting || benefitId <= 0) return
        mutableState.update { it.copy(redemptionSubmitting = true, redemptionFeedbackBenefit = benefitId, redemptionError = null, redemptionMessage = null) }

        requests.launch {
            try {
                val key = readStorage { pending.prepareRedemption(account, benefitId) }
                if (!feature.isSessionCurrent()) return@launch
                if (key == null) {
                    mutableState.update { it.copy(redemptionError = "No se pudo guardar la solicitud en este dispositivo.") }
                    return@launch
                }
                mutableState.update { it.copy(pendingRedemptions = it.pendingRedemptions + benefitId) }
                val result = feature.createRedemption(benefitId, key)
                if (!feature.isSessionCurrent()) return@launch
                if (result is MobileCitizenResult.Success || result.isDefiniteRejection()) {
                    if (readStorage { pending.finishRedemption(account, benefitId, key); true } == true &&
                        feature.isSessionCurrent()
                    ) mutableState.update { it.copy(pendingRedemptions = it.pendingRedemptions - benefitId) }
                }
                if (!feature.isSessionCurrent()) return@launch
                when (result) {
                    is MobileCitizenResult.Success -> {
                        val value = result.value
                        val message = when (value.status) {
                            MobileRedemptionStatus.Pending -> "Solicitud pendiente #${value.id}."
                            MobileRedemptionStatus.Confirmed -> "Canje confirmado #${value.id}."
                            MobileRedemptionStatus.Canceled -> "El canje #${value.id} está cancelado."
                        }
                        mutableState.update {
                            it.copy(redemptionMessage = message,
                                redemptionDetails = it.redemptionDetails + (value.id to MobileCitizenLoad(value)))
                        }
                        onPointsUpdated()
                        loadForRoute(Page.Benefits, force = true)
                    }
                    is Failure -> mutableState.update {
                        it.copy(redemptionError = if (result.isDefiniteRejection()) "El servidor rechazó la solicitud de canje."
                        else "No se pudo confirmar la solicitud. Consulta el historial o repite la misma solicitud.")
                    }
                }
            } finally {
                if (feature.isSessionCurrent()) mutableState.update { it.copy(redemptionSubmitting = false) }
            }
        }
    }

    fun clearRedemptionFeedback() {
        mutableState.update { it.copy(redemptionError = null, redemptionMessage = null) }
    }

    fun cancelRedemption(redemptionId: Long, reason: String) {
        val cleanReason = reason.trim()
        if (!feature.isSessionCurrent() || state.value.cancelRedemptionSubmitting) return
        if (cleanReason.isEmpty()) {
            mutableState.update { it.copy(cancelRedemptionError = "El motivo de cancelación es obligatorio.") }
            return
        }
        val detail = state.value.redemptionDetails[redemptionId]
        if (detail?.content?.status != MobileRedemptionStatus.Pending || detail.loading || detail.failure != null) return
        mutableState.update { it.copy(cancelRedemptionSubmitting = true, cancelRedemptionError = null) }

        requests.launch {
            var result: MobileCitizenResult<MobileRedemption>? = null
            try {
                result = feature.cancelRedemption(redemptionId, cleanReason)
            } finally {
                if (feature.isSessionCurrent()) {
                    when (result) {
                        is MobileCitizenResult.Success -> {
                            mutableState.update {
                                it.copy(
                                    cancelRedemptionSubmitting = false,
                                    cancelRedemptionError = null,
                                    redemptionDetails = it.redemptionDetails + (redemptionId to MobileCitizenLoad(result.value))
                                )
                            }
                            onPointsUpdated()
                            loadForRoute(Page.Benefits, force = true)
                        }
                        is Failure -> {
                            val msg = when (result) {
                                Failure.Connection -> "No se pudo conectar para cancelar el canje."
                                else -> "No se pudo cancelar el canje."
                            }
                            mutableState.update { it.copy(cancelRedemptionSubmitting = false, cancelRedemptionError = msg) }
                            loadForRoute(MobileCitizenRoute.Redemption(redemptionId), force = true)
                        }
                        null -> mutableState.update { it.copy(cancelRedemptionSubmitting = false) }
                    }
                }
            }
        }
    }

    fun clearCancelRedemptionError() {
        mutableState.update { it.copy(cancelRedemptionError = null) }
    }

    fun loadPendingDonation() {
        if (!feature.isSessionCurrent() || state.value.pendingDonationLoading || state.value.donationSubmitting) return
        mutableState.update { it.copy(pendingDonationLoading = true) }
        requests.launch {
            val read = readStorage { Result.success(pending.donation(account)) }
            if (feature.isSessionCurrent()) {
                mutableState.update { it.copy(
                    pendingDonation = read?.getOrNull(),
                    pendingDonationLoading = false,
                    donationError = if (read == null) "No se pudo leer la solicitud guardada en este dispositivo." else it.donationError
                ) }
            }
        }
    }

    fun submitDonation(typeId: Long, centerId: Long, campaignId: Long?, description: String?, quantityStr: String) {
        val current = state.value
        if (!feature.isSessionCurrent() || current.donationSubmitting || current.pendingDonationLoading ||
            current.pendingDonation != null
        ) return
        val unit = current.donationTypes.content.orEmpty().firstOrNull { it.id == typeId }?.unit
        val cleanDescription = description?.trim()?.takeIf(String::isNotEmpty)
        val validation = when {
            unit == null -> "Selecciona un tipo de donación disponible."
            centerId <= 0 -> "Selecciona un centro."
            cleanDescription == null -> "Ingresa la descripción de la donación."
            else -> validateDonationQuantity(quantityStr, unit)
        }
        if (validation != null || cleanDescription == null) {
            mutableState.update { it.copy(donationError = validation) }
            return
        }
        startDonation {
            if (campaignId != null) {
                val eligibility = feature.campaignDonationEligibility(campaignId, centerId)
                if (eligibility !is MobileCitizenResult.Success || !eligibility.value) {
                    if (feature.isSessionCurrent()) mutableState.update {
                        val message = if (eligibility is MobileCitizenResult.Success)
                            "El centro no admite donaciones para esta campaña."
                        else "No se pudo verificar la elegibilidad del centro para esta campaña."
                        it.copy(donationError = message)
                    }
                    return@startDonation null
                }
            }
            if (!feature.isSessionCurrent()) return@startDonation null
            val request = readStorage {
                val parsed = quantityStr.trim().toBigDecimal()
                val exact = if (unit == MobileDonationUnit.Kg) parsed else parsed.setScale(0)
                pending.prepareDonation(account, typeId, centerId, campaignId, cleanDescription, exact)
            }
            if (request == null && feature.isSessionCurrent()) mutableState.update {
                it.copy(donationError = "No se pudo guardar la solicitud. Consulta si existe una donación pendiente.")
            }
            request
        }
    }

    fun retryDonation() {
        val saved = state.value.pendingDonation ?: return
        startDonation { saved }
    }

    private fun startDonation(prepare: suspend () -> MobileCreateDonationRequestDto?) {
        if (!feature.isSessionCurrent() || state.value.donationSubmitting) return
        mutableState.update { it.copy(donationSubmitting = true, donationError = null, donationReceipt = null) }
        requests.launch {
            try {
                val request = prepare() ?: return@launch
                if (!feature.isSessionCurrent()) return@launch
                mutableState.update { it.copy(pendingDonation = request) }
                val result = feature.createDonation(request.idTipoDonacion, request.idCentro, request.idCampana,
                    request.descripcion, request.cantidad, request.claveIdempotencia)
                if (!feature.isSessionCurrent()) return@launch
                if (result is MobileCitizenResult.Success || result.isDefiniteRejection()) {
                    if (readStorage { pending.finishDonation(account, request.claveIdempotencia); true } == true &&
                        feature.isSessionCurrent()
                    ) mutableState.update { it.copy(pendingDonation = null) }
                }
                if (!feature.isSessionCurrent()) return@launch
                when (result) {
                    is MobileCitizenResult.Success -> {
                        mutableState.update { it.copy(donationReceipt = result.value) }
                        loadForRoute(Page.Donations, force = true)
                    }
                    is Failure -> mutableState.update {
                        val message = if (result.isDefiniteRejection()) "El servidor rechazó los datos de la donación."
                        else "No se pudo confirmar la donación. Consulta el historial o repite la solicitud guardada."
                        it.copy(donationError = message)
                    }
                }
            } finally {
                if (feature.isSessionCurrent()) mutableState.update { it.copy(donationSubmitting = false) }
            }
        }
    }

    fun clearDonationFeedback() {
        mutableState.update { it.copy(donationError = null, donationReceipt = null) }
    }

    fun cancelDonation(donationId: Long, reason: String?) {
        if (!feature.isSessionCurrent() || state.value.cancelDonationSubmitting) return
        val detail = state.value.donationDetails[donationId]
        if (detail?.content?.status != MobileDonationStatus.Pending || detail.loading || detail.failure != null) return
        mutableState.update { it.copy(cancelDonationSubmitting = true, cancelDonationError = null) }

        requests.launch {
            var result: MobileCitizenResult<MobileDonation>? = null
            try {
                result = feature.cancelDonation(donationId, reason?.trim()?.takeIf(String::isNotEmpty))
            } finally {
                if (feature.isSessionCurrent()) {
                    when (result) {
                        is MobileCitizenResult.Success -> {
                            mutableState.update { it.copy(cancelDonationSubmitting = false, cancelDonationError = null,
                                donationDetails = it.donationDetails + (donationId to MobileCitizenLoad(result.value))) }
                            loadForRoute(Page.Donations, force = true)
                        }
                        is Failure -> {
                            val msg = when (result) {
                                Failure.Connection -> "No se pudo conectar para cancelar la donación."
                                else -> "No se pudo cancelar la donación."
                            }
                            mutableState.update { it.copy(cancelDonationSubmitting = false, cancelDonationError = msg) }
                            loadForRoute(MobileCitizenRoute.Donation(donationId), force = true)
                        }
                        null -> mutableState.update { it.copy(cancelDonationSubmitting = false) }
                    }
                }
            }
        }
    }

    fun clearCancelDonationError() {
        mutableState.update { it.copy(cancelDonationError = null) }
    }

    override fun onCleared() {
        mutableState.value = MobileFeatureUiState()
        super.onCleared()
    }

    private fun loadForRoute(route: MobileCitizenRoute, force: Boolean) {
        if (!feature.isSessionCurrent()) return
        when (route) {
            Page.Benefits, Page.Redemptions -> {
                loadPendingRedemptions(force)
                if (route == Page.Benefits) load(force, MobileFeatureUiState::benefits, { copy(benefits = it) }, feature::benefits)
                load(force, MobileFeatureUiState::redemptionsHistory, { copy(redemptionsHistory = it) }, feature::redemptionsHistory)
            }
            is MobileCitizenRoute.Benefit -> {
                checkPendingRedemption(route.id)
                load(force, { it.benefitDetails[route.id] ?: MobileCitizenLoad() },
                    { copy(benefitDetails = benefitDetails + (route.id to it)) }, { feature.benefit(route.id) })
            }
            is MobileCitizenRoute.Redemption -> load(
                force,
                { it.redemptionDetails[route.id] ?: MobileCitizenLoad() },
                { copy(redemptionDetails = redemptionDetails + (route.id to it)) },
                { feature.redemption(route.id) }
            )
            Page.Workshops -> loadWorkshops(force)
            is MobileCitizenRoute.Workshop -> load(
                true,
                { it.workshopDetails[route.id] ?: MobileCitizenLoad() },
                { copy(workshopDetails = workshopDetails + (route.id to it)) },
                { feature.workshop(route.id) }
            )
            Page.Campaigns -> loadCampaigns(force)
            is MobileCitizenRoute.Campaign -> {
                load(
                    force,
                    { it.campaignDetails[route.id] ?: MobileCitizenLoad() },
                    { copy(campaignDetails = campaignDetails + (route.id to it)) },
                    { feature.campaign(route.id) }
                )
                load(
                    force,
                    { it.campaignCenters[route.id] ?: MobileCitizenLoad() },
                    { copy(campaignCenters = campaignCenters + (route.id to it)) },
                    { feature.campaignCenters(route.id) }
                )
            }
            Page.Donations, is MobileCitizenRoute.CreateDonation -> {
                load(force, MobileFeatureUiState::donations, { copy(donations = it) }, feature::donations)
                load(force, MobileFeatureUiState::donationTypes, { copy(donationTypes = it) }, feature::donationTypes)
                loadPendingDonation()
                if (route is MobileCitizenRoute.CreateDonation) loadCampaigns(force)
            }
            is MobileCitizenRoute.Donation -> load(
                force,
                { it.donationDetails[route.id] ?: MobileCitizenLoad() },
                { copy(donationDetails = donationDetails + (route.id to it)) },
                { feature.donation(route.id) }
            )
            else -> Unit
        }
    }

    fun loadDonationCampaign(id: Long) = loadForRoute(MobileCitizenRoute.Campaign(id), force = true)

    fun verifyWorkshopRegistration(id: Long, open: (String) -> Unit) {
        val select: (MobileFeatureUiState) -> MobileCitizenLoad<MobileWorkshop> =
            { it.workshopDetails[id] ?: MobileCitizenLoad() }
        load(true, select, { copy(workshopDetails = workshopDetails + (id to it)) }) {
            val response = feature.workshop(id)
            if (feature.isSessionCurrent() && response is MobileCitizenResult.Success) {
                response.value.registrationLink(System.currentTimeMillis())?.let(open)
            }
            response
        }
    }

    fun loadMoreWorkshops() = loadWorkshops(force = false, append = true)

    fun loadMoreCampaigns() = loadCampaigns(force = false, append = true)

    private fun loadWorkshops(force: Boolean, append: Boolean = false) = loadPrograms(
        force, append, MobileFeatureUiState::workshops, MobileFeatureUiState::workshopsCursor,
        { page, cursor -> copy(workshops = page, workshopsCursor = cursor) },
        MobileWorkshop::id, MobileWorkshop::startDate, feature::workshops
    )

    private fun loadCampaigns(force: Boolean, append: Boolean = false) = loadPrograms(
        force, append, MobileFeatureUiState::campaigns, MobileFeatureUiState::campaignsCursor,
        { page, cursor -> copy(campaigns = page, campaignsCursor = cursor) },
        MobileCampaign::id, MobileCampaign::startDate, feature::campaigns
    )

    private fun <T> loadPrograms(
        force: Boolean,
        append: Boolean,
        select: (MobileFeatureUiState) -> MobileCitizenLoad<List<T>>,
        cursorOf: (MobileFeatureUiState) -> MobileProgramCursor?,
        update: MobileFeatureUiState.(MobileCitizenLoad<List<T>>, MobileProgramCursor?) -> MobileFeatureUiState,
        id: (T) -> Long,
        date: (T) -> String?,
        request: suspend (String?, Long?) -> MobileCitizenResult<List<T>>
    ) {
        val current = state.value
        val cursor = cursorOf(current)
        if (append && cursor == null) return
        val previous = select(current)
        val after = if (append) cursor else null
        var nextCursor = cursor
        load(force || append, select, { update(it, nextCursor) }) {
            when (val result = request(after?.start, after?.id)) {
                is Failure -> result
                is MobileCitizenResult.Success -> {
                    val page = result.value
                    val last = page.lastOrNull()
                    nextCursor = if (page.size < MOBILE_PROGRAM_PAGE_SIZE || last == null) null else {
                        val lastDate = date(last)?.takeIf { MobileOffsetTimestamp.parse(it) != null }
                        lastDate?.let { MobileProgramCursor(it, id(last)) }?.takeIf { it.follows(after) }
                    }
                    val base = if (append) previous.content.orEmpty() else emptyList()
                    MobileCitizenResult.Success((base + page).distinctBy(id))
                }
            }
        }
    }

    private suspend fun <T> readStorage(read: () -> T): T? =
        try {
            withContext(storageDispatcher) { read() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }

    private fun MobileCitizenResult<*>.isDefiniteRejection(): Boolean =
        this == Failure.InvalidRequest || this == Failure.Forbidden || this == Failure.NotFound

    private fun <T : Any> load(
        force: Boolean,
        select: (MobileFeatureUiState) -> MobileCitizenLoad<T>,
        update: MobileFeatureUiState.(MobileCitizenLoad<T>) -> MobileFeatureUiState,
        read: suspend () -> MobileCitizenResult<T>
    ) {
        if (!feature.isSessionCurrent()) return
        val previous = select(state.value)
        if (previous.loading || (!force && previous.content != null)) return
        mutableState.update { it.update(previous.copy(loading = true, failure = null)) }

        requests.launch {
            var result: MobileCitizenResult<T>? = null
            try {
                result = read()
            } finally {
                if (feature.isSessionCurrent()) {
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

internal data class MobileProgramCursor(val start: String, val id: Long) {
    fun follows(previous: MobileProgramCursor?): Boolean {
        if (previous == null) return true
        val currentTime = MobileOffsetTimestamp.parse(start) ?: return false
        val previousTime = MobileOffsetTimestamp.parse(previous.start) ?: return false
        val order = currentTime.compareTo(previousTime)
        return order > 0 || (order == 0 && id > previous.id)
    }
}

internal fun validateDonationQuantity(rawInput: String, unit: MobileDonationUnit): String? {
    val clean = rawInput.trim()
    if (clean.isEmpty()) return "Ingresa una cantidad."
    val parsed = clean.toBigDecimalOrNull() ?: return "Ingresa un número válido."
    if (parsed <= BigDecimal.ZERO) return "La cantidad debe ser mayor a cero."
    if (parsed > BigDecimal("99999999.99")) return "La cantidad no puede superar 99,999,999.99."
    return when (unit) {
        MobileDonationUnit.Piece, MobileDonationUnit.Pair -> {
            if (parsed.stripTrailingZeros().scale() > 0) {
                "Las donaciones por ${unit.label.lowercase()} requieren números enteros positivos."
            } else null
        }
        MobileDonationUnit.Kg -> {
            if (parsed.scale() > 2) {
                "Las donaciones en KG admiten un máximo de 2 decimales."
            } else null
        }
    }
}
