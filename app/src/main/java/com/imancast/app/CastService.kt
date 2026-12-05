
package com.imancast.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import android.view.WindowManager

class CastService : Service() {

    companion object {
        const val ACTION_STOP =
            "com.imancast.app.action.STOP"

        const val ACTION_STATUS =
            "com.imancast.app.action.STATUS"

        const val EXTRA_ACTIVE = "capture_active"
        const val EXTRA_MESSAGE = "capture_message"

        private const val CHANNEL_ID = "iman_cast_capture"
        private const val NOTIFICATION_ID = 1001
    }

    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var isCapturing = false
    private var isReleasing = false

    private val handler = Handler(Looper.getMainLooper())

    private val projectionCallback =
        object : MediaProjection.Callback() {
            override fun onStop() {
                releaseCapture()
                notifyStatus(false, "ضبط صفحه توسط اندروید متوقف شد")
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int
    ): Int {

        when (intent?.action) {
            ACTION_STOP -> {
                stopCapture()
            }

            MainActivity.ACTION_START_SENDER -> {
                if (isCapturing) {
                    updateNotification("ضبط صفحه فعال است")
                    notifyStatus(true, "ضبط صفحه فعال است")
                    return START_NOT_STICKY
                }

                startCapture(intent)
            }

            else -> stopSelf()
        }

        return START_NOT_STICKY
    }

    private fun startCapture(intent: Intent) {
        try {
            val resultCode = intent.getIntExtra(
                MainActivity.EXTRA_RESULT_CODE,
                0
            )

            val resultData =
                if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableExtra(
                        MainActivity.EXTRA_RESULT_DATA,
                        Intent::class.java
                    )
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(
                        MainActivity.EXTRA_RESULT_DATA
                    )
                }

            if (resultCode != android.app.Activity.RESULT_OK ||
                resultData == null
            ) {
                notifyStatus(false, "اطلاعات مجوز ضبط معتبر نیست")
                stopSelf()
                return
            }

            startForegroundSafely()

            val manager = getSystemService(
                Context.MEDIA_PROJECTION_SERVICE
            ) as MediaProjectionManager

            projection = manager.getMediaProjection(
                resultCode,
                resultData
            )

            val activeProjection = projection
                ?: throw IllegalStateException(
                    "MediaProjection ساخته نشد"
                )

            activeProjection.registerCallback(
                projectionCallback,
                handler
            )

            startScreenCapture(activeProjection)

            isCapturing = true
            updateNotification("ضبط صفحه فعال است")
            notifyStatus(true, "ضبط صفحه با موفقیت شروع شد")

        } catch (e: Exception) {
            releaseCapture()
            notifyStatus(
                false,
                "خطا در شروع ضبط: ${e.message ?: "خطای نامشخص"}"
            )
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun startForegroundSafely() {
        val notification = createNotification(
            "در حال آماده‌سازی ضبط صفحه"
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(
                NOTIFICATION_ID,
                notification
            )
        }
    }

    private fun startScreenCapture(
        activeProjection: MediaProjection
    ) {
        val metrics = getScreenMetrics()

        imageReader = ImageReader.newInstance(
            metrics.widthPixels,
            metrics.heightPixels,
            PixelFormat.RGBA_8888,
            3
        )

        imageReader?.setOnImageAvailableListener(
            { reader ->
                try {
                    reader.acquireLatestImage()?.close()
                } catch (_: Exception) {
                }
            },
            handler
        )

        virtualDisplay = activeProjection.createVirtualDisplay(
            "IMAN-Cast",
            metrics.widthPixels,
            metrics.heightPixels,
            metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader?.surface,
            null,
            handler
        )

        if (virtualDisplay == null) {
            throw IllegalStateException(
                "ساخت نمایشگر مجازی ناموفق بود"
            )
        }
    }

    private fun getScreenMetrics(): DisplayMetrics {
        val metrics = DisplayMetrics()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val wm = getSystemService(WindowManager::class.java)
            val bounds = wm.currentWindowMetrics.bounds

            metrics.widthPixels = bounds.width()
            metrics.heightPixels = bounds.height()
            metrics.densityDpi =
                resources.displayMetrics.densityDpi
        } else {
            @Suppress("DEPRECATION")
            val wm = getSystemService(
                Context.WINDOW_SERVICE
            ) as WindowManager

            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(metrics)
        }

        return metrics
    }

    private fun notifyStatus(
        active: Boolean,
        message: String
    ) {
        val intent = Intent(ACTION_STATUS).apply {
            setPackage(packageName)
            putExtra(EXTRA_ACTIVE, active)
            putExtra(EXTRA_MESSAGE, message)
        }

        sendBroadcast(intent)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "IMAN Cast",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "وضعیت ضبط صفحه"
            }

            getSystemService(
                NotificationManager::class.java
            ).createNotificationChannel(channel)
        }
    }

    private fun createNotification(
        message: String
    ): Notification {
        val openIntent = Intent(
            this,
            MainActivity::class.java
        )

        val openPendingIntent = PendingIntent.getActivity(
            this,
            10,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(
            this,
            CastService::class.java
        ).apply {
            action = ACTION_STOP
        }

        val stopPendingIntent = PendingIntent.getService(
            this,
            11,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE
        )

        val builder =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Notification.Builder(this, CHANNEL_ID)
            } else {
                @Suppress("DEPRECATION")
                Notification.Builder(this)
            }

        return builder
            .setContentTitle("IMAN Cast")
            .setContentText(message)
            .setSmallIcon(
                android.R.drawable.presence_video_online
            )
            .setContentIntent(openPendingIntent)
            .setOngoing(true)
            .addAction(
                android.R.drawable.ic_media_pause,
                "توقف ضبط",
                stopPendingIntent
            )
            .build()
    }

    private fun updateNotification(message: String) {
        getSystemService(
            NotificationManager::class.java
        ).notify(
            NOTIFICATION_ID,
            createNotification(message)
        )
    }

    private fun stopCapture() {
        releaseCapture()
        notifyStatus(false, "ضبط صفحه متوقف شد")
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun releaseCapture() {
        if (isReleasing) return
        isReleasing = true
        isCapturing = false

        virtualDisplay?.release()
        virtualDisplay = null

        imageReader?.setOnImageAvailableListener(null, null)
        imageReader?.close()
        imageReader = null

        projection?.let {
            try {
                it.unregisterCallback(projectionCallback)
                it.stop()
            } catch (_: Exception) {
            }
        }

        projection = null
        isReleasing = false
    }

    override fun onDestroy() {
        releaseCapture()
        super.onDestroy()
    }
}
