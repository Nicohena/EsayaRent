package com.renteasy.app.ui.screens.membership

import android.content.ActivityNotFoundException
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CardMembership
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.renteasy.app.domain.model.*
import com.renteasy.app.ui.navigation.AuthViewModel
import com.renteasy.app.ui.theme.VerifiedGreen
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MembershipScreen(
    onNavigateBack: () -> Unit,
    onContinueToHome: () -> Unit = onNavigateBack,
    viewModel: MembershipViewModel = hiltViewModel(),
    authViewModel: AuthViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsState()
    val user by authViewModel.currentUser.collectAsState(initial = null)
    val membership = user?.membershipState()
    val openCheckout = rememberMembershipCheckoutOpener { message ->
        viewModel.reportCheckoutFailure(message)
    }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("Renter Membership", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                tonalElevation = 1.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(20.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Rounded.CardMembership,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(28.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Text("RentEasy Membership", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "${MEMBERSHIP_FEE_ETB} ETB / year",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Renters pay ${MEMBERSHIP_FEE_ETB} ETB once a year to send booking requests. " +
                            "You can still browse homes at any time.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            MembershipStatusSummary(user = user, membership = membership)

            when (state.phase) {
                MembershipPhase.STARTING -> {
                    StatusRow(
                        color = MaterialTheme.colorScheme.primary,
                        text = "Starting secure Chapa checkout..."
                    )
                }
                MembershipPhase.AWAITING_PAYMENT -> {
                    StatusRow(
                        color = MaterialTheme.colorScheme.primary,
                        text = "Waiting for payment confirmation. Complete the Chapa checkout, then this updates automatically."
                    )
                }
                MembershipPhase.SUCCESS -> {
                    StatusRow(
                        color = VerifiedGreen,
                        text = state.message ?: "Membership is active for one year."
                    )
                    Button(
                        onClick = onContinueToHome,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Go to Home")
                    }
                }
                MembershipPhase.ERROR -> {
                    StatusRow(
                        color = MaterialTheme.colorScheme.error,
                        text = state.message ?: "Could not complete membership payment."
                    )
                }
                MembershipPhase.IDLE -> Unit
            }

            if (membership != MembershipState.NOT_REQUIRED &&
                state.phase != MembershipPhase.SUCCESS
            ) {
                val pendingTxRef = !state.txRef.isNullOrBlank()
                val buttonText = when {
                    state.phase == MembershipPhase.ERROR && pendingTxRef -> "Check payment status"
                    state.phase == MembershipPhase.AWAITING_PAYMENT -> "Waiting for payment..."
                    membership == MembershipState.ACTIVE ||
                        membership == MembershipState.EXPIRING_SOON -> "Renew ${MEMBERSHIP_FEE_ETB} ETB"
                    else -> "Pay ${MEMBERSHIP_FEE_ETB} ETB"
                }
                Button(
                    onClick = {
                        if (state.phase == MembershipPhase.ERROR && pendingTxRef) {
                            viewModel.retry(openCheckout)
                        } else {
                            viewModel.pay(openCheckout)
                        }
                    },
                    enabled = !state.isBusy,
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    if (state.phase == MembershipPhase.STARTING) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = Color.White
                        )
                    } else {
                        Text(buttonText, fontWeight = FontWeight.Bold)
                    }
                }
            }

            if (state.phase != MembershipPhase.SUCCESS) {
                TextButton(
                    onClick = onContinueToHome,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Continue browsing")
                }
            }
        }
    }
}

@Composable
private fun MembershipStatusSummary(user: User?, membership: MembershipState?) {
    if (user == null) return
    val (title, detail, color) = when (membership) {
        MembershipState.ACTIVE -> Triple(
            "Membership active",
            "Valid until ${formatMembershipDate(user.membershipExpiresAt)}.",
            VerifiedGreen
        )
        MembershipState.EXPIRING_SOON -> Triple(
            "Renewal coming soon",
            "Your membership expires on ${formatMembershipDate(user.membershipExpiresAt)}. Renew for ${MEMBERSHIP_FEE_ETB} ETB to avoid interruption.",
            Color(0xFFD97706)
        )
        MembershipState.EXPIRED -> Triple(
            "Membership expired",
            "Expired on ${formatMembershipDate(user.membershipExpiresAt)}. Pay ${MEMBERSHIP_FEE_ETB} ETB to renew and send booking requests.",
            MaterialTheme.colorScheme.error
        )
        MembershipState.PENDING -> Triple(
            "Payment required",
            "Pay ${MEMBERSHIP_FEE_ETB} ETB to activate your renter membership.",
            Color(0xFFD97706)
        )
        MembershipState.LEGACY -> Triple(
            "Account active",
            "Your existing renter account is active. Membership renewal will be required after the grace period.",
            VerifiedGreen
        )
        MembershipState.NOT_REQUIRED, null -> Triple(
            "Not required",
            "Renter membership is not required for this account.",
            MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    Surface(
        color = color.copy(alpha = 0.08f),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(title, fontWeight = FontWeight.Bold, color = color)
            Spacer(Modifier.height(4.dp))
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun StatusRow(color: Color, text: String) {
    Surface(
        color = color.copy(alpha = 0.08f),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (color == VerifiedGreen) Icons.Rounded.CheckCircle else Icons.Rounded.Info,
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(10.dp))
            Text(text, fontSize = 13.sp, color = color, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun rememberMembershipCheckoutOpener(onFailure: (String) -> Unit): (String) -> Unit {
    val context = LocalContext.current
    val failure = rememberUpdatedState(onFailure)
    return remember(context) {
        { url: String ->
            try {
                CustomTabsIntent.Builder()
                    .setShowTitle(true)
                    .build()
                    .launchUrl(context, Uri.parse(url))
            } catch (_: ActivityNotFoundException) {
                failure.value("No browser is available. Install a browser to pay with Chapa.")
            } catch (_: Exception) {
                failure.value("Could not open the payment page. Please try again.")
            }
        }
    }
}

fun formatMembershipDate(value: Long?): String {
    if (value == null || value <= 0L) return "N/A"
    return SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(value))
}
