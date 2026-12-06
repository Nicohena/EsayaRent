package com.renteasy.app.data.dto

import com.renteasy.app.domain.model.Property
import com.renteasy.app.domain.model.PropertyCategory
import org.junit.Assert.assertEquals
import org.junit.Test

class PropertyDtoTest {

    private val property = Property(
        id = "property-1",
        title = "Sunny Apartment",
        location = "Bole, Addis Ababa",
        district = "Bole",
        pricePerMonth = 25_000,
        images = listOf("https://example.com/property.jpg"),
        category = PropertyCategory.APARTMENT,
        ownerId = "owner-1",
        ownerName = "Sara Tekle",
        ownerPhone = "+251 911 234 567"
    )

    @Test
    fun `ownerPhone round-trips through PropertyDto`() {
        val dto = PropertyDto.fromDomain(property)

        assertEquals("+251 911 234 567", dto.ownerPhone)
        assertEquals("+251 911 234 567", dto.toDomain().ownerPhone)
    }

    @Test
    fun `missing ownerPhone defaults to empty`() {
        assertEquals("", PropertyDto().toDomain().ownerPhone)
    }
}
