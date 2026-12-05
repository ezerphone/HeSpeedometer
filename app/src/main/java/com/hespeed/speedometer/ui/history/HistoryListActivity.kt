package com.hespeed.speedometer.ui.history

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.hespeed.speedometer.R
import com.hespeed.speedometer.data.Prefs
import com.hespeed.speedometer.data.db.AppDatabase
import com.hespeed.speedometer.data.db.Trip
import com.hespeed.speedometer.databinding.ActivityHistoryListBinding
import com.hespeed.speedometer.util.GpxExporter
import kotlinx.coroutines.launch

class HistoryListActivity : AppCompatActivity() {

    private lateinit var binding: ActivityHistoryListBinding
    private lateinit var adapter: TripAdapter
    private var allTrips: List<Trip> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityHistoryListBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.toolbar.toolbarTitle.setText(R.string.history_title)
        binding.toolbar.toolbarBack.setOnClickListener { finish() }
        binding.toolbar.toolbarAction.setImageResource(R.drawable.ic_delete)
        binding.toolbar.toolbarAction.visibility = android.view.View.VISIBLE
        binding.toolbar.toolbarAction.setOnClickListener { onActionClicked() }
        binding.toolbar.toolbarAction2.setImageResource(R.drawable.ic_share)
        binding.toolbar.toolbarAction2.visibility = android.view.View.VISIBLE
        binding.toolbar.toolbarAction2.setOnClickListener { onExportClicked() }

        val prefs = Prefs(this)
        adapter = TripAdapter(prefs) { trip ->
            startActivity(Intent(this, HistoryDetailActivity::class.java).putExtra(EXTRA_TRIP_ID, trip.id))
        }
        binding.historyRecyclerView.layoutManager = LinearLayoutManager(this)
        binding.historyRecyclerView.adapter = adapter

        lifecycleScope.launch {
            AppDatabase.getInstance(applicationContext).tripDao().observeTrips().collect { trips ->
                allTrips = trips
                adapter.submitList(trips)
                binding.emptyText.visibility = if (trips.isEmpty()) android.view.View.VISIBLE else android.view.View.GONE
            }
        }
    }

    /** Exports the selected trips (selection mode), or every trip when nothing is selected. */
    private fun onExportClicked() {
        val tripsToExport = if (adapter.selectionMode && adapter.selectedIds.isNotEmpty()) {
            allTrips.filter { adapter.selectedIds.contains(it.id) }
        } else {
            allTrips
        }
        if (tripsToExport.isEmpty()) {
            Toast.makeText(this, R.string.history_empty, Toast.LENGTH_SHORT).show()
            return
        }
        lifecycleScope.launch {
            val dao = AppDatabase.getInstance(applicationContext).tripDao()
            val withPoints = tripsToExport.map { trip -> trip to dao.getRoutePoints(trip.id) }
            val files = GpxExporter.exportTrips(this@HistoryListActivity, withPoints)
            val uris = ArrayList(GpxExporter.toShareUris(this@HistoryListActivity, files))
            val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "application/gpx+xml"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(intent, getString(R.string.export_share_title)))
        }
    }

    private fun onActionClicked() {
        if (!adapter.selectionMode) {
            adapter.selectionMode = true
        } else if (adapter.selectedIds.isEmpty()) {
            adapter.selectionMode = false
        } else {
            val count = adapter.selectedIds.size
            AlertDialog.Builder(this)
                .setMessage(getString(R.string.history_delete_confirm_multi, count))
                .setPositiveButton(R.string.yes) { _, _ -> deleteSelected() }
                .setNegativeButton(R.string.no, null)
                .show()
        }
    }

    private fun deleteSelected() {
        val ids = adapter.selectedIds.toList()
        lifecycleScope.launch {
            val dao = AppDatabase.getInstance(applicationContext).tripDao()
            dao.deleteRoutePointsForTrips(ids)
            dao.deleteTripsByIds(ids)
            adapter.selectedIds.clear()
            adapter.selectionMode = false
        }
    }

    companion object {
        const val EXTRA_TRIP_ID = "trip_id"
    }
}
