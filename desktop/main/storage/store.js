const fs = require('fs');
const path = require('path');
const { app } = require('electron');

/** 数据层：桌面端唯一持久化项——热键值。不存截图、不存识别结果。 */
function file() {
  return path.join(app.getPath('userData'), 'settings.json');
}

function read() {
  try {
    return JSON.parse(fs.readFileSync(file(), 'utf8'));
  } catch {
    return {};
  }
}

function patch(next) {
  const merged = { ...read(), ...next };
  fs.writeFileSync(file(), JSON.stringify(merged, null, 2), 'utf8');
  return merged;
}

module.exports = {
  hotkey: () => read().hotkey || 'Control+1',
  saveHotkey: (accelerator) => patch({ hotkey: accelerator }),
};
