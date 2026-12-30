/* BetterGI Pocket 矿物版 · 云原神网页版抓帧桥接
 * 注入到 https://ys.mihoyo.com 主框架，通过 WebMessageListener 以 ArrayBuffer 回传 RGBA 帧。
 */
(function () {
  'use strict';
  if (window.__pocketCloudBridge) return;
  window.__pocketCloudBridge = true;

  var CHANNEL_NAME = 'pocketFrameChannel';
  var reusableCanvas = null;

  function channel() {
    return window[CHANNEL_NAME];
  }

  function postJson(obj) {
    var ch = channel();
    if (!ch || typeof ch.postMessage !== 'function') return false;
    try {
      ch.postMessage(JSON.stringify(obj));
      return true;
    } catch (_) {
      return false;
    }
  }

  function findSource() {
    var doc = document;
    var selectors = [
      '.game-player__video',
      'video.game-player__video',
      'video',
      'canvas.game-player__canvas',
      'canvas'
    ];
    for (var i = 0; i < selectors.length; i++) {
      var list = doc.querySelectorAll(selectors[i]);
      for (var j = 0; j < list.length; j++) {
        var el = list[j];
        if (el.tagName === 'VIDEO') {
          if (el.videoWidth > 0 && el.videoHeight > 0 && el.readyState >= 2) return el;
        } else if (el.tagName === 'CANVAS') {
          if (el.width > 0 && el.height > 0) return el;
        }
      }
    }
    return null;
  }

  function sourceSize(source) {
    return source.tagName === 'VIDEO'
      ? { w: source.videoWidth, h: source.videoHeight }
      : { w: source.width, h: source.height };
  }

  function getCanvas(forRgba) {
    if (!reusableCanvas) reusableCanvas = document.createElement('canvas');
    return reusableCanvas;
  }

  /**
   * 抓取一帧并回传：第一条消息是 JSON 元信息，第二条是 RGBA ArrayBuffer。
   * 输出尺寸固定为 outWidth×outHeight（与 layout.json 的 referenceSize 同比例），
   * 使小地图与按钮坐标不受云端串流分辨率影响。
   */
  function captureFrame(reqId, outWidth, outHeight) {
    var ch = channel();
    if (!ch || typeof ch.postMessage !== 'function') {
      postJson({ type: 'frame', reqId: reqId, ok: false, reason: 'no_frame_channel' });
      return;
    }
    var source = findSource();
    if (!source) {
      postJson({ type: 'frame', reqId: reqId, ok: false, reason: 'no_video_or_canvas' });
      return;
    }
    var size = sourceSize(source);
    if (size.w <= 0 || size.h <= 0) {
      postJson({ type: 'frame', reqId: reqId, ok: false, reason: 'source_not_ready' });
      return;
    }
    var width = outWidth || size.w;
    var height = outHeight || size.h;
    try {
      var canvas = getCanvas(true);
      if (canvas.width !== width) canvas.width = width;
      if (canvas.height !== height) canvas.height = height;
      var ctx = canvas.getContext('2d', { willReadFrequently: true });
      if (!ctx) {
        postJson({ type: 'frame', reqId: reqId, ok: false, reason: 'no_2d_context' });
        return;
      }
      ctx.drawImage(source, 0, 0, size.w, size.h, 0, 0, width, height);
      var imageData = ctx.getImageData(0, 0, width, height);
      var buf = imageData.data.buffer;
      if (!postJson({
        type: 'frame', reqId: reqId, ok: true,
        width: width, height: height,
        sourceWidth: size.w, sourceHeight: size.h,
        readyState: source.readyState || -1
      })) return;
      ch.postMessage(buf);
    } catch (e) {
      postJson({ type: 'frame', reqId: reqId, ok: false, reason: 'capture_failed', detail: String(e) });
    }
  }

  function probe() {
    var ua = navigator.userAgent || '';
    var chromeMajor = 0;
    var m = /Chrome\/(\d+)/.exec(ua);
    if (m) chromeMajor = parseInt(m[1], 10);
    var source = findSource();
    var size = source ? sourceSize(source) : { w: 0, h: 0 };
    var rtc = typeof RTCPeerConnection !== 'undefined';
    var h264 = false;
    if (rtc) {
      try {
        var pc = new RTCPeerConnection();
        var sender = pc.addTransceiver('video', { direction: 'recvonly' });
        h264 = RTCRtpSender.getCapabilities && RTCRtpSender.getCapabilities('video').codecs.some(function (c) {
          return c.mimeType && c.mimeType.toLowerCase().indexOf('h264') >= 0;
        });
        sender.stop && sender.stop();
        pc.close();
      } catch (_) {}
    }
    postJson({
      type: 'probe',
      chromeMajor: chromeMajor,
      origin: location.origin,
      url: location.href,
      innerWidth: window.innerWidth,
      innerHeight: window.innerHeight,
      devicePixelRatio: window.devicePixelRatio || 1,
      webMessage: !!channel(),
      webRtc: rtc,
      h264: h264,
      sourceReady: !!source,
      sourceWidth: size.w,
      sourceHeight: size.h
    });
  }

  window.__pocketCloud = {
    captureFrame: captureFrame,
    probe: probe,
    channelName: CHANNEL_NAME
  };

  probe();
})();
