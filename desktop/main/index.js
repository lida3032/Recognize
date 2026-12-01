const { app, BrowserWindow, ipcMain, clipboard, screen } = require('electron');
const path = require('path');

const fs = require('fs');

const store = require('./storage/store');
const hotkey = require('./services/hotkey');
const trayUi = require('./services/tray');
const { capturePrimary } = require('./services/capture');
const { recognizeRegion, sliceLast } = require('./ipc/handlers');
const settingsWindow = require('./services/settingsWindow');
const configClient = require('./services/configClient');
const templateStore = require('./services/templateStore');
const backendLauncher = require('./services/backendLauncher');

let overlayWindow = null;
let lastShot = null;

/** 托盘里能选的热键：只给固定备选，避免手动输入一个注定注册不上的组合。 */
const HOTKEY_PRESETS = ['Control+1', 'Control+2', 'Control+Shift+1', 'Control+Alt+1'];

const LOG_FILE = path.join(__dirname, '..', 'app.log');

/** 运行日志写文件，便于无窗口时排查（控制台在 GUI 进程里不总能读到）。 */
function log(message) {
  const line = `[${new Date().toISOString()}] ${message}`;
  try {
    fs.appendFileSync(LOG_FILE, `${line}\n`, 'utf8');
  } catch {
    // 日志写入失败不影响主流程
  }
  console.log(message);
}

// 便携版：把 userData 落到 exe 同级 data\profile，整个文件夹拷走即完整迁移，不写 AppData
if (backendLauncher.portable()) {
  app.setPath('userData', path.join(path.dirname(process.resourcesPath), 'data', 'profile'));
}

if (!app.requestSingleInstanceLock()) {
  app.quit();
}

app.whenReady().then(async () => {
  wireHotkey();
  setupTray();

  // 设置窗口：页面经 IPC 读写 /api/config，并调用同一个 changeHotkey
  settingsWindow.init({
    changeHotkey,
    currentHotkey: () => hotkey.currentAccelerator() || store.hotkey(),
    presets: () => HOTKEY_PRESETS,
    log,
  });

  // 便携版：exe 同级有 server\*.jar + resources\jre 时自己把后端拉起来，其余情况直接放行
  const backend = await backendLauncher.ensure(log);

  // 调试参数：不按键也能跑一次完整链路，用于自动化验证
  if (process.argv.includes('--trigger-once')) {
    setTimeout(() => {
      log('[shibie] 调试参数 --trigger-once');
      toggleCapture();
    }, 1200);
  }

  // 启动参数：双击启动后直接打开设置窗口（便携版默认弹，源码版靠 --open-settings）
  if (process.argv.includes('--open-settings') || backend.portable) {
    setTimeout(() => {
      log('[shibie] 打开设置窗口');
      settingsWindow.open();
    }, 900);
  }

  // 调试参数：走一次正常退出路径，验证 will-quit 会把后端一并收掉
  if (process.argv.includes('--selftest-quit')) {
    setTimeout(() => {
      log('[shibie] 调试参数 --selftest-quit');
      app.quit();
    }, 2500);
  }

  // 调试参数：走一次改键路径（注册 → 落盘 → 刷新菜单），用于自动化验证
  const setHotkeyArg = process.argv.find((arg) => arg.startsWith('--set-hotkey='));
  if (setHotkeyArg) {
    const target = setHotkeyArg.split('=')[1];
    setTimeout(() => {
      const ok = changeHotkey(target);
      log(`[shibie] 调试参数 --set-hotkey=${target} -> ${ok ? '成功' : '失败'}`);
    }, 300);
  }

  // 调试参数：跑一次设置页的保存逻辑（切 Control+2 再还原），验证热键与后端同链
  if (process.argv.includes('--selftest-save')) {
    setTimeout(async () => {
      const changed = await settingsWindow.applyConfig({
        keyword: 'N/A',
        matchType: 'KEYWORD',
        caseInsensitive: true,
        hotkeyAccelerator: 'Control+2',
      });
      log(`[shibie] selftest-save -> ${JSON.stringify(changed)}`);
      const restored = await settingsWindow.applyConfig({
        keyword: 'N/A',
        matchType: 'KEYWORD',
        caseInsensitive: true,
        hotkeyAccelerator: 'Control+1',
      });
      log(`[shibie] selftest-restore -> ${JSON.stringify(restored)}`);
      app.quit();
    }, 1500);
  }

  ipcMain.handle('get-shot', () => {
    if (!lastShot) {
      return null;
    }
    return {
      dataUrl: lastShot.dataUrl,
      width: lastShot.display.bounds.width,
      height: lastShot.display.bounds.height,
      // 内部统一用 Control+1，界面上给人看的是 Ctrl+1
      hotkey: (hotkey.currentAccelerator() || store.hotkey()).replace('Control+', 'Ctrl+'),
    };
  });

  ipcMain.handle('recognize', async (_event, sel) => {
    if (!lastShot) {
      return { ok: false, message: '截图已释放，请重新按热键' };
    }
    // 模式与阈值以后端配置为准；模板只在主进程内存里（Q1-A 不落盘）
    let options = { mode: 'TEXT', threshold: 0.8, templates: [] };
    try {
      const cfg = await configClient.getConfig();
      const mode = cfg && cfg.mode === 'IMAGE' ? 'IMAGE' : 'TEXT';
      options = {
        mode,
        threshold: cfg && typeof cfg.threshold === 'number' ? cfg.threshold : 0.8,
        templates: mode === 'IMAGE' ? templateStore.get() : [],
      };
    } catch (err) {
      log(`[shibie] 读配置失败，按文字模式识别：${err.message}`);
    }
    if (options.mode === 'IMAGE' && !options.templates.length) {
      return { ok: false, message: '图片模式还没有模板图：先在设置页选一张，再框选' };
    }
    try {
      return { ok: true, data: await recognizeRegion(lastShot, sel, options) };
    } catch (err) {
      return { ok: false, message: err.message };
    }
  });

  ipcMain.handle('slice-hits', async () => {
    try {
      return { ok: true, data: await sliceLast() };
    } catch (err) {
      return { ok: false, message: err.message };
    }
  });

  ipcMain.on('close-overlay', () => closeOverlay());
  ipcMain.on('overlay-size', (_event, size) => {
    log(`[shibie] overlay 视口=${size.w}x${size.h} dpr=${size.dpr}`);
  });
  ipcMain.on('copy-text', (_event, text) => {
    clipboard.writeText(String(text || ''));
  });
});

