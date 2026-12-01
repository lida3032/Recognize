/** 业务层：托盘图标与菜单（退出入口 + 热键切换入口），不碰截屏、不碰识别。 */
const { Tray, Menu, nativeImage } = require('electron');
const path = require('path');

let tray = null;

/** 内部统一 Control+1，菜单上给人看的是 Ctrl+1。 */
function toDisplay(accelerator) {
  return String(accelerator || '').replace(/^Control\+/, 'Ctrl+');
}

function buildMenu(opts) {
  const { presets, current, onPick, onTrigger, onSettings, onQuit } = opts;
  return Menu.buildFromTemplate([
    { label: '立即框选识别', click: onTrigger },
    { label: '设置…', click: onSettings },
    { type: 'separator' },
    {
      label: `热键：${toDisplay(current)}`,
      submenu: presets.map((accelerator) => ({
        label: toDisplay(accelerator),
        type: 'radio',
        checked: accelerator === current,
        click: () => onPick(accelerator),
      })),
    },
    { type: 'separator' },
    { label: '退出', click: onQuit },
  ]);
}

function show(opts) {
  if (tray) {
    refresh(opts);
    return tray;
  }
  const iconPath = path.join(__dirname, '..', '..', 'resources', 'tray.png');
  const image = nativeImage.createFromPath(iconPath);
  tray = new Tray(image.isEmpty() ? nativeImage.createEmpty() : image);
  tray.setToolTip('我在识别 · 热键框选屏幕');
  refresh(opts);
  return tray;
}

function refresh(opts) {
  if (!tray) {
    return;
  }
  tray.setContextMenu(buildMenu(opts));
}

function destroy() {
  if (tray) {
    tray.destroy();
    tray = null;
  }
}

module.exports = { show, refresh, destroy, buildMenu };
