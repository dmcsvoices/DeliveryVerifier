package com.deliverproof.app.forensic

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat

/**
 * Acquires a GPS (with network fallback) fix using the platform LocationManager.
 * Deliberately avoids Google Play Services so the ride-along phone does not
 * need GMS, and the fix pipeline stays fully on-device/offline.
 */
class LocationHelper(private val context: Context) {

    interface Callback {
        fun onFixUpdated(fix: GeoFix)
        fun onStatusChanged(status: String)
    }

    private val locationManager =
        context.getSystemService(Context.LOCATION_SERVICE) as LocationManager

    private val handler = Handler(Looper.getMainLooper())

    @Volatile
    var latestFix: GeoFix? = null
        private set

    private var listener: LocationListener? = null
    private var timeoutRunnable: Runnable? = null

    fun hasLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    /**
     * Starts listening for fixes. The first decent fix (accuracy <= 100 m) wins
     * and [Callback.onFixUpdated] fires; listening stops on fix, timeout, or [stop].
     * Falls back to [lastKnownFix] if nothing better arrives.
     */
    fun start(callback: Callback, timeoutMs: Long = 30_000) {
        if (!hasLocationPermission()) {
            callback.onStatusChanged("Location permission denied")
            return
        }

        val providers = buildList {
            if (locationManager.allProviders.contains(LocationManager.GPS_PROVIDER)) add(LocationManager.GPS_PROVIDER)
            if (locationManager.allProviders.contains(LocationManager.NETWORK_PROVIDER)) add(LocationManager.NETWORK_PROVIDER)
            if (locationManager.allProviders.contains(LocationManager.PASSIVE_PROVIDER)) add(LocationManager.PASSIVE_PROVIDER)
        }

        if (providers.isEmpty()) {
            callback.onStatusChanged("No location providers available")
            return
        }

        listener = object : LocationListener {
            override fun onLocationChanged(location: android.location.Location) {
                val fix = GeoFix(
                    latitude = location.latitude,
                    longitude = location.longitude,
                    altitudeM = if (location.hasAltitude()) location.altitude else null,
                    accuracyM = location.accuracy,
                    provider = location.provider ?: "unknown",
                    fixTimeMs = location.time
                )
                latestFix = fix
                callback.onFixUpdated(fix)
                if (fix.accuracyM <= 100f) {
                    stop()
                }
            }

            @Deprecated("Deprecated in API 30 but harmless on older ride-along devices")
            override fun onProviderEnabled(provider: String) {}

            @Deprecated("Deprecated in API 30 but harmless on older ride-along devices")
            override fun onProviderDisabled(provider: String) {}
        }

        for (provider in providers) {
            @Suppress("DEPRECATION")
            locationManager.requestLocationUpdates(provider, 1_000L, 0f, listener!!, Looper.getMainLooper())
        }

        callback.onStatusChanged("Searching for GPS…")

        timeoutRunnable = Runnable {
            if (latestFix == null) {
                callback.onStatusChanged("No fresh fix; will use best available")
            }
            stop()
        }.also { handler.postDelayed(it, timeoutMs) }
    }

    /** Best fix known: fresh fix preferred, else last-known from any provider (<= 15 min old). */
    fun bestAvailableFix(maxAgeMs: Long = 15 * 60 * 1000): GeoFix? {
        latestFix?.let { return it }
        if (!hasLocationPermission()) return null
        var best: GeoFix? = null
        val now = System.currentTimeMillis()
        for (provider in locationManager.getProviders(true)) {
            @Suppress("DEPRECATION")
            val loc = locationManager.getLastKnownLocation(provider) ?: continue
            if (now - loc.time > maxAgeMs) continue
            val fix = GeoFix(
                latitude = loc.latitude,
                longitude = loc.longitude,
                altitudeM = if (loc.hasAltitude()) loc.altitude else null,
                accuracyM = loc.accuracy,
                provider = loc.provider ?: provider,
                fixTimeMs = loc.time
            )
            if (best == null || fix.accuracyM < best!!.accuracyM) best = fix
        }
        return best
    }

    fun stop() {
        listener?.let {
            @Suppress("DEPRECATION")
            locationManager.removeUpdates(it)
        }
        listener = null
        timeoutRunnable?.let { handler.removeCallbacks(it) }
        timeoutRunnable = null
    }
}
