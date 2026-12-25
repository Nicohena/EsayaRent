package com.renteasy.app.ui.screens.bookings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import coil.compose.AsyncImage
import com.renteasy.app.domain.model.Booking
import com.renteasy.app.domain.model.BookingStatus
import com.renteasy.app.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun MyBookingsScreen(
    onSignInRequired: () -> Unit = {},
    onContactOwner: (String, String, String, String, String) -> Unit,
    onPayBooking: (propertyId: String, days: Int, bookingId: String) -> Unit = { _, _, _ -> },
    viewModel: MyBookingsViewModel = hiltViewModel()
) {
    val currentUser by viewModel.currentUser.collectAsState(initial = null)
    var selectedTab by remember { mutableIntStateOf(0) }
    val tabs = listOf("Current", "History")

    val allBookings by viewModel.renterBookings.collectAsState()
    val reviewDialog by viewModel.reviewDialog.collectAsState()
    val reviewedBookingIds by viewModel.reviewedBookingIds.collectAsState()
    val actionMessage by viewModel.actionMessage.collectAsState()
    val completingBookingIds by viewModel.completingBookingIds.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(actionMessage) {
        val message = actionMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.clearActionMessage()
    }

    // Filter bookings based on selected tab
    val filteredBookings = remember(allBookings, selectedTab, currentUser?.id) {
        val uid = currentUser?.id
        val now = System.currentTimeMillis()
        when (selectedTab) {
            0 -> allBookings.filter { booking ->
                booking.status == BookingStatus.PENDING ||
                    booking.status == BookingStatus.CONFIRMED ||
                    (booking.status == BookingStatus.COMPLETED && (booking.endDate <= 0L || booking.endDate >= now))
            }
            else -> allBookings.filter { booking ->
                (booking.status == BookingStatus.COMPLETED && booking.endDate in 1 until now) ||
                    (booking.status == BookingStatus.CANCELLED && uid != null && booking.statusUpdatedBy == uid)
            }
        }
    }

    val activeConfirmedBooking = remember(allBookings) {
        allBookings.firstOrNull { it.status == BookingStatus.CONFIRMED }
    }

    if (currentUser == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.1f),
                        shape = CircleShape,
                        modifier = Modifier.size(80.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                            Icon(
                                Icons.Rounded.Lock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(36.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(24.dp))
                    Text(
                        text = "Access Your Bookings",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "Sign in or create a RentEasy account to track your rental history and manage active property reservations.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        lineHeight = 20.sp
                    )
                    Spacer(Modifier.height(32.dp))
                    Button(
                        onClick = onSignInRequired,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                    ) {
                        Text("Sign In or Register", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = Color.White)
                    }
                }
            }
        }
    } else {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                Column {
                    CenterAlignedTopAppBar(
                        title = { Text("My Bookings", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onBackground, fontWeight = FontWeight.Bold) },
                        colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = MaterialTheme.colorScheme.background)
                    )
                    
                    ScrollableTabRow(
                        selectedTabIndex = selectedTab,
                        containerColor = MaterialTheme.colorScheme.background,
                        contentColor = MaterialTheme.colorScheme.primary,
                        edgePadding = 20.dp,
                        divider = {},
                        indicator = { }
                    ) {
                        tabs.forEachIndexed { index, title ->
                            Tab(
                                selected = selectedTab == index,
                                onClick = { selectedTab = index },
                                modifier = Modifier.padding(bottom = 8.dp)
                            ) {
                                Surface(
                                    color = if (selectedTab == index) MaterialTheme.colorScheme.primary.copy(alpha = 0.2f) else MaterialTheme.colorScheme.surface,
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
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(20.dp)
            ) {
                item {
                    Text(
                        "Manage your current and historical property rentals.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(16.dp))
                }

                if (activeConfirmedBooking != null) {
                    item {
                        RentPaymentReminderCard(booking = activeConfirmedBooking)
                        Spacer(Modifier.height(16.dp))
                    }
                }

                if (filteredBookings.isEmpty()) {
                    item {
                        Box(modifier = Modifier.fillMaxWidth().height(250.dp), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(Icons.Rounded.FolderOpen, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(48.dp))
                                Spacer(Modifier.height(16.dp))
                                Text("No bookings found", color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                } else {
                    items(filteredBookings) { booking ->
                        BookingCard(
                            booking = booking,
                            canReview = booking.status == BookingStatus.COMPLETED &&
                                currentUser?.id != null &&
                                booking.userId == currentUser?.id,
                            isReviewed = booking.id in reviewedBookingIds,
                            onCancelClick = { viewModel.cancelBooking(booking.id) },
                            onCompleteStay = { viewModel.completeStay(booking.id) },
                            isCompleting = booking.id in completingBookingIds,
                            onReviewClick = { viewModel.openReviewDialog(booking) },
                            onContactOwner = onContactOwner,
                            onPayClick = {
                                onPayBooking(booking.propertyId, booking.numberOfDays.coerceAtLeast(1), booking.id)
                            }
                        )
                        Spacer(Modifier.height(16.dp))
                    }
                }

                item {
                    SecuredPaymentBanner()
                    Spacer(Modifier.height(32.dp))
                }
            }
        }

        reviewDialog?.let { dialog ->
            RatingDialog(
                state = dialog,
                onRatingSelected = viewModel::updateReviewRating,
                onCommentChanged = viewModel::updateReviewComment,
                onSubmit = viewModel::submitReview,
                onDismiss = viewModel::dismissReviewDialog
            )
        }
    }
}
