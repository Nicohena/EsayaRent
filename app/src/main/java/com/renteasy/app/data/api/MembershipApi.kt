package com.renteasy.app.data.api

import com.renteasy.app.data.dto.ApiEnvelope
import com.renteasy.app.data.dto.MembershipIntentDto
import com.renteasy.app.data.dto.MembershipPaymentStatusDto
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Path

/** Worker endpoints for the yearly 50 ETB renter membership. */
interface MembershipApi {

    @POST("membership/intent")
    suspend fun createIntent(
        @Header("Authorization") authorization: String
    ): ApiEnvelope<MembershipIntentDto>

    @GET("membership/payment/{txRef}")
    suspend fun getPaymentStatus(
        @Header("Authorization") authorization: String,
        @Path("txRef") txRef: String
    ): ApiEnvelope<MembershipPaymentStatusDto>
}
