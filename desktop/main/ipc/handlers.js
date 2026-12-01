/** 接口层：只做"选区裁剪 + 调后端 + 坐标换算"，不碰热键、不碰窗口。 */
const fs = require('fs');
const path = require('path');

const configClient = require('../services/configClient');

const ENDPOINT = 'http://127.0.0.1:8080/api/recognize';
const TIMEOUT_MS = 30000;
const IMAGE_TIMEOUT_MS = 60000;
const LOG_FILE = path.join(__dirname, '..', '..', 'app.log');

/** 最近一次识别的裁剪图与命中框（裁剪图像素坐标），专供「另存切片」用，不落盘。 */
let lastCrop = null;

function log(message) {
  try {
    fs.appendFileSync(LOG_FILE, `[${new Date().toISOString()}] [ipc] ${message}\n`, 'utf8');
  } catch {
    // 日志失败不影响识别
  }
}

function clamp(v, min, max) {
  return Math.max(min, Math.min(max, v));
}

/**
 * @param shot capturePrimary() 的返回值
 * @param sel  {x,y,w,h} 单位 DIP，相对主屏左上角
 * @param options {mode:'TEXT'|'IMAGE', threshold:number, templates:Array}
 * @returns {{items:Array, hitCount:number, elapsedMs:number, sel:object, mode:string}}
 */
async function recognizeRegion(shot, sel, options) {
  const { image, display, pixelWidth, pixelHeight } = shot;
  const mode = options && options.mode === 'IMAGE' ? 'IMAGE' : 'TEXT';
  const threshold = options && typeof options.threshold === 'number' ? options.threshold : 0.8;
  const templates = (options && Array.isArray(options.templates)) ? options.templates : [];

  // 选区是 DIP（覆盖层坐标），截图是物理像素（bounds × scaleFactor）。
  // 裁剪前必须乘缩放系数，否则裁到的是另一块区域。
  const scale = display.scaleFactor || 1;
  const cropX = clamp(Math.round(sel.x * scale), 0, pixelWidth - 1);
  const cropY = clamp(Math.round(sel.y * scale), 0, pixelHeight - 1);
  const cropW = clamp(Math.round(sel.w * scale), 1, pixelWidth - cropX);
  const cropH = clamp(Math.round(sel.h * scale), 1, pixelHeight - cropY);

  const x = cropX;
  const y = cropY;
  const width = cropW;
  const height = cropH;

  const cropped = image.crop({ x, y, width, height });
  const png = cropped.toPNG();
  const base64 = png.toString('base64');
  const size = cropped.getSize();
  log(`shot=${pixelWidth}x${pixelHeight} sel=${JSON.stringify(sel)} crop=${JSON.stringify({ x, y, width, height })} cropped=${size.width}x${size.height} png=${Math.round(png.length / 1024)}KB mode=${mode}`);

  const requestBody = mode === 'IMAGE'
    ? {
      image: base64,
      mode: 'IMAGE',
      threshold,
      templates: templates.map((item) => ({
        name: item.name,
        image: item.image,
        colorIndex: item.colorIndex,
      })),
    }
    : { image: base64 };

  const timeoutMs = mode === 'IMAGE' ? IMAGE_TIMEOUT_MS : TIMEOUT_MS;
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeoutMs);
  let resp;
  try {
    resp = await fetch(ENDPOINT, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(requestBody),
      signal: controller.signal,
    });
  } catch (err) {
    if (err.name === 'AbortError') {
      throw new Error(`${mode === 'IMAGE' ? '图片' : ''}识别超时（${timeoutMs / 1000}s），后端可能卡住了`);
    }
    throw new Error('后端没启动：127.0.0.1:8080 连不上');
  } finally {
    clearTimeout(timer);
  }

  if (!resp.ok) {
    throw new Error(`后端返回 HTTP ${resp.status}`);
  }
  const json = await resp.json();
  if (json.code !== 0) {
    throw new Error(json.message || `后端错误 code=${json.code}`);
  }

  const data = json.data || {};
  const rawItems = data.items || [];
  const items = rawItems.map((it) => ({
    text: it.text,
    x: sel.x + it.x / scale,
    y: sel.y + it.y / scale,
    w: it.w / scale,
    h: it.h / scale,
    score: it.score,
    // 覆盖层靠这几个字段上色与决定复制内容，丢了就全退回红色 + 复制整行
    matched: it.matched,
    colorIndex: typeof it.colorIndex === 'number' ? it.colorIndex : 0,
    scope: it.scope === 'WORD' ? 'WORD' : (it.scope === 'IMAGE' ? 'IMAGE' : 'LINE'),
  }));

  // 切片要的是裁剪图坐标，这里原样留一份，避免再传一次整图
  lastCrop = mode === 'IMAGE' && rawItems.length
    ? {
      image: base64,
      boxes: rawItems.map((it) => ({ x: it.x, y: it.y, w: it.w, h: it.h, score: it.score, colorIndex: it.colorIndex, matched: it.matched })),
    }
    : null;

  log(`hit=${items.length} ms=${data.elapsedMs ?? 0} scale=${scale} matched=${items.map((i) => i.matched).join('|')} scope=${items.map((i) => i.scope).join('|')}`);

  return { items, hitCount: data.hitCount ?? items.length, elapsedMs: data.elapsedMs ?? 0, sel, mode };
}

/** 「另存切片」：把最近一次图片识别的命中框切到 %TEMP%，由后端写盘。 */
async function sliceLast() {
  if (!lastCrop) {
    throw new Error('没有可另存的结果：先框选识别一次（只有图片识别模式能另存切片）');
  }
  const data = await configClient.sliceHits(lastCrop.image, lastCrop.boxes);
  log(`slice dir=${data.dir} count=${data.count} files=${(data.files || []).join(',')}`);
  return data;
}

module.exports = { recognizeRegion, sliceLast };
