package com.bettergi.pocket.webcloud

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import androidx.webkit.WebMessageCompat
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.bettergi.pocket.capture.CapturedBgrFrame
import com.bettergi.pocket.recognition.opencv.MatOps
import org.json.JSONObject
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToInt

/**
 * 云·原神网页版的 WebView 宿主：负责固定平板排版、抓帧桥接与触控注入。
 *
 * 生命周期由 [WebCloudActivity] 驱动；抓帧与触控由路径执行线程调用，所有 WebView 操作切回主线程。
 */
class WebCloudHost(private val context: Context) {
    @Volatile
    private var webView: WebView? = null
    @Volatile
    private var attached = false
    @Volatile
    private var lastError: String? = null
    @Volatile
    private var probeSummary: String = "等待探测"

    private val main = Handler(Looper.getMainLooper())
    private val frameLock = Any()
    private val reqId = AtomicInteger(0)
    private val sequence = AtomicLong(0)
    private var pendingMeta: JSONObject? = null
    private var waitingRequest = -1
    private var pendingFrame: FrameDelivery? = null

    private data class FrameDelivery(
        val reqId: Int,
        val width: Int,
        val height: Int,
        val rgba: ByteArray,
        val sequence: Long,
    )

    private class Finger(var x: Float, var y: Float, val pointerId: Int)

    private val fingers = LinkedHashMap<String, Finger>()
    private var nextPointerId = 1
    private var downTime = 0L

    fun isReady(): Boolean = attached && webView != null

    fun diagnostics(): String {
        val wv = webView
        return buildString {
            append(probeSummary)
            append(" view=${wv?.width}x${wv?.height}")
            append(" fingers=${fingers.size}")
            lastError?.let { append(" 错误=$it") }
        }
    }

    fun refreshViewport() {
        val view = webView ?: return
        view.post { injectViewport(view) }
    }

