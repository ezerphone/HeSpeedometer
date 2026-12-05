package com.hespeed.speedometer.ui.history

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.hespeed.speedometer.data.Prefs
import com.hespeed.speedometer.data.VehicleType
import com.hespeed.speedometer.data.db.Trip
import com.hespeed.speedometer.databinding.ItemTripBinding
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.TimeUnit

class TripAdapter(
    private val prefs: Prefs,
    private val onClick: (Trip) -> Unit
) : ListAdapter<Trip, TripAdapter.ViewHolder>(DIFF) {

    var selectionMode = false
        set(value) {
            field = value
            notifyDataSetChanged()
        }
    val selectedIds = mutableSetOf<Long>()

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemTripBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class ViewHolder(private val binding: ItemTripBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind(trip: Trip) {
            val dateFormat = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault())
            binding.tripDateText.text = dateFormat.format(trip.startTime)

            val unit = prefs.speedUnit
            val distance = "%.1f %s".format(unit.distanceFromMeters(trip.distanceMeters), unit.distanceUnitLabel)
            val avg = unit.fromMetersPerSecond(trip.avgSpeedMps).toInt()
            val max = unit.fromMetersPerSecond(trip.maxSpeedMps).toInt()
            val durationMin = TimeUnit.MILLISECONDS.toMinutes(trip.endTime - trip.startTime)
            binding.tripStatsText.text = "$distance · ממוצע $avg · מרבי $max · $durationMin דק'"

            val vehicle = VehicleType.fromOrdinalSafe(trip.vehicleType)
            binding.tripVehicleIcon.setImageResource(vehicle.iconRes)

            binding.tripSelectCheckbox.visibility = if (selectionMode) android.view.View.VISIBLE else android.view.View.GONE
            binding.tripSelectCheckbox.isChecked = selectedIds.contains(trip.id)

            binding.root.setOnClickListener {
                if (selectionMode) {
                    if (!selectedIds.add(trip.id)) selectedIds.remove(trip.id)
                    notifyItemChanged(bindingAdapterPosition)
                } else {
                    onClick(trip)
                }
            }
            binding.root.setOnLongClickListener {
                selectionMode = true
                selectedIds.add(trip.id)
                true
            }
        }
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<Trip>() {
            override fun areItemsTheSame(oldItem: Trip, newItem: Trip) = oldItem.id == newItem.id
            override fun areContentsTheSame(oldItem: Trip, newItem: Trip) = oldItem == newItem
        }
    }
}
