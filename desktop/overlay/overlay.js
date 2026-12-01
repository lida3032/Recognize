const { ipcRenderer } = require('electron');

const shot = document.getElementById('shot');
const mask = document.getElementById('mask');
const selBox = document.getElementById('sel');
const hits = document.getElementById('hits');
const hint = document.getElementById('hint');
const panel = document.getElementById('panel');
const pTitle = document.getElementById('p-title');
const pList = document.getElementById('p-list');
const pCopy = document.getElementById('p-copy');
const pClose = document.getElementById('p-close');

/** 与设置页同一套色板：每个识别词/每张模板一种颜色，按顺序取。 */
const PALETTE = [
  '#ff4d4f',
  '#1677ff',
  '#52c41a',
  '#faad14',
  '#eb2f96',
  '#13c2c2',
  '#722ed1',
  '#fa8c16',
  '#2f54eb',
  '#a0d911',
  '#f5222d',
  '#8c8c8c',
];

let dragging = false;
let start = null;
let busy = false;
let lastItems = [];
let lastMode = 'TEXT';
let baseHint = '拖动鼠标框选要识别的区域 · Esc 退出';

function colorFor(index) {
  if (!Number.isInteger(index) || index < 0) {
    return PALETTE[0];
  }
  return PALETTE[index % PALETTE.length];
}

ipcRenderer.send('overlay-size', {
  w: window.innerWidth,
  h: window.innerHeight,
  dpr: window.devicePixelRatio,
});

ipcRenderer.invoke('get-shot').then((payload) => {
  if (!payload) {
    return;
  }
  shot.src = payload.dataUrl;
  // 按屏幕 DIP 尺寸摆放，保证 1 DIP = 1 屏幕像素，框选点与背景文字严格对齐
  shot.width = payload.width;
  shot.height = payload.height;
  baseHint = `拖动框选要识别的区域 · 再按 ${payload.hotkey || 'Ctrl+1'} 或 Esc 退出`;
  hint.textContent = baseHint;
});

window.addEventListener('mousedown', (e) => {
  if (e.button !== 0 || busy) {
    return;
  }
  dragging = true;
  start = { x: e.clientX, y: e.clientY };
  mask.classList.add('hidden');
  selBox.style.display = 'block';
  applyRect({ x: start.x, y: start.y, w: 0, h: 0 });
});

window.addEventListener('mousemove', (e) => {
  if (!dragging) {
    return;
  }
  applyRect(normalize(start, { x: e.clientX, y: e.clientY }));
});

window.addEventListener('mouseup', (e) => {
  if (!dragging) {
    return;
  }
  dragging = false;
  const rect = normalize(start, { x: e.clientX, y: e.clientY });
  if (rect.w < 8 || rect.h < 8) {
    reset();
    return;
  }
  recognize(rect);
});

window.addEventListener('keydown', (e) => {
  if (e.key === 'Escape') {
    ipcRenderer.send('close-overlay');
  }
});

pClose.addEventListener('click', () => ipcRenderer.send('close-overlay'));

/** 文字模式复制文本；图片模式改成「另存切片」，把命中框切到 %TEMP%。 */
pCopy.addEventListener('click', async () => {
  if (lastMode === 'IMAGE') {
    pCopy.disabled = true;
    const res = await ipcRenderer.invoke('slice-hits');
    pCopy.disabled = false;
    if (res && res.ok) {
      const data = res.data || {};
      flash(`已存 ${data.count} 张到 ${data.dir}`);
    } else {
      flash((res && res.message) || '另存失败');
    }
    return;
  }

  const text = lastItems.join('\n');
  if (text) {
    ipcRenderer.send('copy-text', text);
    flash('已复制全部到剪贴板');
  }
});

pList.addEventListener('click', (e) => {
  if (lastMode === 'IMAGE') {
    return;
  }
  const li = e.target.closest('li');
  if (!li || !li.dataset.text) {
    return;
  }
  ipcRenderer.send('copy-text', li.dataset.text);
  flash('已复制本条');
});

