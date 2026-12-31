package com.deliverproof.app.forensic

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.FileOutputStream
import java.io.FileInputStream
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Forensic stamping utilities: EXIF GPS/time embedding and SHA-256 hashing.
 */
object PhotoForensics {

    /** Hex-encoded SHA-256 of a file's contents. */
    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * Writes capture time and GPS coordinates into the JPEG's EXIF block so the
     * metadata travels with the image itself, independent of our database.
     */
    fun stampExif(jpeg: File, fix: GeoFix?, capturedAtMs: Long) {
        val exif = ExifInterface(jpeg.absolutePath)

        val localFormat = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US)
        localFormat.timeZone = TimeZone.getDefault()
        val stamp = localFormat.format(Date(capturedAtMs))
        exif.setAttribute(ExifInterface.TAG_DATETIME, stamp)
        exif.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, stamp)
        exif.setAttribute(ExifInterface.TAG_DATETIME_DIGITIZED, stamp)

        if (fix != null) {
            exif.setAttribute(
                ExifInterface.TAG_GPS_LATITUDE_REF,
                if (fix.latitude >= 0) "N" else "S"
            )
            exif.setAttribute(
                ExifInterface.TAG_GPS_LATITUDE,
                toDegMinSec(kotlin.math.abs(fix.latitude))
            )
            exif.setAttribute(
                ExifInterface.TAG_GPS_LONGITUDE_REF,
                if (fix.longitude >= 0) "E" else "W"
            )
            exif.setAttribute(
                ExifInterface.TAG_GPS_LONGITUDE,
                toDegMinSec(kotlin.math.abs(fix.longitude))
            )
            if (fix.altitudeM != null) {
                exif.setAttribute(ExifInterface.TAG_GPS_ALTITUDE_REF, "0")
                exif.setAttribute(ExifInterface.TAG_GPS_ALTITUDE, rational(fix.altitudeM))
            }

            // UTC timestamp/date for GPS time reference.
            val utcFormat = SimpleDateFormat("HH:mm:ss", Locale.US)
            utcFormat.timeZone = TimeZone.getTimeZone("UTC")
            exif.setAttribute(ExifInterface.TAG_GPS_TIMESTAMP, utcFormat.format(Date(capturedAtMs)))
            val utcDateFormat = SimpleDateFormat("yyyy:MM:dd", Locale.US)
            utcDateFormat.timeZone = TimeZone.getTimeZone("UTC")
            exif.setAttribute(ExifInterface.TAG_GPS_DATESTAMP, utcDateFormat.format(Date(capturedAtMs)))
        }

        exif.saveAttributes()
    }

    /**
     * Burns a visible forensic band into the bottom of the JPEG: capture
     * date/time + GPS coordinates (and accuracy/altitude when known).
     *
     * MUST run before stampExif() (bitmap re-encoding drops EXIF) and before
     * sha256() (the hash must cover the final pixels). The address is NOT
     * stamped here: addresses come from an optional online lookup that
     * happens after capture, and altering pixels afterwards would break the
     * file's hash. Addresses live in the database and export manifests only.
     */
    fun stampPixels(jpeg: File, fix: GeoFix?, capturedAtMs: Long) {
        // Decode with a sample size that keeps the longest side <= 4096 px.
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(jpeg.absolutePath, bounds)
        var sample = 1
        val maxSide = maxOf(bounds.outWidth, bounds.outHeight)
        while (maxSide / (sample * 2L) >= 4096) sample *= 2

        val bmp = try {
            BitmapFactory.decodeFile(
                jpeg.absolutePath,
                BitmapFactory.Options().apply { inSampleSize = sample }
            )
        } catch (e: OutOfMemoryError) {
            null
        } ?: return // undecodable or out of memory: leave the file untouched

        try {
            // Rotate upright so the band lands on the visually-bottom edge,
            // draw, then rotate back (90-degree rotations are lossless).
            val orientation = ExifInterface(jpeg.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL
            )
            val uprightDegrees = when (orientation) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
            var canvasBmp = bmp
            if (uprightDegrees != 0f) {
                canvasBmp = rotate(bmp, uprightDegrees) ?: bmp
            }

            val w = canvasBmp.width
            val h = canvasBmp.height
            val canvas = Canvas(canvasBmp)
            val bandH = h * 0.085f
            val bandTop = h - bandH

            canvas.drawRect(
                0f, bandTop, w.toFloat(), h.toFloat(),
                Paint().apply { color = 0x99000000.toInt() } // translucent black
            )
            canvas.drawLine(
                0f, bandTop, w.toFloat(), bandTop,
                Paint().apply { color = Color.WHITE; strokeWidth = w * 0.002f }
            )

            val localFormat = SimpleDateFormat("yyyy-MM-dd  HH:mm:ss", Locale.US)
            localFormat.timeZone = TimeZone.getDefault()
            val tzName = TimeZone.getDefault().getDisplayName(false, TimeZone.SHORT)
            val line1 = "${localFormat.format(Date(capturedAtMs))}  $tzName"
            val line2 = if (fix != null) {
                buildString {
                    append("GPS %.6f, %.6f".format(fix.latitude, fix.longitude))
                    append("  ±%.0f m".format(fix.accuracyM))
                    fix.altitudeM?.let { append("  alt %.0f m".format(it)) }
                }
            } else {
                "GPS: no fix"
            }

            val paintBig = Paint(
                Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG
            ).apply {
                color = Color.WHITE
                textSize = bandH * 0.36f
                typeface = Typeface.DEFAULT_BOLD
                setShadowLayer(bandH * 0.03f, 0f, 0f, Color.BLACK)
            }
            val paintSmall = Paint(
                Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG
            ).apply {
                color = 0xE6E6E6.toInt()
                textSize = bandH * 0.28f
                typeface = Typeface.DEFAULT
                setShadowLayer(bandH * 0.03f, 0f, 0f, Color.BLACK)
            }
            val padX = w * 0.02f
            canvas.drawText(line1, padX, bandTop + bandH * 0.40f, paintBig)
            canvas.drawText(line2, padX, bandTop + bandH * 0.80f, paintSmall)

            // Rotate back to the stored orientation before compressing.
            var outBmp = canvasBmp
            if (uprightDegrees != 0f && canvasBmp !== bmp) {
                outBmp = rotate(canvasBmp, -uprightDegrees) ?: canvasBmp
            }

            FileOutputStream(jpeg).use { out ->
                outBmp.compress(Bitmap.CompressFormat.JPEG, 92, out)
            }
            if (outBmp !== bmp) outBmp.recycle()
        } finally {
            bmp.recycle()
        }
    }

    private fun rotate(src: Bitmap, degrees: Float): Bitmap? {
        val matrix = android.graphics.Matrix().apply { postRotate(degrees) }
        return Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
    }

    private fun toDegMinSec(degrees: Double): String {
        val deg = degrees.toInt()
        val remMin = (degrees - deg) * 60
        val min = remMin.toInt()
        val sec = ((remMin - min) * 60 * 1000).toInt()
        return "${deg}/1,$min/1,$sec/1"
    }

    private fun rational(value: Double): String {
        val scaled = (value * 1000).toLong()
        return "$scaled/1000"
    }
}