    @SuppressLint("SetJavaScriptEnabled")
    fun attach(view: WebView) {
        detach()
        webView = view
        attached = true
        lastError = null
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            mediaPlaybackRequiresUserGesture = false
            javaScriptCanOpenWindowsAutomatically = false
            userAgentString = WebCloudProtocol.TABLET_UA
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        }
        view.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                view?.post { injectViewport(view) }
            }
        }
        try {
            WebViewCompat.addWebMessageListener(
                view,
                WebCloudProtocol.FRAME_CHANNEL_NAME,
                setOf(WebCloudProtocol.OFFICIAL_ORIGIN),
            ) { _, message, _, isMainFrame, _ ->
                if (!isMainFrame) return@addWebMessageListener
                handleMessage(message)
            }
        } catch (e: Exception) {
            lastError = "帧通道注册失败：${e.message}"
            Log.e(TAG, "register frame channel failed", e)
        }
        val script = readBridgeScript()
        if (script != null && WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            try {
                WebViewCompat.addDocumentStartJavaScript(view, script, setOf(WebCloudProtocol.OFFICIAL_ORIGIN))
            } catch (e: Exception) {
                Log.w(TAG, "addDocumentStartJavaScript failed", e)
            }
        }
        view.loadUrl(WebCloudProtocol.OFFICIAL_URL)
        view.post { injectViewport(view) }
    }

    fun detach() {
        releaseAll()
        synchronized(frameLock) {
            pendingMeta = null
            pendingFrame = null
            waitingRequest = -1
        }
        attached = false
        webView = null
    }

    private fun readBridgeScript(): String? = runCatching {
        context.assets.open("webcloud/bridge.js").bufferedReader().use { it.readText() }
    }.onFailure { Log.w(TAG, "read bridge.js failed", it) }.getOrNull()

    private fun injectViewport(view: WebView) {
        val content = WebCloudProtocol.viewportContent(view.width, view.resources.displayMetrics.density)
        val script = "(()=>{var m=document.querySelector('meta[name=viewport]');" +
            "if(!m){m=document.createElement('meta');m.name='viewport';" +
            "(document.head||document.documentElement).appendChild(m);}m.content='$content';" +
            "if(window.__pocketCloud&&window.__pocketCloud.probe)window.__pocketCloud.probe();})()"
        view.evaluateJavascript(script, null)
    }

    private fun handleMessage(message: WebMessageCompat) {
        when (message.type) {
            WebMessageCompat.TYPE_STRING -> {
                val raw = message.data ?: return
                runCatching { JSONObject(raw) }.onSuccess { json ->
                    when (json.optString("type")) {
                        "probe" -> {
                            probeSummary = "Chrome=${json.optInt("chromeMajor")} " +
                                "视频=${json.optInt("sourceWidth")}x${json.optInt("sourceHeight")} " +
                                "H264=${json.optBoolean("h264")} 就绪=${json.optBoolean("sourceReady")}"
                            Log.i(TAG, "cloud probe: $json")
                        }
                        "frame" -> {
                            synchronized(frameLock) {
                                if (json.optBoolean("ok")) {
                                    pendingMeta = json
                                } else {
                                    lastError = "抓帧失败：${json.optString("reason")}"
                                    pendingMeta = null
                                    waitingRequest = -1
                                    pendingFrame = null
                                }
                            }
                        }
                    }
                }.onFailure { Log.w(TAG, "invalid frame meta: $raw") }
            }
            WebMessageCompat.TYPE_ARRAY_BUFFER -> {
                val bytes = message.data as? ByteArray ?: return
                synchronized(frameLock) {
                    val meta = pendingMeta ?: return@synchronized
                    pendingMeta = null
                    val id = meta.optInt("reqId", -1)
                    val width = meta.optInt("width", 0)
                    val height = meta.optInt("height", 0)
                    if (width <= 0 || height <= 0 || bytes.size < width * height * 4) {
                        lastError = "帧数据不完整：${bytes.size} < ${width * height * 4}"
                        return@synchronized
                    }
                    val frame = FrameDelivery(id, width, height, bytes, sequence.incrementAndGet())
                    if (waitingRequest == id) {
                        pendingFrame = frame
                        waitingRequest = -1
                    } else {
                        // 主线程乱序/过期帧：保留最近一帧，供 acquireNewer 取用
                        pendingFrame = frame
                    }
                    (frameLock as Object).notifyAll()
                }
            }
        }
    }

    /** 请求一帧；由后台线程调用，同步等待 JS 回传。 */
    fun capture(timeoutMs: Long = 2000L): CapturedBgrFrame? {
        val view = webView ?: return null
        if (!attached) return null
        val id = reqId.incrementAndGet()
        synchronized(frameLock) {
            pendingMeta = null
            waitingRequest = id
            pendingFrame = null
        }
        main.post {
            val current = webView
            if (current == null) {
                synchronized(frameLock) {
                    if (waitingRequest == id) waitingRequest = -1
                }
                return@post
            }
            current.evaluateJavascript(
                "window.__pocketCloud&&window.__pocketCloud.captureFrame($id,${WebCloudProtocol.CAPTURE_WIDTH},${WebCloudProtocol.CAPTURE_HEIGHT})",
                null,
            )
        }
        val deadline = SystemClock.elapsedRealtime() + timeoutMs.coerceIn(200L, 5000L)
        val delivery = synchronized(frameLock) {
            var result: FrameDelivery? = null
            while (result == null) {
                pendingFrame?.let { candidate ->
                    if (candidate.reqId == id) {
                        result = candidate
                        pendingFrame = null
                        return@synchronized result
                    }
                }
                val remain = deadline - SystemClock.elapsedRealtime()
                if (remain <= 0 || !attached) {
                    waitingRequest = -1
                    return@synchronized null
                }
                try {
                    (frameLock as Object).wait(minOf(50L, remain))
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    waitingRequest = -1
                    return@synchronized null
                }
            }
            result
        } ?: return null
        val bgr = MatOps.rgbaToBgr(delivery.width, delivery.height, delivery.rgba)
        return CapturedBgrFrame(delivery.width, delivery.height, bgr, delivery.sequence)
    }

    /** 把 1920×1203 逻辑坐标换算到 WebView 像素。 */
    private fun toViewPixels(x: Int, y: Int): Pair<Float, Float> {
        val view = webView ?: return 0f to 0f
        val scaleX = view.width.toFloat() / WebCloudProtocol.CAPTURE_WIDTH.toFloat()
        val scaleY = view.height.toFloat() / WebCloudProtocol.CAPTURE_HEIGHT.toFloat()
        return (x * scaleX) to (y * scaleY)
    }

    private fun runOnMainSync(block: () -> Boolean): Boolean {
        if (Looper.myLooper() == Looper.getMainLooper()) return block()
        val done = CountDownLatch(1)
        var ok = false
        main.post {
            try { ok = block() } finally { done.countDown() }
        }
        return try {
            if (!done.await(2, TimeUnit.SECONDS)) false else ok
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        }
    }

    private fun emitCurrent(actionBase: Int, changedIndex: Int = -1) {
        val view = webView ?: return
        val entries = fingers.values.toList()
        if (entries.isEmpty()) return
        val count = entries.size
        val properties = Array(count) { i ->
            MotionEvent.PointerProperties().apply {
                id = entries[i].pointerId
                toolType = MotionEvent.TOOL_TYPE_FINGER
            }
        }
        val coords = Array(count) { i ->
            MotionEvent.PointerCoords().apply {
                x = entries[i].x
                y = entries[i].y
                pressure = 1f
                size = 1f
            }
        }
        val action = if (changedIndex >= 0 && count > 1) {
            actionBase or (changedIndex shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
        } else actionBase
        val event = MotionEvent.obtain(
            downTime, SystemClock.uptimeMillis(), action, count,
            properties, coords, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0,
        )
        try {
            view.dispatchTouchEvent(event)
        } finally {
            event.recycle()
        }
    }

    private fun beginGesture(): Boolean {
        if (fingers.isEmpty()) downTime = SystemClock.uptimeMillis()
        return webView != null && attached
    }

    fun buttonDown(id: String, x: Int, y: Int): Boolean = runOnMainSync {
        if (!beginGesture()) return@runOnMainSync false
        val (px, py) = toViewPixels(x, y)
        val existing = fingers[id]
        if (existing != null) {
            existing.x = px
            existing.y = py
            emitCurrent(MotionEvent.ACTION_MOVE)
        } else {
            val index = fingers.size
            if (index >= MAX_POINTERS) return@runOnMainSync false
            fingers[id] = Finger(px, py, nextPointerId++)
            emitCurrent(if (index == 0) MotionEvent.ACTION_DOWN else MotionEvent.ACTION_POINTER_DOWN, index)
        }
        true
    }

    fun buttonUp(id: String): Boolean = runOnMainSync {
        val finger = fingers.remove(id) ?: return@runOnMainSync false
        val index = fingers.size
        if (fingers.isEmpty()) {
            emitCurrent(MotionEvent.ACTION_UP)
            downTime = 0L
        } else {
            emitCurrent(MotionEvent.ACTION_POINTER_UP, index)
        }
        true
    }

    fun tap(x: Int, y: Int, durationMs: Long): Boolean {
        if (!buttonDown("tap", x, y)) return false
        main.postDelayed({ buttonUp("tap") }, durationMs.coerceIn(20L, 1000L))
        return true
    }

    fun swipe(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Long): Boolean {
        if (!buttonDown("swipe", x1, y1)) return false
        val steps = 8
        val total = durationMs.coerceIn(80L, 1500L)
        for (step in 1..steps) {
            val fraction = step.toFloat() / steps
            val x = (x1 + (x2 - x1) * fraction).roundToInt()
            val y = (y1 + (y2 - y1) * fraction).roundToInt()
            main.postDelayed({
                runOnMainSync {
                    val f = fingers["swipe"] ?: return@runOnMainSync false
                    val (px, py) = toViewPixels(x, y)
                    f.x = px
                    f.y = py
                    emitCurrent(MotionEvent.ACTION_MOVE)
                    true
                }
            }, (total * step / steps))
        }
        main.postDelayed({ buttonUp("swipe") }, total + 20L)
        return true
    }

    fun releaseAll(): Boolean = runOnMainSync {
        if (fingers.isEmpty()) return@runOnMainSync true
        val entries = fingers.values.toList()
        val properties = Array(entries.size) { i ->
            MotionEvent.PointerProperties().apply {
                id = entries[i].pointerId
                toolType = MotionEvent.TOOL_TYPE_FINGER
            }
        }
        val coords = Array(entries.size) { i ->
            MotionEvent.PointerCoords().apply {
                x = entries[i].x
                y = entries[i].y
                pressure = 0f
                size = 1f
            }
        }
        val event = MotionEvent.obtain(
            downTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP,
            entries.size, properties, coords, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0,
        )
        try {
            webView?.dispatchTouchEvent(event)
        } finally {
            event.recycle()
        }
        fingers.clear()
        downTime = 0L
        true
    }

    private companion object {
        const val TAG = "WebCloudHost"
        const val MAX_POINTERS = 5
    }
}
