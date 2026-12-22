package com.renteasy.app.ui.screens.owner

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LocationCity
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import androidx.core.os.CancellationSignal
import com.renteasy.app.domain.model.EthiopiaGeo
import com.renteasy.app.domain.model.GeoCoordinate
import com.renteasy.app.domain.model.LocationPrecision
import com.renteasy.app.ui.screens.map.BindOsmMapLifecycle
import com.renteasy.app.ui.screens.map.OsmAttribution
import com.renteasy.app.ui.screens.map.rememberOsmMapView
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.overlay.FolderOverlay
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import java.util.Locale

/**
 * Add-property location picker: tap to drop an exact pin, use the device location, or fall back
 * to a district centroid. All pins are validated against the Addis Ababa bounds.
 */
@Composable
fun PropertyLocationPicker(
    latitude: Double?,
    longitude: Double?,
    district: String,
    locationText: String = "",
    precision: String?,
    errorMessage: String?,
    onLocationSelected: (latitude: Double, longitude: Double, precision: String) -> Unit,
    onPlaceResolved: (resolvedLocation: String?, resolvedDistrict: String?) -> Unit = { _, _ -> },
    onError: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val currentOnLocationSelected by rememberUpdatedState(onLocationSelected)
    val currentOnPlaceResolved by rememberUpdatedState(onPlaceResolved)
    val currentOnError by rememberUpdatedState(onError)
    val currentDistrict by rememberUpdatedState(district)
    val currentLocationText by rememberUpdatedState(locationText)

    var localError by remember { mutableStateOf<String?>(null) }
    var locating by remember { mutableStateOf(false) }
    val requester = remember { CurrentLocationRequester() }

    val initialCenter = remember {
        if (latitude != null && longitude != null && EthiopiaGeo.isWithinBounds(latitude, longitude)) {
            GeoCoordinate(latitude, longitude)
        } else {
            EthiopiaGeo.districtCentroid(district)
                ?: EthiopiaGeo.districtCentroid(locationText)
                ?: EthiopiaGeo.CENTER
        }
    }
    val mapView = rememberOsmMapView(initialCenter = initialCenter, initialZoom = 14f)
    val markerFolder = remember { FolderOverlay() }

    BindOsmMapLifecycle(mapView)

    fun selectAndResolvePlace(lat: Double, lng: Double, selectedPrecision: String) {
        localError = null
        currentOnLocationSelected(lat, lng, selectedPrecision)
        scope.launch {
            val (resolvedLoc, resolvedDist) = reverseGeocodeEthiopia(context, lat, lng)
            currentOnPlaceResolved(resolvedLoc, resolvedDist)
        }
    }

    // Two-way sync: when the user types a place/district and hasn't placed an exact pin,
    // geocode it within Ethiopia and move the map pin there.
    LaunchedEffect(locationText, district, precision) {
        if (precision == LocationPrecision.EXACT) return@LaunchedEffect
        val query = district.trim().ifBlank { locationText.trim() }
        if (query.length < 3) return@LaunchedEffect
        if (EthiopiaGeo.districtCentroid(query) != null) return@LaunchedEffect
        delay(500)
        val geocoded = forwardGeocodeEthiopia(context, query)
        if (geocoded != null && EthiopiaGeo.isWithinBounds(geocoded.latitude, geocoded.longitude)) {
            localError = null
            currentOnLocationSelected(
                geocoded.latitude,
                geocoded.longitude,
                LocationPrecision.APPROXIMATE
            )
        }
    }

    DisposableEffect(mapView, markerFolder) {
        mapView.overlays.add(markerFolder)
        val eventsOverlay = MapEventsOverlay(object : MapEventsReceiver {
            override fun singleTapConfirmedHelper(p: GeoPoint?): Boolean {
                val point = p ?: return false
                if (!EthiopiaGeo.isWithinBounds(point.latitude, point.longitude)) {
                    localError = EthiopiaGeo.OUT_OF_BOUNDS_MESSAGE
                    currentOnError(EthiopiaGeo.OUT_OF_BOUNDS_MESSAGE)
                    return true
                }
                selectAndResolvePlace(point.latitude, point.longitude, LocationPrecision.EXACT)
                return true
            }

            override fun longPressHelper(p: GeoPoint?): Boolean = false
        })
        mapView.overlays.add(eventsOverlay)
        onDispose {
            mapView.overlays.remove(eventsOverlay)
            mapView.overlays.remove(markerFolder)
            requester.cancel()
        }
    }

    LaunchedEffect(mapView, markerFolder, latitude, longitude) {
        markerFolder.items.clear()
        if (latitude != null && longitude != null) {
            val point = GeoPoint(latitude, longitude)
            markerFolder.add(
                Marker(mapView).apply {
                    position = point
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                    setInfoWindow(null)
                    title = "Listing location"
                }
            )
            mapView.controller.animateTo(point)
            mapView.invalidate()
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            locating = true
            requester.request(
                context = context,
                onSuccess = { location ->
                    locating = false
                    handleDeviceLocation(
                        location = location,
                        hasFinePermission = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true,
                        onLocationSelected = { lat, lng, prec ->
                            selectAndResolvePlace(lat, lng, prec)
                        },
                        onError = { message ->
                            localError = message
                            currentOnError(message)
                        }
                    )
                },
                onError = { message ->
                    locating = false
                    localError = message
                    currentOnError(message)
                }
            )
        } else {
            localError = "Location permission denied. Tap the map instead."
            currentOnError(localError!!)
        }
    }

    Column(modifier = modifier.testTag("property_location_picker")) {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier
                .fillMaxWidth()
                .height(240.dp)
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                AndroidView(
                    factory = { mapView },
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(16.dp))
                        .testTag("location_picker_map")
                )
                OsmAttribution(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = {
                    localError = null
                    if (hasLocationPermission(context)) {
                        locating = true
                        requester.request(
                            context = context,
                            onSuccess = { location ->
                                locating = false
                                handleDeviceLocation(
                                    location = location,
                                    hasFinePermission = hasFineLocationPermission(context),
                                    onLocationSelected = { lat, lng, prec ->
                                        selectAndResolvePlace(lat, lng, prec)
                                    },
                                    onError = { message ->
                                        localError = message
                                        currentOnError(message)
                                    }
                                )
                            },
                            onError = { message ->
                                locating = false
                                localError = message
                                currentOnError(message)
                            }
                        )
                    } else {
                        permissionLauncher.launch(
                            arrayOf(
                                Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION
                            )
                        )
                    }
                },
                enabled = !locating,
                modifier = Modifier
                    .weight(1f)
                    .testTag("use_current_location")
            ) {
                if (locating) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp
                    )
                } else {
                    Icon(
                        Icons.Rounded.MyLocation,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Spacer(Modifier.width(6.dp))
                Text(if (locating) "Locating..." else "Use current location", fontSize = 12.sp)
            }

            OutlinedButton(
                onClick = {
                    val query = currentDistrict.trim().ifBlank { currentLocationText.trim() }
                    if (query.isBlank()) {
                        localError = "Enter a location or district first, then tap District centre."
                        currentOnError(localError!!)
                    } else {
                        val centroid = EthiopiaGeo.districtCentroid(query)
                        if (centroid != null) {
                            localError = null
                            currentOnLocationSelected(
                                centroid.latitude,
                                centroid.longitude,
                                LocationPrecision.APPROXIMATE
                            )
                        } else {
                            scope.launch {
                                val geocoded = forwardGeocodeEthiopia(context, query)
                                if (geocoded != null && EthiopiaGeo.isWithinBounds(geocoded.latitude, geocoded.longitude)) {
                                    localError = null
                                    currentOnLocationSelected(
                                        geocoded.latitude,
                                        geocoded.longitude,
                                        LocationPrecision.APPROXIMATE
                                    )
                                } else {
                                    localError = "Could not find \"$query\" in Ethiopia. Tap the map to place a pin."
                                    currentOnError(localError!!)
                                }
                            }
                        }
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .testTag("use_district_centre")
            ) {
                Icon(
                    Icons.Rounded.LocationCity,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text("District centre", fontSize = 12.sp)
            }
        }

        Spacer(Modifier.height(6.dp))

        Text(
            text = when {
                latitude == null || longitude == null ->
                    "No pin yet. Tap the map, use your location, or use the district centre."
                precision == LocationPrecision.EXACT -> "Exact pin selected"
                else -> "Approximate district pin"
            },
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 12.sp,
            modifier = Modifier.testTag("location_precision")
        )

        if (latitude != null && longitude != null) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = String.format(Locale.US, "%.4f, %.4f", latitude, longitude),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 11.sp
            )
        }

        val displayedError = localError ?: errorMessage
        if (displayedError != null) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = displayedError,
                color = MaterialTheme.colorScheme.error,
                fontSize = 12.sp,
                modifier = Modifier.testTag("location_error")
            )
        }
    }
}

