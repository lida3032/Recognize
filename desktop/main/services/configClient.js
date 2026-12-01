/**
 * 数据访问层：后端 HTTP 契约的唯一出口。
 * 只认 GET / PUT /api/config（Q5-B 定下的聚合接口）与 POST /api/slice（另存切片），不拼 SQL、不读表。
 */
const BASE_URL = 'http://127.0.0.1:8080';
const TIMEOUT_MS = 5000;
const SLICE_TIMEOUT_MS = 15000;

async function request(method, path, body, timeoutMs = TIMEOUT_MS) {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeoutMs);
  try {
    const res = await fetch(`${BASE_URL}${path}`, {
      method,
      headers: body ? { 'Content-Type': 'application/json;charset=UTF-8' } : undefined,
      body: body ? JSON.stringify(body) : undefined,
      signal: controller.signal,
    });
    if (!res.ok) {
      throw new Error(`HTTP ${res.status}`);
    }
    const json = await res.json();
    if (json.code !== 0) {
      throw new Error(json.message || `业务失败 code=${json.code}`);
    }
    return json.data;
  } catch (err) {
    if (controller.signal.aborted) {
      throw new Error(`请求超时（${Math.round(timeoutMs / 1000)} 秒）`);
    }
    if (err && err.message === 'fetch failed') {
      throw new Error('连不上后端');
    }
    throw err;
  } finally {
    clearTimeout(timer);
  }
}

function getConfig() {
  return request('GET', '/api/config');
}

function saveConfig(config) {
  return request('PUT', '/api/config', config);
}

/** 另存切片：image 是裁剪后的选区分图，boxes 用该图的像素坐标。 */
function sliceHits(imageBase64, boxes) {
  return request('POST', '/api/slice', { image: imageBase64, boxes }, SLICE_TIMEOUT_MS);
}

module.exports = { getConfig, saveConfig, sliceHits, BASE_URL };
