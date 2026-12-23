package com.renteasy.app.ui.screens.owner

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.renteasy.app.domain.model.Booking
import com.renteasy.app.domain.model.BookingStatus
import com.renteasy.app.domain.model.Property
import com.renteasy.app.ui.screens.home.PropertyRatingBadge
import com.renteasy.app.ui.screens.owner.payment.ListingPaymentPhase
import com.renteasy.app.ui.screens.owner.payment.ListingPaymentStatusCard
import com.renteasy.app.ui.screens.owner.payment.ListingPaymentViewModel
import com.renteasy.app.ui.screens.owner.payment.PayListingFeeButton
import com.renteasy.app.ui.screens.owner.payment.rememberListingCheckoutOpener
import com.renteasy.app.domain.model.PropertyStatus
import com.renteasy.app.ui.theme.*
import kotlinx.coroutines.delay

@Composable
fun ListingCard(
    property: Property,
    stayBookings: List<Booking>,
    onPay: (Property) -> Unit,
    isPaymentBusy: Boolean,
    isPaymentDone: Boolean,
    onEdit: (Property) -> Unit,
    onAdjustPrice: (Property) -> Unit,
    onResubmit: (Property) -> Unit,
    onReList: (Property) -> Unit,
    onCancel: (Property) -> Unit,
    onDelete: (Property) -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            com.renteasy.app.ui.components.RentEasyImage(
                model = property.images.firstOrNull(),
                contentDescription = null,
                modifier = Modifier.fillMaxWidth().height(160.dp).clip(RoundedCornerShape(12.dp)),
                contentScale = ContentScale.Crop
            )
            Spacer(Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    property.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                val statusColor = when (property.status) {
                    PropertyStatus.APPROVED, PropertyStatus.AVAILABLE -> VerifiedGreen
                    PropertyStatus.DRAFT, PropertyStatus.PENDING, PropertyStatus.PENDING_REVIEW -> MaterialTheme.colorScheme.primary
                    PropertyStatus.CHANGES_REQUESTED -> Color(0xFFD97706)
                    else -> MaterialTheme.colorScheme.error
                }
                Surface(
                    color = statusColor.copy(alpha = 0.12f),
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = when (property.status) {
                                PropertyStatus.APPROVED, PropertyStatus.AVAILABLE -> Icons.Rounded.CheckCircle
                                PropertyStatus.DRAFT, PropertyStatus.PENDING, PropertyStatus.PENDING_REVIEW -> Icons.Rounded.HourglassEmpty
                                PropertyStatus.CHANGES_REQUESTED -> Icons.Rounded.Edit
                                else -> Icons.Rounded.Cancel
                            },
                            contentDescription = null,
                            tint = statusColor,
                            modifier = Modifier.size(12.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(property.status.name, style = MaterialTheme.typography.labelSmall, color = statusColor)
                    }
                }
                Spacer(Modifier.width(6.dp))
                ListingPaymentBadge(property.listingPaymentStatus, property.listingFeePaidTotal)
            }

            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.LocationOn, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text(property.location, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Payments, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text("${property.pricePerMonth} ETB / day", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Bed, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text("${property.bedrooms} bed · ${property.bathrooms} bath", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            if (property.averageRating > 0f) {
                Spacer(Modifier.height(6.dp))
                PropertyRatingBadge(
                    rating = property.averageRating.toDouble(),
                    reviewCount = property.reviewCount
                )
            }

            property.adminComment?.takeIf { it.isNotBlank() }?.let { comment ->
                Spacer(Modifier.height(8.dp))
                AdminCommentBanner(comment)
            }

            Spacer(Modifier.height(16.dp))

            // ─── Action Rows ──────────────────────────────────────────────
            val canDelete = property.status == PropertyStatus.DRAFT ||
                property.status == PropertyStatus.PENDING ||
                property.status == PropertyStatus.PENDING_REVIEW
            val canResubmit = property.status == PropertyStatus.CHANGES_REQUESTED
            val canCancel = property.status == PropertyStatus.PENDING_REVIEW ||
                property.status == PropertyStatus.CHANGES_REQUESTED ||
                property.status == PropertyStatus.APPROVED ||
                property.status == PropertyStatus.AVAILABLE

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Edit Button
                Button(
                    onClick = { onEdit(property) },
                    modifier = Modifier.weight(1f).height(44.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(Icons.Rounded.Edit, null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Edit", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }

                // Delete Button (only for statuses allowed by Firestore rules)
                if (canDelete) {
                    Surface(
                        color = MaterialTheme.colorScheme.error.copy(alpha = 0.1f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.height(44.dp).width(44.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                            IconButton(onClick = { onDelete(property) }, modifier = Modifier.fillMaxSize()) {
                                Icon(Icons.Rounded.Delete, contentDescription = "Delete listing", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }

            if (canResubmit || canCancel) {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (canResubmit) {
                        Button(
                            onClick = { onResubmit(property) },
                            enabled = !isPaymentBusy,
                            modifier = Modifier.weight(1f).height(40.dp),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("Resubmit", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    if (canCancel) {
                        OutlinedButton(
                            onClick = { onCancel(property) },
                            enabled = !isPaymentBusy,
                            modifier = Modifier.weight(1f).height(40.dp),
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
                        ) {
                            Text("Cancel", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            val now by produceState(System.currentTimeMillis()) {
                while (true) {
                    delay(60_000L)
                    value = System.currentTimeMillis()
                }
            }
            val gracePeriodMs = 24L * 60 * 60 * 1000 // 24 hours
            val isOccupiedByRenter = stayBookings.any { booking ->
                booking.propertyId == property.id && (
                    booking.status == BookingStatus.CONFIRMED ||
                        (booking.status == BookingStatus.COMPLETED &&
                            booking.endDate > 0 &&
                            booking.endDate + gracePeriodMs > now)
                    )
            }
            val isReadyToReList = (property.status == PropertyStatus.RESERVED || property.status == PropertyStatus.RENTED) && !isOccupiedByRenter

            if (isReadyToReList) {
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = { onReList(property) },
                    enabled = !isPaymentBusy,
                    modifier = Modifier.fillMaxWidth().height(44.dp),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = VerifiedGreen)
                ) {
                    Icon(
                        Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "Make Available / Re-list",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
            }
        }
    }
}
