package com.imancast.app

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.Typeface
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.util.TypedValue
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.PeerConnectionFactory
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoTrack

class MainActivity : ComponentActivity() {

    private lateinit var statusText: TextView
    private lateinit var sendButton: Button
    private lateinit var stopButton: Button
    private lateinit var receiverButton: Button
    private lateinit var receiverStopButton: Button
    private lateinit var receiverIpInput: EditText
    private lateinit var videoRenderer: SurfaceViewRenderer
    private lateinit var projectionManager: MediaProjectionManager

    private var receiverRegistered = false
    private var receiverSession: WebRtcPeerSession? = null
    private var receiverFactory: PeerConnectionFactory? = null
    private var eglBase: EglBase? = null
    private var remoteVideoTrack: VideoTrack? = null
    private var rendererInitialized = false

    private val statusReceiver = object : BroadcastReceiver() {
        override fun onReceive(
            context: Context?,
            intent: Intent?
        ) {
            if (intent?.action != CastService.ACTION_STATUS) return

            val active = intent.getBooleanExtra(
                CastService.EXTRA_ACTIVE,
                false
            )

            val message = intent.getStringExtra(
                CastService.EXTRA_MESSAGE
            ) ?: "وضعیت نامشخص"

            updateUi(active, message)
        }
    }

    private val screenCaptureLauncher =
        registerForActivityResult(
            ActivityResultContracts.StartActivityForResult()
        ) { result ->

            if (
                result.resultCode == Activity.RESULT_OK &&
                result.data != null
            ) {
                val serviceIntent = Intent(
                    this,
                    CastService::class.java
                ).apply {
                    action = ACTION_START_SENDER
                    putExtra(EXTRA_RESULT_CODE, result.resultCode)
                    putExtra(EXTRA_RESULT_DATA, result.data)
                }

                try {
                    startForegroundService(serviceIntent)
                    statusText.text =
                        "در حال شروع موتور ارسال تصویر..."
                    sendButton.isEnabled = false
                } catch (error: Exception) {
                    updateUi(
                        false,
                        "خطا در شروع سرویس: ${error.message}"
                    )
                }
            } else {
                updateUi(
                    false,
                    "اجازه ضبط صفحه داده نشد."
                )
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        projectionManager =
            getSystemService(MEDIA_PROJECTION_SERVICE)
                    as MediaProjectionManager

        buildScreen()
    }

    override fun onStart() {
        super.onStart()

        val filter = IntentFilter(CastService.ACTION_STATUS)

        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(
                statusReceiver,
                filter,
                Context.RECEIVER_NOT_EXPORTED
            )
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(statusReceiver, filter)
        }

        receiverRegistered = true
    }

    override fun onStop() {
        if (receiverRegistered) {
            unregisterReceiver(statusReceiver)
            receiverRegistered = false
        }

        super.onStop()
    }

