package com.ghost.messenger

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat

/**
 * The notification channels the app uses and the ids it posts under.
 *
 * It lives here and not in the service because both sides post: the service owns
 * the ongoing node notification and the incoming-message ones, and the activity
 * leaves the "tap to start" notice behind when the app is restarted.
 */
internal object GhostNotifications {
    /** The ongoing node notification, owned by the service. */
    const val CHANNEL_ID = "p2p_service_channel"

    /** Incoming messages. Separate and loud: a message has to break through. */
    const val MESSAGE_CHANNEL_ID = "messages"

    /** The ongoing node notification, posted by the service. */
    const val NODE_ID = 1

    /** Left behind by a restart: the app cannot relaunch itself, the user can. */
    const val RESTART_ID = 2

    /**
     * Incoming-message ids start above the fixed ones, one per conversation, so a
     * message replaces the previous one from the same peer instead of piling up,
     * while messages from different peers stay in the shade side by side.
     */
    private const val MESSAGE_ID_BASE = 100

    /** How long a message notification stays in the shade before it goes away. */
    private const val MESSAGE_TIMEOUT_MS = 8_000L

    private const val OPEN_REQUEST = 10

    fun ensureChannels(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "Messenger node",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Keeps the peer-to-peer node reachable in the background"
                setShowBadge(false)
            }
        )

        // The importance is what makes the message pop up above the shade and not
        // just land in it; only the user can change it afterwards.
        manager.createNotificationChannel(
            NotificationChannel(
                MESSAGE_CHANNEL_ID,
                "Messages",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Incoming messages from your contacts"
                setShowBadge(true)
            }
        )
    }

    /**
     * The node is running. No action button on purpose: leaving the app is what
     * the Back dialog is for, and the notification can be swiped away.
     */
    fun node(context: Context, text: String): Notification =
        NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_ghost)
            .setContentTitle("Ghost Messenger")
            .setContentText(text)
            .setContentIntent(openApp(context))
            .setOngoing(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

    /**
     * The restart hand-off. An app cannot start an activity from the background
     * on Android 14+, and an alarm is not one of the allowed triggers, so a
     * restart ends with the process gone and this notice left in the shade: its
     * tap is a system-sent PendingIntent, which the platform does allow.
     */
    fun restart(context: Context): Notification =
        NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_ghost)
            .setContentTitle("Ghost Messenger stopped")
            .setContentText("Tap to start it again")
            .setContentIntent(openApp(context))
            .setAutoCancel(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

    /**
     * An incoming message, briefly: it pops up over the shade and the platform
     * takes it away after [MESSAGE_TIMEOUT_MS] unless the user taps it first.
     * Tapping brings the app to the front where the whole message is.
     */
    fun message(context: Context, alias: String, text: String): Notification =
        NotificationCompat.Builder(context, MESSAGE_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_ghost)
            .setContentTitle(alias.ifBlank { "Ghost Messenger" })
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openApp(context))
            .setAutoCancel(true)
            .setTimeoutAfter(MESSAGE_TIMEOUT_MS)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()

    /** The stable notification id of the conversation with the given peer. */
    fun messageId(peer: String): Int = MESSAGE_ID_BASE + (peer.hashCode() and 0xffff)

    /**
     * The launcher's own intent, so a tap brings the running app back to the
     * front instead of recreating it. It must not carry `CLEAR_TOP`: with the
     * default `standard` launch mode that finishes the activity and starts a new
     * one, which reloads the WebView and looks like the app reset itself.
     */
    fun openApp(context: Context): PendingIntent =
        PendingIntent.getActivity(
            context,
            OPEN_REQUEST,
            Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setComponent(ComponentName(context, MainActivity::class.java))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
}
