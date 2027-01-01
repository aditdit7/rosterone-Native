package com.rosterk.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Runs only while the employee is clocked in (started from the app). Every ~40 seconds it sends the phone's
 * position to the server so managers are told when the employee leaves the work site. Stops by itself on clock out.
 */
class GeoService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(NotificationChannel(CH, "Shift in progress", NotificationManager.IMPORTANCE_LOW))
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n: Notification = NotificationCompat.Builder(this, CH)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("Rosterk")
            .setContentText("You are clocked in. Your location is shared with your employer until you clock out.")
            .setOngoing(true)
            .setContentIntent(open)
            .build()
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
            else startForeground(1, n)
        } catch (e: Exception) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (job == null) job = scope.launch { loop() }
        return START_NOT_STICKY
    }

    private suspend fun loop() {
        delay(1500)
        try {
            if (!Api.hasSession) { stopSelf(); return }
            val pr = Api.call("POST", "/api/clock/geo", JSONObject().put("probe", true))
            if (!pr.optBoolean("active")) { stopSelf(); return }
        } catch (e: ApiError) {
            if (e.status == 401) { stopSelf(); return }
        }
        while (scope.isActive) {
            try {
                val l = Loc.now(this)
                if (l != null) {
                    val r = Api.call(
                        "POST", "/api/clock/geo",
                        JSONObject().put("lat", l.latitude).put("lng", l.longitude).put("acc", l.accuracy.toDouble())
                    )
                    if (!r.optBoolean("active")) { stopSelf(); return }
                }
            } catch (e: ApiError) {
                if (e.status == 401) { stopSelf(); return }
            }
            delay(40_000)
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CH = "shift"
        fun start(ctx: Context) {
            if (!Loc.granted(ctx)) return
            try { ContextCompat.startForegroundService(ctx, Intent(ctx, GeoService::class.java)) } catch (e: Exception) { }
        }
        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, GeoService::class.java))
        }
    }
}
