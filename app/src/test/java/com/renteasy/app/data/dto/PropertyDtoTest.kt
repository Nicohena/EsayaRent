package com.renteasy.app.data.dto

import com.renteasy.app.domain.model.Property
import org.junit.Assert.assertFalse
import org.junit.Test

class PropertyDtoTest {

    @Test
    fun `guest-facing property models never carry an owner phone`() {
        val propertyFields = Property::class.java.declaredFields.map { it.name }
        val dtoFields = PropertyDto::class.java.declaredFields.map { it.name }

        assertFalse(propertyFields.contains("ownerPhone"))
        assertFalse(dtoFields.contains("ownerPhone"))
    }
}
