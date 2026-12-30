package com.bettergi.pocket.webcloud

import com.bettergi.pocket.capture.CapturedBgrFrame
import com.bettergi.pocket.pathing.executor.PathingFrameSource
import com.bettergi.pocket.pathing.input.TouchClient

/**
 * 由网页版是否激活决定走 WebView 桥接还是原生屏幕共享 + 无障碍。
 * 两者共享同一个 PathingController 实例，切换模式不需要重建地图追踪状态。
 */
class WebCloudFrameDelegate(
    private val native: PathingFrameSource,
) : PathingFrameSource {
    override fun isCapturing(): Boolean =
        WebCloudRuntime.frameSourceOrNull()?.isCapturing() ?: native.isCapturing()

    override fun acquireNewer(afterSequence: Long, timeoutMs: Long): CapturedBgrFrame? {
        val web = WebCloudRuntime.frameSourceOrNull()
        return if (web != null) web.acquireNewer(afterSequence, timeoutMs)
        else native.acquireNewer(afterSequence, timeoutMs)
    }
}

class WebCloudTouchDelegate(
    private val native: TouchClient,
) : TouchClient {
    private fun active(): TouchClient = WebCloudRuntime.touchClientOrNull() ?: native
    override fun padHold(x: Int, y: Int): Boolean = active().padHold(x, y)
    override fun padRelease(): Boolean = active().padRelease()
    override fun buttonDown(id: String, x: Int, y: Int): Boolean = active().buttonDown(id, x, y)
    override fun buttonUp(id: String): Boolean = active().buttonUp(id)
    override fun tap(x: Int, y: Int, durationMs: Long): Boolean = active().tap(x, y, durationMs)
    override fun swipe(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Long): Boolean =
        active().swipe(x1, y1, x2, y2, durationMs)
    override fun pinch(centerX: Int, centerY: Int, startSpan: Int, endSpan: Int, durationMs: Long): Boolean =
        active().pinch(centerX, centerY, startSpan, endSpan, durationMs)
    override fun dragBegin(x: Int, y: Int): Boolean = active().dragBegin(x, y)
    override fun dragStep(x: Int, y: Int, durationMs: Long): Boolean = active().dragStep(x, y, durationMs)
    override fun dragEnd(): Boolean = active().dragEnd()
    override fun releaseAll(): Boolean = active().releaseAll()
    override fun releaseAllAndWait(timeoutMs: Long): Boolean = active().releaseAllAndWait(timeoutMs)
}
