package com.deliverproof.app

import android.Manifest
import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.deliverproof.app.data.EvidenceDatabase
import com.deliverproof.app.data.EvidenceRecord
import com.deliverproof.app.databinding.ActivityMainBinding
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Home screen: list of evidence records + entry point to capture flow.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var database: EvidenceDatabase
    private lateinit var adapter: EvidenceAdapter

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            val cameraOk = result[Manifest.permission.CAMERA] == true
            val locationOk =
                result[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
                    result[Manifest.permission.ACCESS_COARSE_LOCATION] == true
            if (!cameraOk) {
                Snackbar.make(binding.root, getString(R.string.perm_camera_rationale), Snackbar.LENGTH_LONG).show()
            } else if (!locationOk) {
                Snackbar.make(binding.root, getString(R.string.perm_location_rationale), Snackbar.LENGTH_LONG).show()
            } else {
                launchCapture()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        database = EvidenceDatabase(this)
        adapter = EvidenceAdapter { record -> openDetail(record) }
        binding.recycler.layoutManager = LinearLayoutManager(this)
        binding.recycler.adapter = adapter

        binding.fabCapture.setOnClickListener { ensurePermissionsThenCapture() }

        binding.toolbar.inflateMenu(R.menu.main_menu)
        binding.toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_daily_map -> {
                    startActivity(Intent(this, DailyMapActivity::class.java))
                    true
                }
                else -> false
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshList()
    }

    private fun refreshList() {
        lifecycleScope.launch {
            val records = withContext(Dispatchers.IO) { database.getAll() }
            adapter.submit(records)
            binding.emptyView.visibility = if (records.isEmpty()) View.VISIBLE else View.GONE
        }
    }

    private fun ensurePermissionsThenCapture() {
        val needed = buildList {
            if (!hasPermission(Manifest.permission.CAMERA)) add(Manifest.permission.CAMERA)
            if (!hasPermission(Manifest.permission.ACCESS_FINE_LOCATION) &&
                !hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
            ) add(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        if (needed.isEmpty()) launchCapture() else permissionLauncher.launch(needed.toTypedArray())
    }

    private fun hasPermission(permission: String): Boolean =
        androidx.core.content.ContextCompat.checkSelfPermission(this, permission) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED

    private fun launchCapture() {
        startActivity(Intent(this, CaptureActivity::class.java))
    }

    private fun openDetail(record: EvidenceRecord) {
        startActivity(Intent(this, DetailActivity::class.java).apply {
            putExtra(DetailActivity.EXTRA_RECORD_ID, record.id)
        })
    }
}
