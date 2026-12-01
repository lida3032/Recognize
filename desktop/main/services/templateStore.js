/**
 * 模板图的内存仓（Q1-A：模板不落盘，只在当次运行内有效）。
 *
 * 只在主进程持有，识别时随请求发给后端；程序退出即消失，重启后要在设置里重选。
 * 上限 6 张：每张模板在识别时都要跑三档尺度，张数越多越慢。
 */
const MAX_TEMPLATES = 6;

let templates = [];

function normalize(list) {
  return (Array.isArray(list) ? list : [])
    .map((item, index) => ({
      name: String((item && item.name) || `模板${index + 1}`).slice(0, 40),
      image: String((item && item.image) || ''),
      colorIndex: Number.isInteger(item && item.colorIndex) ? item.colorIndex : index,
    }))
    .filter((item) => item.image);
}

function set(list) {
  templates = normalize(list).slice(0, MAX_TEMPLATES);
  return templates.length;
}

function get() {
  return templates.map((item) => ({ ...item }));
}

function count() {
  return templates.length;
}

function clear() {
  templates = [];
}

module.exports = { MAX_TEMPLATES, set, get, count, clear };
