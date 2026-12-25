package com.renteasy.app.data.dto

import com.renteasy.app.domain.model.*

data class PropertyDto(
    val id: String = "",
    val title: String = "",
    val location: String = "",
    val district: String = "",
    val pricePerMonth: Int = 0,
    val currency: String = "ETB",
    val isVerified: Boolean = false,
    val status: String = "PENDING",
    val images: List<String> = emptyList(),
    val category: String = "HOUSE",
    val bedrooms: Int = 0,
    val bathrooms: Int = 0,
    val areaM2: Int = 0,
    val rooms: Int = 0,
    val floorNumber: Int = 0,
    val hasParkingSpace: Boolean = false,
    val description: String = "",
    val amenities: List<AmenityDto> = emptyList(),
    val ownerId: String = "",
    val ownerName: String = "",
    val ownerRating: Float = 0f,
    val averageRating: Float = 0f,
    val reviewCount: Int = 0,
    val rentCount: Int = 0,
    val ownerAvatarUrl: String? = null,
    val occupancyRate: Int = 0,
    val createdAt: Long = 0,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val locationPrecision: String? = LocationPrecision.APPROXIMATE,
    val listingPaymentStatus: String = "UNPAID",
    val listingFeePaidTotal: Int = 0,
    val paidForPrice: Int = 0,
    val adminComment: String? = null,
    val allowInstantBooking: Boolean = false
) {
    fun toDomain(): Property = Property(
        id = id,
        title = title,
        location = location,
        district = district,
        pricePerMonth = pricePerMonth,
        currency = currency,
        isVerified = isVerified,
        status = try { PropertyStatus.valueOf(status) } catch (e: Exception) { PropertyStatus.PENDING },
        images = images,
        category = try { PropertyCategory.valueOf(category) } catch (e: Exception) { PropertyCategory.HOUSE },
        bedrooms = bedrooms,
        bathrooms = bathrooms,
        areaM2 = areaM2,
        rooms = rooms,
        floorNumber = floorNumber,
        hasParkingSpace = hasParkingSpace,
        description = description,
        amenities = amenities.map { it.toDomain() },
        ownerId = ownerId,
        ownerName = ownerName,
        ownerRating = ownerRating,
        averageRating = averageRating,
        reviewCount = reviewCount,
        rentCount = rentCount,
        ownerAvatarUrl = ownerAvatarUrl,
        occupancyRate = occupancyRate,
        createdAt = createdAt,
        latitude = latitude,
        longitude = longitude,
        locationPrecision = locationPrecision ?: LocationPrecision.APPROXIMATE,
        listingPaymentStatus = listingPaymentStatus.ifBlank { "UNPAID" },
        listingFeePaidTotal = listingFeePaidTotal,
        paidForPrice = paidForPrice,
        adminComment = adminComment,
        allowInstantBooking = allowInstantBooking
    )

    companion object {
        fun fromDomain(p: Property) = PropertyDto(
            id = p.id,
            title = p.title,
            location = p.location,
            district = p.district,
            pricePerMonth = p.pricePerMonth,
            currency = p.currency,
            isVerified = p.isVerified,
            status = p.status.name,
            images = p.images,
            category = p.category.name,
            bedrooms = p.bedrooms,
            bathrooms = p.bathrooms,
            areaM2 = p.areaM2,
            rooms = p.rooms,
            floorNumber = p.floorNumber,
            hasParkingSpace = p.hasParkingSpace,
            description = p.description,
            amenities = p.amenities.map { AmenityDto.fromDomain(it) },
            ownerId = p.ownerId,
            ownerName = p.ownerName,
            ownerRating = p.ownerRating,
            averageRating = p.averageRating,
            reviewCount = p.reviewCount,
            rentCount = p.rentCount,
            ownerAvatarUrl = p.ownerAvatarUrl,
            occupancyRate = p.occupancyRate,
            createdAt = p.createdAt,
            latitude = p.latitude,
            longitude = p.longitude,
            locationPrecision = p.locationPrecision,
            listingPaymentStatus = p.listingPaymentStatus,
            listingFeePaidTotal = p.listingFeePaidTotal,
            paidForPrice = p.paidForPrice,
            adminComment = p.adminComment,
            allowInstantBooking = p.allowInstantBooking
        )
    }
}

data class AmenityDto(
    val icon: String = "WIFI",
    val label: String = ""
) {
    fun toDomain(): Amenity = Amenity(
        icon = try { AmenityIcon.valueOf(icon) } catch (e: Exception) { AmenityIcon.WIFI },
        label = label
    )
    companion object {
        fun fromDomain(a: Amenity) = AmenityDto(
            icon = a.icon.name,
            label = a.label
        )
    }
}
