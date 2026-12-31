package com.deliverproof.app.forensic

/**
 * A single geolocation fix used to stamp an evidence record.
 */
data class GeoFix(
    val latitude: Double,
    val longitude: Double,
    val altitudeM: Double?,
    val accuracyM: Float,
    val provider: String,
    val fixTimeMs: Long
)
