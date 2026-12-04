
package com.imancast.app

import android.app.Activity
import android.content.Intent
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
    private lateinit var projectionManager: MediaProjectionManager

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

                startForegroundService(serviceIntent)
                statusText.text = "در حال آماده‌سازی ارسال تصویر..."
            } else {
                statusText.text = "اجازه ضبط صفحه داده نشد."
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        projectionManager =
            getSystemService(MEDIA_PROJECTION_SERVICE)
                    as MediaProjectionManager

        buildScreen()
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
            text = "برای شروع، یکی از حالت‌ها را انتخاب کن."
            setTextColor(Color.rgb(120, 210, 170))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            gravity = Gravity.CENTER
        }

        val sendButton = makeButton("ارسال تصویر این گوشی")

        sendButton.setOnClickListener {
            statusText.text = "در انتظار اجازه ضبط صفحه..."

            screenCaptureLauncher.launch(
                projectionManager.createScreenCaptureIntent()
            )
        }

        val receiveButton =
            makeButton("دریافت تصویر از گوشی دیگر")

        receiveButton.setOnClickListener {
            val serviceIntent = Intent(
                this,
                CastService::class.java
            ).apply {
                action = ACTION_START_RECEIVER
            }

            startForegroundService(serviceIntent)
            statusText.text = "حالت دریافت در حال آماده‌سازی است..."
        }

        root.addView(title, marginParams(bottom = 8))
        root.addView(subtitle, marginParams(bottom = 36))
        root.addView(sendButton, marginParams(bottom = 16))
        root.addView(receiveButton, marginParams(bottom = 28))
        root.addView(statusText, marginParams())

        setContentView(root)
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
