package com.bettergi.pocket.webcloud

import com.bettergi.pocket.pathing.input.TouchClient

/** 网页版云原神触控客户端：把 1920×1203 逻辑坐标直接派发到 WebView，绕过无障碍服务。 */
class WebCloudTouchClient(private val host: WebCloudHost) : TouchClient {
    override fun padHold(x: Int, y: Int): Boolean = host.buttonDown("pad", x, y)
    override fun padRelease(): Boolean = host.buttonUp("pad")
    override fun buttonDown(id: String, x: Int, y: Int): Boolean = host.buttonDown(id, x, y)
    override fun buttonUp(id: String): Boolean = host.buttonUp(id)
    override fun tap(x: Int, y: Int, durationMs: Long): Boolean = host.tap(x, y, durationMs)
    override fun swipe(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Long): Boolean =
        host.swipe(x1, y1, x2, y2, durationMs)
    override fun dragBegin(x: Int, y: Int): Boolean = host.buttonDown("drag", x, y)
    override fun dragStep(x: Int, y: Int, durationMs: Long): Boolean = host.buttonDown("drag", x, y)
    override fun dragEnd(): Boolean = host.buttonUp("drag")
    override fun releaseAll(): Boolean = host.releaseAll()
    override fun releaseAllAndWait(timeoutMs: Long): Boolean = host.releaseAll()
    override fun pinch(centerX: Int, centerY: Int, startSpan: Int, endSpan: Int, durationMs: Long): Boolean = false
}
