package com.renteasy.app.ui.screens.owner

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.renteasy.app.domain.model.Booking
import com.renteasy.app.domain.model.BookingStatus
import com.renteasy.app.domain.model.Property
import com.renteasy.app.domain.model.PropertyCategory
import com.renteasy.app.ui.screens.home.PropertyRatingBadge
import com.renteasy.app.ui.screens.owner.payment.ListingPaymentPhase
import com.renteasy.app.ui.screens.owner.payment.ListingPaymentStatusCard
import com.renteasy.app.ui.screens.owner.payment.ListingPaymentViewModel
import com.renteasy.app.ui.screens.owner.payment.PayListingFeeButton
import com.renteasy.app.ui.screens.owner.payment.rememberListingCheckoutOpener
import com.renteasy.app.domain.model.PropertyStatus
import com.renteasy.app.ui.theme.*
import coil.compose.AsyncImage
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MyListingsScreen(
    onNavigateBack: () -> Unit,
    onAddProperty: () -> Unit,
    viewModel: OwnerDashboardViewModel = hiltViewModel(),
    paymentViewModel: ListingPaymentViewModel = hiltViewModel(),
    managementViewModel: ListingManagementViewModel = hiltViewModel()
) {
    val properties by viewModel.ownerProperties.collectAsState()
    val stayBookings by viewModel.stayBookings.collectAsState()
    val paymentState by paymentViewModel.state.collectAsState()
    val managementMessage by managementViewModel.message.collectAsState()
    val isManagementBusy by managementViewModel.isBusy.collectAsState()
    var selectedTab by remember { mutableIntStateOf(0) }
    val tabs = listOf("All", "Approved", "Pending")

    // Dialog states
    var propertyToDelete by remember { mutableStateOf<Property?>(null) }
    var propertyToEdit by remember { mutableStateOf<Property?>(null) }
    var propertyToAdjustPrice by remember { mutableStateOf<Property?>(null) }
    var propertyToCancel by remember { mutableStateOf<Property?>(null) }
    var propertyToReList by remember { mutableStateOf<Property?>(null) }
    var snackMessage by remember { mutableStateOf<String?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }

    val openCheckout = rememberListingCheckoutOpener { message ->
        snackMessage = message
        paymentViewModel.reportCheckoutFailure(message)
    }

    LaunchedEffect(snackMessage) {
        snackMessage?.let {
            snackbarHostState.showSnackbar(it)
            snackMessage = null
        }
    }

    LaunchedEffect(paymentState.message) {
        paymentState.message?.let {
            snackMessage = it
            paymentViewModel.consumeMessage()
        }
    }

    LaunchedEffect(managementMessage) {
        managementMessage?.let {
            snackMessage = it
            managementViewModel.clearMessage()
        }
    }

    val filteredProperties = when (selectedTab) {
        1 -> properties.filter {
            it.status == PropertyStatus.APPROVED || it.status == PropertyStatus.AVAILABLE
        }
        2 -> properties.filter {
            it.status == PropertyStatus.DRAFT ||
                it.status == PropertyStatus.PENDING ||
                it.status == PropertyStatus.PENDING_REVIEW ||
                it.status == PropertyStatus.CHANGES_REQUESTED
        }
        else -> properties
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            Column {
                CenterAlignedTopAppBar(
                    title = {
                        Text(
                            "My Listings",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onBackground,
                            fontWeight = FontWeight.Bold
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onNavigateBack) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, null, tint = MaterialTheme.colorScheme.onBackground)
                        }
                    },
                    actions = {
                        IconButton(onClick = onAddProperty) {
                            Icon(Icons.Rounded.Add, contentDescription = "Add property", tint = MaterialTheme.colorScheme.primary)
                        }
                    },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = MaterialTheme.colorScheme.background)
                )

                ScrollableTabRow(
                    selectedTabIndex = selectedTab,
                    containerColor = MaterialTheme.colorScheme.background,
                    contentColor = MaterialTheme.colorScheme.primary,
                    edgePadding = 20.dp,
                    divider = {},
                    indicator = {}
                ) {
                    tabs.forEachIndexed { index, title ->
                        Tab(
                            selected = selectedTab == index,
                            onClick = { selectedTab = index },
                            modifier = Modifier.padding(bottom = 8.dp)
                        ) {
                            Surface(
                                color = if (selectedTab == index) MaterialTheme.colorScheme.primary.copy(alpha = 0.15f) else MaterialTheme.colorScheme.surface,
                                shape = RoundedCornerShape(12.dp),
                                border = if (selectedTab == index) BorderStroke(1.dp, MaterialTheme.colorScheme.primary) else null,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    title,
                                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (selectedTab == index) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    ) { padding ->
        if (properties.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.HomeWork, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(64.dp))
                    Spacer(Modifier.height(16.dp))
                    Text("No listings yet", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = onAddProperty) {
                        Text("Add your first property", color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                if (paymentState.phase != ListingPaymentPhase.IDLE) {
                    item {
                        ListingPaymentStatusCard(
                            state = paymentState,
                            onRetry = { paymentViewModel.retry(openCheckout) }
                        )
                    }
                }

                items(filteredProperties, key = { it.id }) { property ->
                    ListingCard(
                        property = property,
                        stayBookings = stayBookings,
                        onPay = { selected -> paymentViewModel.pay(selected.id, openCheckout) },
                        isPaymentBusy = paymentState.isBusyFor(property.id) || isManagementBusy,
                        isPaymentDone = paymentState.phase == ListingPaymentPhase.SUCCESS &&
                            paymentState.propertyId == property.id,
                        onEdit = { selected -> propertyToEdit = selected },
                        onAdjustPrice = { selected -> propertyToAdjustPrice = selected },
                        onResubmit = { selected -> managementViewModel.resubmitAfterChanges(selected.id) },
                        onReList = { selected -> propertyToReList = selected },
                        onCancel = { selected -> propertyToCancel = selected },
                        onDelete = { selected -> propertyToDelete = selected }
                    )
                }
            }
        }
    }

    // ─── Delete Confirmation Dialog ───────────────────────────────────────
    propertyToDelete?.let { prop ->
        AlertDialog(
            onDismissRequest = { propertyToDelete = null },
            icon = { Icon(Icons.Rounded.DeleteForever, null, tint = MaterialTheme.colorScheme.error) },
            title = { Text("Delete Listing?", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "Are you sure you want to permanently delete \"${prop.title}\"? This action cannot be undone.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteProperty(prop.id) { success ->
                            snackMessage = if (success) "\"${prop.title}\" deleted successfully." else "Failed to delete listing."
                        }
                        propertyToDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Delete", color = Color.White, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { propertyToDelete = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    // ─── Edit Listing Dialog ──────────────────────────────────────────────
    propertyToEdit?.let { prop ->
        EditListingDialog(
            property = prop,
            onDismiss = { propertyToEdit = null },
            onSave = { updated ->
                viewModel.updateProperty(updated) { success ->
                    if (success) {
                        snackMessage = "Listing updated successfully!"
                        propertyToEdit = null
                    } else {
                        snackMessage = "Failed to update listing."
                    }
                }
            }
        )
    }

    // ─── Adjust Price Dialog ──────────────────────────────────────────────
    propertyToAdjustPrice?.let { prop ->
        AdjustPriceDialog(
            property = prop,
            onDismiss = { propertyToAdjustPrice = null },
            onConfirm = { newPrice ->
                propertyToAdjustPrice = null
                managementViewModel.adjustPrice(
                    propertyId = prop.id,
                    newPrice = newPrice,
                    onCheckoutRequired = { txRef, checkoutUrl, deltaFee ->
                        openCheckout(checkoutUrl)
                        paymentViewModel.trackPayment(prop.id, txRef, deltaFee)
                    },
                    onCompleted = { _ -> }
                )
            }
        )
    }

    // ─── Cancel Listing Dialog ────────────────────────────────────────────
    propertyToCancel?.let { prop ->
        CancelListingDialog(
            property = prop,
            onDismiss = { propertyToCancel = null },
            onConfirm = {
                propertyToCancel = null
                managementViewModel.cancelListing(prop.id)
            }
        )
    }

    propertyToReList?.let { prop ->
        AlertDialog(
            onDismissRequest = { propertyToReList = null },
            icon = { Icon(Icons.Rounded.CheckCircle, null, tint = VerifiedGreen) },
            title = { Text("Re-list Property?", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "Make \"${prop.title}\" available to renters again? " +
                        "Only re-list after the current stay has ended and the 24-hour checkout grace period has passed.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        propertyToReList = null
                        managementViewModel.reListProperty(prop.id)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = VerifiedGreen)
                ) {
                    Text("Re-list", color = Color.White, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { propertyToReList = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

// ─── Edit Listing Dialog ──────────────────────────────────────────────────────
@Composable
fun EditListingDialog(
    property: Property,
    onDismiss: () -> Unit,
    onSave: (Property) -> Unit
) {
    val context = LocalContext.current
    var title by remember { mutableStateOf(property.title) }
    var location by remember { mutableStateOf(property.location) }
    var district by remember { mutableStateOf(property.district) }
    var price by remember { mutableStateOf(property.pricePerMonth.toString()) }
    var description by remember { mutableStateOf(property.description) }
    var bedrooms by remember { mutableStateOf(property.bedrooms.toString()) }
    var bathrooms by remember { mutableStateOf(property.bathrooms.toString()) }
    var areaM2 by remember { mutableStateOf(property.areaM2.toString()) }
    var category by remember { mutableStateOf(property.category) }
    var images by remember(property.id) { mutableStateOf(property.images) }
    var latitude by remember(property.id) { mutableStateOf(property.latitude) }
    var longitude by remember(property.id) { mutableStateOf(property.longitude) }
    var locationPrecision by remember(property.id) { mutableStateOf(property.locationPrecision) }
    var locationError by remember { mutableStateOf<String?>(null) }
    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { selectedUris ->
        val remaining = (AddPropertyViewModel.MAX_IMAGES - images.size).coerceAtLeast(0)
        val added = selectedUris.take(remaining).mapIndexedNotNull { index, uri ->
            cachePropertyEditImage(context, uri, index)
        }
        images = (images + added).distinct()
    }
    val canSave = title.isNotBlank() && location.isNotBlank() && price.isNotBlank()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Edit, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Edit Listing", fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Property Title") },
                    leadingIcon = { Icon(Icons.Rounded.Home, null) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    singleLine = true
                )
                OutlinedTextField(
                    value = location,
                    onValueChange = { location = it },
                    label = { Text("Location") },
                    leadingIcon = { Icon(Icons.Rounded.LocationOn, null) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    singleLine = true
                )
                OutlinedTextField(
                    value = district,
                    onValueChange = { district = it },
                    label = { Text("District / Sub-city") },
                    leadingIcon = { Icon(Icons.Rounded.LocationCity, null) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    singleLine = true
                )
                Text("Map location", style = MaterialTheme.typography.labelLarge)
                PropertyLocationPicker(
                    latitude = latitude,
                    longitude = longitude,
                    district = district,
                    locationText = location,
                    precision = locationPrecision,
                    errorMessage = locationError,
                    onLocationSelected = { lat, lng, precision ->
                        latitude = lat
                        longitude = lng
                        locationPrecision = precision
                        locationError = null
                    },
                    onPlaceResolved = { resolvedLocation, resolvedDistrict ->
                        if (!resolvedLocation.isNullOrBlank()) location = resolvedLocation
                        if (!resolvedDistrict.isNullOrBlank()) district = resolvedDistrict
                    },
                    onError = { locationError = it },
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Property type", style = MaterialTheme.typography.labelLarge)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(PropertyCategory.values().toList()) { option ->
                        FilterChip(
                            selected = category == option,
                            onClick = { category = option },
                            label = { Text(option.label) }
                        )
                    }
                }
                OutlinedTextField(
                    value = price,
                    onValueChange = { price = it.filter { c -> c.isDigit() } },
                    label = { Text("Price per Day (ETB)") },
                    leadingIcon = { Icon(Icons.Rounded.Payments, null) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    singleLine = true
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = bedrooms,
                        onValueChange = { bedrooms = it.filter { c -> c.isDigit() } },
                        label = { Text("Beds") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = bathrooms,
                        onValueChange = { bathrooms = it.filter { c -> c.isDigit() } },
                        label = { Text("Baths") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        singleLine = true
                    )
                }
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Description") },
                    modifier = Modifier.fillMaxWidth().height(120.dp),
                    shape = RoundedCornerShape(12.dp)
                )
                OutlinedTextField(
                    value = areaM2,
                    onValueChange = { areaM2 = it.filter { char -> char.isDigit() } },
                    label = { Text("Area (m²)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    singleLine = true
                )

                Text("Property photos (${images.size}/${AddPropertyViewModel.MAX_IMAGES})", style = MaterialTheme.typography.labelLarge)
                if (images.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(images) { image ->
                            Box(Modifier.size(88.dp)) {
                                AsyncImage(
                                    model = image,
                                    contentDescription = "Property photo",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp))
                                )
                                IconButton(
                                    onClick = { images = images - image },
                                    modifier = Modifier.align(Alignment.TopEnd).size(30.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.Close,
                                        contentDescription = "Remove photo",
                                        tint = Color.White,
                                        modifier = Modifier
                                            .background(Color.Black.copy(alpha = 0.65f), RoundedCornerShape(50))
                                            .padding(3.dp)
                                            .size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
                if (images.size < AddPropertyViewModel.MAX_IMAGES) {
                    OutlinedButton(
                        onClick = { imagePicker.launch("image/*") },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.AddAPhoto, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Add photos")
                    }
                }
                if (!canSave) {
                    Text(
                        "Title, location and price are required to save.",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val updated = property.copy(
                        title = title.trim(),
                        location = location.trim(),
                        district = district.trim(),
                        pricePerMonth = price.toIntOrNull() ?: property.pricePerMonth,
                        description = description.trim(),
                        bedrooms = bedrooms.toIntOrNull() ?: property.bedrooms,
                        bathrooms = bathrooms.toIntOrNull() ?: property.bathrooms,
                        areaM2 = areaM2.toIntOrNull() ?: 0,
                        category = category,
                        images = images,
                        latitude = latitude,
                        longitude = longitude,
                        locationPrecision = locationPrecision,
                        status = property.status
                    )
                    onSave(updated)
                },
                enabled = canSave,
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Rounded.Save, null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Save Changes", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

private fun cachePropertyEditImage(
    context: android.content.Context,
    uri: Uri,
    index: Int
): String? {
    return try {
        val file = java.io.File(
            context.cacheDir,
            "property_edit_${System.currentTimeMillis()}_$index.jpg"
        )
        val input = context.contentResolver.openInputStream(uri) ?: return null
        input.use { source -> file.outputStream().use { output -> source.copyTo(output) } }
        Uri.fromFile(file).toString()
    } catch (error: Exception) {
        android.util.Log.e("MyListingsScreen", "Could not cache selected property photo", error)
        null
    }
}

// ─── Listing Card ─────────────────────────────────────────────────────────────
