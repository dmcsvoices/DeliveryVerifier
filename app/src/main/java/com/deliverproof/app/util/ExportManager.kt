package com.deliverproof.app.util

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.deliverproof.app.data.EvidenceRecord
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Builds an exportable evidence ZIP (photos + JSON/CSV manifests) and hands it
 * to the Android share sheet via FileProvider. Everything stays on the device
 * until the driver explicitly shares it somewhere.
 */
object ExportManager {

    fun buildPackage(context: Context, record: EvidenceRecord): File {
        val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val zipFile = File(exportDir, "evidence_${record.id}_${record.capturedAtMs}.zip")

        ZipOutputStream(FileOutputStream(zipFile)).use { zip ->
            addFile(zip, File(record.photoPath), "photo_main.jpg")
            record.extraPhotoPath?.let { extra ->
                val f = File(extra)
                if (f.exists()) addFile(zip, f, "photo_extra.jpg")
            }


            val isoFmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US)
            val json = JSONObject().apply {
                put("schema", "deliverproof/1")
                put("id", record.id)
                put("captured_at_iso", record.capturedAtIso)
                put("captured_at_epoch_ms", record.capturedAtMs)
                put("timezone", record.timezone)
                put("elapsed_realtime_ms", record.elapsedRealtimeMs)
                put("uptime_ms", record.uptimeMs)
                put("latitude", record.latitude)
                put("longitude", record.longitude)
                put("altitude_m", record.altitudeM)
                put("accuracy_m", record.accuracyM)
                put("location_provider", record.locationProvider)
                // Derived online-lookup data (optional; null when never looked up).
                put("address_text", record.addressText)
                put(
                    "address_lookup_iso",
                    record.addressLookupMs?.let { isoFmt.format(Date(it)) }
                )
                put("address_provider", record.addressProvider)
                put("photo_sha256", record.photoSha256)
                put("extra_photo_sha256", record.extraPhotoSha256)
                put("overlay_photo_sha256", record.overlayPhotoSha256)
                put(
                    "overlay_stamped_iso",
                    record.overlayStampMs?.let { isoFmt.format(Date(it)) }
                )
                put("overlay_stamp_reason", record.overlayStampReason)
                put("note", record.note)
                put("device_model", record.deviceModel)
                put("device_manufacturer", record.deviceManufacturer)
                put("os_version", record.osVersion)
                put("app_version", record.appVersion)
                put("exported_at_iso", isoFmt.format(Date()))
            }
            zip.putNextEntry(ZipEntry("manifest.json"))
            zip.write(json.toString(2).toByteArray())
            zip.closeEntry()

            val csv = buildString {
                appendLine("field,value")
                appendLine("id,${record.id}")
                appendLine("captured_at_iso,${record.capturedAtIso}")
                appendLine("timezone,${record.timezone}")
                appendLine("latitude,${record.latitude ?: ""}")
                appendLine("longitude,${record.longitude ?: ""}")
                appendLine("altitude_m,${record.altitudeM ?: ""}")
                appendLine("accuracy_m,${record.accuracyM ?: ""}")
                appendLine("location_provider,${record.locationProvider ?: ""}")
                appendLine("address,\"${(record.addressText ?: "").replace("\"", "\"\"")}\"")
                appendLine("address_lookup_iso,${record.addressLookupMs?.let { isoFmt.format(Date(it)) } ?: ""}")
                appendLine("address_provider,${record.addressProvider ?: ""}")
                appendLine("photo_sha256,${record.photoSha256}")
                appendLine("extra_photo_sha256,${record.extraPhotoSha256 ?: ""}")
                appendLine("overlay_photo_sha256,${record.overlayPhotoSha256 ?: ""}")
                appendLine("overlay_stamped_iso,${record.overlayStampMs?.let { isoFmt.format(Date(it)) } ?: ""}")
                appendLine("overlay_stamp_reason,${record.overlayStampReason ?: ""}")
                appendLine("note,\"${(record.note ?: "").replace("\"", "\"\"")}\"")
                appendLine("device,${record.deviceManufacturer} ${record.deviceModel}")
                appendLine("os_version,${record.osVersion}")
                appendLine("app_version,${record.appVersion}")
            }
            zip.putNextEntry(ZipEntry("manifest.csv"))
            zip.write(csv.toByteArray())
            zip.closeEntry()
        }

        return zipFile
    }

    private fun addFile(zip: ZipOutputStream, file: File, entryName: String) {
        if (!file.exists()) return
        zip.putNextEntry(ZipEntry(entryName))
        file.inputStream().use { it.copyTo(zip) }
        zip.closeEntry()
    }

    fun sharePackage(context: Context, zipFile: File) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            zipFile
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/zip"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        // With createChooser, the URI grant must be on the CHOOSER intent too
        // (plus clipData), or target apps / the chooser preview get SecurityException.
        val chooser = Intent.createChooser(intent, null).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = ClipData.newRawUri("", uri)
        }
        context.startActivity(chooser)
    }
}
