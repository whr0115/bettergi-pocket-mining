package com.bettergi.pocket.webcloud

/**
 * 网页版云原神会话的全局句柄。
 *
 * [WebCloudActivity] 打开时注册宿主，关闭时注销；服务侧的帧源与触控客户端通过它动态切换，
 * 使同一套地图追踪主流程既能跑在原生云原神 App，也能跑在网页版 WebView 中。
 */
object WebCloudRuntime {
    @Volatile
    private var host: WebCloudHost? = null

    @Volatile
    private var frameSource: WebCloudFrameSource? = null

    @Volatile
    private var touchClient: WebCloudTouchClient? = null

    /** 由 WebCloudActivity 注册，用于把路线状态与日志回显到网页版控制条。 */
    @Volatile
    var onRouteChanged: ((Boolean) -> Unit)? = null

    @Volatile
    var onLog: ((String) -> Unit)? = null

    fun notifyRoute(running: Boolean) {
        onRouteChanged?.invoke(running)
    }

    fun notifyLog(message: String) {
        onLog?.invoke(message)
    }

    val active: Boolean get() = host?.isReady() == true

    fun attach(newHost: WebCloudHost) {
        host = newHost
        frameSource = WebCloudFrameSource(newHost)
        touchClient = WebCloudTouchClient(newHost)
    }

    fun detach() {
        host = null
        frameSource = null
        touchClient = null
    }

    fun frameSourceOrNull(): WebCloudFrameSource? = frameSource.takeIf { active }

    fun touchClientOrNull(): WebCloudTouchClient? = touchClient.takeIf { active }

    fun diagnostics(): String = host?.diagnostics() ?: "网页版未启动"

    fun captureSize(): Pair<Int, Int>? = if (active) WebCloudProtocol.captureSize() else null
}
