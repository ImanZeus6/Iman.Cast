
package com.imancast.app

import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjection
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
import java.util.concurrent.atomic.AtomicBoolean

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

    private val started = AtomicBoolean(false)
    private val stopped = AtomicBoolean(false)

    companion object {
        private const val VIDEO_TRACK_ID = "IMAN_SCREEN_TRACK"
        private const val CAPTURE_FPS = 60
        private const val MAX_CAPTURE_DIMENSION = 1920

        @Volatile
        private var initialized = false

        @JvmStatic
        fun initializeWebRtc(context: Context) {
            if (initialized) return

            synchronized(WebRtcScreenCapture::class.java) {
                if (initialized) return

                val options =
                    PeerConnectionFactory.InitializationOptions
                        .builder(context.applicationContext)
                        .createInitializationOptions()

                PeerConnectionFactory.initialize(options)
                initialized = true
            }
        }
    }

    @Synchronized
    fun start(
        permissionData: Intent,
        onReady: (VideoTrack) -> Unit
    ) {
        check(!started.get()) {
            "Screen capture is already running"
        }

        stopped.set(false)

        try {
            initializeWebRtc(appContext)

            val egl = EglBase.create()
            eglBase = egl

            val eglContext = egl.eglBaseContext

            val encoderFactory = DefaultVideoEncoderFactory(
                eglContext,
                true,
                true
            )

            val decoderFactory = DefaultVideoDecoderFactory(
                eglContext
            )

            val peerFactory = PeerConnectionFactory.builder()
                .setVideoEncoderFactory(encoderFactory)
                .setVideoDecoderFactory(decoderFactory)
                .createPeerConnectionFactory()

            factory = peerFactory

            val source = peerFactory.createVideoSource(true)
            videoSource = source

            val textureHelper = SurfaceTextureHelper.create(
                "IMAN-Cast-Capture",
                eglContext
            ) ?: throw IllegalStateException(
                "Could not create SurfaceTextureHelper"
            )

            surfaceTextureHelper = textureHelper

            val screenCapturer = ScreenCapturerAndroid(
                permissionData,
                object : MediaProjection.Callback() {
                    override fun onStop() {
                        started.set(false)

                        if (!stopped.get()) {
                            onProjectionStopped()
                        }
                    }
                }
            )

            capturer = screenCapturer

            screenCapturer.initialize(
                textureHelper,
                appContext,
                source.capturerObserver
            )

            val metrics = getScreenMetrics()

            val dimensions = calculateCaptureSize(
                metrics.widthPixels,
                metrics.heightPixels
            )

            val track = peerFactory.createVideoTrack(
                VIDEO_TRACK_ID,
                source
            )

            videoTrack = track
            track.setEnabled(true)

            screenCapturer.startCapture(
                dimensions.first,
                dimensions.second,
                CAPTURE_FPS
            )

            started.set(true)
            onReady(track)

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
        return factory ?: throw IllegalStateException(
            "WebRTC factory is not initialized"
        )
    }

    @Synchronized
    fun getVideoTrack(): VideoTrack {
        return videoTrack ?: throw IllegalStateException(
            "Screen video track is not available"
        )
    }

    private fun getScreenMetrics(): DisplayMetrics {
        val metrics = DisplayMetrics()

        if (android.os.Build.VERSION.SDK_INT >= 30) {
            val manager = appContext.getSystemService(
                WindowManager::class.java
            )

            val bounds = manager.currentWindowMetrics.bounds
            metrics.widthPixels = bounds.width()
            metrics.heightPixels = bounds.height()

        } else {
            @Suppress("DEPRECATION")
            val manager = appContext.getSystemService(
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
        require(originalWidth > 0 && originalHeight > 0) {
            "Invalid screen dimensions"
        }

        val scale = minOf(
            1.0,
            MAX_CAPTURE_DIMENSION.toDouble() /
                maxOf(originalWidth, originalHeight)
        )

        val width = (originalWidth * scale)
            .toInt()
            .coerceAtLeast(2)

        val height = (originalHeight * scale)
            .toInt()
            .coerceAtLeast(2)

        return Pair(
            width - width % 2,
            height - height % 2
        )
    }

    @Synchronized
    fun stop() {
        if (!stopped.compareAndSet(false, true)) {
            return
        }

        started.set(false)

        try {
            capturer?.stopCapture()
        } catch (_: Exception) {
        }

        try {
            videoTrack?.setEnabled(false)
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