async function recognize(rect) {
  busy = true;
  hits.innerHTML = '';
  hint.textContent = '识别中…';
  showPanel('识别中…', [], lastMode);

  const res = await ipcRenderer.invoke('recognize', rect);
  busy = false;

  if (!res.ok) {
    hint.textContent = '识别失败';
    showPanel('识别失败', [], lastMode);
    const li = document.createElement('li');
    li.className = 'err';
    li.textContent = res.message;
    pList.appendChild(li);
    return;
  }

  const { items, hitCount, elapsedMs, mode } = res.data;
  lastMode = mode === 'IMAGE' ? 'IMAGE' : 'TEXT';
  pCopy.textContent = lastMode === 'IMAGE' ? '另存切片' : '复制全部';
  lastItems = lastMode === 'IMAGE' ? [] : items.map(copyTextOf);
  drawHits(items);

  const title = lastMode === 'IMAGE'
    ? `命中 ${hitCount} 处 · ${elapsedMs} ms · 图片识别`
    : `命中 ${hitCount} 处 · ${elapsedMs} ms`;
  hint.textContent = title;
  baseHint = title;
  showPanel(title, items, lastMode);
}

/** 复制/显示用什么文本：只框词时给你那个词，整行时给你整行。 */
function copyTextOf(item) {
  return item.scope === 'WORD' && item.matched ? item.matched : item.text;
}

function drawHits(items) {
  hits.innerHTML = '';
  for (const item of items) {
    const color = colorFor(item.colorIndex);
    const el = document.createElement('div');
    el.className = 'hit';
    el.style.left = `${item.x}px`;
    el.style.top = `${item.y}px`;
    el.style.width = `${Math.max(4, item.w)}px`;
    el.style.height = `${Math.max(4, item.h)}px`;
    el.style.setProperty('--hit-color', color);
    el.style.setProperty('--hit-bg', `${color}22`);
    hits.appendChild(el);
  }
}

function showPanel(title, items, mode) {
  panel.classList.remove('hidden');
  pTitle.textContent = title;
  pList.innerHTML = '';

  const isImage = mode === 'IMAGE';
  items.forEach((item, index) => {
    const color = colorFor(item.colorIndex);
    const li = document.createElement('li');

    if (isImage) {
      const score = typeof item.score === 'number' ? item.score.toFixed(2) : '';
      li.dataset.text = '';
      li.title = `${item.matched || '命中'} · 相似度 ${score}`;
    } else {
      li.dataset.text = copyTextOf(item);
      li.title = item.matched ? `${copyTextOf(item)}（命中：${item.matched}）` : copyTextOf(item);
    }

    const dot = document.createElement('span');
    dot.className = 'dot';
    dot.style.background = color;
    li.appendChild(dot);

    const text = document.createElement('span');
    text.className = 'txt';
    text.textContent = isImage
      ? `#${index + 1} ${item.matched || ''}`
      : copyTextOf(item);
    li.appendChild(text);

    const badgeText = isImage
      ? (typeof item.score === 'number' ? item.score.toFixed(2) : '')
      : (item.matched || '');
    if (badgeText) {
      const badge = document.createElement('span');
      badge.className = 'badge';
      badge.style.color = color;
      badge.textContent = badgeText;
      li.appendChild(badge);
    }

    pList.appendChild(li);
  });
}

function normalize(a, b) {
  return {
    x: Math.min(a.x, b.x),
    y: Math.min(a.y, b.y),
    w: Math.abs(a.x - b.x),
    h: Math.abs(a.y - b.y),
  };
}

function applyRect(rect) {
  selBox.style.left = `${rect.x}px`;
  selBox.style.top = `${rect.y}px`;
  selBox.style.width = `${rect.w}px`;
  selBox.style.height = `${rect.h}px`;
}

function reset() {
  selBox.style.display = 'none';
  mask.classList.remove('hidden');
  hits.innerHTML = '';
  panel.classList.add('hidden');
  lastItems = [];
  hint.textContent = baseHint;
}

function flash(message) {
  const prev = hint.textContent;
  hint.textContent = message;
  setTimeout(() => {
    hint.textContent = prev;
  }, 1600);
}