private fun hasLocationPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.ACCESS_FINE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

private const val EXACT_LOCATION_MAX_ACCURACY_METERS = 50f

private fun hasFineLocationPermission(context: Context): Boolean =
    ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.ACCESS_FINE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED

private fun handleDeviceLocation(
    location: Location,
    hasFinePermission: Boolean,
    onLocationSelected: (Double, Double, String) -> Unit,
    onError: (String) -> Unit
) {
    if (!EthiopiaGeo.isWithinBounds(location.latitude, location.longitude)) {
        onError("Your current location is outside Ethiopia. Tap the map to set the pin.")
        return
    }
    val isPrecise = hasFinePermission &&
        location.hasAccuracy() &&
        location.accuracy <= EXACT_LOCATION_MAX_ACCURACY_METERS
    val precision = if (isPrecise) LocationPrecision.EXACT else LocationPrecision.APPROXIMATE
    onLocationSelected(location.latitude, location.longitude, precision)
}

@Suppress("DEPRECATION")
private suspend fun forwardGeocodeEthiopia(context: Context, query: String): GeoCoordinate? =
    withContext(Dispatchers.IO) {
        if (!Geocoder.isPresent()) return@withContext null
        runCatching {
            val geocoder = Geocoder(context, Locale.US)
            val fullQuery = if (query.contains("ethiopia", ignoreCase = true)) query else "$query, Ethiopia"
            val results = geocoder.getFromLocationName(
                fullQuery,
                1,
                EthiopiaGeo.MIN_LATITUDE,
                EthiopiaGeo.MIN_LONGITUDE,
                EthiopiaGeo.MAX_LATITUDE,
                EthiopiaGeo.MAX_LONGITUDE
            )
            val first = results?.firstOrNull() ?: return@runCatching null
            GeoCoordinate(first.latitude, first.longitude)
        }.getOrNull()
    }

