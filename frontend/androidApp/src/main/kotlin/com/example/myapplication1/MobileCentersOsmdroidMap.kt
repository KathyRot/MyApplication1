package com.example.myapplication1

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.ecosuma.app.mobile.screens.MobileMapCenter
import com.ecosuma.app.mobile.screens.MobileMapProps
import java.io.File
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.CopyrightOverlay
import org.osmdroid.views.overlay.Marker

@Composable
fun MobileCentersOsmdroidMap(
    props: MobileMapProps,
    modifier: Modifier = Modifier
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnSelect by rememberUpdatedState(props.onSelectCenter)
    var mapViewRef by remember { mutableStateOf<MapView?>(null) }
    var lastViewportSignature by remember { mutableStateOf<String?>(null) }

    DisposableEffect(lifecycleOwner, mapViewRef) {
        val mapView = mapViewRef
        if (mapView == null) {
            onDispose {}
        } else {
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_RESUME -> mapView.onResume()
                    Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                    else -> Unit
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(observer)
                mapView.onPause()
                mapView.onDetach()
            }
        }
    }

    LaunchedEffect(
        mapViewRef,
        props.centers,
        props.selectedCenterId,
        props.userLatitude,
        props.userLongitude
    ) {
        val mapView = mapViewRef ?: return@LaunchedEffect
        val validCenters = props.centers.filter {
            it.latitude.isFinite() && it.longitude.isFinite() &&
                it.latitude in -90.0..90.0 && it.longitude in -180.0..180.0
        }
        val userGeoPoint = validGeoPointOrNull(props.userLatitude, props.userLongitude)

        val overlaysToKeep = mapView.overlays.filterIsInstance<CopyrightOverlay>()
        mapView.overlays.clear()
        mapView.overlays.addAll(overlaysToKeep)

        val defaultIcon = createCenterPinDrawable(mapView.context, selected = false)
        val selectedIcon = createCenterPinDrawable(mapView.context, selected = true)

        validCenters.forEach { center ->
            val isSelected = center.id == props.selectedCenterId
            val marker = Marker(mapView).apply {
                position = GeoPoint(center.latitude, center.longitude)
                title = center.name
                snippet = buildCenterSnippet(center)
                icon = if (isSelected) selectedIcon else defaultIcon
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                setOnMarkerClickListener { clicked, _ ->
                    currentOnSelect(center.id)
                    clicked.showInfoWindow()
                    true
                }
            }
            mapView.overlays.add(marker)
            if (isSelected) {
                marker.showInfoWindow()
            }
        }

        if (userGeoPoint != null) {
            val userMarker = Marker(mapView).apply {
                position = userGeoPoint
                title = "Tu ubicación actual"
                icon = createUserLocationDrawable(mapView.context)
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            }
            mapView.overlays.add(userMarker)
        }

        val viewportSignature = buildString {
            append(validCenters.joinToString(",") { "${it.id}:${it.latitude}:${it.longitude}" })
            append("|sel=${props.selectedCenterId}")
            append("|user=${userGeoPoint?.latitude},${userGeoPoint?.longitude}")
        }

        if (viewportSignature != lastViewportSignature) {
            lastViewportSignature = viewportSignature
            val selectedCenter = validCenters.firstOrNull { it.id == props.selectedCenterId }
            when {
                userGeoPoint != null && validCenters.isEmpty() -> {
                    mapView.controller.setZoom(15.5)
                    mapView.controller.animateTo(userGeoPoint)
                }
                selectedCenter != null && userGeoPoint != null -> {
                    val points = listOf(
                        GeoPoint(selectedCenter.latitude, selectedCenter.longitude),
                        userGeoPoint
                    )
                    framePoints(mapView, points)
                }
                selectedCenter != null -> {
                    mapView.controller.setZoom(15.5)
                    mapView.controller.animateTo(GeoPoint(selectedCenter.latitude, selectedCenter.longitude))
                }
                validCenters.size == 1 -> {
                    val only = validCenters.first()
                    mapView.controller.setZoom(15.0)
                    mapView.controller.setCenter(GeoPoint(only.latitude, only.longitude))
                }
                validCenters.size > 1 -> {
                    val points = validCenters.map { GeoPoint(it.latitude, it.longitude) } +
                        listOfNotNull(userGeoPoint)
                    framePoints(mapView, points)
                }
            }
        }

        mapView.invalidate()
    }

    AndroidView(
        modifier = modifier.fillMaxSize(),
        factory = { context ->
            configureOsmdroid(context)
            MapView(context).apply {
                setTileSource(TileSourceFactory.MAPNIK)
                setMultiTouchControls(true)
                zoomController.setVisibility(CustomZoomButtonsController.Visibility.SHOW_AND_FADEOUT)
                isHorizontalMapRepetitionEnabled = false
                isVerticalMapRepetitionEnabled = false
                minZoomLevel = 3.0
                maxZoomLevel = 19.0
                overlays.add(CopyrightOverlay(context))
                onResume()
                mapViewRef = this
            }
        }
    )
}

