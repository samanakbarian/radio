package se.radiosyn.guard

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import se.radiosyn.MainActivity
import se.radiosyn.R

object Notif {
    const val CH_GUARD = "guard"
    const val CH_ALERT = "alert"
    const val ID_GUARD = 1

    fun channels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_GUARD, "Spårarvakt (pågående)", NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(CH_ALERT, "Varningar om spårare", NotificationManager.IMPORTANCE_HIGH))
    }

    private fun open(ctx: Context, code: Int): PendingIntent = PendingIntent.getActivity(
        ctx, code,
        Intent(ctx, MainActivity::class.java).putExtra("tab", "skydd").addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    fun ongoing(ctx: Context): Notification =
        NotificationCompat.Builder(ctx, CH_GUARD)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("Spårarvakten är på")
            .setContentText("Letar efter okända spårare som följer med dig")
            .setOngoing(true)
            .setContentIntent(open(ctx, 0))
            .build()

    fun alert(ctx: Context, g: TrackerGroup) {
        channels(ctx)
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            android.os.Build.VERSION.SDK_INT >= 33) return
        val n = NotificationCompat.Builder(ctx, CH_ALERT)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("En okänd spårare verkar följa med dig")
            .setContentText("${g.kind}. ${g.reason}.")
            .setStyle(NotificationCompat.BigTextStyle().bigText("${g.kind}. ${g.reason}. Öppna Radiosyn för att leta upp den."))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(open(ctx, g.addr.hashCode()))
            .build()
        try { NotificationManagerCompat.from(ctx).notify(g.addr.hashCode(), n) } catch (_: SecurityException) {}
    }
}
