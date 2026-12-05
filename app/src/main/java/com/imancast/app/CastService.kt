
package com.imancast.app

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import org.webrtc.VideoTrack
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.Collections

class CastService : Service() {

    companion object {
        const val ACTION_STOP = "com.imancast.app.action.STOP"
        const val ACTION_STATUS = "com.imancast.app.action.STATUS"

        const val EXTRA_ACTIVE = "capture_active"
        const val EXTRA_MESSAGE = "capture_message"

        private const val CHANNEL_ID = "iman_cast_capture"
        private const val NOTIFICATION_ID = 1001
    }

    private var screenCapture: WebRtcScreenCapture? = null
    private var screenTrack: VideoTrack? = null
    private var peerSession: WebRtcPeerSession? = null
    private var isCapturing = false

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
            ACTION_STOP -> stopCapture()

            MainActivity.ACTION_START_SENDER -> {
                if (!isCapturing) {
                    startCapture(intent)
                } else {
                    notifyStatus(true, "ارسال تصویر فعال است")
                }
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

            val permissionData =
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

            if (
                resultCode != Activity.RESULT_OK ||
                permissionData == null
            ) {
                throw IllegalStateException(
                    "مجوز ضبط صفحه معتبر نیست"
                )
            }

            startForegroundSafely()

            notifyStatus(
                false,
                "در حال راه‌اندازی ضبط صفحه..."
            )

            val capture = WebRtcScreenCapture(
                applicationContext
            ) {
                stopCapture()
                notifyStatus(
                    false,
                    "ضبط صفحه توسط اندروید متوقف شد"
                )
            }

            screenCapture = capture

            capture.start(permissionData) { track ->
                screenTrack = track
            }

            val factory = capture.getPeerConnectionFactory()

            val track = screenTrack
                ?: throw IllegalStateException(
                    "مسیر تصویر WebRTC آماده نیست"
                )

            val session = WebRtcPeerSession(
                factory = factory,
                onStatus = { message ->
                    if (message.startsWith("سرور واقعاً آماده است")) {
                        val addresses = getLocalIpv4Addresses()

                        val addressText =
                            if (addresses.isNotEmpty()) {
                                addresses.joinToString(" ، ")
                            } else {
                                "IP پیدا نشد؛ Wi-Fi یا هات‌اسپات را بررسی کن"
                            }

                        val readyMessage =
                            "سرور آماده اتصال است. IP: $addressText | Port: 8988"

                        notifyStatus(true, readyMessage)
                        updateNotification(readyMessage)
                    } else {
                        notifyStatus(isCapturing, message)
                        updateNotification(message)
                    }
                },
                onRemoteVideo = {
                    // این گوشی در نقش فرستنده است.
                }
            )

            peerSession = session

            // وضعیت فعال پیش از شروع عملیات شبکه ثبت می‌شود.
            isCapturing = true

            notifyStatus(
                true,
                "در حال باز کردن سرور ارتباط محلی..."
            )

            updateNotification(
                "در حال آماده‌سازی اتصال محلی"
            )

            session.startSender(track)

        } catch (error: Exception) {
            stopCapture()

            notifyStatus(
                false,
                "خطا در شروع ارسال: ${error.message}"
            )

            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun getLocalIpv4Addresses(): List<String> {
        val addresses = mutableListOf<String>()

        try {
            val interfaces = Collections.list(
                NetworkInterface.getNetworkInterfaces()
            )

            for (networkInterface in interfaces) {
                if (
                    !networkInterface.isUp ||
                    networkInterface.isLoopback
                ) {
                    continue
                }

                val interfaceAddresses = Collections.list(
                    networkInterface.inetAddresses
                )

                for (address in interfaceAddresses) {
                    if (
                        address is Inet4Address &&
                        !address.isLoopbackAddress &&
                        !address.isLinkLocalAddress
                    ) {
                        addresses.add(
                            address.hostAddress ?: continue
                        )
                    }
                }
            }
        } catch (_: Exception) {
        }

        return addresses.distinct()
    }

    private fun startForegroundSafely() {
        val notification = createNotification(
            "در حال آماده‌سازی موتور تصویر"
        )

        if (Build.VERSION.SDK_INT >= 29) {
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

    private fun stopCapture() {
        if (
            !isCapturing &&
            screenCapture == null &&
            peerSession == null
        ) {
            return
        }

        isCapturing = false

        try {
            peerSession?.stop()
        } catch (_: Exception) {
        }

        peerSession = null
        screenTrack = null

        try {
            screenCapture?.stop()
        } catch (_: Exception) {
        }

        screenCapture = null

        notifyStatus(
            false,
            "ارسال تصویر و ارتباط شبکه متوقف شد"
        )

        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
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
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "IMAN Cast",
                NotificationManager.IMPORTANCE_LOW
            )

            channel.description =
                "وضعیت اشتراک‌گذاری تصویر"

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
            if (Build.VERSION.SDK_INT >= 26) {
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
                "توقف",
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

    override fun onDestroy() {
        try {
            peerSession?.stop()
        } catch (_: Exception) {
        }

        peerSession = null
        screenTrack = null

        try {
            screenCapture?.stop()
        } catch (_: Exception) {
        }

        screenCapture = null
        isCapturing = false

        super.onDestroy()
    }
}
