package com.ecosuma.app.mobile.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.DrawerValue
import com.ecosuma.app.mobile.data.MobileDeviceCoordinator
import com.ecosuma.app.mobile.data.MobileSessionManager
import com.ecosuma.app.mobile.ui.MobileGoogleViewModel
import com.ecosuma.app.mobile.ui.MobileNotificationViewModel
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ecosuma.app.mobile.domain.MobileUser
import com.ecosuma.app.mobile.domain.MobileCustomization
import com.ecosuma.app.mobile.theme.MobileAppearance
import com.ecosuma.app.mobile.ui.MobileProfileViewModel
import com.ecosuma.app.mobile.navigation.MobileCitizenRoute
import com.ecosuma.app.mobile.navigation.MobileCitizenRoute.Page
import com.ecosuma.app.mobile.navigation.mobileDrawerPages
import com.ecosuma.app.mobile.theme.MobileComponentShapes
import com.ecosuma.app.mobile.ui.MobileCatalogViewModel
import com.ecosuma.app.mobile.ui.MobileCitizenLoad
import com.ecosuma.app.mobile.ui.MobileCitizenViewModel
import com.ecosuma.app.mobile.ui.MobileFeatureViewModel
import com.example.myapplication1.shared.R
import kotlinx.coroutines.launch

