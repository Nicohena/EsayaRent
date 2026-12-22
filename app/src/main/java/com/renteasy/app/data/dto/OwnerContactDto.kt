package com.renteasy.app.data.dto

/** Response from `GET /owners/{ownerId}/contact`. */
data class OwnerContactDto(
    val ownerId: String? = null,
    val ownerName: String? = null,
    val phone: String? = null
)
