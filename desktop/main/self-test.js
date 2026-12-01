/**
 * 端到端自测入口（不参与正式启动，只在命令行手动跑）。
 * 作用：不依赖鼠标操作，验证 截屏 → 裁剪 → 调后端 → 坐标叠加 这条链路是否真的通。
 *
 * 运行：node_modules\electron\dist\electron.exe main\self-test.js
 * 结果同时写进 desktop\self-test.log，避免 GUI 进程的 stdout 读不到。
 */
const { app } = require('electron');
const fs = require('fs');
const path = require('path');

const { capturePrimary } = require('./services/capture');
const { recognizeRegion } = require('./ipc/handlers');

// 固定选区，模拟用户在屏幕左上区域拖出的框（DIP 坐标）
const REGION = { x: 120, y: 120, w: 1200, h: 700 };

const LOG = path.join(__dirname, '..', 'self-test.log');

function out(line) {
  const text = `[${new Date().toISOString()}] ${line}`;
  try {
    fs.appendFileSync(LOG, text + '\n', 'utf8');
  } catch {
    // 日志失败不影响判定
  }
  console.log(text);
}

app.whenReady().then(async () => {
  try {
    const shot = await capturePrimary();
    out(`SHOT=${shot.pixelWidth}x${shot.pixelHeight} bounds=${shot.display.bounds.width}x${shot.display.bounds.height} scale=${shot.display.scaleFactor}`);
    fs.writeFileSync(path.join(__dirname, '..', 'self-test-shot.png'), shot.image.toPNG());

    // 把"按缩放系数换算后"的裁剪结果单独存一份，用于确认框选的区域是否裁对了
    const scale = shot.display.scaleFactor || 1;
    const cropped = shot.image.crop({
      x: Math.round(REGION.x * scale),
      y: Math.round(REGION.y * scale),
      width: Math.round(REGION.w * scale),
      height: Math.round(REGION.h * scale),
    });
    fs.writeFileSync(path.join(__dirname, '..', 'crop-check.png'), cropped.toPNG());
    out(`CROP_SAVED=${cropped.getSize().width}x${cropped.getSize().height} expect=${Math.round(REGION.w * scale)}x${Math.round(REGION.h * scale)}`);

    const res = await recognizeRegion(shot, REGION);
    out(`RESULT hit=${res.hitCount} ms=${res.elapsedMs} sel=${JSON.stringify(res.sel)}`);
    out(`ITEMS=${JSON.stringify(res.items).slice(0, 600)}`);
  } catch (err) {
    out(`FAIL=${err.message}`);
  } finally {
    app.quit();
  }
});

app.on('window-all-closed', () => {
  // 自测进程由 app.quit() 收尾
});
