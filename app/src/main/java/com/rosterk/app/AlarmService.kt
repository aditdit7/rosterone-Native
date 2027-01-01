package com.rosterk.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Loud alarm: rings and vibrates until the officer acts (clock in / break), opens the app, taps Stop, only after the officer punches (or a 30 minute safety limit). */
class AlarmService : Service() {
    private var player: MediaPlayer? = null
    private var wake: PowerManager.WakeLock? = null
    private val handler = Handler(Looper.getMainLooper())
    private val autoStop = Runnable { stopSelf() }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var watch: Job? = null

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val title = intent?.getStringExtra("title") ?: "Rosterk"
        val body = intent?.getStringExtra("body") ?: ""
        val tag = intent?.getStringExtra("tag") ?: ""
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(CH, "Rosterk alarm", NotificationManager.IMPORTANCE_HIGH).apply { setSound(null, null); enableVibration(false); description = "Alarm that rings until you act" })
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n: Notification = NotificationCompat.Builder(this, CH)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm).setContentTitle(title).setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body)).setOngoing(true).setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX).setContentIntent(open).setFullScreenIntent(open, true)
            .build()
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK) else startForeground(ID, n)
        } catch (e: Throwable) { stopSelf(); return START_NOT_STICKY }
        ring()
        watch?.cancel()
        watch = scope.launch {
            /* ask the server every 15 s whether the reason for the alarm is still there; it stops by itself when it is gone */
            delay(10_000)
            while (true) {
                try {
                    val j = Api.call("GET", "/api/clock/alarm?tag=" + java.net.URLEncoder.encode(tag, "UTF-8"), null, quiet401 = true)
                    if (!j.optBoolean("ring", true)) { handler.post { stopSelf() }; break }
                } catch (e: ApiError) { if (e.status == 401) { handler.post { stopSelf() }; break } } catch (e: Throwable) { }
                delay(15_000)
            }
        }
        handler.removeCallbacks(autoStop); handler.postDelayed(autoStop, 30 * 60 * 1000L)
        return START_NOT_STICKY
    }

    private fun ring() {
        try {
            if (player == null) {
                val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM) ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                player = MediaPlayer().apply {
                    setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                    setDataSource(this@AlarmService, uri); isLooping = true; prepare(); start()
                }
            }
        } catch (e: Throwable) { }
        try {
            val v = getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            val pat = longArrayOf(0, 700, 400, 700, 400)
            if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createWaveform(pat, 0)) else @Suppress("DEPRECATION") v.vibrate(pat, 0)
        } catch (e: Throwable) { }
        try {
            if (wake == null) { wake = (getSystemService(Context.POWER_SERVICE) as PowerManager).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "rosterk:alarm"); wake?.acquire(30 * 60 * 1000L) }
        } catch (e: Throwable) { }
    }

    override fun onDestroy() {
        watch?.cancel(); scope.cancel()
        handler.removeCallbacks(autoStop)
        try { player?.stop(); player?.release() } catch (e: Throwable) { }
        player = null
        try { (getSystemService(Context.VIBRATOR_SERVICE) as Vibrator).cancel() } catch (e: Throwable) { }
        try { if (wake?.isHeld == true) wake?.release() } catch (e: Throwable) { }
        wake = null
        super.onDestroy()
    }

    companion object {
        const val CH = "rosterk_alarm"
        const val ID = 4401
        const val ACTION_STOP = "com.rosterk.app.STOP_ALARM"
        fun start(ctx: Context, title: String, body: String, tag: String = "") {
            val i = Intent(ctx, AlarmService::class.java).putExtra("title", title).putExtra("body", body).putExtra("tag", tag)
            try { if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i) } catch (e: Throwable) { Push.show(ctx, title, body, "rk-alarm", true) }
        }
        fun stop(ctx: Context) { try { ctx.stopService(Intent(ctx, AlarmService::class.java)) } catch (e: Throwable) { } }
    }
}
