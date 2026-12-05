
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
import android.view.Gravity
import android.view.ViewGroup
import android.util.TypedValue
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts

class MainActivity : ComponentActivity() {

    private lateinit var statusText: TextView
    private lateinit var sendButton: Button
    private lateinit var stopButton: Button
    private lateinit var projectionManager: MediaProjectionManager

    private var receiverRegistered = false

    private val statusReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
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

            if (result.resultCode == Activity.RESULT_OK &&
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
                    statusText.text = "در حال شروع سرویس ضبط صفحه..."
                    sendButton.isEnabled = false
                } catch (e: Exception) {
                    updateUi(
                        false,
                        "خطا در شروع سرویس: ${e.message}"
                    )
                }
            } else {
                updateUi(false, "اجازه ضبط صفحه داده نشد.")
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
            setPadding(dp(24), dp(32), dp(24), dp(32))
            setBackgroundColor(Color.rgb(13, 18, 30))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val title = TextView(this).apply {
            text = "IMAN Cast"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 30f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }

        val subtitle = TextView(this).apply {
            text = "اشتراک‌گذاری تصویر و صدای گوشی"
            setTextColor(Color.LTGRAY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            gravity = Gravity.CENTER
        }

        statusText = TextView(this).apply {
            text = "آماده شروع"
            setTextColor(Color.LTGRAY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            gravity = Gravity.CENTER
        }

        sendButton = makeButton("شروع ارسال تصویر")
        stopButton = makeButton("توقف ضبط صفحه")

        sendButton.setOnClickListener {
            statusText.text = "منتظر تأیید اجازه ضبط صفحه..."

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
            } catch (e: Exception) {
                statusText.text =
                    "خطا در توقف سرویس: ${e.message}"
            }
        }

        root.addView(title, marginParams(bottom = 8))
        root.addView(subtitle, marginParams(bottom = 36))
        root.addView(sendButton, marginParams(bottom = 14))
        root.addView(stopButton, marginParams(bottom = 28))
        root.addView(statusText, marginParams())

        setContentView(root)

        updateUi(false, "برای شروع، ارسال تصویر را انتخاب کن.")
    }

    private fun updateUi(
        active: Boolean,
        message: String
    ) {
        statusText.text = message

        if (active) {
            statusText.setTextColor(
                Color.rgb(120, 210, 170)
            )
        } else {
            statusText.setTextColor(
                Color.rgb(255, 190, 120)
            )
        }

        sendButton.isEnabled = !active
        stopButton.isEnabled = active
    }

    private fun makeButton(label: String): Button {
        return Button(this).apply {
            text = label
            textSize = 16f
            isAllCaps = false
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.rgb(35, 105, 190))
            minHeight = dp(58)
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
