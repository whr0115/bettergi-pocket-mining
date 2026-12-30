package com.bettergi.pocket.webcloud

import java.util.Locale

/**
 * 云·原神网页版通道常量。
 *
 * 目标是让画面以平板触控布局（3040×1904，与 layout.json 的 referenceSize 一致）渲染：
 * - UA 伪装为 Android 平板，使云原神前端进入 WebAndroid 触屏客户端，而不是键鼠 PC 布局；
 * - 注入固定 viewport，使页面排版和云端串流都按平板尺寸进行；
 * - 抓帧统一缩放到 1920 宽（CaptureScale 的 1080P 基准），触控坐标按同一比例换算回 WebView 像素。
 */
object WebCloudProtocol {
    const val OFFICIAL_URL = "https://ys.mihoyo.com/cloud/m/"
    const val OFFICIAL_ORIGIN = "https://ys.mihoyo.com"
    const val FRAME_CHANNEL_NAME = "pocketFrameChannel"

    /** 与 assets/pathing/layout.json 的 referenceSize 一致：联想 TB322FC 平板。 */
    const val LOGICAL_WIDTH = 3040
    const val LOGICAL_HEIGHT = 1904

    /** 抓帧输出宽度：对齐 CaptureScale.BASELINE_WIDTH，避免 WebMessage 传输 23MB 原始帧。 */
    const val CAPTURE_WIDTH = 1920
    const val CAPTURE_HEIGHT = 1203

    const val TABLET_UA =
        "Mozilla/5.0 (Linux; Android 14; TB322FC) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/131.0.0.0 Mobile Safari/537.36"

    /** 固定 3040×1904 排版，缩放系数恰好铺满 WebView。 */
    fun viewportContent(widthPx: Int, density: Float): String {
        if (widthPx <= 0 || density <= 0f) return "width=$LOGICAL_WIDTH,height=$LOGICAL_HEIGHT"
        val fit = String.format(Locale.ROOT, "%.6f", widthPx / density / LOGICAL_WIDTH.toDouble())
        return "width=$LOGICAL_WIDTH,height=$LOGICAL_HEIGHT,initial-scale=$fit,minimum-scale=$fit,maximum-scale=$fit"
    }

    /** 抓帧/触控共用的坐标系：触控客户端拿到的是 1920×1203 空间坐标。 */
    fun captureSize(): Pair<Int, Int> = CAPTURE_WIDTH to CAPTURE_HEIGHT
}
