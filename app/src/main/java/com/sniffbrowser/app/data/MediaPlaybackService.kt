package com.sniffbrowser.app.data

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.IBinder
import com.sniffbrowser.app.MainActivity
import com.sniffbrowser.app.R

class MediaPlaybackService : Service() {
    private lateinit var session: MediaSession
    private var title = "Media browser"
    private var playing = false

    override fun onCreate() {
        super.onCreate()
        createChannel()
        session = MediaSession(this, "SniffBrowser").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() {
                    playbackCommand?.invoke(true)
                }

                override fun onPause() {
                    playbackCommand?.invoke(false)
                }
            })
            setSessionActivity(
                PendingIntent.getActivity(
                    this@MediaPlaybackService,
                    0,
                    Intent(this@MediaPlaybackService, MainActivity::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )
            isActive = true
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PLAY -> playbackCommand?.invoke(true)
            ACTION_PAUSE -> playbackCommand?.invoke(false)
            ACTION_UPDATE -> {
                title = intent.getStringExtra(EXTRA_TITLE)?.takeIf(String::isNotBlank) ?: title
                playing = intent.getBooleanExtra(EXTRA_PLAYING, false)
                if (playing) {
                    session.setMetadata(
                        MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, title)
                            .build(),
                    )
                    session.setPlaybackState(
                        PlaybackState.Builder()
                            .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE)
                            .setState(PlaybackState.STATE_PLAYING, 0, 1f)
                            .build(),
                    )
                    startForeground(NOTIFICATION_ID, notification())
                } else {
                    session.setPlaybackState(
                        PlaybackState.Builder()
                            .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE)
                            .setState(PlaybackState.STATE_PAUSED, 0, 0f)
                            .build(),
                    )
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun notification(): Notification {
        val pause = PendingIntent.getService(
            this,
            1,
            Intent(this, MediaPlaybackService::class.java).setAction(ACTION_PAUSE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val play = PendingIntent.getService(
            this,
            2,
            Intent(this, MediaPlaybackService::class.java).setAction(ACTION_PLAY),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText("Diputar di latar belakang")
            .setOngoing(playing)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(
                Notification.Action.Builder(
                    android.R.drawable.ic_media_pause,
                    "Jeda",
                    pause,
                ).build(),
            )
            .addAction(
                Notification.Action.Builder(
                    android.R.drawable.ic_media_play,
                    "Putar",
                    play,
                ).build(),
            )
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken))
            .build()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Pemutaran media",
                    NotificationManager.IMPORTANCE_LOW,
                ),
            )
        }
    }

    override fun onDestroy() {
        session.isActive = false
        session.release()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL_ID = "media_playback"
        private const val NOTIFICATION_ID = 4200
        private const val EXTRA_TITLE = "media_title"
        private const val EXTRA_PLAYING = "media_playing"
        const val ACTION_UPDATE = "com.sniffbrowser.app.media.UPDATE"
        const val ACTION_PLAY = "com.sniffbrowser.app.media.PLAY"
        const val ACTION_PAUSE = "com.sniffbrowser.app.media.PAUSE"

        @Volatile
        var playbackCommand: ((Boolean) -> Unit)? = null

        fun update(context: Context, title: String, playing: Boolean) {
            val intent = Intent(context, MediaPlaybackService::class.java)
                .setAction(ACTION_UPDATE)
                .putExtra(EXTRA_TITLE, title)
                .putExtra(EXTRA_PLAYING, playing)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && playing) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }
}
