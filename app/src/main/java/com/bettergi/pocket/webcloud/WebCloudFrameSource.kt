package com.bettergi.pocket.webcloud

import com.bettergi.pocket.capture.CapturedBgrFrame
import com.bettergi.pocket.pathing.executor.PathingFrameSource
import com.bettergi.pocket.recognition.opencv.MatOps

/** 网页版云原神取帧源：从 WebView 视频元素直接抽帧，替代 MediaProjection 屏幕共享。 */
class WebCloudFrameSource(private val host: WebCloudHost) : PathingFrameSource {
    override fun isCapturing(): Boolean = host.isReady()

    override fun acquireNewer(afterSequence: Long, timeoutMs: Long): CapturedBgrFrame? {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs.coerceAtLeast(0L)
        while (true) {
            val frame = host.capture(1200L) ?: return null
            if (frame.sequence > afterSequence) return frame
            frame.bgr.release()
            val now = SystemClock.elapsedRealtime()
            if (now >= deadline) return null
            try {
                Thread.sleep(minOf(50L, deadline - now))
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return null
            }
        }
    }

    private object SystemClock {
        fun elapsedRealtime(): Long = android.os.SystemClock.elapsedRealtime()
    }
}

/** 仅用于让网页版帧进入原有 CaptureContent 流程的辅助函数。 */
fun webCloudFrameToBgr(width: Int, height: Int, rgba: ByteArray) = MatOps.rgbaToBgr(width, height, rgba)
