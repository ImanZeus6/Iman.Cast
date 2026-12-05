
package com.imancast.app

import android.content.Context
import android.content.Intent
import android.util.DisplayMetrics
import android.view.WindowManager
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.PeerConnectionFactory
import org.webrtc.ScreenCapturerAndroid
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoSource
import org.webrtc.VideoTrack

class WebRtcScreenCapture(
    context: Context,
    private val onProjectionStopped: () -> Unit
) {

    private val appContext = context.applicationContext

    private var eglBase: EglBase? = null
    private var factory: PeerConnectionFactory? = null
    private var capturer: ScreenCapturerAndroid? = null
    private var surfaceTextureHelper: SurfaceTextureHelper? = null
    private var videoSource: VideoSource? = null
    private var videoTrack: VideoTrack? = null

    private var started = false

    companion object {
        private const val VIDEO_TRACK_ID = "IMAN_SCREEN_TRACK"

        @Volatile
        private var initialized = false

        private fun initializeWebRtc(context: Context) {
            if (initialized) return

            synchronized(this) {
                if (initialized) return

                PeerConnectionFactory.initialize(
                    PeerConnectionFactory.InitializationOptions
                        .builder(context.applicationContext)
                        .createInitializationOptions()
                )

                initialized = true
            }
        }
    }

    @Synchronized
    fun start(
        permissionData: Intent,
        onReady: (VideoTrack) -> Unit
    ) {
        check(!started) {
            "Screen capture is already running"
        }

        try {
            initializeWebRtc(appContext)

            eglBase = EglBase.create()

            val eglContext = eglBase!!.eglBaseContext

            val encoderFactory = DefaultVideoEncoderFactory(
                eglContext,
                true,
                true
            )

            val decoderFactory = DefaultVideoDecoderFactory(
                eglContext
            )

            factory = PeerConnectionFactory.builder()
                .setVideoEncoderFactory(encoderFactory)
                .setVideoDecoderFactory(decoderFactory)
                .createPeerConnectionFactory()

            capturer = ScreenCapturerAndroid(
                permissionData,
                object : android.media.projection.MediaProjection.Callback() {
                    override fun onStop() {
                        started = false
                        onProjectionStopped()
                    }
                }
            )

            videoSource = factory!!.createVideoSource(true)

            surfaceTextureHelper =
                SurfaceTextureHelper.create(
                    "IMAN-Cast-Capture",
                    eglContext
                )

            capturer!!.initialize(
                surfaceTextureHelper,
                appContext,
                videoSource!!.capturerObserver
            )

            val metrics = getScreenMetrics()

            val dimensions = calculateCaptureSize(
                metrics.widthPixels,
                metrics.heightPixels
            )

            capturer!!.startCapture(
                dimensions.first,
                dimensions.second,
                30
            )

            videoTrack = factory!!.createVideoTrack(
                VIDEO_TRACK_ID,
                videoSource
            )

            videoTrack!!.setEnabled(true)

            started = true

            onReady(videoTrack!!)

        } catch (error: Exception) {
            stop()

            throw IllegalStateException(
                "IMAN Cast screen capture failed: ${error.message}",
                error
            )
        }
    }

    @Synchronized
    fun getPeerConnectionFactory(): PeerConnectionFactory {
        return factory
            ?: throw IllegalStateException(
                "WebRTC factory is not initialized"
            )
    }

    @Synchronized
    fun getVideoTrack(): VideoTrack {
        return videoTrack
            ?: throw IllegalStateException(
                "Screen video track is not available"
            )
    }

    private fun getScreenMetrics(): DisplayMetrics {
        val metrics = DisplayMetrics()

        if (android.os.Build.VERSION.SDK_INT >= 30) {
            val manager =
                appContext.getSystemService(
                    WindowManager::class.java
                )

            val bounds = manager.currentWindowMetrics.bounds

            metrics.widthPixels = bounds.width()
            metrics.heightPixels = bounds.height()
        } else {
            @Suppress("DEPRECATION")
            val manager =
                appContext.getSystemService(
                    Context.WINDOW_SERVICE
                ) as WindowManager

            @Suppress("DEPRECATION")
            manager.defaultDisplay.getRealMetrics(metrics)
        }

        return metrics
    }

    private fun calculateCaptureSize(
        originalWidth: Int,
        originalHeight: Int
    ): Pair<Int, Int> {

        val maxDimension = 1920

        val scale = minOf(
            1.0,
            maxDimension.toDouble() /
                maxOf(originalWidth, originalHeight)
        )

        val width = (originalWidth * scale).toInt()
            .coerceAtLeast(2)

        val height = (originalHeight * scale).toInt()
            .coerceAtLeast(2)

        return Pair(
            width - width % 2,
            height - height % 2
        )
    }

    @Synchronized
    fun stop() {
        try {
            if (started) {
                capturer?.stopCapture()
            }
        } catch (_: Exception) {
        }

        started = false

        try {
            videoTrack?.dispose()
        } catch (_: Exception) {
        }
        videoTrack = null

        try {
            capturer?.dispose()
        } catch (_: Exception) {
        }
        capturer = null

        try {
            videoSource?.dispose()
        } catch (_: Exception) {
        }
        videoSource = null

        try {
            surfaceTextureHelper?.dispose()
        } catch (_: Exception) {
        }
        surfaceTextureHelper = null

        try {
            factory?.dispose()
        } catch (_: Exception) {
        }
        factory = null

        try {
            eglBase?.release()
        } catch (_: Exception) {
        }
        eglBase = null
    }
}
