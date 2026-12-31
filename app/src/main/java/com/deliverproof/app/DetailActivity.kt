package com.deliverproof.app

import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.deliverproof.app.data.EvidenceDatabase
import com.deliverproof.app.data.EvidenceRecord
import com.deliverproof.app.databinding.ActivityDetailBinding
import com.deliverproof.app.forensic.AddressLookup
import com.deliverproof.app.forensic.GeoFix
import com.deliverproof.app.forensic.PhotoForensics
import com.deliverproof.app.util.ExportManager
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Review a single evidence record: full metadata, photo preview,
 * hash verification, attach-extra-photo, export, delete.
 */
class DetailActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_RECORD_ID = "record_id"
    }

    private lateinit var binding: ActivityDetailBinding
    private lateinit var database: EvidenceDatabase
    private var record: EvidenceRecord? = null

    private val attachLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val path = result.data?.getStringExtra(CaptureActivity.RESULT_PHOTO_PATH)
            if (result.resultCode == RESULT_OK && path != null) {
                attachExtraPhoto(File(path))
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)
        database = EvidenceDatabase(this)

        binding.toolbar.setNavigationOnClickListener { finish() }
        binding.btnVerify.setOnClickListener { verifyHash() }
        binding.btnAttach.setOnClickListener { launchAttach() }
        binding.btnExport.setOnClickListener { exportPackage() }
        binding.btnDelete.setOnClickListener { confirmDelete() }
        binding.btnLookup.setOnClickListener { lookupAddress() }

        val id = intent.getLongExtra(EXTRA_RECORD_ID, -1L)
        lifecycleScope.launch {
            val loaded = withContext(Dispatchers.IO) { database.getById(id) }
            if (loaded == null) {
                finish()
                return@launch
            }
            record = loaded
            render(loaded)
        }
    }

    private fun render(record: EvidenceRecord) = with(binding) {
        metadata.text = buildString {
            appendLine("ID:            #${record.id}")
            appendLine("Captured:      ${record.capturedAtIso}")
            appendLine("Timezone:      ${record.timezone}")
            appendLine("Monotonic:     elapsedRealtime=${record.elapsedRealtimeMs} ms  uptime=${record.uptimeMs} ms")
            if (record.latitude != null && record.longitude != null) {
                appendLine("GPS:           %.6f, %.6f".format(record.latitude, record.longitude))
                appendLine("Accuracy:      ±${record.accuracyM ?: 0.0} m (${record.locationProvider ?: "?"})")
                record.altitudeM?.let { appendLine("Altitude:      %.0f m".format(it)) }
            } else {
                appendLine("GPS:           NO FIX")
            }
            appendLine()
            appendLine("Photo SHA-256: ${record.photoSha256}")
            record.extraPhotoSha256?.let {
                appendLine()
                appendLine("Extra SHA-256:  $it")
            }
            if (!record.note.isNullOrBlank()) {
                appendLine()
                appendLine("Note:         ${record.note}")
            }
            if (!record.addressText.isNullOrBlank()) {
                val lookedUp = record.addressLookupMs?.let {
                    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(it))
                } ?: "unknown time"
                appendLine()
                appendLine("Address:      ${record.addressText}")
                appendLine("              (looked up $lookedUp via ${record.addressProvider ?: "unknown"};")
                appendLine("               added after capture, not part of the photo hash)")
            }
            appendLine()
            appendLine("Device:        ${record.deviceManufacturer} ${record.deviceModel}")
            appendLine("OS:            ${record.osVersion}")
            appendLine("App:           ${record.appVersion}")
        }.trimEnd()

        binding.btnAttach.isEnabled = record.extraPhotoPath == null
        binding.extraPhotoLabel.visibility =
            if (record.extraPhotoPath != null) android.view.View.VISIBLE else android.view.View.GONE
        if (record.extraPhotoPath != null) {
            binding.extraPhotoLabel.text = "Attached: ${File(record.extraPhotoPath!!).name}"
        }

        loadPhoto(record.photoPath)
    }

    private fun loadPhoto(path: String) {
        lifecycleScope.launch {
            val bitmap = withContext(Dispatchers.IO) {
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(path, opts)
                val sample = maxOf(1, opts.outHeight / 800)
                BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
            }
            if (bitmap != null) binding.photoView.setImageBitmap(bitmap)
        }
    }

    private fun launchAttach() {
        attachLauncher.launch(
            Intent(this, CaptureActivity::class.java)
                .putExtra(CaptureActivity.EXTRA_MODE, CaptureActivity.MODE_EXTRA)
        )
    }

    /**
     * Optional online lookup: GPS -> street address via OpenStreetMap Nominatim.
     * Only network feature in the app; result is stored as derived metadata
     * beside the record, never inside the hashed photo.
     */
    private fun lookupAddress() {
        val current = record ?: return
        val lat = current.latitude
        val lon = current.longitude
        if (lat == null || lon == null) {
            Snackbar.make(
                binding.root,
                "This record has no GPS coordinates to look up.",
                Snackbar.LENGTH_LONG
            ).show()
            return
        }
        binding.btnLookup.isEnabled = false
        Snackbar.make(binding.root, "Looking up address…", Snackbar.LENGTH_SHORT).show()
        lifecycleScope.launch {
            val result = runCatching { AddressLookup.reverseGeocode(lat, lon) }
            binding.btnLookup.isEnabled = true
            result.onSuccess { r ->
                val now = System.currentTimeMillis()
                withContext(Dispatchers.IO) {
                    database.updateAddress(current.id, r.addressText, now, r.provider)
                }
                val updated = withContext(Dispatchers.IO) { database.getById(current.id) }
                if (updated != null) {
                    record = updated
                    render(updated)
                }
                Snackbar.make(binding.root, "Address saved to this record.", Snackbar.LENGTH_SHORT).show()
            }.onFailure { e ->
                Snackbar.make(
                    binding.root,
                    "Address lookup failed: ${e.message}. " +
                        "The phone needs Wi-Fi or mobile data for this one step.",
                    Snackbar.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun attachExtraPhoto(file: File) {
        val current = record ?: return
        lifecycleScope.launch {
            try {
                val evidenceDir = File(filesDir, "evidence").apply { mkdirs() }
                val stored = File(evidenceDir, "evidence_${current.id}_extra.jpg")
                file.copyTo(stored, overwrite = true)
                file.delete()

                val (hash, _) = withContext(Dispatchers.IO) {
                    val fix = if (current.latitude != null && current.longitude != null) {
                        GeoFix(
                            current.latitude, current.longitude,
                            current.altitudeM, current.accuracyM ?: 0f,
                            current.locationProvider ?: "unknown", current.capturedAtMs
                        )
                    } else null
                    PhotoForensics.stampPixels(stored, fix, current.capturedAtMs)
                    PhotoForensics.stampExif(stored, null, current.capturedAtMs)
                    PhotoForensics.sha256(stored) to Unit
                }
                withContext(Dispatchers.IO) {
                    database.updateExtraPhoto(current.id, stored.absolutePath, hash)
                }
                val updated = withContext(Dispatchers.IO) { database.getById(current.id) }
                if (updated != null) {
                    record = updated
                    render(updated)
                }
            } catch (e: Exception) {
                Snackbar.make(binding.root, "Attach failed: ${e.message}", Snackbar.LENGTH_LONG).show()
            }
        }
    }

    private fun verifyHash() {
        val current = record ?: return
        lifecycleScope.launch {
            val results = withContext(Dispatchers.IO) {
                val main = File(current.photoPath)
                val mainOk = main.exists() && PhotoForensics.sha256(main) == current.photoSha256
                val extraOk = current.extraPhotoPath?.let { p ->
                    val f = File(p)
                    f.exists() && PhotoForensics.sha256(f) == current.extraPhotoSha256
                }
                listOf("main" to mainOk, "extra" to extraOk)
            }
            val allOk = results.all { it.second != false }
            val message = if (allOk) getString(R.string.hash_verified) else getString(R.string.hash_mismatch)
            Snackbar.make(binding.root, message, Snackbar.LENGTH_LONG).show()
        }
    }

    private fun exportPackage() {
        val current = record ?: return
        lifecycleScope.launch {
            try {
                val zip = withContext(Dispatchers.IO) { ExportManager.buildPackage(this@DetailActivity, current) }
                ExportManager.sharePackage(this@DetailActivity, zip)
            } catch (e: Exception) {
                Snackbar.make(binding.root, "Export failed: ${e.message}", Snackbar.LENGTH_LONG).show()
            }
        }
    }

    private fun confirmDelete() {
        val current = record ?: return
        AlertDialog.Builder(this)
            .setMessage(R.string.delete_confirm)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                lifecycleScope.launch {
                    withContext(Dispatchers.IO) {
                        File(current.photoPath).delete()
                        current.extraPhotoPath?.let { File(it).delete() }
                        database.delete(current.id)
                    }
                    finish()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}
