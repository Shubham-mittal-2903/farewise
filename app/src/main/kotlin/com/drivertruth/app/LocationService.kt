package com.drivertruth.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.IBinder
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * The newest location fix, shared with the UI. It lives only in memory: nothing is written to disk or sent anywhere
 * by the location service itself. (Reverse-geocoding the address is a separate, visible step in the UI.)
 */
object LiveLocation {
    var fix by mutableStateOf<Location?>(null)
    var running by mutableStateOf(false)
    var address by mutableStateOf("")
}

/**
 * Keeps location updates coming while FareWise is active, even with the screen off. Android requires a visible
 * notification for this, and the notification has a Stop button. It stops when the driver turns FareWise off.
 */
class LocationService : Service() {
    private lateinit var lm: LocationManager

    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            LiveLocation.fix = location
            TripMeter.onFix(applicationContext, location)
        }
        @Deprecated("old API") override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) {}
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        val n = buildNotification()
        if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        else startForeground(NOTIF_ID, n)

        lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        try {
            var any = false
            for (p in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
                if (!lm.isProviderEnabled(p)) continue
                lm.getLastKnownLocation(p)?.let { if (LiveLocation.fix == null || it.time > LiveLocation.fix!!.time) LiveLocation.fix = it }
                lm.requestLocationUpdates(p, 1_000L, 0f, listener, Looper.getMainLooper()) // 1 s: a live speedometer needs it
                any = true
            }
            LiveLocation.running = any
            if (!any) stopSelf()
        } catch (e: SecurityException) {
            stopSelf() // permission was revoked
        }
        return START_STICKY
    }

    override fun onDestroy() {
        runCatching { lm.removeUpdates(listener) }
        TripMeter.idle()
        LiveLocation.running = false
        super.onDestroy()
    }

    private fun buildNotification(): Notification {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "FareWise location", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(
            this, 1, Intent(this, LocationService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle("FareWise is active")
            .setContentText("Your location is kept live on this phone only")
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Stop", stop).build())
            .build()
    }

    companion object {
        private const val CHANNEL = "farewise_location"
        private const val NOTIF_ID = 17
        private const val ACTION_STOP = "com.drivertruth.app.STOP_LOCATION"

        fun start(context: Context) { context.startForegroundService(Intent(context, LocationService::class.java)) }

        fun stop(context: Context) { context.stopService(Intent(context, LocationService::class.java)) }
    }
}