private val drawerGreen = Color(0xFF174A36)
private val drawerSelected = Color(0xFFEBF3DF)
private val drawerLogoSurface = Color(0xFFF7F6EF)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun MobileCitizenShell(
    user: MobileUser,
    viewModel: MobileCitizenViewModel,
    catalogViewModel: MobileCatalogViewModel,
    featureViewModel: MobileFeatureViewModel,
    profileViewModel: MobileProfileViewModel,
    noticeModel: MobileNotificationViewModel,
    devices: MobileDeviceCoordinator,
    pushAllowed: () -> Boolean,
    googleModel: MobileGoogleViewModel,
    linkGoogleSession: MobileSessionManager.Credentials,
    appearance: MobileAppearance,
    updateAppearance: (MobileAppearance) -> Unit,
    onSignOut: () -> Unit
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val catalogState by catalogViewModel.state.collectAsStateWithLifecycle()
    val featureState by featureViewModel.state.collectAsStateWithLifecycle()
    val profileState by profileViewModel.state.collectAsStateWithLifecycle()
    val noticeState by noticeModel.state.collectAsStateWithLifecycle()
    val pushStatus by devices.status.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val confirmedCharacter = profileState.customization.content
    val displayUser = profileState.profile.content?.let {
        user.copy(fullName = it.fullName, nombre = it.firstName, colonia = it.colonia)
    } ?: user
    val navigation = state.navigation
    val route = navigation.current
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    val isCatalogRoute = route == Page.Materials ||
        route == Page.Centers ||
        route is MobileCitizenRoute.Material ||
        route is MobileCitizenRoute.Center ||
        route == MobileCitizenRoute.CentersMap

    val isFeatureRoute = route == Page.Benefits || route == Page.Redemptions ||
        route == Page.Workshops ||
        route == Page.Campaigns ||
        route == Page.Donations ||
        route is MobileCitizenRoute.Benefit ||
        route is MobileCitizenRoute.Redemption ||
        route is MobileCitizenRoute.Workshop ||
        route is MobileCitizenRoute.Campaign ||
        route is MobileCitizenRoute.Donation ||
        route is MobileCitizenRoute.CreateDonation

    val canRefresh = route == Page.Home ||
        route == Page.History ||
        route == Page.Points ||
        route is MobileCitizenRoute.Delivery ||
        isCatalogRoute ||
        isFeatureRoute ||
        route == Page.Notifications ||
        route == Page.Announcements ||
        route == Page.NotificationPreferences ||
        route is MobileCitizenRoute.Notice ||
        route is MobileCitizenRoute.Announcement

    LaunchedEffect(route) {
        when (route) {
            Page.Home -> noticeModel.loadHome()
            Page.Notifications -> { noticeModel.loadNotices(); noticeModel.refreshUnread() }
            Page.Announcements -> noticeModel.loadAnnouncements()
            Page.NotificationPreferences -> noticeModel.loadPreferences()
            is MobileCitizenRoute.Notice -> noticeModel.loadDetail(route.publicId)
            else -> Unit
        }
        catalogViewModel.onRouteVisible(route)
        featureViewModel.onRouteVisible(route)
        if (route is MobileCitizenRoute.CreateDonation) catalogViewModel.onRouteVisible(Page.Centers)
        if (route == Page.Home || route == Page.Profile || route == Page.EditProfile) profileViewModel.loadProfile()
        if (route == Page.Home || route == Page.Profile || route == Page.EcoPersonaje) profileViewModel.loadCustomization()
    }

    val goBack: () -> Unit = {
        if (route == Page.Wardrobe) profileViewModel.endWardrobe()
        viewModel.back()
    }
    BackHandler(enabled = drawer.isOpen || navigation.canGoBack) {
        if (drawer.isOpen) scope.launch { drawer.close() } else goBack()
    }

    ModalNavigationDrawer(
        drawerState = drawer,
        gesturesEnabled = navigation.isDrawerRoot || drawer.isOpen,
        drawerContent = {
            CitizenDrawer(
                user = displayUser,
                customization = confirmedCharacter,
                selected = navigation.selectedDrawerPage,
                onSelect = { page ->
                    viewModel.selectDrawer(page)
                    scope.launch { drawer.close() }
                },
                onSignOut = onSignOut
            )
        }
    ) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                TopAppBar(
                    expandedHeight = 64.dp * LocalDensity.current.fontScale.coerceAtLeast(1f),
                    title = {
                        Text(
                            when (route) {
                                is Page -> route.title
                                is MobileCitizenRoute.Notice -> "Detalle del aviso"
                                is MobileCitizenRoute.Announcement -> "Anuncio destacado"
                                is MobileCitizenRoute.Delivery -> "Detalle de entrega"
                                is MobileCitizenRoute.Material -> "Detalle de material"
                                is MobileCitizenRoute.Center -> "Detalle de centro"
                                MobileCitizenRoute.CentersMap -> "Mapa de centros"
                                is MobileCitizenRoute.Benefit -> "Detalle del beneficio"
                                is MobileCitizenRoute.Redemption -> "Detalle del canje"
                                is MobileCitizenRoute.Workshop -> "Detalle del taller"
                                is MobileCitizenRoute.Campaign -> "Detalle de la campaña"
                                is MobileCitizenRoute.Donation -> "Detalle de la donación"
                                is MobileCitizenRoute.CreateDonation -> "Registrar donación"
                            },
                            modifier = Modifier.semantics { heading() },
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    navigationIcon = {
                        if (navigation.isDrawerRoot) {
                            CitizenIconButton(MobileCitizenIcon.Menu, "Abrir menú") { scope.launch { drawer.open() } }
                        } else {
                            CitizenIconButton(MobileCitizenIcon.Back, "Volver", onClick = goBack)
                        }
                    },
                    actions = {
                        if (canRefresh) {
                            CitizenIconButton(MobileCitizenIcon.Refresh, "Actualizar") {
                                when {
                                    route == Page.Notifications -> { noticeModel.loadNotices(); noticeModel.refreshUnread() }
                                    route == Page.Announcements -> noticeModel.loadAnnouncements()
                                    route is MobileCitizenRoute.Announcement -> noticeModel.loadAnnouncements(reveal = route.id)
                                    route == Page.NotificationPreferences -> noticeModel.loadPreferences()
                                    route is MobileCitizenRoute.Notice -> noticeModel.loadDetail(route.publicId)
                                    isCatalogRoute -> catalogViewModel.refresh(route)
                                    isFeatureRoute -> {
                                        featureViewModel.refresh(route)
                                        if (route is MobileCitizenRoute.CreateDonation) catalogViewModel.refresh(Page.Centers)
                                    }
                                    else -> {
                                        if (route == Page.Home) { noticeModel.refreshUnread(); noticeModel.loadAnnouncements() }
                                        viewModel.refresh()
                                    }
                                }
                            }
                        }
                        if (route == Page.Home) {
                            val unread = noticeState.unread
                            IconButton(
                                onClick = { viewModel.open(Page.Notifications) },
                                modifier = Modifier.semantics {
                                    contentDescription = if (unread == null) "Notificaciones" else "Notificaciones, $unread sin leer"
                                }
                            ) {
                                BadgedBox(badge = {
                                    if (unread != null && unread > 0) Badge { Text(if (unread > 99) "99+" else unread.toString()) }
                                }) { CitizenIcon(MobileCitizenIcon.Bell) }
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
                )
            }
        ) { padding ->
            val modifier = Modifier.padding(padding).consumeWindowInsets(padding)
            key(route) {
                when (route) {
                    Page.Home -> MobileHomeScreen(
                        displayUser, state.dashboard, state.history, viewModel::open, viewModel::openDelivery,
                        customization = confirmedCharacter,
                        viewModel::refresh, modifier,
                        highlighted = noticeState.announcements.content.orEmpty().firstOrNull { it.confirmedAt == null },
                        onAnnouncement = { viewModel.open(MobileCitizenRoute.Announcement(it)) }
                    )
                    Page.Materials -> MobileMaterialsScreen(
                        materials = catalogState.materials,
                        query = catalogState.materialQuery,
                        selectedCategory = catalogState.selectedCategory,
                        onQueryChange = catalogViewModel::onMaterialQueryChange,
                        onCategoryChange = catalogViewModel::onCategoryChange,
                        onMaterial = { material -> viewModel.open(MobileCitizenRoute.Material(material.id)) },
                        onRefresh = { catalogViewModel.refresh(route) },
                        modifier = modifier
                    )
                    is MobileCitizenRoute.Material -> MobileMaterialDetailScreen(
                        detail = catalogState.materialDetails[route.id] ?: MobileCitizenLoad(),
                        cachedMaterial = catalogState.materials.content.orEmpty().firstOrNull { it.id == route.id },
                        onOpenCenter = { center -> viewModel.open(MobileCitizenRoute.Center(center.id)) },
                        onOpenCenters = { viewModel.open(Page.Centers) },
                        onRefresh = { catalogViewModel.refresh(route) },
                        modifier = modifier
                    )
                    Page.Centers -> MobileCentersScreen(
                        centers = catalogState.centers,
                        nearbyCenters = catalogState.nearbyCenters,
                        showingNearby = catalogState.showingNearby,
                        query = catalogState.centerQuery,
                        locationState = catalogState.locationState,
                        onQueryChange = catalogViewModel::onCenterQueryChange,
                        onShowAll = catalogViewModel::showAllCenters,
                        onSearchNearby = catalogViewModel::searchNearbyCenters,
                        onCancelLocation = catalogViewModel::cancelLocationRequest,
                        onOpenCenter = { center -> viewModel.open(MobileCitizenRoute.Center(center.id)) },
                        onOpenMap = {
                            catalogViewModel.selectMapCenter(null)
                            viewModel.open(MobileCitizenRoute.CentersMap)
                        },
                        onRefresh = { catalogViewModel.refresh(route) },
                        modifier = modifier
                    )
                    is MobileCitizenRoute.Center -> MobileCenterDetailScreen(
                        detail = catalogState.centerDetails[route.id] ?: MobileCitizenLoad(),
                        cachedCenter = catalogState.centers.content.orEmpty().firstOrNull { it.id == route.id }
                            ?: catalogState.nearbyCenters.content.orEmpty().firstOrNull { it.id == route.id },
                        onOpenMapForCenter = { center ->
                            catalogViewModel.selectMapCenter(center.id)
                            viewModel.open(MobileCitizenRoute.CentersMap)
                        },
                        onOpenMaterial = { material -> viewModel.open(MobileCitizenRoute.Material(material.id)) },
                        onOpenMaterialsCatalog = { viewModel.open(Page.Materials) },
                        onRefresh = { catalogViewModel.refresh(route) },
                        modifier = modifier
                    )
                    MobileCitizenRoute.CentersMap -> MobileCentersMapScreen(
                        centers = catalogState.centers,
                        selectedCenterId = catalogState.selectedMapCenterId,
                        locationState = catalogState.locationState,
                        onSelectCenter = catalogViewModel::selectMapCenter,
                        onCenterOnUser = catalogViewModel::centerMapOnUser,
                        onCancelLocation = catalogViewModel::cancelLocationRequest,
                        onOpenCenterDetail = { center -> viewModel.open(MobileCitizenRoute.Center(center.id)) },
                        onRefresh = { catalogViewModel.refresh(route) },
                        modifier = modifier
                    )
                    Page.History -> MobileHistoryScreen(
                        state.history, state.query, state.statusFilter, viewModel::onQueryChange,
                        viewModel::onFilterChange, viewModel::openDelivery, viewModel::refresh, modifier
                    )
                    Page.Points -> MobileEcoPointsScreen(state.points, viewModel::refresh, { viewModel.open(Page.Benefits) }, modifier)
                    is MobileCitizenRoute.Delivery -> MobileDeliveryScreen(
                        state.details[route.id] ?: MobileCitizenLoad(),
                        state.history.content.orEmpty().firstOrNull { it.id == route.id },
                        viewModel::refresh,
                        modifier
                    )
                    Page.Benefits, Page.Redemptions -> MobileBenefitsScreen(
                        initialHistory = route == Page.Redemptions,
                        pendingBenefits = featureState.pendingRedemptions,
                        onOpenPending = { viewModel.open(MobileCitizenRoute.Benefit(it)) },
                        benefits = featureState.benefits,
                        redemptions = featureState.redemptionsHistory,
                        points = state.points.content ?: state.dashboard.content?.points,
                        onOpenBenefit = { benefit -> viewModel.open(MobileCitizenRoute.Benefit(benefit.id)) },
                        onOpenRedemption = { redemption -> viewModel.open(MobileCitizenRoute.Redemption(redemption.id)) },
                        onRefresh = { featureViewModel.refresh(route) },
                        modifier = modifier
                    )
                    is MobileCitizenRoute.Benefit -> MobileBenefitDetailScreen(
                        detail = featureState.benefitDetails[route.id] ?: MobileCitizenLoad(),
                        cachedBenefit = featureState.benefits.content.orEmpty().firstOrNull { it.id == route.id },
                        benefitId = route.id,
                        pendingRequest = route.id in featureState.pendingRedemptions,
                        submitting = featureState.redemptionSubmitting,
                        message = featureState.redemptionMessage.takeIf { route.id == featureState.redemptionFeedbackBenefit },
                        errorMessage = featureState.redemptionError.takeIf { route.id == featureState.redemptionFeedbackBenefit },
                        onOpenHistory = { viewModel.open(Page.Redemptions) },
                        onSubmitRedemption = featureViewModel::submitRedemption,
                        onClearFeedback = featureViewModel::clearRedemptionFeedback,
                        onRefresh = { featureViewModel.refresh(route) },
                        modifier = modifier
                    )
                    is MobileCitizenRoute.Redemption -> MobileRedemptionDetailScreen(
                        detail = featureState.redemptionDetails[route.id] ?: MobileCitizenLoad(),
                        cachedRedemption = featureState.redemptionsHistory.content.orEmpty().firstOrNull { it.id == route.id },
                        cancelSubmitting = featureState.cancelRedemptionSubmitting,
                        cancelError = featureState.cancelRedemptionError,
                        onCancelRedemption = featureViewModel::cancelRedemption,
                        onClearCancelError = featureViewModel::clearCancelRedemptionError,
                        onRefresh = { featureViewModel.refresh(route) },
                        modifier = modifier
                    )
                    Page.Workshops -> MobileWorkshopsScreen(
                        workshops = featureState.workshops,
                        hasMore = featureState.workshopsCursor != null,
                        onLoadMore = featureViewModel::loadMoreWorkshops,
                        onOpenWorkshop = { workshop -> viewModel.open(MobileCitizenRoute.Workshop(workshop.id)) },
                        onRefresh = { featureViewModel.refresh(route) },
                        modifier = modifier
                    )
                    is MobileCitizenRoute.Workshop -> MobileWorkshopDetailScreen(
                        detail = featureState.workshopDetails[route.id] ?: MobileCitizenLoad(),
                        cachedWorkshop = featureState.workshops.content.orEmpty().firstOrNull { it.id == route.id },
                        onVerifyRegistration = { open ->
                            featureViewModel.verifyWorkshopRegistration(route.id) { link ->
                                if (viewModel.state.value.navigation.current == route) open(link)
                            }
                        },
                        onRefresh = { featureViewModel.refresh(route) },
                        modifier = modifier
                    )
                    Page.Campaigns -> MobileCampaignsScreen(
                        campaigns = featureState.campaigns,
                        hasMore = featureState.campaignsCursor != null,
                        onLoadMore = featureViewModel::loadMoreCampaigns,
                        onOpenCampaign = { campaign -> viewModel.open(MobileCitizenRoute.Campaign(campaign.id)) },
                        onRefresh = { featureViewModel.refresh(route) },
                        modifier = modifier
                    )
                    is MobileCitizenRoute.Campaign -> MobileCampaignDetailScreen(
                        detail = featureState.campaignDetails[route.id] ?: MobileCitizenLoad(),
                        cachedCampaign = featureState.campaigns.content.orEmpty().firstOrNull { it.id == route.id },
                        centersLoad = featureState.campaignCenters[route.id] ?: MobileCitizenLoad(),
                        onDonateToCampaign = { campaignId -> viewModel.open(MobileCitizenRoute.CreateDonation(campaignId = campaignId)) },
                        onOpenCenter = { center -> viewModel.open(MobileCitizenRoute.Center(center.id)) },
                        onRefresh = { featureViewModel.refresh(route) },
                        modifier = modifier
                    )
                    Page.Donations -> MobileDonationsScreen(
                        donations = featureState.donations,
                        onOpenDonation = { donation -> viewModel.open(MobileCitizenRoute.Donation(donation.id)) },
                        onCreateDonation = { viewModel.open(MobileCitizenRoute.CreateDonation()) },
                        onRefresh = { featureViewModel.refresh(route) },
                        modifier = modifier
                    )
                    is MobileCitizenRoute.Donation -> MobileDonationDetailScreen(
                        detail = featureState.donationDetails[route.id] ?: MobileCitizenLoad(),
                        cachedDonation = featureState.donations.content.orEmpty().firstOrNull { it.id == route.id },
                        cancelSubmitting = featureState.cancelDonationSubmitting,
                        cancelError = featureState.cancelDonationError,
                        onCancelDonation = featureViewModel::cancelDonation,
                        onClearCancelError = featureViewModel::clearCancelDonationError,
                        onRefresh = { featureViewModel.refresh(route) },
                        modifier = modifier
                    )
                    is MobileCitizenRoute.CreateDonation -> MobileCreateDonationScreen(
                        typesLoad = featureState.donationTypes,
                        centersLoad = catalogState.centers,
                        campaignsLoad = featureState.campaigns,
                        campaignDetails = featureState.campaignDetails,
                        campaignCenters = featureState.campaignCenters,
                        pendingRequest = featureState.pendingDonation,
                        pendingLoading = featureState.pendingDonationLoading,
                        initialCampaignId = route.campaignId,
                        initialCenterId = route.centerId,
                        submitting = featureState.donationSubmitting,
                        receipt = featureState.donationReceipt,
                        errorMessage = featureState.donationError,
                        onCampaignSelected = featureViewModel::loadDonationCampaign,
                        onRetryDonation = featureViewModel::retryDonation,
                        onRefresh = {
                            featureViewModel.refresh(route)
                            catalogViewModel.refresh(Page.Centers)
                        },
                        onSubmitDonation = featureViewModel::submitDonation,
                        onClearFeedback = featureViewModel::clearDonationFeedback,
                        onCreatedDone = { viewModel.selectDrawer(Page.Donations) },
                        modifier = modifier
                    )
                    Page.Information -> MobileInformationScreen(
                        onOpenRoute = viewModel::open,
                        modifier = modifier
                    )
                    Page.Announcements -> MobileAnnouncements(noticeState, noticeModel, viewModel::open, modifier)
                    Page.Notifications -> MobileNotificationScreen(noticeState, noticeModel, devices.available, pushAllowed,
                        pushStatus, devices::refresh, viewModel::open, modifier)
                    Page.NotificationPreferences -> MobileNoticePreferences(noticeState, noticeModel, modifier)
                    Page.LinkGoogle -> MobileGoogleForm(googleModel, linkGoogleSession, goBack, {
                        Toast.makeText(context, "Cuenta de Google vinculada.", Toast.LENGTH_SHORT).show()
                    }, modifier)
                    is MobileCitizenRoute.Notice -> MobileNoticeDetailScreen(route.publicId, noticeState, noticeModel, {
                        viewModel.open(it)
                        catalogViewModel.refresh(it)
                        featureViewModel.refresh(it)
                    }, modifier)
                    is MobileCitizenRoute.Announcement -> MobileAnnouncementDetail(route.id, noticeState, noticeModel, modifier)
                    Page.Tips -> MobileTipsScreen(modifier = modifier)
                    Page.Profile -> MobileProfileScreen(profileState, profileViewModel, viewModel::open, modifier, googleModel.available)
                    Page.EditProfile -> MobileEditProfileScreen(profileState, profileViewModel, {
                        if (viewModel.state.value.navigation.current == Page.EditProfile) viewModel.back()
                    }, modifier)
                    Page.ChangePassword -> MobileChangePasswordScreen(profileState, profileViewModel, modifier)
                    Page.EcoPersonaje -> MobileEcoPersonajeScreen(profileState, profileViewModel, appearance.reducedMotion, {
                        profileViewModel.beginWardrobe()
                        viewModel.open(Page.Wardrobe)
                    }, modifier)
                    Page.Wardrobe -> MobileWardrobeScreen(profileState, profileViewModel, goBack, modifier)
                    Page.Appearance -> MobileAppearanceScreen(appearance, updateAppearance, modifier)
                }
            }
        }
    }
}

@Composable
private fun CitizenDrawer(
    user: MobileUser,
    customization: MobileCustomization?,
    selected: Page,
    onSelect: (Page) -> Unit,
    onSignOut: () -> Unit
) {
    ModalDrawerSheet(drawerContainerColor = drawerGreen, drawerContentColor = Color.White) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Surface(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                color = drawerLogoSurface,
                shape = MobileComponentShapes.textField
            ) {
                Image(
                    painter = painterResource(R.drawable.logo_ecosuma_web),
                    contentDescription = "EcoSuma, cada acción suma",
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        .widthIn(max = 148.dp).fillMaxWidth().aspectRatio(1010f / 389f),
                    contentScale = ContentScale.Fit
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.size(52.dp).background(drawerSelected, CircleShape), contentAlignment = Alignment.Center) {
                    if (customization == null) CitizenIcon(MobileCitizenIcon.Person, color = drawerGreen)
                    else MobileEcoPersonajeArt(customization, Modifier.size(52.dp))
                }
                Column {
                    val name = user.fullName.ifBlank { user.nombre }
                    if (name.isNotBlank()) Text(name, style = MaterialTheme.typography.titleMedium)
                    Text("Ciudadano", color = drawerSelected, style = MaterialTheme.typography.bodyMedium)
                    user.colonia?.let { Text(it, color = drawerSelected, style = MaterialTheme.typography.bodyMedium) }
                }
            }
            HorizontalDivider(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), color = Color.White.copy(alpha = 0.24f))
            for (page in mobileDrawerPages) {
                CitizenDrawerItem(page.title, page.icon(), selected == page) { onSelect(page) }
            }
            HorizontalDivider(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), color = Color.White.copy(alpha = 0.24f))
            NavigationDrawerItem(
                label = { Text("Cerrar sesión") },
                selected = false,
                onClick = onSignOut,
                icon = { CitizenIcon(MobileCitizenIcon.Exit) },
                colors = NavigationDrawerItemDefaults.colors(
                    unselectedContainerColor = Color.White.copy(alpha = 0.10f),
                    unselectedTextColor = drawerSelected,
                    unselectedIconColor = drawerSelected
                )
            )
        }
    }
}

