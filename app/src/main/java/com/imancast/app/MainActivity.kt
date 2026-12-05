
package com.imancast.app

import android.app.Activity
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.Typeface
import android.media.projection.MediaProjectionManager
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
    private lateinit var preferences: SharedPreferences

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

                    preferences.edit()
                        .putBoolean(KEY_CAPTURE_ACTIVE, true)
                        .apply()

                    showCaptureActive()

                } catch (e: Exception) {
                    preferences.edit()
                        .putBoolean(KEY_CAPTURE_ACTIVE, false)
                        .apply()

                    showCaptureStopped(
                        "شروع سرویس ناموفق بود: ${e.message}"
                    )
                }

            } else {
                showCaptureStopped("اجازه ضبط صفحه داده نشد.")
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        preferences = getSharedPreferences(
            PREFS_NAME,
            MODE_PRIVATE
        )

        projectionManager =
            getSystemService(MEDIA_PROJECTION_SERVICE)
                    as MediaProjectionManager

        buildScreen()
        refreshScreen()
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
            text = "وضعیت در حال بررسی است..."
            setTextColor(Color.rgb(120, 210, 170))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            gravity = Gravity.CENTER
        }

        sendButton = makeButton("شروع ارسال تصویر")
        stopButton = makeButton("توقف ضبط صفحه")

        sendButton.setOnClickListener {
            val active = preferences.getBoolean(
                KEY_CAPTURE_ACTIVE,
                false
            )

            if (active) {
                statusText.text = "ضبط قبلاً فعال شده است."
                return@setOnClickListener
            }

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
            } catch (_: Exception) {
                // The service may already be stopped.
            }

            preferences.edit()
                .putBoolean(KEY_CAPTURE_ACTIVE, false)
                .apply()

            showCaptureStopped("ضبط صفحه متوقف شد.")
        }

        root.addView(title, marginParams(bottom = 8))
        root.addView(subtitle, marginParams(bottom = 36))
        root.addView(sendButton, marginParams(bottom = 14))
        root.addView(stopButton, marginParams(bottom = 28))
        root.addView(statusText, marginParams())

        setContentView(root)
    }

    private fun refreshScreen() {
        val active = preferences.getBoolean(
            KEY_CAPTURE_ACTIVE,
            false
        )

        if (active) {
            showCaptureActive()
        } else {
            showCaptureStopped(
                "برای شروع، ارسال تصویر را انتخاب کن."
            )
        }
    }

    private fun showCaptureActive() {
        statusText.text =
            "درخواست شروع ضبط ثبت شد. وضعیت سرویس را بررسی کن."

        statusText.setTextColor(
            Color.rgb(120, 210, 170)
        )

        sendButton.isEnabled = false
        stopButton.isEnabled = true
    }

    private fun showCaptureStopped(message: String) {
        statusText.text = message

        statusText.setTextColor(
            Color.rgb(255, 190, 120)
        )

        sendButton.isEnabled = true
        stopButton.isEnabled = false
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

        private const val PREFS_NAME = "iman_cast_preferences"
        private const val KEY_CAPTURE_ACTIVE = "capture_active"
    }
}
