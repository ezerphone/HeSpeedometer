package com.hespeed.speedometer.util

import android.content.Context
import androidx.preference.PreferenceManager
import org.osmdroid.config.Configuration
import java.io.File

/**
 * One-time osmdroid setup shared by every screen that shows a map.
 *
 * By default osmdroid caches map tiles under external/shared storage, which on modern
 * Android (scoped storage, Android 10+) can silently fail to read or write depending on the
 * device/OEM - the symptom is a map that never shows any tiles (blank gray background, no
 * streets), even though markers/overlays still render fine. Pointing the cache at the app's
 * own internal files directory instead sidesteps all of that: it needs no storage permission
 * and always works.
 */
object OsmConfig {

    @Volatile private var initialized = false

    fun ensure(context: Context) {
        val appContext = context.applicationContext
        Configuration.getInstance().load(appContext, PreferenceManager.getDefaultSharedPreferences(appContext))
        Configuration.getInstance().userAgentValue = appContext.packageName
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            val basePath = File(appContext.filesDir, "osmdroid")
            val tileCache = File(basePath, "tiles")
            tileCache.mkdirs()
            Configuration.getInstance().osmdroidBasePath = basePath
            Configuration.getInstance().osmdroidTileCache = tileCache
            initialized = true
        }
    }
}
