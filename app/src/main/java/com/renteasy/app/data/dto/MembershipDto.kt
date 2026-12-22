package com.renteasy.app.data.dto

/** Response from `POST /membership/intent`. */
data class MembershipIntentDto(
    val txRef: String? = null,
    val checkoutUrl: String? = null,
    val amount: Int? = null,
    val currency: String? = null
)

/** Response from `GET /membership/payment/{txRef}`. */
data class MembershipPaymentStatusDto(
    val txRef: String? = null,
    val userId: String? = null,
    val status: String? = null,
    val amount: Int? = null,
    val currency: String? = null,
    val rawStatus: String? = null,
    val membershipExpiresAt: Long? = null
)
