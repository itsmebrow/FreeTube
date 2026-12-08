package com.modx.floatingtube

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.LinearLayout
import androidx.core.app.NotificationCompat
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView

class FloatingPlayerService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var floatingView: View
    private lateinit var layoutParams: WindowManager.LayoutParams
    private var exoPlayer: ExoPlayer? = null

    private var isExpandedSize = false
    private var isHeadphoneMode = false
    private var currentPageUrl = "https://m.youtube.com"

    companion object {
        private const val CHANNEL_ID = "floating_tube_playback"
        private const val NOTIFICATION_ID = 101
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        val notification = buildNotification()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        setupFloatingWindow()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val streamUrl = intent?.getStringExtra("STREAM_URL")
        currentPageUrl = intent?.getStringExtra("PAGE_URL") ?: currentPageUrl

        if (!streamUrl.isNullOrEmpty()) {
            playStream(streamUrl)
        }
        return START_NOT_STICKY
    }

    @SuppressLint("ClickableViewAccessibility", "InflateParams")
    private fun setupFloatingWindow() {
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        floatingView = LayoutInflater.from(this).inflate(R.layout.layout_floating_player, null)

        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        layoutParams = WindowManager.LayoutParams(
            dpToPx(260),
            dpToPx(150),
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 40
            y = 160
        }

        windowManager.addView(floatingView, layoutParams)

        val playerView = floatingView.findViewById<PlayerView>(R.id.playerView)
        val audioOnlyContainer = floatingView.findViewById<LinearLayout>(R.id.audioOnlyContainer)
        val btnPlayPause = floatingView.findViewById<ImageButton>(R.id.btnPlayPause)
        val btnClose = floatingView.findViewById<ImageButton>(R.id.btnClose)
        val btnResize = floatingView.findViewById<ImageButton>(R.id.btnResize)
        val btnHeadphone = floatingView.findViewById<ImageButton>(R.id.btnHeadphone)
        val btnExpand = floatingView.findViewById<ImageButton>(R.id.btnExpand)

        exoPlayer = ExoPlayer.Builder(this).build().also {
            playerView.player = it
        }

        // ড্র্যাগ করে পপ-আপ উইন্ডো সরানোর লজিক
        floatingView.setOnTouchListener(object : View.OnTouchListener {
            private var initialX = 0
            private var initialY = 0
            private var initialTouchX = 0f
            private var initialTouchY = 0f

            override fun onTouch(v: View?, event: MotionEvent): Boolean {
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        initialX = layoutParams.x
                        initialY = layoutParams.y
                        initialTouchX = event.rawX
                        initialTouchY = event.rawY
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        layoutParams.x = initialX + (event.rawX - initialTouchX).toInt()
                        layoutParams.y = initialY + (event.rawY - initialTouchY).toInt()
                        windowManager.updateViewLayout(floatingView, layoutParams)
                        return true
                    }
                }
                return false
            }
        })

        btnPlayPause.setOnClickListener {
            exoPlayer?.let { player ->
                if (player.isPlaying) {
                    player.pause()
                    btnPlayPause.setImageResource(R.drawable.ic_pop_play)
                } else {
                    player.play()
                    btnPlayPause.setImageResource(R.drawable.ic_pop_pause)
                }
            }
        }

        btnResize.setOnClickListener {
            if (isHeadphoneMode) return@setOnClickListener
            isExpandedSize = !isExpandedSize
            layoutParams.width = if (isExpandedSize) dpToPx(340) else dpToPx(260)
            layoutParams.height = if (isExpandedSize) dpToPx(192) else dpToPx(150)
            windowManager.updateViewLayout(floatingView, layoutParams)
        }

        btnHeadphone.setOnClickListener {
            isHeadphoneMode = !isHeadphoneMode
            if (isHeadphoneMode) {
                playerView.visibility = View.GONE
                audioOnlyContainer.visibility = View.VISIBLE
                layoutParams.width = dpToPx(230)
                layoutParams.height = dpToPx(82)
            } else {
                audioOnlyContainer.visibility = View.GONE
                playerView.visibility = View.VISIBLE
                layoutParams.width = if (isExpandedSize) dpToPx(340) else dpToPx(260)
                layoutParams.height = if (isExpandedSize) dpToPx(192) else dpToPx(150)
            }
            windowManager.updateViewLayout(floatingView, layoutParams)
        }

        btnExpand.setOnClickListener {
            val openAppIntent = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra("OPEN_URL", currentPageUrl)
            }
            startActivity(openAppIntent)
            stopSelf()
        }

        btnClose.setOnClickListener {
            stopSelf()
        }
    }

    private fun playStream(url: String) {
        exoPlayer?.apply {
            setMediaItem(MediaItem.fromUri(url))
            prepare()
            playWhenReady = true
        }
    }

    private fun dpToPx(dp: Int): Int {
        return (dp * resources.displayMetrics.density).toInt()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Floating Player Playback",
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("FloatingTube Active")
            .setContentText("Playing media in background / pop-up")
            .setSmallIcon(R.drawable.ic_pop_headphone)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        super.onDestroy()
        exoPlayer?.release()
        exoPlayer = null
        if (::floatingView.isInitialized) {
            windowManager.removeView(floatingView)
        }
    }
}
