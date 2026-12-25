package com.renteasy.app.ui.screens.owner

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.renteasy.app.ui.theme.*
import coil.compose.AsyncImage
import com.renteasy.app.domain.model.Property
import com.renteasy.app.domain.model.PropertyStatus
import com.renteasy.app.domain.model.Booking
import java.util.Locale

@Composable
fun OwnerDashboardScreen(
    onAddListing: () -> Unit,
    onNavigateToVerification: () -> Unit,
    onNavigateToMyListings: () -> Unit,
    onMessageRenter: (renterId: String, renterName: String, propertyTitle: String, propertyPrice: String, propertyImage: String) -> Unit = { _, _, _, _, _ -> },
    viewModel: OwnerDashboardViewModel = hiltViewModel()
) {
    val myProperties by viewModel.ownerProperties.collectAsState()
    val approvedCount by viewModel.approvedCount.collectAsState()
    val pendingBookings by viewModel.pendingBookings.collectAsState()
    val acceptedBookings by viewModel.acceptedBookings.collectAsState()
    val busyBookingId by viewModel.busyBookingId.collectAsState()
    val ownerName by viewModel.ownerName.collectAsState()
    val totalEarnings by viewModel.totalEarnings.collectAsState()
    val occupancyRate by viewModel.occupancyRate.collectAsState()
    val ownerAverageRating by viewModel.ownerAverageRating.collectAsState()
    val ownerTotalReviews by viewModel.ownerTotalReviews.collectAsState()
    val verificationLevel by viewModel.verificationLevel.collectAsState()
    val actionMessage by viewModel.actionMessage.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current

    LaunchedEffect(actionMessage) {
        val msg = actionMessage ?: return@LaunchedEffect
        android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_SHORT).show()
        viewModel.consumeActionMessage()
    }

    var showVerificationDialog by remember { mutableStateOf(false) }
    var showPendingDialog by remember { mutableStateOf(false) }

    val handleAddListingClick = {
        when (verificationLevel) {
            com.renteasy.app.domain.model.UserVerificationLevel.FULLY_VERIFIED,
            com.renteasy.app.domain.model.UserVerificationLevel.ID_VERIFIED -> {
                onAddListing()
            }
            com.renteasy.app.domain.model.UserVerificationLevel.PENDING_REVIEW -> {
                showPendingDialog = true
            }
            else -> {
                showVerificationDialog = true
            }
        }
    }

    if (showVerificationDialog) {
        AlertDialog(
            onDismissRequest = { showVerificationDialog = false },
            title = { Text("Identity Verification Required", fontWeight = FontWeight.Bold) },
            text = { Text("To comply with local renting regulations and protect our users, you must verify your identity before adding listings.") },
            confirmButton = {
                Button(
                    onClick = {
                        showVerificationDialog = false
                        onNavigateToVerification()
                    }
                ) {
                    Text("Verify Now", color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { showVerificationDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showPendingDialog) {
        AlertDialog(
            onDismissRequest = { showPendingDialog = false },
            title = { Text("Verification Under Review", fontWeight = FontWeight.Bold) },
            text = { Text("Your identity documents are currently pending review. We will notify you as soon as your account is approved.") },
            confirmButton = {
                Button(
                    onClick = {
                        showPendingDialog = false
                        onNavigateToVerification()
                    }
                ) {
                    Text("Check Status", color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { showPendingDialog = false }) {
                    Text("Dismiss")
                }
            }
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            OwnerTopBar()
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = handleAddListingClick,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = Color.White,
                shape = CircleShape,
                modifier = Modifier.padding(bottom = 16.dp, end = 16.dp)
            ) {
                Icon(Icons.Default.Add, contentDescription = "Add Listing", modifier = Modifier.size(32.dp))
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp)
        ) {
            item {
                Column(modifier = Modifier.padding(vertical = 16.dp)) {
                    Text(
                        text = "Welcome Back,",
                        style = MaterialTheme.typography.headlineLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                        fontWeight = FontWeight.Light
                    )
                    Text(
                        text = ownerName,
                        style = MaterialTheme.typography.headlineLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Here is an overview of your rental business.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
                Spacer(Modifier.height(8.dp))
            }

            // --- Business Overview Cards ---
            item {
                EarningsCard(
                    totalEarnings = String.format("%,d", totalEarnings)
                )
                Spacer(Modifier.height(16.dp))
            }

            if (ownerAverageRating > 0.0) {
                item {
                    OwnerRatingCard(
                        averageRating = ownerAverageRating,
                        totalReviews = ownerTotalReviews
                    )
                    Spacer(Modifier.height(16.dp))
                }
            }

            item {
                Row(modifier = Modifier.fillMaxWidth()) {
                    ActiveListingsCard(
                        modifier = Modifier.weight(1.1f).clickable { onNavigateToMyListings() },
                        count = approvedCount
                    )
                    Spacer(Modifier.width(16.dp))
                     OccupancyCard(
                         modifier = Modifier.weight(1f),
                         rate = occupancyRate
                     )
                }
                Spacer(Modifier.height(24.dp))
            }

            // --- Pending Bookings Section ---
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Pending Booking Requests",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.width(200.dp)
                    )
                }
                Text(
                    "Manage new inquiries for your properties",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(bottom = 16.dp)
                )
            }

            // Live Booking Requests from Firestore
            if (pendingBookings.isEmpty()) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Box(modifier = Modifier.padding(20.dp), contentAlignment = Alignment.Center) {
                            Text("No pending requests.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
                        }
                    }
                }
            } else {
                items(pendingBookings) { request ->
                    BookingRequestItem(
                        booking = request,
                        isBusy = busyBookingId == request.id,
                        onAccept = { viewModel.acceptBooking(request.id) },
                        onReject = { viewModel.rejectBooking(request.id) },
                        onMessageRenter = {
                            onMessageRenter(
                                request.userId,
                                request.renterName.ifBlank { "Renter" },
                                request.propertyTitle,
                                "${request.totalPrice} ETB",
                                request.propertyImageUrl
                            )
                        }
                    )
                    Spacer(Modifier.height(12.dp))
                }
                item {
                    Spacer(Modifier.height(12.dp))
                }
            }

            // --- In Progress (Accepted) Bookings ---
            if (acceptedBookings.isNotEmpty()) {
                item {
                    Text(
                        "In Progress (${acceptedBookings.size})",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(bottom = 12.dp)
                    )
                }
                items(acceptedBookings) { booking ->
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    booking.propertyTitle.ifBlank { "Booking" },
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onBackground,
                                    modifier = Modifier.weight(1f)
                                )
                                Surface(
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text(
                                        "In Progress",
                                        color = MaterialTheme.colorScheme.primary,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "Accepted — once the renter takes the home, mark it reserved to hide it from renters.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 12.sp
                            )
                            Spacer(Modifier.height(12.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (booking.userId.isNotBlank()) {
                                    OutlinedButton(
                                        onClick = {
                                            onMessageRenter(
                                                booking.userId,
                                                booking.renterName.ifBlank { "Renter" },
                                                booking.propertyTitle,
                                                "${booking.totalPrice} ETB",
                                                booking.propertyImageUrl
                                            )
                                        },
                                        shape = RoundedCornerShape(10.dp)
                                    ) {
                                        Icon(
                                            Icons.Rounded.ChatBubbleOutline,
                                            contentDescription = "Message renter",
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                                OutlinedButton(
                                    onClick = { viewModel.rejectBooking(booking.id) },
                                    enabled = busyBookingId == null,
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text("Cancel")
                                }
                                Button(
                                    onClick = { viewModel.markBookingReserved(booking.id) },
                                    enabled = busyBookingId == null,
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text(
                                        if (busyBookingId == booking.id) "Updating..." else "Mark Reserved",
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // --- My Properties List ---
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "My Listings",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                        fontWeight = FontWeight.Bold
                    )
                    TextButton(onClick = onNavigateToMyListings) {
                        Text("Manage All", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                    }
                }
                Spacer(Modifier.height(16.dp))
            }

            if (myProperties.isEmpty()) {
                item {
                    EmptyListingsPlaceholder(handleAddListingClick)
                }
            } else {
                items(myProperties) { property ->
                    OwnerPropertyCard(property = property, onClick = onNavigateToMyListings)
                    Spacer(Modifier.height(12.dp))
                }
            }
            
            item {
                Spacer(Modifier.height(80.dp))
            }
        }
    }
}
