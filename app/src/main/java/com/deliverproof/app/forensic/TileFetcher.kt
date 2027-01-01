package com.deliverproof.app.forensic

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.tan

/**
 * OpenStreetMap raster-tile downloader with an on-device disk cache.
 *
 * Like [AddressLookup], this is an explicit, on-demand network feature:
 * tiles are only downloaded when the driver taps "Load street map".
 * Once downloaded they live in the app's cache directory, so the daily map
 * keeps working with no connection at all — which matters because the
 * ride-along phone has no internet while on the road.
 *
 * OSM tile-usage policy: descriptive User-Agent, polite request rate.
 * A driver loading one day's worth of tiles (a handful to a few hundred
 * 256px images) is well within policy.
 */
object TileFetcher {

    const val TILE_PX = 256
    private const val USER_AGENT =
        "DeliverProof-forensic-app/0.3 (personal evidence review, low volume)"
    private const val MIN_DELAY_MS = 300L

    private var lastRequestMs = 0L

    /** Standard slippy-map tile coordinates for a lat/lon at zoom z. */
    fun latLonToTile(latitude: Double, longitude: Double, z: Int): Pair<Int, Int> {
        val n = (1 shl z).toDouble() // 2^z tiles across at this zoom (NOT 2*z)
        val latRad = latitude * PI / 180.0
        val tx = ((longitude + 180.0) / 360.0 * n).toInt()
        // Standard Web Mercator: ty = (1 - ln(tan φ + sec φ) / π) / 2 · 2^z
        val ty = ((1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / PI) / 2.0 * n).toInt()
        return tx.coerceIn(0, (1 shl z) - 1) to ty.coerceIn(0, (1 shl z) - 1)
    }

    fun tileFile(cacheDir: File, z: Int, x: Int, y: Int): File =
        File(File(File(cacheDir, "tiles"), z.toString()), "${x}_$y.png")

    fun isCached(cacheDir: File, z: Int, x: Int, y: Int): Boolean {
        val f = tileFile(cacheDir, z, x, y)
        return f.exists() && f.length() > 0
    }

    /**
     * Returns the tile bitmap, downloading and caching it on first use.
     * Returns null on any network/decode failure (caller keeps the plot
     * background visible — pins never depend on tiles).
     */
    suspend fun fetchTile(context: Context, z: Int, x: Int, y: Int): Bitmap? =
        withContext(Dispatchers.IO) {
            val file = tileFile(context.cacheDir, z, x, y)
            if (!file.exists() || file.length() == 0L) {
                val wait = MIN_DELAY_MS - (System.currentTimeMillis() - lastRequestMs)
                if (wait > 0) delay(wait)
                lastRequestMs = System.currentTimeMillis()
                val url = URL("https://tile.openstreetmap.org/$z/$x/$y.png")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 15_000
                    readTimeout = 20_000
                    setRequestProperty("User-Agent", USER_AGENT)
                }
                try {
                    if (conn.responseCode != HttpURLConnection.HTTP_OK) return@withContext null
                    file.parentFile?.mkdirs()
                    conn.inputStream.use { input ->
                        file.outputStream().use { output -> input.copyTo(output) }
                    }
                } catch (e: Exception) {
                    file.delete() // never leave a truncated tile on disk
                    return@withContext null
                } finally {
                    conn.disconnect()
                }
            }
            try {
                BitmapFactory.decodeFile(file.absolutePath)
            } catch (e: OutOfMemoryError) {
                null
            }
        }
}