package com.renteasy.app.ui.screens.owner

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.renteasy.app.domain.model.Booking
import com.renteasy.app.domain.model.BookingStatus
import com.renteasy.app.ui.theme.VerifiedGreen
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Owner-focused booking management, separate from the business overview dashboard. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun OwnerBookingsScreen(
    viewModel: OwnerDashboardViewModel = hiltViewModel()
) {
    val bookings by viewModel.ownerBookings.collectAsState()
    val busyBookingId by viewModel.busyBookingId.collectAsState()
    val actionMessage by viewModel.actionMessage.collectAsState()
    val snackbarHostState = androidx.compose.material3.SnackbarHostState()
    var selectedTab by remember { mutableIntStateOf(0) }
    val tabs = listOf("Requests", "In progress", "Completed", "Canceled")

    LaunchedEffect(actionMessage) {
        val message = actionMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.consumeActionMessage()
    }

    val visibleBookings = remember(bookings, selectedTab) {
        val status = when (selectedTab) {
            0 -> BookingStatus.PENDING
            1 -> BookingStatus.CONFIRMED
            2 -> BookingStatus.COMPLETED
            else -> BookingStatus.CANCELLED
        }
        bookings.filter { it.status == status }
            .sortedByDescending { it.createdAt }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { androidx.compose.material3.SnackbarHost(snackbarHostState) },
        topBar = {
            Column {
                CenterAlignedTopAppBar(
                    title = {
                        Text(
                            "Bookings",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onBackground,
                            fontWeight = FontWeight.Bold
                        )
                    },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
                    )
                )
                ScrollableTabRow(
                    selectedTabIndex = selectedTab,
                    containerColor = MaterialTheme.colorScheme.background,
                    contentColor = MaterialTheme.colorScheme.primary,
                    edgePadding = 16.dp,
                    divider = {},
                    indicator = {}
                ) {
                    tabs.forEachIndexed { index, title ->
                        val tabStatus = when (index) {
                            0 -> BookingStatus.PENDING
                            1 -> BookingStatus.CONFIRMED
                            2 -> BookingStatus.COMPLETED
                            else -> BookingStatus.CANCELLED
                        }
                        val count = bookings.count { it.status == tabStatus }
                        Tab(
                            selected = selectedTab == index,
                            onClick = { selectedTab = index },
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp)
                        ) {
                            Surface(
                                color = if (selectedTab == index) {
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                } else MaterialTheme.colorScheme.surface,
                                shape = RoundedCornerShape(10.dp),
                                border = if (selectedTab == index) {
                                    BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                                } else null
                            ) {
                                Text(
                                    "$title ($count)",
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (selectedTab == index) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    ) { padding ->
        if (visibleBookings.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    androidx.compose.material3.Icon(
                        Icons.Rounded.FolderOpen,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        when (selectedTab) {
                            0 -> "No booking requests yet"
                            1 -> "No bookings in progress"
                            2 -> "No completed bookings yet"
                            else -> "No canceled bookings"
                        },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(visibleBookings, key = { it.id }) { booking ->
                    when (booking.status) {
                        BookingStatus.PENDING -> BookingRequestItem(
                            booking = booking,
                            isBusy = busyBookingId == booking.id,
                            onAccept = { viewModel.acceptBooking(booking.id) },
                            onReject = { viewModel.rejectBooking(booking.id) }
                        )
                        BookingStatus.CONFIRMED -> OwnerInProgressBookingCard(
                            booking = booking,
                            isBusy = busyBookingId == booking.id,
                            onMarkReserved = { viewModel.markBookingReserved(booking.id) }
                        )
                        BookingStatus.COMPLETED, BookingStatus.CANCELLED -> OwnerBookingHistoryCard(booking)
                    }
                }
            }
        }
    }
}

@Composable
private fun OwnerInProgressBookingCard(
    booking: Booking,
    isBusy: Boolean,
    onMarkReserved: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(booking.propertyTitle.ifBlank { "Booking" }, fontWeight = FontWeight.Bold)
            OwnerBookingDates(booking)
            Text("Total: ${booking.totalPrice} ETB", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(
                onClick = onMarkReserved,
                enabled = !isBusy,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = VerifiedGreen)
            ) {
                Text(if (isBusy) "Updating…" else "Mark as reserved", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun OwnerBookingHistoryCard(booking: Booking) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(booking.propertyTitle.ifBlank { "Booking" }, fontWeight = FontWeight.Bold)
            OwnerBookingDates(booking)
            Text("Total: ${booking.totalPrice} ETB", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                if (booking.status == BookingStatus.COMPLETED) "Completed" else "Canceled",
                color = if (booking.status == BookingStatus.COMPLETED) VerifiedGreen
                else MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun OwnerBookingDates(booking: Booking) {
    val formatter = remember { SimpleDateFormat("MMM d, yyyy", Locale.getDefault()) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.material3.Icon(
            Icons.Rounded.CalendarToday,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.width(6.dp))
        Text(
            "${formatter.format(Date(booking.startDate))} – ${formatter.format(Date(booking.endDate))}",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 13.sp
        )
    }
}
