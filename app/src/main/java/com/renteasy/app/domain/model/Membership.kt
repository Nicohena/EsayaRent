package com.renteasy.app.domain.model

const val MEMBERSHIP_FEE_ETB = 50
const val MEMBERSHIP_TERM_DAYS = 365
const val MEMBERSHIP_RENEWAL_WARNING_DAYS = 30

private const val DAY_MS = 86_400_000L

enum class MembershipState {
    /** Owners and admins pay listing fees or nothing, not renter membership. */
    NOT_REQUIRED,

    /** Active with more than the renewal warning window remaining. */
    ACTIVE,

    /** Active but expiring within [MEMBERSHIP_RENEWAL_WARNING_DAYS]. */
    EXPIRING_SOON,

    /** Membership payment is pending or the term has ended. */
    EXPIRED,

    /** New renter who has not paid yet. */
    PENDING,

    /** Existing renter profile created before membership existed (grandfathered). */
    LEGACY
}

fun User.membershipState(now: Long = System.currentTimeMillis()): MembershipState {
    if (isOwner || isAdmin) return MembershipState.NOT_REQUIRED
    val status = membershipStatus?.trim()?.uppercase().orEmpty()
    if (status.isEmpty()) return MembershipState.LEGACY
    val expiry = membershipExpiresAt ?: 0L
    val warningStart = now + MEMBERSHIP_RENEWAL_WARNING_DAYS * DAY_MS
    return when {
        status == "ACTIVE" && expiry > warningStart -> MembershipState.ACTIVE
        status == "ACTIVE" && expiry > now -> MembershipState.EXPIRING_SOON
        status == "PENDING" -> MembershipState.PENDING
        else -> MembershipState.EXPIRED
    }
}

fun User.isMembershipActive(now: Long = System.currentTimeMillis()): Boolean =
    when (membershipState(now)) {
        MembershipState.ACTIVE,
        MembershipState.EXPIRING_SOON,
        MembershipState.NOT_REQUIRED,
        MembershipState.LEGACY -> true
        MembershipState.PENDING,
        MembershipState.EXPIRED -> false
    }

fun User.needsMembershipPayment(now: Long = System.currentTimeMillis()): Boolean =
    when (membershipState(now)) {
        MembershipState.PENDING,
        MembershipState.EXPIRED -> true
        else -> false
    }
