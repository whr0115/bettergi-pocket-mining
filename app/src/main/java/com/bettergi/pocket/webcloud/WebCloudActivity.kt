package com.bettergi.pocket.webcloud

import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.bettergi.pocket.service.TriggerForegroundService

/**
 * 网页版云原神宿主界面：内置 WebView 以平板比例（3040×1904）渲染云·原神网页版，
 * 并提供路线控制条。无需 Shizuku / Root / 屏幕共享 / 无障碍即可驱动地图追踪。
 */
class WebCloudActivity : AppCompatActivity() {
    private lateinit var host: WebCloudHost
    private lateinit var webView: android.webkit.WebView
    private lateinit var statusText: TextView
    private lateinit var routeButton: Button
    private var routeRunning = false
    private var ready = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            )

        host = WebCloudHost(applicationContext)
        webView = android.webkit.WebView(this)
        webView.setBackgroundColor(Color.BLACK)

        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        val aspect = AspectFrameLayout(this)
        aspect.addView(webView, FrameLayout.LayoutParams(-1, -1))
        root.addView(aspect, FrameLayout.LayoutParams(-1, -1))

        // 控制条靠右上角，避免遮挡左上角小地图（小地图识别决定路线定位）
        var controlsExpanded = false
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(8, 4, 8, 4)
            setBackgroundColor(Color.argb(170, 18, 18, 24))
        }
        statusText = TextView(this).apply {
            text = "云·原神网页版加载中…"
            setTextColor(Color.WHITE)
            textSize = 10f
            maxWidth = 220
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        routeButton = Button(this).apply {
            text = "开始采矿"
            textSize = 11f
            isAllCaps = false
            setOnClickListener { toggleRoute() }
        }
        val routesButton = Button(this).apply {
            text = "选路线"
            textSize = 11f
            isAllCaps = false
            setOnClickListener {
                if (android.provider.Settings.canDrawOverlays(this@WebCloudActivity)) {
                    sendServiceAction(TriggerForegroundService.ACTION_WEB_CLOUD_OPEN_ROUTES)
                } else {
                    android.widget.Toast.makeText(this@WebCloudActivity, "选路线需先开启悬浮窗权限，或在主界面预先选好路线", android.widget.Toast.LENGTH_LONG).show()
                    startActivity(Intent(this@WebCloudActivity, com.bettergi.pocket.MainActivity::class.java))
                }
            }
        }
        val closeButton = Button(this).apply {
            text = "退出"
            textSize = 11f
            isAllCaps = false
            setOnClickListener { finish() }
        }
        val toggleButton = Button(this).apply {
            text = "展"
            textSize = 11f
            isAllCaps = false
            setOnClickListener {
                controlsExpanded = !controlsExpanded
                statusText.visibility = if (controlsExpanded) View.VISIBLE else View.GONE
                routeButton.visibility = if (controlsExpanded) View.VISIBLE else View.GONE
                routesButton.visibility = if (controlsExpanded) View.VISIBLE else View.GONE
                closeButton.visibility = if (controlsExpanded) View.VISIBLE else View.GONE
                text = if (controlsExpanded) "收" else "展"
            }
        }
        statusText.visibility = View.GONE
        routeButton.visibility = View.GONE
        routesButton.visibility = View.GONE
        closeButton.visibility = View.GONE
        bar.addView(statusText)
        bar.addView(routeButton, LinearLayout.LayoutParams(-2, -2).apply { marginStart = 4 })
        bar.addView(routesButton, LinearLayout.LayoutParams(-2, -2).apply { marginStart = 4 })
        bar.addView(closeButton, LinearLayout.LayoutParams(-2, -2).apply { marginStart = 4 })
        bar.addView(toggleButton)
        root.addView(bar, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END))

        setContentView(root)
        WebCloudRuntime.attach(host)
        WebCloudRuntime.onRouteChanged = { setRouteRunning(it) }
        WebCloudRuntime.onLog = { appendLog(it) }
        host.attach(webView)
        ready = true
        startService()
        refreshStatus()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = finish()
        })
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        host.refreshViewport()
    }

    override fun onResume() {
        super.onResume()
        if (ready && host.isReady()) host.refreshViewport()
    }

    override fun onDestroy() {
        ready = false
        sendServiceAction(TriggerForegroundService.ACTION_WEB_CLOUD_STOP)
        WebCloudRuntime.onRouteChanged = null
        WebCloudRuntime.onLog = null
        WebCloudRuntime.detach()
        host.detach()
        webView.destroy()
        super.onDestroy()
    }

    private fun startService() {
        val intent = Intent(this, TriggerForegroundService::class.java).apply {
            action = TriggerForegroundService.ACTION_START
        }
        ContextCompat.startForegroundService(this, intent)
    }

    private fun sendServiceAction(action: String) {
        val intent = Intent(this, TriggerForegroundService::class.java).apply { this.action = action }
        ContextCompat.startForegroundService(this, intent)
    }

    private fun toggleRoute() {
        sendServiceAction(TriggerForegroundService.ACTION_WEB_CLOUD_ROUTE)
        routeRunning = !routeRunning
        refreshStatus()
    }

    fun setRouteRunning(running: Boolean) {
        routeRunning = running
        runOnUiThread { refreshStatus() }
    }

    fun appendLog(message: String) {
        runOnUiThread {
            statusText.text = message.take(160)
        }
    }

    private fun refreshStatus() {
        routeButton.text = if (routeRunning) "停止采矿" else "开始采矿"
        statusText.text = WebCloudRuntime.diagnostics()
    }

    /** 按 3040:1904（平板 16:10）居中摆放 WebView，保证画面与 layout.json 标定同比例。 */
    private class AspectFrameLayout(context: Context) : FrameLayout(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val availW = MeasureSpec.getSize(widthMeasureSpec)
            val availH = MeasureSpec.getSize(heightMeasureSpec)
            val ratio = WebCloudProtocol.LOGICAL_WIDTH.toFloat() / WebCloudProtocol.LOGICAL_HEIGHT.toFloat()
            val width = minOf(availW, (availH * ratio).toInt()).coerceAtLeast(1)
            val height = (width / ratio).toInt().coerceAtLeast(1)
            setMeasuredDimension(width, height)
            getChildAt(0)?.measure(
                MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY),
            )
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            getChildAt(0)?.layout(0, 0, measuredWidth, measuredHeight)
        }
    }

    private companion object {
        const val TAG = "WebCloudActivity"
    }
}
