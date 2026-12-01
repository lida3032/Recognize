const { globalShortcut } = require('electron');

/** 业务层：全局热键的注册与注销，不碰持久化、不碰截屏。 */
let current = null;

function register(accelerator, handler) {
  globalShortcut.unregisterAll();
  const ok = globalShortcut.register(accelerator, handler);
  if (ok) {
    current = accelerator;
  }
  return ok;
}

function unregisterAll() {
  globalShortcut.unregisterAll();
  current = null;
}

function currentAccelerator() {
  return current;
}

module.exports = { register, unregisterAll, currentAccelerator };
