package com.deliverproof.app.forensic

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Optional reverse-geocoding (GPS -> street address) via OpenStreetMap's
 * Nominatim service. One of exactly two network features in the app (the
 * other is [TileFetcher] for optional street-map tiles); like that one, it
 * is invoked solely when the driver explicitly asks for it — here, by
 * tapping "Look up address" — and its result is stored as derived,
 * non-authoritative metadata beside the evidence record: never inside the
 * hashed photo or the evidence manifest's authoritative fields.
 *
 * Nominatim usage policy: max ~1 request/second, descriptive User-Agent.
 * A manual, on-demand lookup by a single driver is well within policy.
 */
object AddressLookup {

    const val PROVIDER = "OpenStreetMap Nominatim"

    data class Result(
        val addressText: String,
        val provider: String
    )

    /**
     * @throws IllegalStateException on HTTP/network errors or no address found.
     * Callers should catch and surface a plain-language message.
     */
    suspend fun reverseGeocode(latitude: Double, longitude: Double): Result =
        withContext(Dispatchers.IO) {
            val url = URL(
                "https://nominatim.openstreetmap.org/reverse" +
                    "?format=jsonv2" +
                    "&lat=$latitude&lon=$longitude" +
                    "&zoom=18&addressdetails=0"
            )
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15_000
                readTimeout = 15_000
                setRequestProperty(
                    "User-Agent",
                    "DeliverProof-forensic-app/0.2 (single manual evidence lookup)"
                )
            }
            try {
                val code = conn.responseCode
                if (code != HttpURLConnection.HTTP_OK) {
                    throw IllegalStateException("Address service returned HTTP $code")
                }
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(body)
                val displayName = json.optString("display_name", "").trim()
                if (displayName.isBlank()) {
                    throw IllegalStateException("No address found for this location")
                }
                Result(displayName, PROVIDER)
            } catch (e: IllegalStateException) {
                throw e
            } catch (e: Exception) {
                // UnknownHostException / SocketTimeoutException / SSL etc.
                throw IllegalStateException("Network problem: ${e.message}", e)
            } finally {
                conn.disconnect()
            }
        }
}