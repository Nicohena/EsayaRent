package com.renteasy.app.domain.model

import java.util.Locale

/**
 * Precision values stored in [Property.locationPrecision].
 *
 * [EXACT] means the landlord placed a pin or the device supplied a location. [APPROXIMATE]
 * means the pin is a neighbourhood centroid used for older listings or when no pin was placed.
 */
object LocationPrecision {
    const val EXACT = "EXACT"
    const val APPROXIMATE = "APPROXIMATE"
}

/** A WGS84 point, independent of the map implementation. */
data class GeoCoordinate(
    val latitude: Double,
    val longitude: Double
)

/** A listing's map position with the precision that should be shown to the user. */
data class ResolvedLocation(
    val coordinate: GeoCoordinate,
    val precision: String,
    val isApproximate: Boolean
)

/**
 * Addis Ababa bounds and neighbourhood centroids shared by the map and the listing picker.
 *
 * The centroids are approximate starting points for backfill/fallback use, not confirmed
 * addresses. Keep in sync with `scripts/backfill-property-coordinates.mjs`.
 */
object EthiopiaGeo {

    const val MIN_LATITUDE = 3.4
    const val MAX_LATITUDE = 14.9
    const val MIN_LONGITUDE = 33.0
    const val MAX_LONGITUDE = 48.0

    const val OUT_OF_BOUNDS_MESSAGE =
        "Place the pin inside Ethiopia (3.4–14.9 N, 33.0–48.0 E)."

    /** Meskel Square area, used when a listing has no district we can resolve. */
    val CENTER = GeoCoordinate(latitude = 9.0192, longitude = 38.7525)

    val DISTRICT_CENTROIDS: Map<String, GeoCoordinate> = linkedMapOf(
        // Addis Ababa sub-cities & neighbourhoods (ordered before "addis ababa" so specific matches win)
        "bole" to GeoCoordinate(9.008, 38.789),
        "kazanchis" to GeoCoordinate(9.022, 38.763),
        "sarbet" to GeoCoordinate(8.995, 38.735),
        "piassa" to GeoCoordinate(9.035, 38.751),
        "kirkos" to GeoCoordinate(9.005, 38.759),
        "yeka" to GeoCoordinate(9.036, 38.806),
        "arada" to GeoCoordinate(9.038, 38.753),
        "lideta" to GeoCoordinate(9.014, 38.732),
        "kolfe" to GeoCoordinate(9.026, 38.704),
        "gulele" to GeoCoordinate(9.062, 38.742),
        "nifas silk" to GeoCoordinate(8.972, 38.745),
        "lafto" to GeoCoordinate(8.965, 38.738),
        "akaki" to GeoCoordinate(8.885, 38.785),
        "kality" to GeoCoordinate(8.912, 38.775),
        "lemi kura" to GeoCoordinate(9.025, 38.845),
        "addis ababa" to GeoCoordinate(9.0192, 38.7525),
        // Major Ethiopian cities
        "adama" to GeoCoordinate(8.5400, 39.2700),
        "nazret" to GeoCoordinate(8.5400, 39.2700),
        "bishoftu" to GeoCoordinate(8.7523, 38.9785),
        "debre zeit" to GeoCoordinate(8.7523, 38.9785),
        "hawassa" to GeoCoordinate(7.0621, 38.4763),
        "bahir dar" to GeoCoordinate(11.5742, 37.3614),
        "mekelle" to GeoCoordinate(13.4967, 39.4753),
        "gondar" to GeoCoordinate(12.6030, 37.4521),
        "dire dawa" to GeoCoordinate(9.6009, 41.8501),
        "jimma" to GeoCoordinate(7.6734, 36.8344),
        "dessie" to GeoCoordinate(11.1300, 39.6333),
        "jijiga" to GeoCoordinate(9.3500, 42.8000),
        "shashamane" to GeoCoordinate(7.2000, 38.6000),
        "arba minch" to GeoCoordinate(6.0333, 37.5500),
        "harar" to GeoCoordinate(9.3139, 42.1182),
        "asosa" to GeoCoordinate(10.0667, 34.5333),
        "semera" to GeoCoordinate(11.7934, 41.0058),
        "gambela" to GeoCoordinate(8.2500, 34.5833),
        "hosanna" to GeoCoordinate(7.5500, 37.8500),
        "wolaita sodo" to GeoCoordinate(6.8600, 37.7600),
        "axum" to GeoCoordinate(14.1211, 38.7234),
        "lalibela" to GeoCoordinate(12.0322, 39.0476)
    )

    fun isWithinBounds(latitude: Double, longitude: Double): Boolean =
        latitude.isFinite() &&
            longitude.isFinite() &&
            latitude in MIN_LATITUDE..MAX_LATITUDE &&
            longitude in MIN_LONGITUDE..MAX_LONGITUDE

    /**
     * Matches free-text districts such as "Bole" or "Bole, Addis Ababa" against the known
     * neighbourhood centroids. Returns null when no centroid can be inferred.
     */
    fun districtCentroid(district: String): GeoCoordinate? {
        val normalized = normalizeDistrict(district)
        if (normalized.isEmpty()) return null
        return DISTRICT_CENTROIDS.entries
            .firstOrNull { (name, _) -> normalized == name || normalized.contains(name) }
            ?.value
    }

    /** District centroid when known, otherwise the city-centre fallback. */
    fun approximateLocation(district: String): GeoCoordinate =
        districtCentroid(district) ?: CENTER

    /**
     * Resolves a stored listing to a pin. Valid coordinates win; old documents without
     * coordinates fall back to their district centroid. Unknown districts stay off the map
     * rather than being stacked on an unrelated location.
     */
    fun resolve(
        latitude: Double?,
        longitude: Double?,
        district: String,
        precision: String? = null
    ): ResolvedLocation? {
        if (latitude != null &&
            longitude != null &&
            isWithinBounds(latitude, longitude)
        ) {
            val storedPrecision = if (precision == LocationPrecision.EXACT) {
                LocationPrecision.EXACT
            } else {
                LocationPrecision.APPROXIMATE
            }
            return ResolvedLocation(
                coordinate = GeoCoordinate(latitude, longitude),
                precision = storedPrecision,
                isApproximate = storedPrecision == LocationPrecision.APPROXIMATE
            )
        }

        val centroid = districtCentroid(district) ?: return null
        return ResolvedLocation(
            coordinate = centroid,
            precision = LocationPrecision.APPROXIMATE,
            isApproximate = true
        )
    }

    private fun normalizeDistrict(district: String): String =
        district.trim().lowercase(Locale.US)

    /** Returns the closest known Ethiopian city/district display name for offline fallback. */
    fun nearestPlaceName(latitude: Double, longitude: Double): String? {
        if (!isWithinBounds(latitude, longitude)) return null
        val best = DISTRICT_CENTROIDS.entries.minByOrNull { (_, coord) ->
            val dLat = coord.latitude - latitude
            val dLng = coord.longitude - longitude
            dLat * dLat + dLng * dLng
        } ?: return null
        return best.key.split(" ").joinToString(" ") { word ->
            word.replaceFirstChar { it.uppercase(Locale.US) }
        }
    }
}
