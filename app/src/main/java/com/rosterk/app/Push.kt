package com.rosterk.app

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.tasks.await
import org.json.JSONObject

/** Push notifications (Firebase). Does nothing, and does not crash, when google-services.json was not added to the build. */
object Push {
    const val CH_ALERTS = "rosterk_alerts"
    const val CH_URGENT = "rosterk_urgent"

    fun channels(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(NotificationChannel(CH_ALERTS, "Rosterk alerts", NotificationManager.IMPORTANCE_HIGH).apply { description = "Shift reminders, breaks, chat, clock in and out of your team" })
        nm.createNotificationChannel(NotificationChannel(CH_URGENT, "Rosterk urgent", NotificationManager.IMPORTANCE_HIGH).apply { description = "Urgent alerts"; enableVibration(true) })
    }

    private fun ready(ctx: Context) = try { FirebaseApp.getApps(ctx).isNotEmpty() } catch (e: Throwable) { false }

    /** Tell the server which phone this is (call after sign-in and on every refresh). */
    suspend fun register(ctx: Context) {
        try {
            if (!ready(ctx)) return
            if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
            val tok = FirebaseMessaging.getInstance().token.await()
            if (tok.isNullOrEmpty()) return
            Api.call("POST", "/api/clock/push/device", JSONObject().put("token", tok), quiet401 = true)
        } catch (e: Throwable) { }
    }

    /** Before signing out: stop sending this phone the notifications of that login. */
    suspend fun unregister(ctx: Context) {
        try {
            if (!ready(ctx)) return
            val tok = FirebaseMessaging.getInstance().token.await()
            if (!tok.isNullOrEmpty()) Api.call("DELETE", "/api/clock/push/device", JSONObject().put("token", tok), quiet401 = true)
        } catch (e: Throwable) { }
    }

    fun show(ctx: Context, title: String, body: String, tag: String, urgent: Boolean) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        channels(ctx)
        val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(ctx, if (urgent) CH_URGENT else CH_ALERTS)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title).setContentText(body).setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true).setContentIntent(open).setPriority(NotificationCompat.PRIORITY_HIGH).build()
        try { ctx.getSystemService(NotificationManager::class.java)?.notify(tag.ifEmpty { "rk" }, 1, n) } catch (e: Throwable) { }
    }
}

class RosterkMessaging : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        // the next refresh of the app sends the new token to the server
    }

    /** The app is open: Android does not draw the notification by itself, so draw it here. */
    override fun onMessageReceived(m: RemoteMessage) {
        val n = m.notification ?: return
        Push.show(this, n.title ?: "Rosterk", n.body ?: "", m.data["tag"] ?: "", m.data["loud"] == "1")
    }
}
