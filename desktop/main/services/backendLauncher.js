/**
 * 便携版后端自启：exe 同级存在 server\*.jar 与 resources\jre\bin\java.exe 时，自己把 8080 拉起来。
 * 源码 / cmd 运行时这两样都不在，直接放行，仍由 scripts\start-all.ps1 负责。
 */
const { spawn } = require('child_process');
const fs = require('fs');
const path = require('path');

let child = null;

function portable() {
  const res = process.resourcesPath;
  const root = path.dirname(res);
  const jarDir = path.join(root, 'server');
  const java = path.join(res, 'jre', 'bin', 'java.exe');
  if (!fs.existsSync(java) || !fs.existsSync(jarDir)) {
    return null;
  }
  let jars = [];
  try {
    jars = fs.readdirSync(jarDir).filter((f) => f.toLowerCase().endsWith('.jar'));
  } catch {
    return null;
  }
  if (!jars.length) {
    return null;
  }
  return { root, jarDir, java, jar: path.join(jarDir, jars[0]) };
}

function sleep(ms) {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

async function up() {
  try {
    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), 1500);
    const res = await fetch('http://127.0.0.1:8080/api/config', { signal: controller.signal });
    clearTimeout(timer);
    return !!(res && res.ok);
  } catch {
    return false;
  }
}

/**
 * @returns {{ok:boolean, started:boolean, portable:boolean}} portable=true 表示这是便携版
 */
async function ensure(log) {
  const p = portable();
  if (!p) {
    log('[shibie] 非便携版：后端交给启动脚本');
    return { ok: true, started: false, portable: false };
  }
  if (await up()) {
    log('[shibie] 后端已在运行（8080），不再重复启动');
    return { ok: true, started: false, portable: true };
  }

  const dataDir = path.join(p.root, 'data');
  try {
    fs.mkdirSync(dataDir, { recursive: true });
  } catch {
    // 数据目录建不出来就退回不写日志
  }
  let fd = null;
  try {
    fd = fs.openSync(path.join(dataDir, 'backend.log'), 'a');
  } catch {
    fd = null;
  }

  try {
    child = spawn(p.java, ['-Dfile.encoding=UTF-8', '-jar', p.jar], {
      cwd: p.jarDir,
      windowsHide: true,
      stdio: ['ignore', fd === null ? 'ignore' : fd, fd === null ? 'ignore' : fd],
    });
    log(`[shibie] 已启动后端 pid=${child.pid} jar=${p.jar}`);
  } catch (err) {
    log(`[shibie] 后端启动失败：${err.message}`);
    return { ok: false, started: false, portable: true };
  }

  for (let i = 0; i < 90; i += 1) {
    if (await up()) {
      log(`[shibie] 后端就绪，用时 ${i + 1} 秒`);
      return { ok: true, started: true, portable: true };
    }
    if (child && child.exitCode !== null) {
      log('[shibie] 后端进程提前退出，看 data\\backend.log');
      return { ok: false, started: true, portable: true };
    }
    await sleep(1000);
  }
  log('[shibie] 后端 90 秒内未就绪');
  return { ok: false, started: true, portable: true };
}

/** 只关自己起的那个，别动用户已经开着的后端。 */
function stop(log) {
  if (!child) {
    return;
  }
  const target = child;
  child = null;
  const pid = target.pid;
  try {
    target.kill();
  } catch {
    // 已经退出就跳过
  }
  try {
    spawn('taskkill', ['/pid', String(pid), '/f', '/t'], { windowsHide: true, stdio: 'ignore' });
  } catch {
    // 兜底失败不影响退出
  }
  log(`[shibie] 已停止本次启动的后端 pid=${pid}`);
}

module.exports = { ensure, stop, portable };
