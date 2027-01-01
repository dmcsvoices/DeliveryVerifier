package com.deliverproof.app

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.deliverproof.app.data.EvidenceDatabase
import com.deliverproof.app.data.EvidenceRecord
import com.deliverproof.app.databinding.ActivityDailyMapBinding
import com.deliverproof.app.forensic.TileFetcher
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Daily map: one schematic map per day with a pin per captured location.
 *
 * Works fully offline (pins + grid + scale bar are drawn locally). Street
 * tiles are an explicit, on-demand download (same policy as the address
 * lookup): once stored on the phone they render with no connection.
 */
class DailyMapActivity : AppCompatActivity() {

    private lateinit var binding: ActivityDailyMapBinding
    private lateinit var database: EvidenceDatabase

    private var allRecords: List<EvidenceRecord> = emptyList()
    private var days: List<String> = emptyList() // ISO dates (yyyy-MM-dd), newest first
    private var dayIndex = 0
    private var dayRecords: List<EvidenceRecord> = emptyList()
    private var tileJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityDailyMapBinding.inflate(layoutInflater)
        setContentView(binding.root)

        database = EvidenceDatabase(this)

        binding.toolbar.setNavigationOnClickListener { finish() }
        binding.btnPrevDay.setOnClickListener { moveDay(+1) } // days are newest-first
        binding.btnNextDay.setOnClickListener { moveDay(-1) }
        binding.btnLoadTiles.setOnClickListener { loadTiles(forceNetwork = true) }
        binding.mapView.onPinTap = { pin -> showPinDialog(pin) }

        loadData()
    }

    private fun loadData() {
        lifecycleScope.launch {
            val all = withContext(Dispatchers.IO) { database.getAll() }
            allRecords = all
            days = all.groupBy { it.capturedAtIso.substring(0, 10) }.keys.sortedDescending()
            dayIndex = 0
            showDay()
        }
    }

    private fun moveDay(delta: Int) {
        if (days.isEmpty()) return
        dayIndex = (dayIndex + delta).coerceIn(0, days.size - 1)
        showDay()
    }

    private fun showDay() {
        if (days.isEmpty()) {
            binding.dayLabel.text = ""
            binding.dayStatus.text = getString(R.string.map_no_days)
            binding.mapView.setPins(emptyList())
            binding.btnPrevDay.isEnabled = false
            binding.btnNextDay.isEnabled = false
            binding.btnLoadTiles.isEnabled = false
            return
        }
        val day = days[dayIndex]
        dayRecords = allRecords.filter { it.capturedAtIso.startsWith(day) }

        binding.dayLabel.text = try {
            LocalDate.parse(day).format(
                DateTimeFormatter.ofPattern("EEE, MMM d, yyyy", Locale.getDefault())
            )
        } catch (e: Exception) {
            day
        }

        val withGps = dayRecords.filter { it.latitude != null && it.longitude != null }
        val pins = withGps
            .sortedBy { it.capturedAtMs }
            .mapIndexed { i, r ->
                MapPin(
                    id = r.id,
                    latitude = r.latitude!!,
                    longitude = r.longitude!!,
                    label = (i + 1).toString(),
                    timeLabel = r.capturedAtIso.substring(11, 16)
                )
            }
        binding.mapView.setPins(pins)

        val noGps = dayRecords.size - withGps.size
        binding.dayStatus.text = if (dayRecords.isEmpty()) {
            getString(R.string.map_no_stops)
        } else if (noGps == 0) {
            getString(R.string.map_stops_summary, dayRecords.size, 0)
        } else {
            getString(R.string.map_stops_summary_no_gps, dayRecords.size, noGps)
        }

        binding.btnPrevDay.isEnabled = dayIndex < days.size - 1
        binding.btnNextDay.isEnabled = dayIndex > 0
        binding.btnLoadTiles.isEnabled = pins.isNotEmpty()

        // draw whatever tiles are already cached for this day (no network)
        binding.mapView.post { loadTiles(forceNetwork = false) }
    }

    /**
     * Loads tiles for the current view. With [forceNetwork] false, only
     * tiles already stored on the phone are used — the button press is what
     * authorizes network use, matching the app's address-lookup policy.
     */
    private fun loadTiles(forceNetwork: Boolean) {
        tileJob?.cancel()
        tileJob = lifecycleScope.launch {
            val needed = binding.mapView.neededTiles()
            if (needed.isEmpty()) return@launch
            var loaded = 0
            var missing = 0
            for ((z, x, y) in needed) {
                if (!forceNetwork && !TileFetcher.isCached(cacheDir, z, x, y)) {
                    missing++
                    continue
                }
                val bmp = TileFetcher.fetchTile(this@DailyMapActivity, z, x, y)
                if (bmp != null) {
                    binding.mapView.setTile(z, x, y, bmp)
                    loaded++
                } else {
                    missing++
                }
            }
            if (loaded > 0) {
                binding.btnLoadTiles.setText(R.string.map_reload_tiles)
                binding.dayStatus.text =
                    if (missing == 0) getString(R.string.map_tiles_stored)
                    else getString(R.string.map_tiles_partial, loaded, missing)
            } else if (forceNetwork && missing > 0) {
                binding.dayStatus.text = getString(R.string.map_tiles_failed)
            }
        }
    }

    private fun showPinDialog(pin: MapPin) {
        val rec = dayRecords.find { it.id == pin.id } ?: return
        val message = buildString {
            appendLine(getString(R.string.map_dialog_time, pin.timeLabel))
            if (rec.latitude != null && rec.longitude != null) {
                appendLine(
                    getString(
                        R.string.map_dialog_gps,
                        rec.latitude, rec.longitude,
                        rec.accuracyM ?: 0f
                    )
                )
            }
            rec.addressText?.let {
                appendLine(getString(R.string.map_dialog_address, it))
            }
            rec.note?.let {
                appendLine(getString(R.string.map_dialog_note, it))
            }
        }.trimEnd()

        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.map_dialog_title, pin.label))
            .setMessage(message)
            .setPositiveButton(R.string.map_open_record) { _, _ -> openDetail(rec) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun openDetail(record: EvidenceRecord) {
        startActivity(android.content.Intent(this, DetailActivity::class.java).apply {
            putExtra(DetailActivity.EXTRA_RECORD_ID, record.id)
        })
    }
}