@Suppress("DEPRECATION")
private suspend fun reverseGeocodeEthiopia(
    context: Context,
    latitude: Double,
    longitude: Double
): Pair<String?, String?> = withContext(Dispatchers.IO) {
    if (Geocoder.isPresent()) {
        val fromGeocoder = runCatching {
            val geocoder = Geocoder(context, Locale.US)
            val addr = geocoder.getFromLocation(latitude, longitude, 1)?.firstOrNull()
                ?: return@runCatching null
            val locality = listOfNotNull(addr.subLocality, addr.locality, addr.adminArea)
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
                .joinToString(", ")
            val district = addr.subLocality?.takeIf { it.isNotBlank() }
                ?: addr.locality?.takeIf { it.isNotBlank() }
                ?: addr.subAdminArea?.takeIf { it.isNotBlank() }
                ?: addr.adminArea?.takeIf { it.isNotBlank() }
            Pair(locality.ifBlank { null }, district)
        }.getOrNull()
        if (fromGeocoder != null && (fromGeocoder.first != null || fromGeocoder.second != null)) {
            return@withContext fromGeocoder
        }
    }
    val fallback = EthiopiaGeo.nearestPlaceName(latitude, longitude)
    Pair(fallback, fallback)
}

/**
 * Resolves a single device location without Play Services. Checks recent cached fixes first for
 * speed, then requests a fresh fix across available providers and falls back to last known.
 */
private class CurrentLocationRequester {

    private var activeSignal: CancellationSignal? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var timeoutRunnable: Runnable? = null

    fun request(
        context: Context,
        onSuccess: (Location) -> Unit,
        onError: (String) -> Unit
    ) {
        cancel()
        val hasPermission =
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED
        if (!hasPermission) {
            onError("Location permission is required. Tap the map instead.")
            return
        }

        val manager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        if (manager == null) {
            onError("Location is unavailable on this device. Tap the map instead.")
            return
        }

        val allProviders = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(LocationManager.FUSED_PROVIDER)
            }
            add(LocationManager.NETWORK_PROVIDER)
            add(LocationManager.GPS_PROVIDER)
            add(LocationManager.PASSIVE_PROVIDER)
        }
        val bestLastKnown = allProviders
            .mapNotNull { provider -> runCatching { manager.getLastKnownLocation(provider) }.getOrNull() }
            .maxByOrNull { it.time }

        // If we already have a fresh fix (< 2 minutes old), return it immediately.
        if (bestLastKnown != null && System.currentTimeMillis() - bestLastKnown.time < 120_000L) {
            onSuccess(bestLastKnown)
            return
        }

        val enabledProviders = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(LocationManager.FUSED_PROVIDER)
            }
            add(LocationManager.NETWORK_PROVIDER)
            add(LocationManager.GPS_PROVIDER)
        }.filter { provider ->
            runCatching { manager.isProviderEnabled(provider) }.getOrDefault(false)
        }

        if (enabledProviders.isEmpty()) {
            if (bestLastKnown != null) {
                onSuccess(bestLastKnown)
            } else {
                onError("Location services are off. Turn them on or tap the map instead.")
            }
            return
        }

        val executor = ContextCompat.getMainExecutor(context)
        fun fetch(index: Int) {
            if (index >= enabledProviders.size) {
                if (bestLastKnown != null) {
                    onSuccess(bestLastKnown)
                } else {
                    onError("We couldn't get your location. Tap the map instead.")
                }
                return
            }
            val signal = CancellationSignal()
            activeSignal = signal
            var completed = false
            val timeout = Runnable {
                if (!completed) {
                    completed = true
                    signal.cancel()
                    fetch(index + 1)
                }
            }
            timeoutRunnable = timeout
            mainHandler.postDelayed(timeout, 8_000L)

            try {
                LocationManagerCompat.getCurrentLocation(
                    manager,
                    enabledProviders[index],
                    signal,
                    executor
                ) { location ->
                    if (completed) return@getCurrentLocation
                    completed = true
                    mainHandler.removeCallbacks(timeout)
                    if (location != null) {
                        onSuccess(location)
                    } else {
                        fetch(index + 1)
                    }
                }
            } catch (_: SecurityException) {
                completed = true
                mainHandler.removeCallbacks(timeout)
                onError("Location permission is required. Tap the map instead.")
            }
        }
        fetch(0)
    }

    fun cancel() {
        timeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        timeoutRunnable = null
        activeSignal?.cancel()
        activeSignal = null
    }
}
