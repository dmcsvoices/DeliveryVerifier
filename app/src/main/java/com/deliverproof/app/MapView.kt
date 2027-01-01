package com.deliverproof.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import com.deliverproof.app.forensic.TileFetcher
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * A pin for one evidence record on the daily map.
 *
 * @param label short pin label (capture order within the day, "1", "2", …)
 * @param timeLabel capture time as "HH:mm"
 */
data class MapPin(
    val id: Long,
    val latitude: Double,
    val longitude: Double,
    val label: String,
    val timeLabel: String
)

/**
 * Offline-first "schematic plot" map for one day's evidence pins.
 *
 * There is no map SDK and no forced network use: pins are projected with a
 * simple equirectangular approximation onto a grid with a scale bar, so the
 * view works with zero connectivity. When the driver explicitly loads street
 * tiles (see [DailyMapActivity]), cached OpenStreetMap tiles are drawn
 * underneath the pins; once cached they keep rendering offline.
 *
 * Not a navigation map — no pan/zoom. The whole day is always fit to the
 * screen, which is what a delivery review needs.
 */
class MapView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    companion object {
        private const val MIN_SPAN_METERS = 300.0     // single-stop days still get a sane frame
        private const val PADDING_PX = 96
        private const val MAX_TILES_DRAWN = 80
        private val GRID_STEPS_M = doubleArrayOf(
            25.0, 50.0, 100.0, 200.0, 500.0, 1000.0, 2000.0, 5000.0,
            10000.0, 20000.0, 50000.0, 100000.0
        )
    }

    var onPinTap: ((MapPin) -> Unit)? = null

    private var pins: List<MapPin> = emptyList()

    // theme-derived colors
    private val bgColor: Int
    private val gridColor: Int
    private val textColor: Int
    private val pinColor: Int
    private val pinTextColor: Int

    init {
        fun themeColor(attr: Int, fallback: Int): Int {
            val tv = TypedValue()
            return if (context.theme.resolveAttribute(attr, tv, true)) tv.data else fallback
        }
        bgColor = themeColor(com.google.android.material.R.attr.colorSurface, Color.parseColor("#141218"))
        gridColor = themeColor(com.google.android.material.R.attr.colorOutline, Color.parseColor("#4A4550"))
        textColor = themeColor(com.google.android.material.R.attr.colorOnSurface, Color.parseColor("#E6E1E9"))
        pinColor = themeColor(com.google.android.material.R.attr.colorPrimary, Color.parseColor("#D0BCFF"))
        pinTextColor = themeColor(com.google.android.material.R.attr.colorOnPrimary, Color.parseColor("#381E72"))
    }

    private val tiles = HashMap<String, Bitmap>()
    private var tileZoom = -1

    // projection state (recomputed on size/pin changes)
    private var projScale = 1.0   // px per meter
    private var originX = 0f      // px position of world origin (0,0 meters)
    private var originY = 0f
    private var midLatCos = 1.0

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f
        color = gridColor
        alpha = 110
    }
    private val scalePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 5f
        color = textColor
    }
    private val scaleTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = textColor
        textSize = 30f
        typeface = Typeface.DEFAULT_BOLD
    }
    private val pinPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = pinColor
        style = Paint.Style.FILL
    }
    private val pinRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        style = Paint.Style.STROKE
        strokeWidth = 3f
        alpha = 90
    }
    private val pinTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = pinTextColor
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }
    private val timePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = textColor
        typeface = Typeface.DEFAULT
        setShadowLayer(6f, 0f, 0f, Color.BLACK)
    }

    fun setPins(newPins: List<MapPin>) {
        pins = newPins
        tiles.clear() // a new day means a new tile frame; reload from cache on demand
        requestLayout()
        invalidate()
    }

    /** Tile coordinates (z, x, y) needed to cover the current view. */
    fun neededTiles(): List<Triple<Int, Int, Int>> {
        if (pins.isEmpty() || width == 0) return emptyList()
        ensureProjection()
        val z = tileZoom
        if (z < 0) return emptyList()
        val (latTop, lonLeft) = screenToLatLon(0f, PADDING_PX.toFloat())
        val (latBottom, lonRight) = screenToLatLon(width.toFloat(), height.toFloat())
        // Tile Y grows southward: the TOP of the screen is the smaller ty.
        val (tx0, tyTop) = TileFetcher.latLonToTile(latTop, lonLeft, z)
        val (tx1, tyBottom) = TileFetcher.latLonToTile(latBottom, lonRight, z)
        val out = ArrayList<Triple<Int, Int, Int>>()
        var ty = tyTop
        while (ty <= tyBottom && out.size < MAX_TILES_DRAWN) {
            var tx = tx0
            while (tx <= tx1 && out.size < MAX_TILES_DRAWN) {
                out.add(Triple(z, tx, ty))
                tx++
            }
            ty++
        }
        return out
    }

    fun setTile(z: Int, x: Int, y: Int, bmp: Bitmap) {
        if (tileZoom != z) return // stale zoom level (day changed mid-download)
        tiles["$z/$x/$y"] = bmp
        postInvalidate()
    }

    fun hasTiles(): Boolean = tiles.isNotEmpty()

    // region projection

    private fun metersPerDegLon(): Double = 111_320.0 * midLatCos
    private fun metersPerDegLat(): Double = 110_540.0

    private fun worldMeters(lat: Double, lon: Double): Pair<Double, Double> =
        (lon * metersPerDegLon()) to (-lat * metersPerDegLat())

    private fun ensureProjection() {
        if (pins.isEmpty() || width == 0 || height == 0) return
        midLatCos = cos(Math.toRadians(pins.map { it.latitude }.average()))

        var minLat = Double.MAX_VALUE; var maxLat = -Double.MAX_VALUE
        var minLon = Double.MAX_VALUE; var maxLon = -Double.MAX_VALUE
        for (p in pins) {
            if (p.latitude < minLat) minLat = p.latitude
            if (p.latitude > maxLat) maxLat = p.latitude
            if (p.longitude < minLon) minLon = p.longitude
            if (p.longitude > maxLon) maxLon = p.longitude
        }
        // enforce a minimum frame so a single stop doesn't blow up to infinity
        var spanLat = maxLat - minLat
        var spanLon = maxLon - minLon
        val minSpanLat = MIN_SPAN_METERS / metersPerDegLat()
        val minSpanLon = MIN_SPAN_METERS / metersPerDegLon()
        if (spanLat < minSpanLat) {
            val c = (minLat + maxLat) / 2
            minLat = c - minSpanLat / 2; maxLat = c + minSpanLat / 2
            spanLat = minSpanLat
        }
        if (spanLon < minSpanLon) {
            val c = (minLon + maxLon) / 2
            minLon = c - minSpanLon / 2; maxLon = c + minSpanLon / 2
            spanLon = minSpanLon
        }

        val (x0, y0) = worldMeters(maxLat, minLon) // top-left
        val (x1, y1) = worldMeters(minLat, maxLon) // bottom-right
        val spanX = x1 - x0
        val spanY = y1 - y0
        val availW = (width - 2 * PADDING_PX).toFloat()
        val availH = (height - 2 * PADDING_PX).toFloat()
        projScale = min(availW / spanX, availH / spanY).toDouble()

        val usedW = spanX * projScale
        val usedH = spanY * projScale
        originX = ((width - usedW) / 2f - x0 * projScale).toFloat()
        originY = ((height - usedH) / 2f - y0 * projScale).toFloat()

        // choose tile zoom so the day's span covers roughly 3 tiles
        val spanDeg = maxOf(spanLat, spanLon)
        tileZoom = floor(ln(360.0 / maxOf(spanDeg, 0.004)) / ln(2.0)).toInt().coerceIn(10, 17)
    }

    private fun project(lat: Double, lon: Double): Pair<Float, Float> {
        val (xm, ym) = worldMeters(lat, lon)
        return (originX + (xm * projScale).toFloat()) to (originY + (ym * projScale).toFloat())
    }

    private fun screenToLatLon(px: Float, py: Float): Pair<Double, Double> {
        val xm = (px - originX) / projScale
        val ym = (py - originY) / projScale
        return (-ym / metersPerDegLat()) to (xm / metersPerDegLon())
    }

    // endregion

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        ensureProjection()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(bgColor)
        if (pins.isEmpty()) return
        ensureProjection()

        drawTiles(canvas)
        drawGrid(canvas)
        drawScaleBar(canvas)
        drawPins(canvas)
    }

    /** Latitude of a tile row's edge (inverse Web Mercator). */
    private fun tileEdgeLat(tileY: Int, z: Int): Double {
        val n = (1 shl z).toDouble()
        val m = Math.PI * (1 - 2 * tileY / n)
        return Math.toDegrees(atan(sinh(m)))
    }

    private fun sinh(x: Double): Double {
        val e = exp(x)
        return (e - 1 / e) / 2
    }

    private fun drawTiles(canvas: Canvas) {
        if (tileZoom < 0) return
        val z = tileZoom
        val n = (1 shl z).toDouble()
        for ((key, bmp) in tiles) {
            val parts = key.split("/")
            val tx = parts[1].toInt()
            val ty = parts[2].toInt()
            val lonLeft = tx / n * 360.0 - 180.0
            val lonRight = (tx + 1) / n * 360.0 - 180.0
            val latTop = tileEdgeLat(ty, z)
            val latBottom = tileEdgeLat(ty + 1, z)
            val (x1, y1) = project(latTop, lonLeft)
            val (x2, y2) = project(latBottom, lonRight)
            canvas.drawBitmap(bmp, null, RectF(x1, y1, x2, y2), null)
        }
    }

    private fun drawGrid(canvas: Canvas) {
        val (latTop, lonLeft) = screenToLatLon(0f, 0f)
        val (latBottom, lonRight) = screenToLatLon(width.toFloat(), height.toFloat())
        val spanXMeters = abs(lonRight - lonLeft) * metersPerDegLon()
        val stepM = GRID_STEPS_M.firstOrNull { spanXMeters / it <= 8 } ?: GRID_STEPS_M.last()

        val lonStepDeg = stepM / metersPerDegLon()
        var lon = floor(lonLeft / lonStepDeg) * lonStepDeg
        while (lon <= lonRight) {
            val (x, _) = project((latTop + latBottom) / 2, lon)
            canvas.drawLine(x, 0f, x, height.toFloat(), gridPaint)
            lon += lonStepDeg
        }
        val latStepDeg = stepM / metersPerDegLat()
        var lat = floor(latBottom / latStepDeg) * latStepDeg
        while (lat <= latTop) {
            val (_, y) = project(lat, (lonLeft + lonRight) / 2)
            canvas.drawLine(0f, y, width.toFloat(), y, gridPaint)
            lat += latStepDeg
        }
    }

    private fun drawScaleBar(canvas: Canvas) {
        val targetPx = width / 4f
        val targetMeters = targetPx / projScale
        val nice = GRID_STEPS_M.firstOrNull { it >= targetMeters } ?: GRID_STEPS_M.last()
        val barPx = (nice * projScale).toFloat()
        val x0 = PADDING_PX.toFloat()
        val y = height - PADDING_PX / 2f
        canvas.drawLine(x0, y, x0 + barPx, y, scalePaint)
        canvas.drawLine(x0, y - 10, x0, y + 10, scalePaint)
        canvas.drawLine(x0 + barPx, y - 10, x0 + barPx, y + 10, scalePaint)
        val label = if (nice >= 1000) "${(nice / 1000).roundToInt()} km" else "${nice.roundToInt()} m"
        canvas.drawText(label, x0 + barPx + 14, y + 9, scaleTextPaint)
    }

    private fun pinRadiusPx(): Float = 12f * resources.displayMetrics.density

    private fun drawPins(canvas: Canvas) {
        val r = pinRadiusPx()
        pinTextPaint.textSize = r
        timePaint.textSize = 12f * resources.displayMetrics.density
        for (p in pins) {
            val (x, y) = project(p.latitude, p.longitude)
            canvas.drawCircle(x, y, r, pinPaint)
            canvas.drawCircle(x, y, r, pinRingPaint)
            val fm = pinTextPaint.fontMetrics
            canvas.drawText(p.label, x, y - (fm.ascent + fm.descent) / 2, pinTextPaint)
            canvas.drawText(p.timeLabel, x + r + 10, y + r * 0.4f, timePaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_DOWN && pins.isNotEmpty()) {
            ensureProjection()
            val reach = pinRadiusPx() * 1.8f
            var best: MapPin? = null
            var bestDist = Float.MAX_VALUE
            for (p in pins) {
                val (x, y) = project(p.latitude, p.longitude)
                val d = hypot(x - event.x, y - event.y)
                if (d < reach && d < bestDist) {
                    bestDist = d
                    best = p
                }
            }
            best?.let {
                onPinTap?.invoke(it)
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}