private fun configureOsmdroid(context: Context) {
    val config = Configuration.getInstance()
    val baseDir = File(context.cacheDir, "osmdroid").apply { mkdirs() }
    val tileCache = File(baseDir, "tiles").apply { mkdirs() }
    config.osmdroidBasePath = baseDir
    config.osmdroidTileCache = tileCache
    config.userAgentValue = context.packageName
}

private fun framePoints(mapView: MapView, points: List<GeoPoint>) {
    if (points.isEmpty()) return
    val box = BoundingBox.fromGeoPointsSafe(points)
    mapView.post {
        if (mapView.width > 0 && mapView.height > 0) {
            mapView.zoomToBoundingBox(box, true, 96)
        } else {
            mapView.controller.setZoom(13.5)
            mapView.controller.setCenter(box.centerWithDateLine)
        }
    }
}

private fun validGeoPointOrNull(lat: Double?, lon: Double?): GeoPoint? {
    if (lat == null || lon == null) return null
    if (!lat.isFinite() || !lon.isFinite()) return null
    if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
    return GeoPoint(lat, lon)
}

private fun buildCenterSnippet(center: MobileMapCenter): String {
    val distance = center.distanceKm?.let { " · %.2f km".format(it) } ?: ""
    return "${center.address}$distance"
}

private fun createCenterPinDrawable(context: Context, selected: Boolean): Drawable {
    val density = context.resources.displayMetrics.density
    val width = (if (selected) 36 else 30) * density
    val height = (if (selected) 46 else 38) * density
    val bitmap = Bitmap.createBitmap(width.toInt(), height.toInt(), Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)

    val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (selected) Color.parseColor("#D84315") else Color.parseColor("#2E7D32")
        style = Paint.Style.FILL
    }
    val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * density
    }
    val innerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }

    val radius = width * 0.38f
    val cx = width / 2f
    val cy = radius + 2f * density
    val path = Path().apply {
        addCircle(cx, cy, radius, Path.Direction.CW)
        moveTo(cx - radius * 0.72f, cy + radius * 0.45f)
        lineTo(cx, height - 2f * density)
        lineTo(cx + radius * 0.72f, cy + radius * 0.45f)
        close()
    }
    canvas.drawPath(path, fillPaint)
    canvas.drawCircle(cx, cy, radius, strokePaint)
    canvas.drawCircle(cx, cy, radius * 0.36f, innerPaint)
    return BitmapDrawable(context.resources, bitmap)
}

private fun createUserLocationDrawable(context: Context): Drawable {
    val density = context.resources.displayMetrics.density
    val size = (28 * density).toInt()
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)

    val center = size / 2f
    val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(65, 30, 136, 229)
        style = Paint.Style.FILL
    }
    val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }
    val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1E88E5")
        style = Paint.Style.FILL
    }

    canvas.drawCircle(center, center, center * 0.92f, haloPaint)
    canvas.drawCircle(center, center, center * 0.54f, borderPaint)
    canvas.drawCircle(center, center, center * 0.38f, dotPaint)
    return BitmapDrawable(context.resources, bitmap)
}
