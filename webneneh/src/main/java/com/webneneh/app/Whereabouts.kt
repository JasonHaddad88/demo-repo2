package com.webneneh.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper

/** The phone's approximate position. It is only used on the phone and never sent anywhere. */
object Whereabouts {
    private const val FRESH_MS = 10 * 60_000L
    private const val PATIENCE_MS = 15_000L

    fun allowed(c: Context) = c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** Calls [then] once on the main thread, with null when the phone cannot tell. */
    @SuppressLint("MissingPermission") // Checked first.
    fun find(c: Context, then: (Location?) -> Unit) {
        if (!allowed(c)) return then(null)
        val lm = c.getSystemService(LocationManager::class.java) ?: return then(null)
        val last = lm.getProviders(true).mapNotNull { p ->
            try { lm.getLastKnownLocation(p) } catch (_: SecurityException) { null }
        }.maxByOrNull { it.time }
        if (last != null && System.currentTimeMillis() - last.time < FRESH_MS) return then(last)

        val main = Handler(Looper.getMainLooper())
        var done = false
        lateinit var listener: LocationListener
        fun finish(l: Location?) {
            if (done) return
            done = true
            lm.removeUpdates(listener)
            then(l)
        }
        listener = object : LocationListener {
            override fun onLocationChanged(l: Location) = finish(l)
            // Older Android versions call these and crash when they are missing.
            override fun onProviderDisabled(p: String) {}
            override fun onProviderEnabled(p: String) {}
            @Deprecated("Needed below Android 10")
            override fun onStatusChanged(p: String?, s: Int, e: Bundle?) {}
        }
        var asked = false
        for (p in lm.getProviders(true)) try {
            lm.requestLocationUpdates(p, 0L, 0f, listener, Looper.getMainLooper())
            asked = true
        } catch (_: SecurityException) {} // GPS alone needs the exact-location permission on older versions.
        if (asked) main.postDelayed({ finish(last) }, PATIENCE_MS) else finish(last)
    }
}
