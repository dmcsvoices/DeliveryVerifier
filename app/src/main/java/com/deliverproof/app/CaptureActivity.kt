package com.deliverproof.app

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.widget.EditText
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.deliverproof.app.data.EvidenceDatabase
import com.deliverproof.app.data.EvidenceRecord
import com.deliverproof.app.databinding.ActivityCaptureBinding
import com.deliverproof.app.forensic.GeoFix
import com.deliverproof.app.forensic.LocationHelper
import com.deliverproof.app.forensic.PhotoForensics
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Camera capture flow.
 *
 * MODE_MAIN  (default): photo + GPS fix + note -> forensic evidence record.
 * MODE_EXTRA: attached supplementary photo (e.g. the customer page on the
 *             working phone); returns the file path to the caller.
 */
class CaptureActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_MODE = "mode"
        const val MODE_MAIN = "main"
        const val MODE_EXTRA = "extra"
        const val RESULT_PHOTO_PATH = "photo_path"
    }

    private lateinit var binding: ActivityCaptureBinding
    private lateinit var database: EvidenceDatabase
    private lateinit var locationHelper: LocationHelper

    private var imageCapture: ImageCapture? = null
    private var mode: String = MODE_MAIN
    private var capturing = false

    private val isoFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityCaptureBinding.inflate(layoutInflater)
        setContentView(binding.root)

        mode = intent.getStringExtra(EXTRA_MODE) ?: MODE_MAIN
        database = EvidenceDatabase(this)
        locationHelper = LocationHelper(this)

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            Snackbar.make(binding.root, getString(R.string.camera_unavailable), Snackbar.LENGTH_LONG).show()
            finish()
            return
        }

        if (mode == MODE_EXTRA) {
            binding.modeLabel.text = getString(R.string.capture_attach_title)
            binding.modeLabel.visibility = TextView.VISIBLE
            binding.gpsStatus.visibility = TextView.GONE
        }

        binding.shutter.setOnClickListener { onShutter() }

        startCamera()
        if (mode == MODE_MAIN) startLocationSearch()
    }

    override fun onDestroy() {
        locationHelper.stop()
        super.onDestroy()
    }

    // region camera

    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            try {
                val cameraProvider = future.get()
                val preview = Preview.Builder().build()
                preview.setSurfaceProvider(binding.cameraPreview.surfaceProvider)
                imageCapture = ImageCapture.Builder().build()
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(
                    this,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    imageCapture
                )
            } catch (e: Exception) {
                Snackbar.make(binding.root, getString(R.string.camera_unavailable), Snackbar.LENGTH_LONG).show()
                finish()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun onShutter() {
        val capture = imageCapture ?: return
        if (capturing) return
        capturing = true
        binding.shutter.isEnabled = false

        val file = File(cacheDir, "capture_${System.currentTimeMillis()}.jpg")
        val options = ImageCapture.OutputFileOptions.Builder(file).build()
        capture.takePicture(
            options,
            ContextCompat.getMainExecutor(this),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    capturing = false
                    binding.shutter.isEnabled = true
                    if (mode == MODE_EXTRA) {
                        returnExtraPhoto(file)
                    } else {
                        showReviewDialog(file)
                    }
                }

                override fun onError(imageCaptureError: ImageCaptureException) {
                    capturing = false
                    binding.shutter.isEnabled = true
                    Snackbar.make(
                        binding.root,
                        "Capture failed: ${imageCaptureError.message}",
                        Snackbar.LENGTH_LONG
                    ).show()
                }
            }
        )
    }

    private fun returnExtraPhoto(file: File) {
        setResult(
            RESULT_OK,
            android.content.Intent().setData(Uri.fromFile(file))
                .putExtra(RESULT_PHOTO_PATH, file.absolutePath)
        )
        finish()
    }

    // endregion

    // region location + review

    private fun startLocationSearch() {
        locationHelper.start(object : LocationHelper.Callback {
            override fun onFixUpdated(fix: GeoFix) {
                binding.gpsStatus.text =
                    "GPS ±%.0f m  (%.5f, %.5f)  [%s]".format(
                        fix.accuracyM, fix.latitude, fix.longitude, fix.provider
                    )
            }

            override fun onStatusChanged(status: String) {
                binding.gpsStatus.text = status
            }
        })
    }

    private fun showReviewDialog(photo: File) {
        val capturedAt = System.currentTimeMillis()
        val fix = locationHelper.bestAvailableFix()

        val summary = buildString {
            appendLine("Time: ${isoFormat.format(Date(capturedAt))} ${java.util.TimeZone.getDefault().id}")
            if (fix != null) {
                appendLine("GPS: %.6f, %.6f".format(fix.latitude, fix.longitude))
                appendLine("Accuracy: ±%.0f m  (%s)".format(fix.accuracyM, fix.provider))
                fix.altitudeM?.let { appendLine("Altitude: %.0f m".format(it)) }
            } else {
                appendLine("GPS: NO FIX AVAILABLE")
            }
        }.trimEnd()

        val dialogView = layoutInflater.inflate(R.layout.review_dialog, null)
        dialogView.findViewById<TextView>(R.id.summary).text = summary
        val noteInput = dialogView.findViewById<EditText>(R.id.noteInput)

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.review_title)
            .setView(dialogView)
            .setPositiveButton(R.string.save) { _, _ ->
                saveEvidence(photo, fix, noteInput.text.toString().trim().ifBlank { null }, capturedAt)
            }
            .setNegativeButton(R.string.cancel) { _, _ ->
                photo.delete()
                finish()
            }
            .setCancelable(false)
            .create()

        if (fix == null) {
            dialog.setOnShowListener {
                dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                    MaterialAlertDialogBuilder(this)
                        .setMessage(R.string.no_location_warning)
                        .setPositiveButton(R.string.save_anyway) { _, _ ->
                            dialog.dismiss()
                            saveEvidence(photo, null, noteInput.text.toString().trim().ifBlank { null }, capturedAt)
                        }
                        .setNegativeButton(R.string.cancel) { _, _ -> dialog.dismiss() }
                        .show()
                }
            }
        }
        dialog.show()
    }

    private fun saveEvidence(photo: File, fix: GeoFix?, note: String?, capturedAt: Long) {
        lifecycleScope.launch {
            try {
                val recordId = withContext(Dispatchers.IO) {
                    // Pixel overlay is deliberately DEFERRED until the address is
                    // known (or first export/share) — see DetailActivity.stampOverlay.
                    // EXIF + hash still happen now, so the capture is anchored immediately.
                    PhotoForensics.stampExif(photo, fix, capturedAt)
                    val hash = PhotoForensics.sha256(photo)

                    val evidenceDir = File(filesDir, "evidence").apply { mkdirs() }
                    val stored = File(evidenceDir, "evidence_${capturedAt}.jpg")
                    if (!photo.renameTo(stored)) {
                        photo.copyTo(stored, overwrite = true)
                        photo.delete()
                    }

                    val packageInfo = packageManager.getPackageInfo(packageName, 0)
                    database.insert(
                        EvidenceRecord(
                            capturedAtMs = capturedAt,
                            capturedAtIso = java.text.SimpleDateFormat(
                                "yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US
                            ).format(Date(capturedAt)),
                            timezone = java.util.TimeZone.getDefault().id,
                            elapsedRealtimeMs = android.os.SystemClock.elapsedRealtime(),
                            uptimeMs = android.os.SystemClock.uptimeMillis(),
                            latitude = fix?.latitude,
                            longitude = fix?.longitude,
                            altitudeM = fix?.altitudeM,
                            accuracyM = fix?.accuracyM,
                            locationProvider = fix?.provider,
                            photoPath = stored.absolutePath,
                            photoSha256 = hash,
                            extraPhotoPath = null,
                            extraPhotoSha256 = null,
                            note = note,
                            deviceModel = android.os.Build.MODEL,
                            deviceManufacturer = android.os.Build.MANUFACTURER,
                            osVersion = "Android " + android.os.Build.VERSION.RELEASE +
                                " (API " + android.os.Build.VERSION.SDK_INT + ")",
                            appVersion = packageInfo.versionName ?: "unknown"
                        )
                    )
                }
                Snackbar.make(binding.root, getString(R.string.saved) + " #" + recordId, Snackbar.LENGTH_SHORT).show()
                finish()
            } catch (e: Exception) {
                Snackbar.make(binding.root, getString(R.string.save_failed) + ": " + e.message, Snackbar.LENGTH_LONG).show()
            }
        }
    }

    // endregion
}
