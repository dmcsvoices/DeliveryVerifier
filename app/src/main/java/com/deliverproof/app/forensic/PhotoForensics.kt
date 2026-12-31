package com.deliverproof.app.forensic

import androidx.exifinterface.media.ExifInterface
import java.io.File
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
