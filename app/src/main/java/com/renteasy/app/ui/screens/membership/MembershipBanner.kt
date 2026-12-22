package com.renteasy.app.ui.screens.membership

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.renteasy.app.domain.model.MEMBERSHIP_FEE_ETB
import com.renteasy.app.domain.model.MembershipState
import com.renteasy.app.domain.model.User
import com.renteasy.app.domain.model.membershipState

/** Home banner warning renters when membership is unpaid or about to expire. */
@Composable
fun MembershipWarningBanner(
    user: User?,
    onPayClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (user == null) return
    val state = user.membershipState()
    val message = when (state) {
        MembershipState.EXPIRING_SOON ->
            "Your renter membership expires on ${formatMembershipDate(user.membershipExpiresAt)}. " +
                "Renew for ${MEMBERSHIP_FEE_ETB} ETB to keep sending booking requests."
        MembershipState.EXPIRED ->
            "Your renter membership has expired. Pay ${MEMBERSHIP_FEE_ETB} ETB to renew and send booking requests."
        MembershipState.PENDING ->
            "Activate your renter membership for ${MEMBERSHIP_FEE_ETB} ETB per year to send booking requests."
        else -> return
    }
    val title = when (state) {
        MembershipState.PENDING -> "Activate membership"
        else -> "Membership renewal"
    }
    val color = when (state) {
        MembershipState.EXPIRED -> MaterialTheme.colorScheme.error
        else -> Color(0xFFD97706)
    }

    Surface(
        color = color.copy(alpha = 0.10f),
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onPayClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Rounded.Warning,
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(22.dp)
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    fontWeight = FontWeight.Bold,
                    color = color,
                    fontSize = 13.sp
                )
                Text(
                    message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
