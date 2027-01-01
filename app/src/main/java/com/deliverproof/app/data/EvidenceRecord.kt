package com.deliverproof.app.data

/**
 * Immutable forensic record of a single delivery verification event.
 *
 * Wall-clock time is stored together with monotonic clock readings
 * ([elapsedRealtimeMs], [uptimeMs]) so that later tampering with the device
 * clock can be detected by comparing the two time bases.
 */
data class EvidenceRecord(
    val id: Long = 0,
    val capturedAtMs: Long,
    val capturedAtIso: String,
    val timezone: String,
    val elapsedRealtimeMs: Long,
    val uptimeMs: Long,
    val latitude: Double?,
    val longitude: Double?,
    val altitudeM: Double?,
    val accuracyM: Float?,
    val locationProvider: String?,
    val photoPath: String,
    val photoSha256: String,
    val extraPhotoPath: String?,
    val extraPhotoSha256: String?,
    val note: String?,
    val deviceModel: String,
    val deviceManufacturer: String,
    val osVersion: String,
    val appVersion: String,
    // Optional derived data from an online address lookup. Explicitly NOT
    // part of the evidence hash: stored beside the record, labeled with
    // lookup time + provider so reviewers know it was added after capture.
    val addressText: String? = null,
    val addressLookupMs: Long? = null,
    val addressProvider: String? = null,
    // Pixel-overlay stamping audit trail: photoSha256 above is the
    // capture-time anchor; these record the latest file hash whenever the
    // overlay was written/refreshed (address lookup, export, share).
    val overlayPhotoSha256: String? = null,
    val overlayStampMs: Long? = null,
    val overlayStampReason: String? = null
)