app.on('window-all-closed', () => {
  // 托盘型工具：窗口都关掉也不退出，热键仍然有效
});

app.on('will-quit', () => {
  hotkey.unregisterAll();
  trayUi.destroy();
  settingsWindow.destroy();
  backendLauncher.stop(log);
});

function wireHotkey() {
  const accelerator = store.hotkey();
  const ok = hotkey.register(accelerator, toggleCapture);
  if (ok) {
    log(`[shibie] 热键 ${accelerator} 已就绪`);
  } else {
    log(`[shibie] 热键 ${accelerator} 注册失败：可能被其他程序占用`);
  }
}

function setupTray() {
  const tray = trayUi.show(trayOptions());
  if (tray) {
    const b = tray.getBounds();
    log(`[shibie] 托盘已就绪 bounds=${b.x},${b.y},${b.width}x${b.height}`);
  } else {
    log('[shibie] 托盘创建失败');
  }
}

function trayOptions() {
  return {
    presets: HOTKEY_PRESETS,
    current: hotkey.currentAccelerator() || store.hotkey(),
    onPick: changeHotkey,
    onTrigger: toggleCapture,
    onSettings: () => settingsWindow.open(),
    onQuit: () => app.quit(),
  };
}

function refreshTrayMenu() {
  trayUi.refresh(trayOptions());
}

/** 改键：注册成功才落盘；失败则把旧键注册回来，避免落进"一个热键都没有"的状态。 */
function changeHotkey(accelerator) {
  const previous = hotkey.currentAccelerator();
  const ok = hotkey.register(accelerator, toggleCapture);
  if (ok) {
    store.saveHotkey(accelerator);
    log(`[shibie] 热键已切换为 ${accelerator} 并写入配置`);
  } else {
    if (previous) {
      hotkey.register(previous, toggleCapture);
    }
    log(`[shibie] 热键 ${accelerator} 注册失败（可能被占用），已保留 ${previous || '原键'}`);
  }
  refreshTrayMenu();
  return ok;
}

async function toggleCapture() {
  log('[shibie] 热键触发');
  // 再按一次热键 = 退出框选（与 Esc 等价）
  if (overlayWindow) {
    closeOverlay();
    return;
  }
  try {
    lastShot = await capturePrimary();
  } catch (err) {
    log(`[shibie] 截屏失败：${err.message}`);
    return;
  }
  createOverlay();
}

function createOverlay() {
  const display = lastShot.display;
  const bounds = display.bounds;

  overlayWindow = new BrowserWindow({
    x: bounds.x,
    y: bounds.y,
    width: bounds.width,
    height: bounds.height,
    frame: false,
    transparent: true,
    backgroundColor: '#00000000',
    alwaysOnTop: true,
    resizable: false,
    movable: false,
    minimizable: false,
    maximizable: false,
    skipTaskbar: true,
    hasShadow: false,
    fullscreenable: false,
    show: false,
    webPreferences: {
      nodeIntegration: true,
      contextIsolation: false,
      sandbox: false,
      spellcheck: false,
    },
  });

  overlayWindow.setAlwaysOnTop(true, 'screen-saver');
  overlayWindow.setVisibleOnAllWorkspaces(true, { visibleOnFullScreen: true });
  overlayWindow.loadFile(path.join(__dirname, '..', 'overlay', 'index.html'));

  // 透明窗口的 ready-to-show 在 Windows 上不可靠，统一在加载完成后直接显示
  overlayWindow.webContents.on('did-finish-load', () => {
    if (!overlayWindow) return;
    overlayWindow.show();
    overlayWindow.focus();
    log('[shibie] 覆盖层已显示');
  });

  overlayWindow.on('closed', () => {
    overlayWindow = null;
    lastShot = null;
  });
}

function closeOverlay() {
  if (overlayWindow) {
    overlayWindow.close();
  }
}
