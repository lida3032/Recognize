const { contextBridge, ipcRenderer } = require('electron');

/**
 * 设置窗口的桥接层：页面里不直连后端、也不碰 Node，
 * 所有读写与热键切换都经主进程，避免 CORS 与权限问题。
 */
contextBridge.exposeInMainWorld('wozaiSettings', {
  getConfig: () => ipcRenderer.invoke('settings:get'),
  saveConfig: (payload) => ipcRenderer.invoke('settings:save', payload),
  templates: () => ipcRenderer.invoke('settings:templates'),
  presets: () => ipcRenderer.invoke('settings:presets'),
  close: () => ipcRenderer.send('settings:close'),
});
