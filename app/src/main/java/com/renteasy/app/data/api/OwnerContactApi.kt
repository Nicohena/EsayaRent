package com.renteasy.app.data.api

import com.renteasy.app.data.dto.ApiEnvelope
import com.renteasy.app.data.dto.OwnerContactDto
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Path

/** Worker endpoint for owner contact details, gated by active renter membership. */
interface OwnerContactApi {

    @GET("owners/{ownerId}/contact")
    suspend fun getOwnerContact(
        @Header("Authorization") authorization: String,
        @Path("ownerId") ownerId: String
    ): ApiEnvelope<OwnerContactDto>
}