    private fun buildScreen() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(20), dp(20), dp(20), dp(20))
            setBackgroundColor(Color.rgb(13, 18, 30))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val title = TextView(this).apply {
            text = "IMAN Cast"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }

        val subtitle = TextView(this).apply {
            text = "اشتراک‌گذاری تصویر بین دو گوشی"
            setTextColor(Color.LTGRAY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            gravity = Gravity.CENTER
        }

        statusText = TextView(this).apply {
            text = "آماده شروع"
            setTextColor(Color.LTGRAY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            gravity = Gravity.CENTER
        }

        sendButton = makeButton("شروع ارسال تصویر")
        stopButton = makeButton("توقف ارسال")

        receiverIpInput = EditText(this).apply {
            hint = "IP گوشی فرستنده، مثال: 192.168.1.10"
            setHintTextColor(Color.GRAY)
            setTextColor(Color.WHITE)
            textSize = 15f
            inputType = InputType.TYPE_CLASS_TEXT
            singleLine = true
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setBackgroundColor(Color.rgb(35, 43, 58))
        }

        receiverButton = makeButton("اتصال و دریافت تصویر")
        receiverStopButton = makeButton("قطع دریافت تصویر")

        videoRenderer = SurfaceViewRenderer(this).apply {
            setBackgroundColor(Color.BLACK)
            setEnableHardwareScaler(true)
            setMirror(false)
        }

        sendButton.setOnClickListener {
            statusText.text =
                "منتظر تأیید اجازه ضبط صفحه..."

            screenCaptureLauncher.launch(
                projectionManager.createScreenCaptureIntent()
            )
        }

        stopButton.setOnClickListener {
            val stopIntent = Intent(
                this,
                CastService::class.java
            ).apply {
                action = CastService.ACTION_STOP
            }

            try {
                startService(stopIntent)
                statusText.text = "درخواست توقف ارسال شد..."
                stopButton.isEnabled = false
            } catch (error: Exception) {
                statusText.text =
                    "خطا در توقف سرویس: ${error.message}"
            }
        }

        receiverButton.setOnClickListener {
            startReceiver()
        }

        receiverStopButton.setOnClickListener {
            stopReceiver()
        }

        root.addView(title, marginParams(bottom = 5))
        root.addView(subtitle, marginParams(bottom = 16))
        root.addView(sendButton, marginParams(bottom = 8))
        root.addView(stopButton, marginParams(bottom = 12))
        root.addView(receiverIpInput, marginParams(bottom = 8))
        root.addView(receiverButton, marginParams(bottom = 8))
        root.addView(
            receiverStopButton,
            marginParams(bottom = 10)
        )
        root.addView(
            statusText,
            marginParams(bottom = 10)
        )

        root.addView(
            videoRenderer,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )

        setContentView(root)

        stopButton.isEnabled = false
        receiverStopButton.isEnabled = false

        updateUi(
            false,
            "برای ارسال یا دریافت تصویر آماده‌ای."
        )
    }

    private fun startReceiver() {
        val host = receiverIpInput.text.toString().trim()

        if (host.isBlank()) {
            statusText.text =
                "ابتدا IP گوشی فرستنده را وارد کن."
            return
        }

        if (receiverSession != null) {
            statusText.text =
                "یک نشست دریافت از قبل فعال است."
            return
        }

        try {
            WebRtcScreenCapture.initializeWebRtc(this)

            val egl = EglBase.create()
            eglBase = egl

            videoRenderer.init(
                egl.eglBaseContext,
                null
            )
            rendererInitialized = true

            val encoderFactory = DefaultVideoEncoderFactory(
                egl.eglBaseContext,
                true,
                true
            )

            val decoderFactory = DefaultVideoDecoderFactory(
                egl.eglBaseContext
            )

            val factory = PeerConnectionFactory.builder()
                .setVideoEncoderFactory(encoderFactory)
                .setVideoDecoderFactory(decoderFactory)
                .createPeerConnectionFactory()

            receiverFactory = factory

            val session = WebRtcPeerSession(
                factory = factory,
                onStatus = { message ->
                    runOnUiThread {
                        statusText.text = message
                    }
                },
                onRemoteVideo = { track ->
                    runOnUiThread {
                        remoteVideoTrack?.removeSink(videoRenderer)
                        remoteVideoTrack = track
                        track.addSink(videoRenderer)
                        statusText.text =
                            "مسیر تصویر دریافت شد؛ در حال نمایش ویدئو..."
                    }
                }
            )

            receiverSession = session

            receiverButton.isEnabled = false
            receiverStopButton.isEnabled = true

            statusText.text =
                "در حال اتصال به $host:8988 ..."

            session.connectAsReceiver(host)

        } catch (error: Exception) {
            stopReceiver()

            statusText.text =
                "خطا در راه‌اندازی گیرنده: ${error.message}"
        }
    }

    private fun stopReceiver() {
        try {
            remoteVideoTrack?.removeSink(videoRenderer)
        } catch (_: Exception) {
        }

        remoteVideoTrack = null

        try {
            receiverSession?.stop()
        } catch (_: Exception) {
        }

        receiverSession = null

        try {
            if (rendererInitialized) {
                videoRenderer.release()
            }
        } catch (_: Exception) {
        }

        rendererInitialized = false

        try {
            receiverFactory?.dispose()
        } catch (_: Exception) {
        }

        receiverFactory = null

        try {
            eglBase?.release()
        } catch (_: Exception) {
        }

        eglBase = null

        if (::receiverButton.isInitialized) {
            receiverButton.isEnabled = true
        }

        if (::receiverStopButton.isInitialized) {
            receiverStopButton.isEnabled = false
        }

        if (::statusText.isInitialized) {
            statusText.text = "دریافت تصویر متوقف شد."
        }
    }

    private fun updateUi(
        active: Boolean,
        message: String
    ) {
        statusText.text = message

        statusText.setTextColor(
            if (active) {
                Color.rgb(120, 210, 170)
            } else {
                Color.rgb(255, 190, 120)
            }
        )

        sendButton.isEnabled = !active
        stopButton.isEnabled = active
    }

    private fun makeButton(label: String): Button {
        return Button(this).apply {
            text = label
            textSize = 15f
            isAllCaps = false
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.rgb(35, 105, 190))
            minHeight = dp(52)
        }
    }

    private fun marginParams(
        bottom: Int = 0
    ): LinearLayout.LayoutParams {
        return LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            bottomMargin = dp(bottom)
        }
    }

    private fun dp(value: Int): Int {
        return (
            value * resources.displayMetrics.density
        ).toInt()
    }

    override fun onDestroy() {
        stopReceiver()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START_SENDER =
            "com.imancast.app.action.START_SENDER"

        const val ACTION_START_RECEIVER =
            "com.imancast.app.action.START_RECEIVER"

        const val EXTRA_RESULT_CODE =
            "projection_result_code"

        const val EXTRA_RESULT_DATA =
            "projection_result_data"
    }
}
