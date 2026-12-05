package com.hespeed.speedometer.navigation

import android.content.Context
import com.hespeed.speedometer.R
import java.util.Date
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt

/** Turns route maneuvers into spoken/displayed instructions in the app's language. */
class InstructionBuilder(private val context: Context) {

    private fun s(id: Int, vararg args: Any): String = context.getString(id, *args)

    /** "Turn right onto Herzl" - the action itself, without the distance. */
    fun action(step: RouteStep): String {
        val mod = step.modifier
        val left = mod?.contains("left") == true
        val base = when (step.type) {
            "depart" -> s(R.string.nav_depart)
            "arrive" -> return s(R.string.nav_arrive_action)
            "roundabout", "rotary" -> {
                val exit = step.exit
                if (exit != null && exit >= 1) s(R.string.nav_roundabout_exit, ordinal(exit)) else s(R.string.nav_roundabout)
            }
            "exit roundabout", "exit rotary" -> s(R.string.nav_exit_roundabout)
            "fork" -> s(if (left) R.string.nav_keep_left else R.string.nav_keep_right)
            "merge" -> s(R.string.nav_merge)
            "on ramp" -> s(if (left) R.string.nav_ramp_left else R.string.nav_ramp_right)
            "off ramp" -> s(if (left) R.string.nav_exit_left else R.string.nav_exit_right)
            "end of road" -> s(if (left) R.string.nav_end_of_road_left else R.string.nav_end_of_road_right)
            "continue", "new name" -> when (mod) {
                "uturn" -> s(R.string.nav_uturn)
                "slight left" -> s(R.string.nav_keep_left)
                "slight right" -> s(R.string.nav_keep_right)
                "left", "right", "sharp left", "sharp right" -> turnPhrase(mod)
                else -> s(R.string.nav_continue)
            }
            else -> turnPhrase(mod)
        }
        return if (step.name.isNotBlank()) s(R.string.nav_onto, base, step.name) else base
    }

    private fun turnPhrase(mod: String?): String = when (mod) {
        "left" -> s(R.string.nav_turn_left)
        "right" -> s(R.string.nav_turn_right)
        "slight left" -> s(R.string.nav_turn_slight_left)
        "slight right" -> s(R.string.nav_turn_slight_right)
        "sharp left" -> s(R.string.nav_turn_sharp_left)
        "sharp right" -> s(R.string.nav_turn_sharp_right)
        "uturn" -> s(R.string.nav_uturn)
        else -> s(R.string.nav_continue)
    }

    private fun ordinal(n: Int): String {
        val words = context.resources.getStringArray(R.array.nav_ordinals)
        return if (n in 1..words.size) words[n - 1] else n.toString()
    }

    /** "In 300 meters, turn right onto Herzl" */
    fun inDistance(meters: Double, step: RouteStep): String =
        s(R.string.nav_in_distance, spokenDistance(meters), action(step))

    fun spokenDistance(meters: Double): String {
        if (meters < 1000) {
            val rounded = if (meters >= 200) (meters / 50).roundToInt() * 50 else ((meters / 10).roundToInt() * 10).coerceAtLeast(10)
            return s(R.string.nav_dist_m_voice, rounded)
        }
        val km = meters / 1000.0
        if (km < 1.15) return s(R.string.nav_dist_one_km_voice)
        return s(R.string.nav_dist_km_voice, oneDecimal(km))
    }

    fun displayDistance(meters: Double): String {
        if (meters < 1000) {
            val rounded = ((meters / 10).roundToInt() * 10).coerceAtLeast(0)
            return s(R.string.nav_dist_m_short, rounded)
        }
        return s(R.string.nav_dist_km_short, oneDecimal(meters / 1000.0))
    }

    fun displayDuration(seconds: Double): String {
        val totalMinutes = ceil(seconds / 60.0).toInt().coerceAtLeast(1)
        val hours = totalMinutes / 60
        val minutes = totalMinutes % 60
        return if (hours > 0) s(R.string.eta_overlay_hours_minutes, hours, minutes) else s(R.string.eta_overlay_minutes, minutes)
    }

    fun clockTime(millis: Long): String = android.text.format.DateFormat.getTimeFormat(context).format(Date(millis))

    private fun oneDecimal(value: Double): String {
        val text = String.format(Locale.US, "%.1f", value)
        return if (text.endsWith(".0")) text.dropLast(2) else text
    }

    /** Icon to show for a maneuver, and how far to rotate it (degrees, clockwise). */
    fun icon(step: RouteStep): Pair<Int, Float> {
        return when (step.type) {
            "arrive" -> R.drawable.ic_destination_pin to 0f
            "roundabout", "rotary" -> R.drawable.ic_roundabout to 0f
            else -> R.drawable.ic_maneuver_arrow to when (step.modifier) {
                "uturn" -> 180f
                "sharp right" -> 135f
                "right" -> if (step.type in listOf("fork", "on ramp", "off ramp", "merge")) 45f else 90f
                "slight right" -> 45f
                "slight left" -> -45f
                "left" -> if (step.type in listOf("fork", "on ramp", "off ramp", "merge")) -45f else -90f
                "sharp left" -> -135f
                else -> 0f
            }
        }
    }
}
