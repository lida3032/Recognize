/**
 * 业务层：设置窗口（Q1-A 定下的载体）。
 * 只做三件事：开窗、把页面请求转给后端与热键服务、把结果原样回给页面。
 * 不直接读表、不碰截屏、不碰 OCR。
 */
const { BrowserWindow, ipcMain, dialog, screen } = require('electron');
const path = require('path');
const fs = require('fs');
const configClient = require('./configClient');
const templateStore = require('./templateStore');

const SETTINGS_HTML = path.join(__dirname, '..', '..', 'renderer', 'dist', 'index.html');

let settingsWindow = null;
let ipcWired = false;
let deps = {
  changeHotkey: () => false,
  currentHotkey: () => '',
  presets: () => ['Control+1'],
  log: () => {},
};

/** 内部统一 Control+1，界面上给人看的是 Ctrl+1。 */
function toDisplay(accelerator) {
  return String(accelerator || '').replace(/^Control\+/, 'Ctrl+');
}

function init(options) {
  deps = { ...deps, ...options };
  if (!ipcWired) {
    wireIpc();
    ipcWired = true;
  }
}

/**
 * 保存业务：与 IPC 解耦，页面和命令行自测走同一段逻辑。
 * 顺序固定——先切热键（注册失败则整体不保存），再写后端。
 */
async function applyConfig(payload) {
  const mode = payload && payload.mode === 'IMAGE' ? 'IMAGE' : 'TEXT';
  const threshold = Number.isFinite(Number(payload && payload.threshold))
    ? Math.min(0.95, Math.max(0.6, Number(payload.threshold)))
    : 0.8;

  // 字位微调：只对"只框词"的框生效；范围收紧到 ±40px、0.85–1.15，避免把框甩到别的字上
  const offsetX = Number.isFinite(Number(payload && payload.offsetX))
    ? Math.max(-40, Math.min(40, Math.round(Number(payload.offsetX))))
    : 0;
  const offsetY = Number.isFinite(Number(payload && payload.offsetY))
    ? Math.max(-40, Math.min(40, Math.round(Number(payload.offsetY))))
    : 0;
  const scaleX = Number.isFinite(Number(payload && payload.scaleX))
    ? Math.max(0.85, Math.min(1.15, Number(payload.scaleX)))
    : 1.0;

  // 页面传的是 keywords 数组；这里必须原样带上，否则后端只剩 keyword 一条。
  let items = (Array.isArray(payload && payload.keywords) ? payload.keywords : [])
    .map((it) => ({
      text: String((it && it.text) || '').trim().slice(0, 100),
      enabled: !!(it && it.enabled),
      scope: String((it && it.scope) || '').toUpperCase() === 'WORD' ? 'WORD' : 'LINE',
    }))
    .filter((it) => it.text);

  if (!items.length) {
    // 图片模式下关键词只是留底（切回文字模式还要用），页面没带就从后端现有的取
    if (mode === 'IMAGE') {
      try {
        const current = await configClient.getConfig();
        items = (current.keywords || []).map((it) => ({
          text: String((it && it.text) || '').trim().slice(0, 100),
          enabled: !!(it && it.enabled),
          scope: String((it && it.scope) || '').toUpperCase() === 'WORD' ? 'WORD' : 'LINE',
        })).filter((it) => it.text);
      } catch {
        // 拿不到就退回下面的单值兼容逻辑
      }
    }
    if (!items.length) {
      // 兼容只传 keyword 的旧调用方
      const legacy = String((payload && payload.keyword) || '').trim();
      if (!legacy) {
        return { ok: false, message: '识别内容不能为空' };
      }
      items = [{ text: legacy, enabled: true, scope: 'LINE' }];
    }
  }

  if (items.length > 12) {
    return { ok: false, message: `最多 12 条识别内容，当前 ${items.length} 条` };
  }
  if (!items.some((it) => it.enabled)) {
    return { ok: false, message: '至少要勾选一项参与识别' };
  }

  // keyword 仍取「第一条启用项」，与后端口径一致
  const keyword = items.find((it) => it.enabled).text;
  const enabledCount = items.filter((it) => it.enabled).length;

  const matchType = payload.matchType === 'REGEX' ? 'REGEX' : 'KEYWORD';
  const caseInsensitive = !!payload.caseInsensitive;
  const accelerator = String(payload.hotkeyAccelerator || '');

  // Q1-A：模板图只放主进程内存，不落盘、不进后端配置；切回文字模式时保留在内存里备用
  let templateCount = 0;
  if (mode === 'IMAGE') {
    const raw = (payload && Array.isArray(payload.templates)) ? payload.templates : [];
    const usable = raw.filter((item) => item && item.image);
    if (!usable.length) {
      return { ok: false, message: '图片模式至少要选一张模板图' };
    }
    if (usable.length > templateStore.MAX_TEMPLATES) {
      return { ok: false, message: `最多 ${templateStore.MAX_TEMPLATES} 张模板，当前 ${usable.length} 张` };
    }
    templateStore.set(usable);
    templateCount = templateStore.count();
  }

  if (!accelerator) {
    return { ok: false, message: '热键不能为空' };
  }

  let hotkeyApplied = false;
  const previous = deps.currentHotkey();
  if (accelerator !== previous) {
    const ok = deps.changeHotkey(accelerator);
    if (!ok) {
      return {
        ok: false,
        message: `热键 ${toDisplay(accelerator)} 注册失败（可能被其他程序占用），本次未保存`,
      };
    }
    hotkeyApplied = true;
  }

  try {
    const data = await configClient.saveConfig({
      keyword,
      keywords: items,
      matchType,
      caseInsensitive,
      hotkey: toDisplay(accelerator),
      mode,
      threshold,
      offsetX,
      offsetY,
      scaleX,
    });
    deps.log(`[shibie] 设置窗口保存配置：${keyword} / 共 ${items.length} 项（启用 ${enabledCount}）/ ${toDisplay(accelerator)} / 模式=${mode}${mode === 'IMAGE' ? ` 阈值=${threshold} 模板=${templateCount} 张` : ''}`);
    return { ok: true, data, hotkeyApplied, templateCount };
  } catch (err) {
    return {
      ok: false,
      hotkeyApplied,
      message: `后端保存失败：${err.message}${hotkeyApplied ? '（热键已在本机生效，重启后仍是新键）' : ''}`,
    };
  }
}

