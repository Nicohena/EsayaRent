package com.renteasy.app.data.repository

import com.renteasy.app.data.api.MembershipApi
import com.renteasy.app.data.dto.MembershipIntentDto
import com.renteasy.app.data.dto.MembershipPaymentStatusDto
import com.renteasy.app.data.network.IdTokenProvider
import javax.inject.Inject
import javax.inject.Singleton

/** Client wrapper around the Worker's renter membership payment endpoints. */
@Singleton
class WorkerMembershipRepository @Inject constructor(
    private val api: MembershipApi,
    private val tokenProvider: IdTokenProvider
) {
    suspend fun createIntent(): Result<MembershipIntentDto> = runCatching {
        val env = api.createIntent(requireBearerToken())
        if (!env.ok || env.data == null) {
            throw Exception(env.error?.message ?: "Could not start membership payment.")
        }
        env.data
    }

    suspend fun verifyPayment(txRef: String): Result<MembershipPaymentStatusDto> = runCatching {
        val env = api.getPaymentStatus(requireBearerToken(), txRef)
        if (!env.ok || env.data == null) {
            throw Exception(env.error?.message ?: "Could not verify membership payment.")
        }
        env.data
    }

    private suspend fun requireBearerToken(): String {
        val token = tokenProvider.idToken()?.takeIf { it.isNotBlank() }
            ?: throw Exception("Please sign in to continue.")
        return "Bearer $token"
    }
}
