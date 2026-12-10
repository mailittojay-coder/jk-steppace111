package com.steppace.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.steppace.R
import com.steppace.ui.MainActivity
import java.text.NumberFormat

object Notifications {
    const val CHANNEL_TRACKING = "tracking"
    const val CHANNEL_GOAL = "goal"
    const val ID_TRACKING = 1
    const val ID_GOAL = 2

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_TRACKING, "Step tracking", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shows your live step count while tracking runs in the background"
                setShowBadge(false)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_GOAL, "Goal reached", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Tells you when you hit your daily step goal"
            }
        )
    }

    private fun openAppIntent(context: Context): PendingIntent =
        PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    fun tracking(context: Context, title: String, text: String, goal: Int, steps: Int): Notification =
        NotificationCompat.Builder(context, CHANNEL_TRACKING)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setProgress(goal.coerceAtLeast(1), steps.coerceIn(0, goal.coerceAtLeast(1)), false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openAppIntent(context))
            .build()

    fun goalReached(context: Context, steps: Int) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val n = NotificationCompat.Builder(context, CHANNEL_GOAL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Daily goal reached")
            .setContentText("${NumberFormat.getIntegerInstance().format(steps)} steps today. Nicely done.")
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(context))
            .build()
        nm.notify(ID_GOAL, n)
    }
}