@Composable
private fun CitizenDrawerItem(title: String, icon: MobileCitizenIcon, selected: Boolean, onClick: () -> Unit) {
    NavigationDrawerItem(
        label = { Text(title) },
        selected = selected,
        onClick = onClick,
        icon = { CitizenIcon(icon) },
        colors = NavigationDrawerItemDefaults.colors(
            selectedContainerColor = drawerSelected,
            unselectedContainerColor = Color.Transparent,
            selectedTextColor = drawerGreen,
            unselectedTextColor = Color.White,
            selectedIconColor = drawerGreen,
            unselectedIconColor = Color.White
        )
    )
}

@Composable
internal fun CitizenIconButton(icon: MobileCitizenIcon, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(onClick, modifier = Modifier.semantics { contentDescription = label }, enabled = enabled) {
        CitizenIcon(icon)
    }
}

private fun Page.icon() = when (this) {
    Page.Home -> MobileCitizenIcon.Home
    Page.Materials -> MobileCitizenIcon.Leaf
    Page.Centers -> MobileCitizenIcon.Pin
    Page.Benefits, Page.Redemptions -> MobileCitizenIcon.Gift
    Page.Donations -> MobileCitizenIcon.Heart
    Page.Workshops -> MobileCitizenIcon.Calendar
    Page.Campaigns -> MobileCitizenIcon.Flag
    Page.Information -> MobileCitizenIcon.Info
    Page.Profile, Page.EditProfile, Page.ChangePassword, Page.EcoPersonaje, Page.Wardrobe, Page.Appearance -> MobileCitizenIcon.Person
    Page.Points -> MobileCitizenIcon.Points
    Page.History -> MobileCitizenIcon.History
    Page.Announcements, Page.Notifications, Page.NotificationPreferences -> MobileCitizenIcon.Bell
    Page.LinkGoogle -> MobileCitizenIcon.Person
    Page.Tips -> MobileCitizenIcon.Leaf
}