function wireIpc() {
  ipcMain.handle('settings:presets', () => deps.presets());

  // 模板只在主进程内存里，重开设置窗口时从这里回读（Q1-A 不落盘）
  ipcMain.handle('settings:templates', () => ({
    ok: true,
    data: templateStore.get(),
    max: templateStore.MAX_TEMPLATES,
  }));

  ipcMain.handle('settings:get', async () => {
    try {
      const data = await configClient.getConfig();
      deps.log(`[shibie] 设置窗口读取配置：${data.keyword} / ${data.hotkey} / keywords=${JSON.stringify(data.keywords)}`);
      return { ok: true, data };
    } catch (err) {
      deps.log(`[shibie] 设置窗口读取配置失败：${err.message}`);
      return { ok: false, message: err.message };
    }
  });

  ipcMain.handle('settings:save', (_event, payload) => applyConfig(payload));

  ipcMain.on('settings:close', () => {
    if (settingsWindow) {
      settingsWindow.close();
    }
  });
}

function open() {
  if (settingsWindow && !settingsWindow.isDestroyed()) {
    if (settingsWindow.isMinimized()) {
      settingsWindow.restore();
    }
    settingsWindow.show();
    settingsWindow.focus();
    return settingsWindow;
  }

  if (!fs.existsSync(SETTINGS_HTML)) {
    deps.log('[shibie] 设置界面未构建，缺少 renderer/dist/index.html');
    dialog.showErrorBox(
      '设置界面还未构建',
      '先在 desktop\\renderer 里执行 npm install 和 npm run build，再打开设置。'
    );
    return null;
  }

  // 高度按可用屏幕算，避免在 125% 缩放的机器上把保存按钮挤出屏幕
  const workArea = screen.getPrimaryDisplay().workAreaSize;
  const winWidth = Math.max(600, Math.min(660, workArea.width - 60));
  const winHeight = Math.max(520, Math.min(600, workArea.height - 100));

  settingsWindow = new BrowserWindow({
    width: winWidth,
    height: winHeight,
    resizable: false,
    maximizable: false,
    fullscreenable: false,
    title: '我在识别 · 设置',
    show: false,
    autoHideMenuBar: true,
    backgroundColor: '#ffffff',
    webPreferences: {
      preload: path.join(__dirname, '..', 'preload.js'),
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: false,
      spellcheck: false,
    },
  });

  // 去掉默认菜单，防止 Ctrl+R / Ctrl+W 这类快捷键干扰连续按键热键
  settingsWindow.removeMenu();
  settingsWindow.loadFile(SETTINGS_HTML);

  settingsWindow.once('ready-to-show', () => {
    if (settingsWindow) {
      settingsWindow.show();
      deps.log('[shibie] 设置窗口已显示');
    }
  });

  settingsWindow.on('closed', () => {
    settingsWindow = null;
  });

  return settingsWindow;
}

function isOpen() {
  return !!settingsWindow && !settingsWindow.isDestroyed();
}

function destroy() {
  if (settingsWindow) {
    settingsWindow.destroy();
    settingsWindow = null;
  }
}

module.exports = { init, open, isOpen, destroy, applyConfig };
