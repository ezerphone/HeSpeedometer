package com.hespeed.speedometer.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.widget.RemoteViews
import com.hespeed.speedometer.R
import com.hespeed.speedometer.data.Prefs
import com.hespeed.speedometer.location.TrackingState

class SpeedAppWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        appWidgetIds.forEach { updateOne(context, appWidgetManager, it) }
    }

    private fun updateOne(context: Context, manager: AppWidgetManager, widgetId: Int) {
        val prefs = Prefs(context)
        val snapshot = TrackingState.snapshot.value
        val speed = prefs.speedUnit.fromMetersPerSecond(snapshot.currentSpeedMps)
        val views = RemoteViews(context.packageName, R.layout.widget_speed)
        views.setTextViewText(R.id.widgetSpeedValue, speed.toInt().toString())
        views.setTextViewText(R.id.widgetSpeedUnit, context.getString(prefs.speedUnit.labelRes))
        manager.updateAppWidget(widgetId, views)
    }

    companion object {
        /** Called by the tracking service on every location update to push a live refresh. */
        fun pushUpdate(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, SpeedAppWidgetProvider::class.java))
            if (ids.isNotEmpty()) {
                SpeedAppWidgetProvider().onUpdate(context, manager, ids)
            }
        }
    }
}
