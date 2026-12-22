package com.renteasy.app.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EthiopiaGeoTest {

    @Test
    fun `bounds include Ethiopia`() {
        assertTrue(EthiopiaGeo.isWithinBounds(8.8, 38.6))
        assertTrue(EthiopiaGeo.isWithinBounds(8.8, 39.0))
        assertTrue(EthiopiaGeo.isWithinBounds(9.2, 38.6))
        assertTrue(EthiopiaGeo.isWithinBounds(9.2, 39.0))
        assertTrue(EthiopiaGeo.isWithinBounds(9.008, 38.789))
        assertTrue(EthiopiaGeo.isWithinBounds(7.0621, 38.4763)) // Hawassa
        assertTrue(EthiopiaGeo.isWithinBounds(11.5742, 37.3614)) // Bahir Dar
    }

    @Test
    fun `bounds reject points outside Ethiopia`() {
        assertFalse(EthiopiaGeo.isWithinBounds(3.3999, 38.789))
        assertFalse(EthiopiaGeo.isWithinBounds(14.9001, 38.789))
        assertFalse(EthiopiaGeo.isWithinBounds(9.008, 32.9999))
        assertFalse(EthiopiaGeo.isWithinBounds(9.008, 48.0001))
        assertFalse(EthiopiaGeo.isWithinBounds(-1.2921, 36.8219)) // Nairobi
    }

    @Test
    fun `bounds reject non finite coordinates`() {
        assertFalse(EthiopiaGeo.isWithinBounds(Double.NaN, 38.789))
        assertFalse(EthiopiaGeo.isWithinBounds(9.008, Double.NaN))
        assertFalse(EthiopiaGeo.isWithinBounds(Double.POSITIVE_INFINITY, 38.789))
        assertFalse(EthiopiaGeo.isWithinBounds(9.008, Double.NEGATIVE_INFINITY))
    }

    @Test
    fun `district centroids match the reviewed backfill values`() {
        assertEquals(GeoCoordinate(9.008, 38.789), EthiopiaGeo.districtCentroid("Bole"))
        assertEquals(GeoCoordinate(9.022, 38.763), EthiopiaGeo.districtCentroid("Kazanchis"))
        assertEquals(GeoCoordinate(8.995, 38.735), EthiopiaGeo.districtCentroid("Sarbet"))
        assertEquals(GeoCoordinate(9.035, 38.751), EthiopiaGeo.districtCentroid("Piassa"))
    }

    @Test
    fun `district lookup handles free text and unknown districts`() {
        assertEquals(
            EthiopiaGeo.DISTRICT_CENTROIDS.getValue("bole"),
            EthiopiaGeo.districtCentroid("  BOLE, Addis Ababa ")
        )
        assertNull(EthiopiaGeo.districtCentroid("UnknownPlace"))
        assertNull(EthiopiaGeo.districtCentroid(""))
        assertEquals(EthiopiaGeo.CENTER, EthiopiaGeo.approximateLocation("UnknownPlace"))
    }

    @Test
    fun `valid stored coordinates remain exact only when explicitly marked exact`() {
        val exact = EthiopiaGeo.resolve(
            latitude = 9.01,
            longitude = 38.75,
            district = "Bole",
            precision = LocationPrecision.EXACT
        )
        assertEquals(GeoCoordinate(9.01, 38.75), exact?.coordinate)
        assertEquals(LocationPrecision.EXACT, exact?.precision)
        assertEquals(false, exact?.isApproximate)

        val legacy = EthiopiaGeo.resolve(9.01, 38.75, "Bole", precision = null)
        assertEquals(GeoCoordinate(9.01, 38.75), legacy?.coordinate)
        assertEquals(LocationPrecision.APPROXIMATE, legacy?.precision)
        assertEquals(true, legacy?.isApproximate)
    }

    @Test
    fun `legacy listing without coordinates uses an approximate district centroid`() {
        val resolved = EthiopiaGeo.resolve(
            latitude = null,
            longitude = null,
            district = "Sarbet, Addis Ababa",
            precision = LocationPrecision.EXACT
        )

        assertEquals(EthiopiaGeo.DISTRICT_CENTROIDS.getValue("sarbet"), resolved?.coordinate)
        assertEquals(LocationPrecision.APPROXIMATE, resolved?.precision)
        assertEquals(true, resolved?.isApproximate)
    }

    @Test
    fun `incomplete or invalid coordinates never become an exact pin`() {
        val incomplete = EthiopiaGeo.resolve(9.01, null, "Piassa")
        assertEquals(EthiopiaGeo.DISTRICT_CENTROIDS.getValue("piassa"), incomplete?.coordinate)
        assertEquals(true, incomplete?.isApproximate)

        val invalid = EthiopiaGeo.resolve(40.0, 38.75, "Kazanchis", LocationPrecision.EXACT)
        assertEquals(EthiopiaGeo.DISTRICT_CENTROIDS.getValue("kazanchis"), invalid?.coordinate)
        assertEquals(true, invalid?.isApproximate)
    }

    @Test
    fun `unknown district without stored coordinates stays off the map`() {
        assertNull(EthiopiaGeo.resolve(null, null, "UnknownPlace"))
    }
}
