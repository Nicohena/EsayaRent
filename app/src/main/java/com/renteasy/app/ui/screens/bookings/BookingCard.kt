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

@Composable
fun BookingCard(
    booking: Booking,
    canReview: Boolean,
    isReviewed: Boolean,
    onCancelClick: () -> Unit,
    onCompleteStay: () -> Unit,
    isCompleting: Boolean = false,
    onReviewClick: () -> Unit,
    onContactOwner: (String, String, String, String, String) -> Unit,
    onPayClick: () -> Unit = {}
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val dateFormatter = remember { SimpleDateFormat("MMM dd", Locale.getDefault()) }
    val startDateStr = dateFormatter.format(Date(booking.startDate))
    val endDateStr = dateFormatter.format(Date(booking.endDate))
    val yearStr = SimpleDateFormat("yyyy", Locale.getDefault()).format(Date(booking.startDate))
    val dateRangeText = "$startDateStr - $endDateStr, $yearStr"

    var showReceiptDialog by remember { mutableStateOf(false) }
    var showDropdownMenu by remember { mutableStateOf(false) }
    var showCancelConfirmation by remember { mutableStateOf(false) }
    var showCompleteConfirmation by remember { mutableStateOf(false) }

    if (showReceiptDialog) {
        ReceiptDialog(booking = booking, onDismiss = { showReceiptDialog = false })
    }

    if (showCompleteConfirmation) {
        AlertDialog(
            onDismissRequest = { if (!isCompleting) showCompleteConfirmation = false },
            title = { Text("Complete Stay / Check Out?", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "This marks your stay at ${booking.propertyTitle} as completed and checked out. " +
                        "Once completed, the booking can no longer be cancelled. You will then be able to leave a review."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showCompleteConfirmation = false
                        onCompleteStay()
                    },
                    enabled = !isCompleting,
                    colors = ButtonDefaults.buttonColors(containerColor = VerifiedGreen)
                ) {
                    Text("Complete Stay", color = Color.White, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showCompleteConfirmation = false },
                    enabled = !isCompleting
                ) {
                    Text("Not Yet")
                }
            },
            shape = RoundedCornerShape(16.dp)
        )
    }

    if (showCancelConfirmation) {
        AlertDialog(
            onDismissRequest = { showCancelConfirmation = false },
            title = { Text("Cancel Reservation?", fontWeight = FontWeight.Bold) },
            text = { Text("Are you sure you want to cancel this booking for ${booking.propertyTitle}? If you have paid, refunds will be processed based on cancellation policy.") },
            confirmButton = {
                Button(
                    onClick = {
                        showCancelConfirmation = false
                        onCancelClick()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color.Red)
                ) {
                    Text("Yes, Cancel", color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { showCancelConfirmation = false }) {
                    Text("No, Keep")
                }
            },
            shape = RoundedCornerShape(16.dp)
        )
    }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            com.renteasy.app.ui.components.RentEasyImage(
                model = booking.propertyImageUrl,
                contentDescription = null,
                modifier = Modifier.fillMaxWidth().height(160.dp).clip(RoundedCornerShape(12.dp)),
                contentScale = ContentScale.Crop
            )
            Spacer(Modifier.height(16.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(booking.propertyTitle, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onBackground, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                
                val statusText = when (booking.status) {
                    BookingStatus.CONFIRMED -> "Confirmed"
                    BookingStatus.PENDING -> "Pending"
                    BookingStatus.CANCELLED -> "Canceled"
                    BookingStatus.COMPLETED -> "Completed"
                }

                val statusColor = when (booking.status) {
                    BookingStatus.CONFIRMED -> VerifiedGreen
                    BookingStatus.PENDING -> MaterialTheme.colorScheme.primary
                    BookingStatus.CANCELLED -> Color.Red
                    BookingStatus.COMPLETED -> Color.Gray
                }

                Surface(
                    color = statusColor.copy(alpha = 0.1f),
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Row(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            when (booking.status) {
                                BookingStatus.CONFIRMED -> Icons.Rounded.CheckCircle
                                BookingStatus.PENDING -> Icons.Rounded.HourglassEmpty
                                BookingStatus.CANCELLED -> Icons.Rounded.Cancel
                                BookingStatus.COMPLETED -> Icons.Rounded.DoneAll
                            },
                            contentDescription = null,
                            tint = statusColor,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            statusText,
                            style = MaterialTheme.typography.labelSmall,
                            color = statusColor,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.CalendarToday, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text(dateRangeText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Payments, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text("${booking.totalPrice} ETB Total", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            
            if (booking.status == BookingStatus.PENDING || booking.status == BookingStatus.CONFIRMED) {
                Spacer(Modifier.height(20.dp))
                Row(modifier = Modifier.fillMaxWidth()) {
                    if (booking.status == BookingStatus.CONFIRMED) {
                        Button(
                            onClick = { showCompleteConfirmation = true },
                            enabled = !isCompleting,
                            modifier = Modifier.weight(1f).height(48.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = VerifiedGreen),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            if (isCompleting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = Color.White
                                )
                            } else {
                                Icon(Icons.Rounded.CheckCircle, null, modifier = Modifier.size(16.dp))
                            }
                            Spacer(Modifier.width(6.dp))
                            Text(
                                if (isCompleting) "Completing..." else "Complete Stay / Check Out",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            )
                        }
                    } else {
                        OutlinedButton(
                            onClick = { showCancelConfirmation = true },
                            modifier = Modifier.weight(1f).height(48.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text("Cancel Request", color = MaterialTheme.colorScheme.onBackground)
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Box {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    if (booking.status == BookingStatus.CONFIRMED) {
                                        showDropdownMenu = true
                                    } else {
                                        onContactOwner(
                                            booking.ownerId,
                                            "Property Owner",
                                            booking.propertyTitle,
                                            "${booking.totalPrice} ETB",
                                            booking.propertyImageUrl
                                        )
                                    }
                                }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (booking.status == BookingStatus.CONFIRMED) Icons.Rounded.MoreHoriz else Icons.Rounded.ChatBubbleOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onBackground
                                )
                            }
                        }

                        if (booking.status == BookingStatus.CONFIRMED) {
                            DropdownMenu(
                                expanded = showDropdownMenu,
                                onDismissRequest = { showDropdownMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("View Receipt") },
                                    onClick = {
                                        showDropdownMenu = false
                                        showReceiptDialog = true
                                    },
                                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.ReceiptLong, contentDescription = null) }
                                )
                                DropdownMenuItem(
                                    text = { Text("Contact Owner") },
                                    onClick = {
                                        showDropdownMenu = false
                                        onContactOwner(
                                            booking.ownerId,
                                            "Property Owner",
                                            booking.propertyTitle,
                                            "${booking.totalPrice} ETB",
                                            booking.propertyImageUrl
                                        )
                                    },
                                    leadingIcon = { Icon(Icons.Rounded.ChatBubbleOutline, contentDescription = null) }
                                )
                                DropdownMenuItem(
                                    text = { Text("View Rules & Policies") },
                                    onClick = {
                                        showDropdownMenu = false
                                        android.widget.Toast.makeText(context, "House Rules: Non-smoking, No pets, Standard checkout at 11 AM.", android.widget.Toast.LENGTH_LONG).show()
                                    },
                                    leadingIcon = { Icon(Icons.Rounded.Info, contentDescription = null) }
                                )
                                DropdownMenuItem(
                                    text = { Text("Cancel Booking") },
                                    onClick = {
                                        showDropdownMenu = false
                                        showCancelConfirmation = true
                                    },
                                    leadingIcon = { Icon(Icons.Rounded.Cancel, contentDescription = null) }
                                )
                            }
                        }
                    }
                }
                if (booking.status == BookingStatus.CONFIRMED &&
                    booking.paymentStatus != com.renteasy.app.domain.model.PaymentStatus.SUCCESS
                ) {
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = onPayClick,
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(
                            text = if (booking.totalPrice > 0) "Pay Now (${"%,d".format(booking.totalPrice)} ETB)" else "Pay Now",
                            color = Color.White,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            } else if (booking.status == BookingStatus.COMPLETED) {
                if (canReview) {
                    Spacer(Modifier.height(20.dp))
                    Button(
                        onClick = onReviewClick,
                        enabled = !isReviewed,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("review_action_${booking.id}"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.secondary,
                            disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant
                        ),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = if (isReviewed) {
                                    Icons.Rounded.CheckCircle
                                } else {
                                    Icons.Rounded.Star
                                },
                                contentDescription = null,
                                tint = if (isReviewed) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    Color.White
                                },
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (isReviewed) "Review Submitted" else "Rate Property & Stay",
                                color = if (isReviewed) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    Color.White
                                },
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }
}
