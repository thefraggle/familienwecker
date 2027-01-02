#!/usr/bin/env node
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import zlib from 'node:zlib';
import { spawn } from 'node:child_process';
import { fileURLToPath, pathToFileURL } from 'node:url';
import {
  REPO_ROOT,
  ANDROID_LOCALE_TO_BASE,
  IOS_LOCALE_TO_BASE,
  BASE_LANG_COPY,
  loadAndroidStrings,
  getLocalizedWeekdays,
  getLocalizedLongDate,
  getLocalizedShortDate,
} from './store_screenshot_copy.mjs';

const PNG_SIG = Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]);

function assertSafeOutputPath(targetPath) {
  const resolved = path.resolve(targetPath);
  const allowedRoots = [path.resolve(REPO_ROOT), path.resolve(os.tmpdir()), '/tmp', '/private/tmp'];
  const ok = allowedRoots.some((base) => resolved === base || resolved.startsWith(base + path.sep));
  if (!ok) {
    throw new Error(`Output path outside allowed directories: ${targetPath}`);
  }
  return resolved;
}

function makePngChunk(type, data) {
  const len = Buffer.alloc(4);
  len.writeUInt32BE(data.length, 0);
  const typeBuf = Buffer.from(type, 'ascii');
  const crcBuf = Buffer.alloc(4);
  const crc = zlib.crc32(Buffer.concat([typeBuf, data])) >>> 0;
  crcBuf.writeUInt32BE(crc, 0);
  return Buffer.concat([len, typeBuf, data, crcBuf]);
}

function paethPredictor(a, b, c) {
  const p = a + b - c;
  const pa = Math.abs(p - a);
  const pb = Math.abs(p - b);
  const pc = Math.abs(p - c);
  if (pa <= pb && pa <= pc) return a;
  if (pb <= pc) return b;
  return c;
}

/**
 * Converts a 32-bit RGBA PNG (colorType 6) into a 24-bit RGB PNG (colorType 2)
 * without an alpha channel, required by Google Play Console and App Store Connect.
 */
export function rgbaPngToRgbPng(pngBuffer) {
  if (!pngBuffer.subarray(0, 8).equals(PNG_SIG)) {
    throw new Error('Invalid PNG signature');
  }

  let offset = 8;
  let width = 0;
  let height = 0;
  let bitDepth = 0;
  let colorType = -1;
  const idatParts = [];

  while (offset < pngBuffer.length) {
    const length = pngBuffer.readUInt32BE(offset);
    const type = pngBuffer.subarray(offset + 4, offset + 8).toString('ascii');
    const data = pngBuffer.subarray(offset + 8, offset + 8 + length);
    if (type === 'IHDR') {
      width = data.readUInt32BE(0);
      height = data.readUInt32BE(4);
      bitDepth = data[8];
      colorType = data[9];
    } else if (type === 'IDAT') {
      idatParts.push(data);
    } else if (type === 'IEND') {
      break;
    }
    offset += 12 + length;
  }

  if (colorType === 2) {
    return pngBuffer;
  }
  if (colorType !== 6 || bitDepth !== 8) {
    throw new Error(`Unsupported PNG format (colorType=${colorType}, bitDepth=${bitDepth})`);
  }

  const raw = zlib.inflateSync(Buffer.concat(idatParts));
  const bpp = 4;
  const srcStride = width * bpp;
  const dstStride = width * 3 + 1;
  const outRaw = Buffer.alloc(height * dstStride);

  let prevRow = Buffer.alloc(srcStride);
  for (let y = 0; y < height; y += 1) {
    const rowStart = y * (srcStride + 1);
    const filter = raw[rowStart];
    const curRow = Buffer.alloc(srcStride);

    for (let i = 0; i < srcStride; i += 1) {
      const x = raw[rowStart + 1 + i];
      const a = i >= bpp ? curRow[i - bpp] : 0;
      const b = prevRow[i];
      const c = i >= bpp ? prevRow[i - bpp] : 0;
      let val;
      if (filter === 0) val = x;
      else if (filter === 1) val = (x + a) & 0xff;
      else if (filter === 2) val = (x + b) & 0xff;
      else if (filter === 3) val = (x + ((a + b) >> 1)) & 0xff;
      else if (filter === 4) val = (x + paethPredictor(a, b, c)) & 0xff;
      else throw new Error(`Unsupported PNG filter type ${filter}`);
      curRow[i] = val;
    }

    const outRowOffset = y * dstStride;
    outRaw[outRowOffset] = 0;
    for (let px = 0; px < width; px += 1) {
      const s = px * 4;
      const d = outRowOffset + 1 + px * 3;
      outRaw[d] = curRow[s];
      outRaw[d + 1] = curRow[s + 1];
      outRaw[d + 2] = curRow[s + 2];
    }
    prevRow = curRow;
  }

  const ihdr = Buffer.alloc(13);
  ihdr.writeUInt32BE(width, 0);
  ihdr.writeUInt32BE(height, 4);
  ihdr[8] = 8;
  ihdr[9] = 2;
  ihdr[10] = 0;
  ihdr[11] = 0;
  ihdr[12] = 0;

  const compressed = zlib.deflateSync(outRaw, { level: 6 });
  return Buffer.concat([
    PNG_SIG,
    makePngChunk('IHDR', ihdr),
    makePngChunk('IDAT', compressed),
    makePngChunk('IEND', Buffer.alloc(0)),
  ]);
}

function findChromeBinary() {
  const candidates = [
    process.env.CHROME_PATH,
    '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome',
    '/usr/bin/google-chrome',
    '/usr/bin/google-chrome-stable',
    '/usr/bin/chromium-browser',
    '/usr/bin/chromium',
  ].filter(Boolean);
  for (const bin of candidates) {
    if (fs.existsSync(bin)) return bin;
  }
  throw new Error(`No Chrome/Chromium binary found. Checked: ${candidates.join(', ')}`);
}

export async function cleanupChromeSession({ ws, send, proc, userDataDir }) {
  if (send && ws && ws.readyState === WebSocket.OPEN) {
    try {
      await Promise.race([
        send('Browser.close'),
        new Promise((r) => setTimeout(r, 800)),
      ]);
    } catch {}
  }
  try {
    if (ws && ws.readyState === WebSocket.OPEN) ws.close();
  } catch {}

  if (proc && proc.exitCode === null && proc.signalCode === null) {
    await new Promise((resolve) => {
      let settled = false;
      const done = () => {
        if (settled) return;
        settled = true;
        clearTimeout(killTimer);
        clearTimeout(giveUpTimer);
        resolve();
      };
      proc.once('exit', done);
      try {
        proc.kill('SIGTERM');
      } catch {}
      const killTimer = setTimeout(() => {
        try {
          if (proc.exitCode === null && proc.signalCode === null) proc.kill('SIGKILL');
        } catch {}
      }, 1500);
      const giveUpTimer = setTimeout(done, 3000);
    });
  }

  if (userDataDir) {
    try {
      fs.rmSync(userDataDir, { recursive: true, force: true, maxRetries: 10, retryDelay: 100 });
    } catch (err) {
      console.warn(`Warning: could not remove temp Chrome dir ${userDataDir}: ${err.message}`);
    }
  }
}

async function createChromeRenderer() {
  const chromeBin = findChromeBinary();
  const userDataDir = fs.mkdtempSync(path.join(os.tmpdir(), 'famwake-chrome-'));
  const shellHtmlPath = path.join(userDataDir, 'shell.html');

  const fontDirUrl = pathToFileURL(path.join(REPO_ROOT, 'app', 'src', 'main', 'res', 'font')).href;
  fs.writeFileSync(
    shellHtmlPath,
    `<!DOCTYPE html>
<html>
<head>
<meta charset="utf-8">
<style>
  @font-face { font-family: 'Nunito'; src: url('${fontDirUrl}/nunito_regular.ttf') format('truetype'); font-weight: 400; }
  @font-face { font-family: 'Nunito'; src: url('${fontDirUrl}/nunito_semibold.ttf') format('truetype'); font-weight: 600; }
  @font-face { font-family: 'Nunito'; src: url('${fontDirUrl}/nunito_bold.ttf') format('truetype'); font-weight: 700; }
  @font-face { font-family: 'Nunito'; src: url('${fontDirUrl}/nunito_extrabold.ttf') format('truetype'); font-weight: 800; }
  @font-face { font-family: 'Nunito'; src: url('${fontDirUrl}/nunito_black.ttf') format('truetype'); font-weight: 900; }
  * { box-sizing: border-box; margin: 0; padding: 0; }
  html, body {
    width: 100%;
    height: 100%;
    overflow: hidden;
    background: #06182E;
    font-family: 'Nunito', -apple-system, BlinkMacSystemFont, 'Noto Sans', 'Noto Sans CJK JP', 'Noto Sans CJK SC', 'Noto Sans CJK KR', 'Noto Sans Devanagari', 'Noto Sans Bengali', sans-serif;
    -webkit-font-smoothing: antialiased;
  }
  #stage { width: 100%; height: 100%; }
</style>
</head>
<body>
<div id="stage"></div>
<script>
  window.renderStage = async (html) => {
    const stage = document.getElementById('stage');
    stage.innerHTML = html;
    const copy = stage.querySelector('.copy-block');
    const phone = stage.querySelector('.phone-wrap');
    if (copy && phone) {
      const hEl = copy.querySelector('.headline');
      const sEl = copy.querySelector('.subtitle');
      const baseH = hEl ? parseFloat(getComputedStyle(hEl).fontSize) : 0;
      const baseS = sEl ? parseFloat(getComputedStyle(sEl).fontSize) : 0;
      const isBottom = copy.classList.contains('bottom');
      let scale = 1.0;
      const hasEnoughGap = () => {
        const cr = copy.getBoundingClientRect();
        const pr = phone.getBoundingClientRect();
        return isBottom ? (cr.top - pr.bottom) >= 24 : (pr.top - cr.bottom) >= 28;
      };
      while (!hasEnoughGap() && scale > 0.60) {
        scale -= 0.04;
        if (hEl) hEl.style.fontSize = (baseH * scale).toFixed(1) + 'px';
        if (sEl) sEl.style.fontSize = (baseS * Math.max(0.72, scale)).toFixed(1) + 'px';
      }
      if (!hasEnoughGap()) {
        throw new Error('Copy block overlaps phone frame after auto-fit');
      }
    }
    await new Promise((r) => requestAnimationFrame(() => requestAnimationFrame(r)));
  };
</script>
</body>
</html>`,
    'utf8'
  );

  const proc = spawn(
    chromeBin,
    [
      '--headless=new',
      '--no-sandbox',
      '--disable-gpu',
      '--disable-dev-shm-usage',
      '--hide-scrollbars',
      '--force-device-scale-factor=1',
      '--remote-debugging-port=0',
      `--user-data-dir=${userDataDir}`,
      'about:blank',
    ],
    { stdio: ['ignore', 'ignore', 'pipe'] }
  );

  let ws;
  try {
    const port = await new Promise((resolve, reject) => {
      let stderrBuf = '';
      const timer = setTimeout(() => {
        reject(new Error(`Chrome DevTools port timeout. stderr:\n${stderrBuf}`));
      }, 15000);
      proc.stderr.on('data', (chunk) => {
        stderrBuf += chunk.toString('utf8');
        const m = stderrBuf.match(/DevTools listening on ws:\/\/127\.0\.0\.1:(\d+)\//);
        if (m) {
          clearTimeout(timer);
          resolve(Number(m[1]));
        }
      });
      proc.once('exit', (code) => {
        clearTimeout(timer);
        reject(new Error(`Chrome exited early (${code}). stderr:\n${stderrBuf}`));
      });
    });

    const targetsRes = await fetch(`http://127.0.0.1:${port}/json/list`);
    const targets = await targetsRes.json();
    const pageTarget = targets.find((t) => t.type === 'page') || targets[0];
    if (!pageTarget?.webSocketDebuggerUrl) {
      throw new Error('No page target found in Chrome DevTools');
    }

    ws = new WebSocket(pageTarget.webSocketDebuggerUrl);
    await new Promise((resolve, reject) => {
      ws.addEventListener('open', resolve, { once: true });
      ws.addEventListener('error', reject, { once: true });
    });

    let nextId = 1;
    const pending = new Map();
    const eventWaiters = new Map();
    ws.addEventListener('message', (ev) => {
      const msg = JSON.parse(String(ev.data));
      if (msg.id && pending.has(msg.id)) {
        const { resolve, reject } = pending.get(msg.id);
        pending.delete(msg.id);
        if (msg.error) reject(new Error(`CDP ${msg.error.message}`));
        else resolve(msg.result);
      } else if (msg.method && eventWaiters.has(msg.method)) {
        const list = eventWaiters.get(msg.method);
        eventWaiters.delete(msg.method);
        for (const fn of list) fn(msg.params);
      }
    });

    const send = (method, params = {}) =>
      new Promise((resolve, reject) => {
        const id = nextId++;
        pending.set(id, { resolve, reject });
        ws.send(JSON.stringify({ id, method, params }));
      });

    const waitForEvent = (method) =>
      new Promise((resolve) => {
        const list = eventWaiters.get(method) || [];
        list.push(resolve);
        eventWaiters.set(method, list);
      });

    await send('Page.enable');
    await send('Runtime.enable');
    const loaded = waitForEvent('Page.loadEventFired');
    await send('Page.navigate', { url: pathToFileURL(shellHtmlPath).href });
    await loaded;
    await send('Runtime.evaluate', { expression: 'document.fonts.ready', awaitPromise: true });

    let currentW = 0;
    let currentH = 0;

    return {
      async render(html, width, height, outPath) {
        if (width !== currentW || height !== currentH) {
          await send('Emulation.setDeviceMetricsOverride', {
            width,
            height,
            deviceScaleFactor: 1,
            mobile: false,
          });
          currentW = width;
          currentH = height;
        }
        await send('Runtime.evaluate', {
          expression: `window.renderStage(${JSON.stringify(html)})`,
          awaitPromise: true,
        });
        const { data } = await send('Page.captureScreenshot', {
          format: 'png',
          clip: { x: 0, y: 0, width, height, scale: 1 },
        });
        const rgbBuffer = rgbaPngToRgbPng(Buffer.from(data, 'base64'));
        const safeOutPath = assertSafeOutputPath(outPath);
        fs.mkdirSync(path.dirname(safeOutPath), { recursive: true });
        fs.writeFileSync(safeOutPath, rgbBuffer);
      },
      async close() {
        await cleanupChromeSession({ ws, send, proc, userDataDir });
      },
    };
  } catch (err) {
    await cleanupChromeSession({ ws, proc, userDataDir });
    throw err;
  }
}

const AVATAR_PALETTE = [
  '#B53543', '#A84D17', '#8A6200', '#2E6E36', '#176E6E',
  '#1E608A', '#30539E', '#60409E', '#883885', '#AD3262',
];

function avatarColorForName(name) {
  let h = 5381 >>> 0;
  for (const ch of name) {
    const cp = ch.codePointAt(0);
    h = (((h << 5) + h) + cp) >>> 0;
  }
  return AVATAR_PALETTE[h % AVATAR_PALETTE.length];
}

function initialsForName(name) {
  const words = name.trim().split(/\s+/).filter(Boolean);
  if (words.length === 0) return '?';
  if (words.length === 1) return [...words[0]].slice(0, 2).join('').toUpperCase();
  return (`${[...words[0]][0]}${[...words[1]][0]}`).toUpperCase();
}

function esc(str) {
  return String(str)
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;');
}

function cleanMemberStatus(str) {
  return String(str || '').replace(/[()（）]/g, '').trim();
}

const PANDA_MASCOT_URL = pathToFileURL(path.join(REPO_ROOT, 'distribution', 'assets', 'icons', 'panda_mascot.png')).href;

function commonStyles(isIos) {
  return `<style>
    .canvas {
      position: relative;
      width: 100%;
      height: 100%;
      overflow: hidden;
      background:
        radial-gradient(circle at 88% 82%, rgba(255, 225, 140, 0.96) 0%, rgba(249, 188, 100, 0.84) 26%, rgba(235, 150, 75, 0.56) 48%, rgba(16, 42, 70, 0) 74%),
        radial-gradient(circle at 12% 72%, rgba(200, 109, 50, 0.52) 0%, rgba(16, 42, 70, 0) 54%),
        linear-gradient(162deg, #06182E 0%, #102A46 38%, #21405C 62%, #C86D32 100%);
      color: #FFFFFF;
      display: flex;
      flex-direction: column;
    }
    .copy-block {
      width: 100%;
      padding: ${isIos ? '122px 92px 0 92px' : '102px 80px 0 80px'};
      z-index: 3;
    }
    .copy-block.bottom {
      padding: ${isIos ? '0 92px 86px 92px' : '0 80px 58px 80px'};
      margin-top: auto;
    }
    .headline {
      font-size: ${isIos ? '104px' : '88px'};
      line-height: 1.14;
      font-weight: 800;
      letter-spacing: -0.015em;
      color: #FF9248;
      white-space: pre-line;
    }
    .subtitle {
      margin-top: ${isIos ? '24px' : '20px'};
      font-size: ${isIos ? '48px' : '40px'};
      line-height: 1.34;
      font-weight: 600;
      color: rgba(246, 250, 255, 0.95);
      white-space: pre-line;
      max-width: ${isIos ? '1040px' : '880px'};
    }
    .phone-wrap {
      position: absolute;
      z-index: 2;
      left: 50%;
      transform: translateX(-50%);
      width: ${isIos ? '1064px' : '900px'};
      height: ${isIos ? '2200px' : '1860px'};
      border-radius: ${isIos ? '118px' : '86px'};
      background: linear-gradient(145deg, #2E343D 0%, #14181F 55%, #232830 100%);
      padding: ${isIos ? '22px' : '18px'};
      box-shadow: 0 40px 90px rgba(6, 16, 30, 0.48), 0 0 0 2px rgba(255, 255, 255, 0.14);
    }
    .phone-wrap.pos-bottom {
      top: ${isIos ? '640px' : '506px'};
    }
    .phone-wrap.pos-top {
      top: ${isIos ? '-265px' : '-210px'};
    }
    .phone-screen {
      width: 100%;
      height: 100%;
      border-radius: ${isIos ? '96px' : '68px'};
      background: #F0F4F8;
      overflow: hidden;
      display: flex;
      flex-direction: column;
      position: relative;
      color: #080C11;
    }
    .phone-screen.ringing {
      background: linear-gradient(180deg, #2D1B69 0%, #6B3FA0 52%, #FFB347 100%);
      color: #FFFFFF;
    }
    .status-bar {
      height: ${isIos ? '94px' : '76px'};
      padding: ${isIos ? '28px 54px 0 54px' : '20px 42px 0 42px'};
      display: flex;
      align-items: center;
      justify-content: space-between;
      font-size: ${isIos ? '27px' : '22px'};
      font-weight: 700;
      color: #080C11;
      position: relative;
      flex-shrink: 0;
    }
    .dynamic-island {
      position: absolute;
      left: 50%;
      top: 22px;
      transform: translateX(-50%);
      width: 210px;
      height: 54px;
      border-radius: 28px;
      background: #000000;
    }
    .punch-hole {
      position: absolute;
      left: 50%;
      top: 20px;
      transform: translateX(-50%);
      width: 28px;
      height: 28px;
      border-radius: 50%;
      background: #000000;
      box-shadow: 0 0 0 2px rgba(120, 130, 145, 0.35);
    }
    .status-icons { display: flex; align-items: center; gap: 10px; }
    .app-body {
      flex: 1;
      padding: ${isIos ? '16px 36px 42px 36px' : '12px 30px 28px 30px'};
      display: flex;
      flex-direction: column;
      gap: ${isIos ? '20px' : '16px'};
    }
    .top-bar {
      display: flex;
      align-items: center;
      justify-content: space-between;
      padding: 4px 2px;
    }
    .brand-title {
      font-size: ${isIos ? '40px' : '34px'};
      font-weight: 800;
      color: #080C11;
      letter-spacing: -0.01em;
    }
    .brand-title span { font-weight: 400; color: #161F2A; }
    .screen-title {
      font-size: ${isIos ? '34px' : '29px'};
      font-weight: 800;
      color: #080C11;
    }
    .icon-btn {
      width: ${isIos ? '64px' : '54px'};
      height: ${isIos ? '64px' : '54px'};
      border-radius: 50%;
      background: #FFFFFF;
      border: 1px solid rgba(78, 101, 124, 0.22);
      box-shadow: 0 3px 10px rgba(8, 12, 17, 0.06);
      display: flex;
      align-items: center;
      justify-content: center;
      color: #161F2A;
      font-size: ${isIos ? '28px' : '24px'};
    }
    .card {
      background: #FFFFFF;
      border: 1px solid rgba(78, 101, 124, 0.22);
      box-shadow: 0 3px 10px rgba(8, 12, 17, 0.06);
      border-radius: ${isIos ? '30px' : '26px'};
      padding: ${isIos ? '24px 26px' : '19px 22px'};
    }
    .card-muted {
      background: #E8F0F8;
      border: 1px solid rgba(78, 101, 124, 0.20);
      border-radius: ${isIos ? '24px' : '20px'};
      padding: ${isIos ? '18px 22px' : '15px 18px'};
    }
    .row-between {
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: 14px;
    }
    .row { display: flex; align-items: center; gap: 10px; }
    .section-h {
      font-size: ${isIos ? '34px' : '29px'};
      font-weight: 900;
      color: #080C11;
      margin-top: 2px;
    }
    .card-title {
      font-size: ${isIos ? '30px' : '25px'};
      font-weight: 800;
      color: #080C11;
    }
    .card-sub {
      font-size: ${isIos ? '23px' : '19px'};
      color: #3B4C5E;
      margin-top: 3px;
    }
    .toggle {
      width: ${isIos ? '86px' : '76px'};
      height: ${isIos ? '50px' : '44px'};
      border-radius: 999px;
      background: #2E7D52;
      padding: 4px;
      display: flex;
      justify-content: flex-end;
      align-items: center;
      flex-shrink: 0;
    }
    .toggle.off {
      background: #CBD5E1;
      justify-content: flex-start;
    }
    .toggle-knob {
      width: ${isIos ? '42px' : '36px'};
      height: ${isIos ? '42px' : '36px'};
      border-radius: 50%;
      background: #FFFFFF;
      box-shadow: 0 2px 6px rgba(0, 0, 0, 0.22);
    }
    .day-row { display: flex; justify-content: space-between; gap: 10px; }
    .day-pill {
      flex: 1;
      height: ${isIos ? '68px' : '58px'};
      border-radius: 50%;
      background: #E2EAF2;
      border: 1px solid rgba(78, 101, 124, 0.20);
      display: flex;
      align-items: center;
      justify-content: center;
      font-size: ${isIos ? '22px' : '19px'};
      font-weight: 800;
      color: #3B4C5E;
    }
    .day-pill.active {
      background: #161F2A;
      color: #FFFFFF;
      border-color: #161F2A;
    }
    .day-chip-row { display: flex; gap: 8px; }
    .day-chip {
      flex: 1;
      height: ${isIos ? '54px' : '46px'};
      border-radius: 14px;
      background: #E8F0F8;
      border: 1px solid rgba(78, 101, 124, 0.22);
      display: flex;
      align-items: center;
      justify-content: center;
      font-size: ${isIos ? '21px' : '17px'};
      font-weight: 700;
      color: #3B4C5E;
    }
    .day-chip.active {
      background: #161F2A;
      color: #FFFFFF;
      border-color: #161F2A;
    }
    .slot-card {
      background: #FFFFFF;
      border: 1px solid rgba(78, 101, 124, 0.22);
      box-shadow: 0 3px 10px rgba(8, 12, 17, 0.06);
      border-radius: ${isIos ? '24px' : '20px'};
      padding: ${isIos ? '20px 24px' : '16px 20px'};
    }
    .slot-card.me {
      background: #EBF1F7;
      border: 1.5px solid rgba(22, 31, 42, 0.30);
    }
    .slot-line {
      margin-top: 6px;
      font-size: ${isIos ? '23px' : '19px'};
      font-weight: 600;
      color: #3B4C5E;
      display: flex;
      align-items: center;
      gap: 8px;
    }
    .you-badge {
      padding: 3px 10px;
      border-radius: 8px;
      background: rgba(22, 31, 42, 0.10);
      color: #161F2A;
      font-size: ${isIos ? '19px' : '16px'};
      font-weight: 800;
    }
    .buffer-line {
      display: flex;
      align-items: center;
      gap: 10px;
      color: #4E657C;
      font-size: ${isIos ? '19px' : '16px'};
      font-weight: 700;
      padding: 0 8px;
    }
    .buffer-line::before, .buffer-line::after {
      content: '';
      flex: 1;
      height: 1px;
      background: rgba(78, 101, 124, 0.22);
    }
    .primary-btn {
      width: 100%;
      height: ${isIos ? '76px' : '64px'};
      border-radius: 16px;
      background: #161F2A;
      color: #FFFFFF;
      display: flex;
      align-items: center;
      justify-content: center;
      gap: 10px;
      font-size: ${isIos ? '26px' : '21px'};
      font-weight: 800;
    }
    .mint-btn {
      width: 100%;
      height: ${isIos ? '76px' : '64px'};
      border-radius: 16px;
      background: #CCEEDB;
      color: #0A2E1A;
      border: 1px solid rgba(46, 125, 82, 0.25);
      display: flex;
      align-items: center;
      justify-content: center;
      gap: 10px;
      font-size: ${isIos ? '26px' : '21px'};
      font-weight: 800;
    }
    .outline-btn {
      width: 100%;
      height: ${isIos ? '68px' : '56px'};
      border-radius: 14px;
      background: #FFFFFF;
      border: 1.5px solid rgba(78, 101, 124, 0.35);
      color: #161F2A;
      display: flex;
      align-items: center;
      justify-content: center;
      gap: 10px;
      font-size: ${isIos ? '24px' : '20px'};
      font-weight: 700;
    }
    .outline-pill {
      padding: 10px 16px;
      border-radius: 12px;
      border: 1.5px solid rgba(78, 101, 124, 0.35);
      color: #161F2A;
      font-size: ${isIos ? '21px' : '17px'};
      font-weight: 700;
      white-space: nowrap;
      background: #FFFFFF;
    }
    .avatar {
      width: ${isIos ? '64px' : '54px'};
      height: ${isIos ? '64px' : '54px'};
      border-radius: 50%;
      display: flex;
      align-items: center;
      justify-content: center;
      color: #FFFFFF;
      font-weight: 800;
      font-size: ${isIos ? '24px' : '20px'};
      flex-shrink: 0;
    }
    .divider {
      height: 1px;
      background: rgba(78, 101, 124, 0.16);
      margin: ${isIos ? '12px 0' : '9px 0'};
    }
    .time-pill {
      padding: 8px 18px;
      border-radius: 999px;
      background: #E8F0F8;
      color: #080C11;
      border: 1px solid rgba(78, 101, 124, 0.22);
      font-size: ${isIos ? '24px' : '20px'};
      font-weight: 800;
    }
    .stepper { display: flex; align-items: center; gap: 14px; }
    .step-btn {
      width: ${isIos ? '46px' : '38px'};
      height: ${isIos ? '46px' : '38px'};
      border-radius: 50%;
      background: #E8F0F8;
      color: #161F2A;
      border: 1px solid rgba(78, 101, 124, 0.25);
      display: flex;
      align-items: center;
      justify-content: center;
      font-weight: 900;
      font-size: ${isIos ? '26px' : '22px'};
    }
    .push-banner {
      background: rgba(255, 255, 255, 0.96);
      border: 1px solid rgba(78, 101, 124, 0.25);
      box-shadow: 0 12px 28px rgba(8, 12, 17, 0.14);
      border-radius: ${isIos ? '28px' : '24px'};
      padding: ${isIos ? '18px 22px' : '15px 18px'};
      display: flex;
      align-items: center;
      gap: 14px;
    }
    .push-icon {
      width: ${isIos ? '56px' : '46px'};
      height: ${isIos ? '56px' : '46px'};
      border-radius: 14px;
      background: #161F2A;
      color: #FF9248;
      display: flex;
      align-items: center;
      justify-content: center;
      font-size: ${isIos ? '28px' : '23px'};
      flex-shrink: 0;
    }
    .seg-row {
      display: flex;
      background: #E8F0F8;
      border-radius: 14px;
      padding: 4px;
      gap: 4px;
      margin-top: 10px;
    }
    .seg-item {
      flex: 1;
      text-align: center;
      padding: ${isIos ? '11px 8px' : '9px 6px'};
      border-radius: 10px;
      font-size: ${isIos ? '21px' : '17px'};
      font-weight: 700;
      color: #3B4C5E;
    }
    .seg-item.active {
      background: #FFFFFF;
      color: #080C11;
      box-shadow: 0 2px 6px rgba(8, 12, 17, 0.10);
    }
    .fab-stack {
      position: absolute;
      right: ${isIos ? '40px' : '32px'};
      bottom: ${isIos ? '620px' : '500px'};
      display: flex;
      flex-direction: column;
      align-items: flex-end;
      gap: 12px;
    }
    .bottom-scrim {
      position: absolute;
      left: 0;
      right: 0;
      bottom: 0;
      height: 46%;
      background: linear-gradient(180deg, rgba(6, 24, 46, 0) 0%, rgba(6, 24, 46, 0.78) 56%, rgba(6, 24, 46, 0.92) 100%);
      pointer-events: none;
      z-index: 1;
    }
    .fab-small {
      width: ${isIos ? '64px' : '54px'};
      height: ${isIos ? '64px' : '54px'};
      border-radius: 16px;
      background: #CCEEDB;
      color: #0A2E1A;
      box-shadow: 0 6px 16px rgba(8, 12, 17, 0.16);
      display: flex;
      align-items: center;
      justify-content: center;
      font-size: ${isIos ? '26px' : '22px'};
      font-weight: 800;
    }
    .fab-main {
      width: ${isIos ? '82px' : '68px'};
      height: ${isIos ? '82px' : '68px'};
      border-radius: 20px;
      background: #161F2A;
      color: #FFFFFF;
      box-shadow: 0 8px 20px rgba(8, 12, 17, 0.22);
      display: flex;
      align-items: center;
      justify-content: center;
      font-size: ${isIos ? '40px' : '34px'};
      font-weight: 600;
    }
  </style>`;
}

function statusBarHtml(isIos, lightText = false) {
  const col = lightText ? '#FFFFFF' : '#080C11';
  return `<div class="status-bar" style="color:${col}">
    <span>${isIos ? '9:41' : '07:00'}</span>
    ${isIos ? '<div class="dynamic-island"></div>' : '<div class="punch-hole"></div>'}
    <div class="status-icons">
      <svg width="24" height="16" viewBox="0 0 24 16"><rect x="1" y="10" width="3" height="5" rx="1" fill="${col}"/><rect x="6" y="7" width="3" height="8" rx="1" fill="${col}"/><rect x="11" y="4" width="3" height="11" rx="1" fill="${col}"/><rect x="16" y="1" width="3" height="14" rx="1" fill="${col}"/></svg>
      <svg width="28" height="15" viewBox="0 0 28 15"><rect x="1" y="1" width="23" height="13" rx="3.5" stroke="${col}" stroke-width="2" fill="none"/><rect x="3.5" y="3.5" width="17" height="8" rx="1.5" fill="${col}"/><rect x="25" y="4.5" width="2" height="6" rx="1" fill="${col}"/></svg>
    </div>
  </div>`;
}

function renderSlideScreen(slideIndex, ctx) {
  const { isIos, s, fmt, copy, weekdays, baseLang } = ctx;
  const [mMom, mDad, mLeo, mMia] = copy.members;
  const min5 = fmt('minutes_suffix', 5);
  const min15 = fmt('minutes_suffix', 15);
  const min20 = fmt('minutes_suffix', 20);
  const appShort = s.app_name_short || 'Familienwecker';

  if (slideIndex === 0) {
    // Slide 1: Echte 3-zeilige 4-Personen-Timeline (füllt Screen komplett ohne Leerfläche)
    const slots = [
      { time: '06:30', name: mMom, bath: '06:30', bathEnd: '06:45', leave: '07:50', me: false },
      { time: '06:45', name: mDad, bath: '06:45', bathEnd: '07:05', leave: '08:00', me: true },
      { time: '07:05', name: mLeo, bath: '07:05', bathEnd: '07:20', leave: '07:55', me: false },
      { time: '07:20', name: mMia, bath: '07:20', bathEnd: '07:35', leave: '08:05', me: false },
    ];
    return `${statusBarHtml(isIos)}
      <div class="app-body">
        <div class="top-bar">
          <div class="brand-title">FamWake <span>${esc(appShort)}</span></div>
          <div class="icon-btn">⚙</div>
        </div>
        <div class="card">
          <div class="row-between">
            <div>
              <div class="card-title">${esc(s.main_alarm_enabled)}</div>
              <div class="card-sub">${esc(s.main_alarm_enabled_desc)}</div>
            </div>
            <div class="toggle"><div class="toggle-knob"></div></div>
          </div>
        </div>
        <div class="section-h">${esc(s.main_current_schedule)}</div>
        <div class="day-row">
          ${weekdays.map((d, i) => `<div class="day-pill ${i === 0 ? 'active' : ''}">${esc(d)}</div>`).join('')}
        </div>
        <div class="card">
          <div style="font-size:${isIos ? '26px' : '22px'};font-weight:800">✓ ${esc(s.main_optimal_plan)}</div>
          <div style="font-size:${isIos ? '22px' : '19px'};color:#161F2A;font-weight:600;margin-top:4px">${esc(getLocalizedLongDate(baseLang, 2026, 12, 14))}</div>
          <div style="font-size:${isIos ? '24px' : '20px'};font-weight:700;margin-top:8px">${esc(fmt('main_shared_breakfast', '07:35'))}</div>
        </div>
        ${slots.map((sl, idx) => `
          <div class="slot-card ${sl.me ? 'me' : ''}">
            <div class="row-between">
              <div class="row">
                <span style="color:#E07628;font-size:${isIos ? '24px' : '21px'}">⏰</span>
                <span style="font-size:${isIos ? '27px' : '23px'};font-weight:800">${sl.time} – ${esc(sl.name)}</span>
                ${sl.me ? `<span class="you-badge">${esc(s.schedule_you_badge)}</span>` : ''}
              </div>
              <span style="color:#4E657C;font-size:${isIos ? '25px' : '21px'}">≡</span>
            </div>
            <div class="slot-line">🛁 ${esc(fmt('main_schedule_bathroom', sl.bath, sl.bathEnd))}</div>
            <div class="slot-line">🏃 ${esc(fmt('main_schedule_leave', sl.leave))}</div>
          </div>
          ${idx < slots.length - 1 ? `<div class="buffer-line">⏱ ${esc(fmt('buffer_between_display', 5))}</div>` : ''}
        `).join('')}
      </div>`;
  }

  if (slideIndex === 1) {
    // Slide 2: Echte AddMemberScreen / DayProfileCard (inkl. Einfacher Modus, ohne erfundene Chips)
    return `${statusBarHtml(isIos)}
      <div class="app-body">
        <div class="top-bar">
          <div class="row">
            <div class="icon-btn">‹</div>
            <div class="screen-title">${esc(s.add_member_title_edit)}</div>
          </div>
        </div>
        <div class="card" style="padding:${isIos ? '18px 22px' : '14px 18px'}">
          <div style="font-size:${isIos ? '19px' : '15px'};color:#4E657C;font-weight:600">${esc(s.add_member_name_label)}</div>
          <div style="font-size:${isIos ? '28px' : '23px'};font-weight:800;margin-top:3px">${esc(mDad)}</div>
        </div>
        <div style="font-size:${isIos ? '25px' : '21px'};font-weight:800">${esc(s.add_member_day_profiles_title)}</div>
        <div class="day-chip-row">
          ${weekdays.map((d, i) => `<div class="day-chip ${i < 5 ? 'active' : ''}">${esc(d)}</div>`).join('')}
        </div>
        <div class="card" style="display:flex;flex-direction:column;gap:${isIos ? '16px' : '12px'}">
          <div class="row-between">
            <span class="card-title">${esc(copy.mondayLabel)}</span>
            <div class="row">
              <span class="card-sub" style="margin:0">${esc(s.add_member_day_active)}</span>
              <div class="toggle"><div class="toggle-knob"></div></div>
            </div>
          </div>
          <div class="divider" style="margin:2px 0"></div>
          <div class="row-between">
            <div style="flex:1">
              <div style="font-size:${isIos ? '24px' : '20px'};font-weight:700">${esc(s.simple_mode_title)}</div>
              <div style="font-size:${isIos ? '19px' : '16px'};color:#3B4C5E;margin-top:2px">${esc(s.simple_mode_desc)}</div>
            </div>
            <div class="toggle off"><div class="toggle-knob"></div></div>
          </div>
          <div class="divider" style="margin:2px 0"></div>
          <div class="row-between">
            <span style="font-size:${isIos ? '24px' : '20px'};font-weight:600">⏰ ${esc(s.add_member_earliest_wake)}</span>
            <span class="time-pill">06:30</span>
          </div>
          <div class="row-between">
            <span style="font-size:${isIos ? '24px' : '20px'};font-weight:600">⏰ ${esc(s.add_member_latest_wake)}</span>
            <span class="time-pill">07:15</span>
          </div>
          <div class="row-between">
            <span style="font-size:${isIos ? '24px' : '20px'};font-weight:600">🛁 ${esc(s.add_member_bathroom_duration)}</span>
            <div class="stepper">
              <span class="step-btn">−</span>
              <span style="font-size:${isIos ? '24px' : '20px'};font-weight:800">${esc(min15)}</span>
              <span class="step-btn">+</span>
            </div>
          </div>
          <div class="row-between">
            <span style="font-size:${isIos ? '24px' : '20px'};font-weight:600">⏱ ${esc(s.buffer_after_bath)}</span>
            <div class="stepper">
              <span class="step-btn">−</span>
              <span style="font-size:${isIos ? '24px' : '20px'};font-weight:800">${esc(min5)}</span>
              <span class="step-btn">+</span>
            </div>
          </div>
          <div class="row-between">
            <span style="font-size:${isIos ? '24px' : '20px'};font-weight:600">🏃 ${esc(s.add_member_leave_home)}</span>
            <span class="time-pill">08:00</span>
          </div>
          <div class="row-between">
            <span style="font-size:${isIos ? '24px' : '20px'};font-weight:600">☕ ${esc(s.add_member_wants_breakfast)}</span>
            <div class="toggle"><div class="toggle-knob"></div></div>
          </div>
          <div class="divider" style="margin:2px 0"></div>
          <div class="outline-btn">📋 ${esc(fmt('add_member_copy_to_days', copy.mondayLabel))}</div>
        </div>
        <div class="primary-btn">${esc(s.add_member_submit)}</div>
      </div>`;
  }

  if (slideIndex === 2) {
    // Slide 3: Echtes Morgen-Dashboard mit System-Push-Notification & einzelnem "Bad ist frei!"-Button
    const weekdaySpan = `${weekdays[0]}–${weekdays[4]}`;
    const cards = [
      { name: mMom, status: `${weekdaySpan} · 06:30–07:15 ☀️`, isKid: false, isMe: false },
      { name: mDad, status: `${weekdaySpan} · 06:45–07:30`, isKid: false, isMe: true },
      { name: mLeo, status: '', isKid: true, isMe: false },
      { name: mMia, status: '', isKid: true, isMe: false },
    ];
    return `${statusBarHtml(isIos)}
      <div class="app-body">
        <div class="push-banner">
          <div class="push-icon">🚿</div>
          <div style="flex:1">
            <div style="font-size:${isIos ? '24px' : '20px'};font-weight:800;color:#080C11">${esc(s.notif_bathroom_free_title)}</div>
            <div style="font-size:${isIos ? '21px' : '17px'};color:#3B4C5E;margin-top:2px">${esc(fmt('notif_bathroom_free_body_arg', mMom))}</div>
          </div>
        </div>
        <div class="top-bar">
          <div class="brand-title">FamWake <span>${esc(appShort)}</span></div>
          <div class="icon-btn">⚙</div>
        </div>
        <div class="card" style="display:flex;flex-direction:column;gap:16px">
          <div class="row-between">
            <div>
              <div class="card-title">${esc(s.main_alarm_enabled)}</div>
              <div class="card-sub">${esc(s.main_alarm_enabled_desc)}</div>
            </div>
            <div class="toggle"><div class="toggle-knob"></div></div>
          </div>
          <div class="mint-btn">${esc(s.bathroom_free_button)}</div>
        </div>
        <div class="section-h">${esc(s.main_family_members)}</div>
        <div class="card row-between" style="padding:${isIos ? '18px 24px' : '14px 20px'}">
          <span style="font-size:${isIos ? '24px' : '20px'};font-weight:700">⏱ ${esc(s.buffer_after_bath)}</span>
          <div class="stepper">
            <span class="step-btn">−</span>
            <span style="font-size:${isIos ? '24px' : '20px'};font-weight:800">${esc(min5)}</span>
            <span class="step-btn">+</span>
          </div>
        </div>
        ${cards.map((c) => `
          <div class="card row-between" style="padding:${isIos ? '18px 24px' : '14px 20px'}">
            <div class="row">
              <div class="avatar" style="background:${avatarColorForName(c.name)}">${esc(initialsForName(c.name))}</div>
              <div>
                <div style="font-size:${isIos ? '26px' : '22px'};font-weight:800">${esc(c.name)}</div>
                ${c.status ? `<div style="font-size:${isIos ? '21px' : '17px'};color:#3B4C5E;font-weight:600">${esc(c.status)}</div>` : ''}
              </div>
            </div>
            <div class="row" style="color:#4E657C;font-size:${isIos ? '24px' : '20px'};gap:16px">
              ${c.isKid ? '<span>⏸</span>' : ''}
              ${c.isKid || c.isMe ? '<span>✎</span>' : ''}
              ${c.isKid || c.isMe ? '<span style="color:#BA1A1A">🗑</span>' : ''}
            </div>
          </div>
        `).join('')}
      </div>`;
  }

  if (slideIndex === 3) {
    // Slide 4: Echter MainScreen im aktiven Urlaubsmodus (EmptyState ohne weiße Card, Titel/Text über Mond)
    const vacEnd = getLocalizedShortDate(baseLang, 2026, 12, 27);
    const firstAlarm = getLocalizedLongDate(baseLang, 2026, 12, 28);
    return `${statusBarHtml(isIos)}
      <div class="app-body">
        <div class="top-bar">
          <div class="brand-title">FamWake <span>${esc(appShort)}</span></div>
          <div class="icon-btn">⚙</div>
        </div>
        <div class="card">
          <div class="row-between">
            <div class="row">
              <span style="font-size:${isIos ? '34px' : '28px'}">🌴</span>
              <span class="card-title">${esc(s.vacation_mode_banner_title)}</span>
            </div>
            <span class="outline-pill">${esc(s.vacation_mode_end_button)}</span>
          </div>
          <div class="divider"></div>
          <div style="font-size:${isIos ? '24px' : '20px'};font-weight:600;color:#080C11">${esc(fmt('vacation_mode_last_day_off', vacEnd))}</div>
          <div style="font-size:${isIos ? '24px' : '20px'};font-weight:800;color:#E07628;margin-top:8px">${esc(fmt('vacation_mode_first_alarm', firstAlarm))}</div>
        </div>
        <div class="section-h">${esc(s.main_current_schedule)}</div>
        <div class="day-row">
          ${weekdays.map((d) => `<div class="day-pill">${esc(d)}</div>`).join('')}
        </div>
        <div style="display:flex;flex-direction:column;align-items:center;justify-content:center;text-align:center;padding:${isIos ? '26px 24px 12px 24px' : '18px 20px 8px 20px'}">
          <div style="font-size:${isIos ? '30px' : '25px'};font-weight:800;color:#080C11">${esc(s.empty_schedule_title)}</div>
          <div class="card-sub" style="max-width:92%;margin-top:8px">${esc(s.empty_schedule_description)}</div>
          <svg width="${isIos ? '230' : '190'}" height="${isIos ? '230' : '190'}" viewBox="0 0 180 180" style="margin-top:20px">
            <circle cx="90" cy="90" r="78" fill="#1E3552"/>
            <path d="M104 42C78 48 61 72 64 98C67 120 84 137 108 140C80 147 52 128 46 100C40 68 65 40 104 42Z" fill="#FFC933"/>
            <ellipse cx="106" cy="112" rx="46" ry="22" fill="#FFFFFF"/>
            <circle cx="88" cy="100" r="22" fill="#FFFFFF"/>
            <circle cx="122" cy="102" r="20" fill="#FFFFFF"/>
            <circle cx="136" cy="56" r="3.5" fill="#FFF3C4"/>
            <circle cx="52" cy="58" r="2.8" fill="#FFF3C4"/>
            <circle cx="144" cy="84" r="2.5" fill="#FFF3C4"/>
          </svg>
        </div>
        <div class="section-h">${esc(s.main_family_members)}</div>
        <div class="card row-between" style="padding:${isIos ? '18px 24px' : '14px 20px'}">
          <div class="row">
            <div class="avatar" style="background:${avatarColorForName(mDad)}">${esc(initialsForName(mDad))}</div>
            <div>
              <div style="font-size:${isIos ? '25px' : '21px'};font-weight:800">${esc(mDad)}</div>
              <div style="font-size:${isIos ? '20px' : '17px'};color:#3B4C5E;font-weight:600">${esc(s.member_status_paused)}</div>
            </div>
          </div>
          <span style="color:#4E657C">✎</span>
        </div>
      </div>`;
  }

  if (slideIndex === 4) {
    // Slide 5: Echte Einstellungen (Mein Profil + Familie & Konto mit lokalisiertem Familiennamen)
    return `${statusBarHtml(isIos)}
      <div class="app-body">
        <div class="top-bar">
          <div class="row">
            <div class="icon-btn">‹</div>
            <div class="screen-title">${esc(s.settings_title)}</div>
          </div>
        </div>
        <div class="card">
          <div class="row">
            <span style="font-size:${isIos ? '26px' : '22px'}">👤</span>
            <span class="card-title">${esc(s.settings_profile_title)}</span>
          </div>
          <div class="card-sub" style="margin-top:6px">${esc(s.settings_profile_desc)}</div>
          <div class="card-muted row-between" style="margin-top:14px">
            <span style="font-size:${isIos ? '25px' : '21px'};font-weight:700">${esc(mDad)}</span>
            <span style="color:#4E657C">👤</span>
          </div>
          <div class="divider"></div>
          <div style="font-size:${isIos ? '20px' : '17px'};color:#3B4C5E;font-weight:600">${esc(s.settings_alarm_title)}</div>
          <div class="card-muted row-between" style="margin-top:8px">
            <span style="font-size:${isIos ? '24px' : '20px'};font-weight:600">${esc(fmt('settings_alarm_select', s.settings_alarm_default))}</span>
            <span style="color:#4E657C">🔊</span>
          </div>
          <div class="divider"></div>
          <div class="row-between">
            <div>
              <div style="font-size:${isIos ? '24px' : '20px'};font-weight:700">${esc(s.settings_gentle_wake_title)}</div>
              <div class="card-sub">${esc(s.settings_gentle_wake_desc)}</div>
            </div>
            <div class="toggle"><div class="toggle-knob"></div></div>
          </div>
        </div>
        <div class="card">
          <div class="row">
            <span style="font-size:${isIos ? '26px' : '22px'}">👨‍👩‍👧‍👦</span>
            <span class="card-title">${esc(s.settings_account_title)}</span>
          </div>
          <div class="card-sub" style="margin-top:12px;font-size:${isIos ? '24px' : '20px'};color:#080C11">${esc(fmt('settings_join_code', copy.familyName))}</div>
          <div style="text-align:center;font-family:ui-monospace,'SF Mono',Menlo,Consolas,monospace;font-size:${isIos ? '50px' : '42px'};font-weight:900;letter-spacing:0.14em;color:#161F2A;margin:16px 0">K7M4P9</div>
          <div class="primary-btn">👥 ${esc(s.settings_share_code)}</div>
          <div style="margin-top:12px" class="outline-btn">↪ ${esc(s.settings_leave_family)}</div>
        </div>
      </div>`;
  }

  if (slideIndex === 5) {
    // Slide 6: Echter RingingScreen mit großem Original-Panda (panda_mascot.png)
    const msg = ctx.arrays.ringing_messages?.[0] || '';
    const snoozeTxt = fmt('snooze_counter', 1, 2);
    const pandaSize = isIos ? 460 : 380;
    return `${statusBarHtml(isIos, true)}
      <div class="app-body" style="justify-content:flex-end;padding-bottom:${isIos ? '64px' : '46px'};gap:${isIos ? '26px' : '18px'}">
        <div style="display:flex;justify-content:center;align-items:center;margin-top:${isIos ? '170px' : '130px'}">
          <img src="${PANDA_MASCOT_URL}" width="${pandaSize}" height="${Math.round(pandaSize * 618 / 582)}" style="display:block;object-fit:contain" />
        </div>
        <div style="text-align:center;padding:0 18px">
          <div style="font-size:${isIos ? '54px' : '45px'};font-weight:900;color:#FFFFFF;line-height:1.15">${esc(fmt('ringing_wake_up', mDad))}</div>
          <div style="font-size:${isIos ? '28px' : '22px'};color:rgba(255,255,255,0.92);margin-top:12px;line-height:1.35">${esc(msg)}</div>
        </div>
        <div style="display:flex;flex-direction:column;gap:14px;margin-top:16px">
          <div style="height:${isIos ? '82px' : '68px'};border-radius:18px;background:rgba(45,27,105,0.82);border:1.5px solid rgba(255,255,255,0.52);display:flex;align-items:center;justify-content:center;gap:10px;font-size:${isIos ? '27px' : '22px'};font-weight:700;color:#FFFFFF">
            ⏰ ${esc(snoozeTxt)}
          </div>
          <div style="height:${isIos ? '82px' : '68px'};border-radius:18px;background:rgba(255,255,255,0.94);display:flex;align-items:center;justify-content:center;gap:10px;font-size:${isIos ? '28px' : '23px'};font-weight:800;color:#2D1B69">
            🔕 ${esc(s.ringing_stop)}
          </div>
        </div>
      </div>`;
  }

  if (slideIndex === 6) {
    // Slide 7: Echte MainScreen Familienmitglieder-Ansicht (inkl. ungeclaimte Kinderprofile Leo & Mia mit Pause/Edit/Delete)
    const weekdaySpan = `${weekdays[0]}–${weekdays[4]}`;
    const familyList = [
      { name: mMom, status: `${weekdaySpan} · 06:30–07:15`, isKid: false, isMe: false },
      { name: mDad, status: `${weekdaySpan} · 06:45–07:30`, isKid: false, isMe: true },
      { name: mLeo, status: `${weekdaySpan} · 07:05–07:35`, isKid: true, isMe: false },
      { name: mMia, status: `${weekdaySpan} · 07:20–07:50`, isKid: true, isMe: false },
    ];
    return `${statusBarHtml(isIos)}
      <div class="app-body">
        <div class="top-bar">
          <div class="brand-title">FamWake <span>${esc(appShort)}</span></div>
          <div class="icon-btn">⚙</div>
        </div>
        <div class="card">
          <div style="font-size:${isIos ? '25px' : '21px'};font-weight:800">✓ ${esc(s.main_optimal_plan)}</div>
          <div style="font-size:${isIos ? '22px' : '18px'};color:#3B4C5E;margin-top:4px">${esc(getLocalizedLongDate(baseLang, 2026, 12, 14))}</div>
          <div style="font-size:${isIos ? '24px' : '20px'};font-weight:700;margin-top:8px">${esc(fmt('main_shared_breakfast', '07:35'))}</div>
        </div>
        <div class="section-h">${esc(s.main_family_members)}</div>
        <div class="card row-between" style="padding:${isIos ? '18px 24px' : '14px 20px'}">
          <span style="font-size:${isIos ? '24px' : '20px'};font-weight:700">⏱ ${esc(s.buffer_after_bath)}</span>
          <div class="stepper">
            <span class="step-btn">−</span>
            <span style="font-size:${isIos ? '24px' : '20px'};font-weight:800">${esc(min5)}</span>
            <span class="step-btn">+</span>
          </div>
        </div>
        ${familyList.map((m) => `
          <div class="card row-between" style="padding:${isIos ? '20px 24px' : '16px 20px'}">
            <div class="row">
              <div class="avatar" style="background:${avatarColorForName(m.name)}">${esc(initialsForName(m.name))}</div>
              <div>
                <div style="font-size:${isIos ? '26px' : '22px'};font-weight:800">${esc(m.name)}</div>
                ${m.status ? `<div style="font-size:${isIos ? '21px' : '17px'};color:#3B4C5E;font-weight:600">${esc(m.status)}</div>` : ''}
              </div>
            </div>
            <div class="row" style="color:#4E657C;font-size:${isIos ? '24px' : '20px'};gap:16px">
              ${m.isKid ? '<span>⏸</span>' : ''}
              ${m.isKid || m.isMe ? '<span>✎</span>' : ''}
              ${m.isKid || m.isMe ? '<span style="color:#BA1A1A">🗑</span>' : ''}
            </div>
          </div>
        `).join('')}
        <div class="fab-stack">
          <div class="fab-small">🔗</div>
          <div class="fab-main">+</div>
        </div>
      </div>`;
  }

  // Slide 8: Echte Einstellungen (Sanftes Wecken, Abendliche Erinnerung, 1:1 SettingsPreferencesSection)
  return `${statusBarHtml(isIos)}
    <div class="app-body">
      <div class="top-bar">
        <div class="row">
          <div class="icon-btn">‹</div>
          <div class="screen-title">${esc(s.settings_title)}</div>
        </div>
      </div>
      <div class="card">
        <div class="row-between">
          <div style="flex:1">
            <div style="font-size:${isIos ? '25px' : '21px'};font-weight:800">${esc(s.settings_gentle_wake_title)}</div>
            <div class="card-sub">${esc(s.settings_gentle_wake_desc)}</div>
          </div>
          <div class="toggle"><div class="toggle-knob"></div></div>
        </div>
        <div class="divider"></div>
        <div class="row-between">
          <div style="flex:1">
            <div style="font-size:${isIos ? '25px' : '21px'};font-weight:800">${esc(s.settings_evening_reminder_title)}</div>
            <div class="card-sub">${esc(s.settings_evening_reminder_desc)}</div>
          </div>
          <div class="toggle"><div class="toggle-knob"></div></div>
        </div>
      </div>
      <div class="card">
        <div class="row">
          <span style="font-size:${isIos ? '26px' : '22px'}">🎛</span>
          <span class="card-title">${esc(s.settings_display_title)}</span>
        </div>
        <div style="margin-top:14px;font-size:${isIos ? '20px' : '16px'};color:#3B4C5E;font-weight:600">🌐 ${esc(s.settings_language_title)}</div>
        <div class="outline-btn" style="margin-top:8px;justify-content:space-between;padding:0 18px">
          <span>${esc(s.settings_language_system)}</span>
          <span style="color:#4E657C">🎛</span>
        </div>
        <div style="margin-top:16px;font-size:${isIos ? '20px' : '16px'};color:#3B4C5E;font-weight:600">${esc(s.settings_appearance_title)}</div>
        <div class="seg-row">
          <div class="seg-item active">☀️</div>
          <div class="seg-item">⚙️</div>
          <div class="seg-item">🌙</div>
        </div>
        <div style="margin-top:16px;font-size:${isIos ? '20px' : '16px'};color:#3B4C5E;font-weight:600">💡 ${esc(s.settings_tooltips_title)}</div>
        <div class="row-between" style="margin-top:6px">
          <span style="font-size:${isIos ? '23px' : '19px'};font-weight:600">${esc(s.settings_tooltips_label)}</span>
          <div class="toggle"><div class="toggle-knob"></div></div>
        </div>
        <div style="text-align:right;margin-top:8px;font-size:${isIos ? '20px' : '16px'};font-weight:700;color:#161F2A">${esc(s.settings_tooltips_reset)}</div>
        <div style="margin-top:14px;font-size:${isIos ? '20px' : '16px'};color:#3B4C5E;font-weight:600">🔔 ${esc(s.settings_push_title)}</div>
        <div class="row-between" style="margin-top:6px">
          <span style="font-size:${isIos ? '23px' : '19px'};font-weight:600">${esc(s.settings_push_label)}</span>
          <div class="toggle"><div class="toggle-knob"></div></div>
        </div>
      </div>
    </div>`;
}

function buildSlideHtml(slideIndex, ctx) {
  const { isIos, copy, width, height } = ctx;
  const slideCopy = copy.slides[slideIndex];
  const isTopPhone = slideIndex === 5;

  return `
    ${commonStyles(isIos)}
    <div class="canvas" style="width:${width}px;height:${height}px">
      ${!isTopPhone ? `
        <div class="copy-block">
          <div class="headline">${esc(slideCopy.headline)}</div>
          <div class="subtitle">${esc(slideCopy.subtitle)}</div>
        </div>
      ` : ''}
      <div class="phone-wrap ${isTopPhone ? 'pos-top' : 'pos-bottom'}">
        <div class="phone-screen ${isTopPhone ? 'ringing' : ''}">
          ${renderSlideScreen(slideIndex, ctx)}
        </div>
      </div>
      ${isTopPhone ? `
        <div class="bottom-scrim"></div>
        <div class="copy-block bottom">
          <div class="headline">${esc(slideCopy.headline)}</div>
          <div class="subtitle">${esc(slideCopy.subtitle)}</div>
        </div>
      ` : ''}
    </div>`;
}

function buildFeatureGraphicHtml(ctx) {
  const { s, copy } = ctx;
  const appShort = s.app_name_short || 'Familienwecker';
  const timelineHtml = renderSlideScreen(0, { ...ctx, isIos: false });
  return `
    ${commonStyles(false)}
    <style>
      .fg-canvas {
        width: 1024px;
        height: 500px;
        position: relative;
        overflow: hidden;
        background:
          radial-gradient(circle at 80% 55%, rgba(255, 225, 140, 0.90) 0%, rgba(249, 188, 100, 0.65) 28%, rgba(200, 109, 50, 0.35) 50%, rgba(16, 42, 70, 0) 72%),
          linear-gradient(142deg, #06182E 0%, #102A46 50%, #21405C 100%);
        color: #FFFFFF;
        display: flex;
        align-items: center;
      }
      .fg-copy {
        width: 556px;
        padding: 40px 24px 40px 56px;
        z-index: 2;
      }
      .fg-brand {
        font-size: 52px;
        font-weight: 800;
        line-height: 1.08;
        color: #FF9248;
      }
      .fg-app {
        font-size: 46px;
        font-weight: 800;
        line-height: 1.12;
        color: #FFFFFF;
      }
      .fg-sub {
        margin-top: 20px;
        font-size: 32px;
        font-weight: 800;
        line-height: 1.2;
        color: #FFFFFF;
      }
      .fg-desc {
        margin-top: 12px;
        font-size: 21px;
        font-weight: 600;
        line-height: 1.35;
        color: rgba(246, 250, 255, 0.94);
      }
      .fg-phone {
        position: absolute;
        right: -44px;
        top: 22px;
        width: 500px;
        height: 1040px;
        transform: rotate(-10deg) scale(0.54);
        transform-origin: top center;
        border-radius: 68px;
        background: linear-gradient(145deg, #2E343D 0%, #14181F 55%, #232830 100%);
        padding: 16px;
        box-shadow: 0 32px 72px rgba(6, 16, 30, 0.55);
      }
    </style>
    <div class="fg-canvas">
      <div class="fg-copy">
        <div class="fg-brand">FamWake</div>
        <div class="fg-app">${esc(appShort)}</div>
        <div class="fg-sub">${esc(copy.featureGraphic.subtitle)}</div>
        <div class="fg-desc">${esc(copy.featureGraphic.desc)}</div>
      </div>
      <div class="fg-phone">
        <div class="phone-screen" style="border-radius:54px">
          ${timelineHtml}
        </div>
      </div>
    </div>`;
}

function cleanPngsInDir(dir) {
  if (!fs.existsSync(dir)) return;
  for (const entry of fs.readdirSync(dir)) {
    if (entry.endsWith('.png')) {
      fs.unlinkSync(path.join(dir, entry));
    }
  }
}

export async function generateAll({
  platform = 'all',
  locales = null,
  outDir = null,
} = {}) {
  const androidOutBase = outDir
    ? path.join(outDir, 'android')
    : path.join(REPO_ROOT, 'android', 'fastlane', 'metadata', 'android');
  const iosOutBase = outDir
    ? path.join(outDir, 'ios')
    : path.join(REPO_ROOT, 'ios', 'fastlane', 'screenshots');

  const localeFilter = locales && locales.length > 0 ? new Set(locales) : null;
  const renderer = await createChromeRenderer();

  try {
    if (platform === 'all' || platform === 'android') {
      const renderedByBase = new Map();
      for (const [locale, baseLang] of Object.entries(ANDROID_LOCALE_TO_BASE)) {
        if (localeFilter && !localeFilter.has(locale)) continue;
        const ssDir = path.join(androidOutBase, locale, 'images', 'phoneScreenshots');
        const fgPath = path.join(androidOutBase, locale, 'images', 'featureGraphic.png');
        fs.mkdirSync(ssDir, { recursive: true });
        cleanPngsInDir(ssDir);

        if (renderedByBase.has(baseLang)) {
          const src = renderedByBase.get(baseLang);
          for (let i = 1; i <= 8; i += 1) {
            const name = `0${i}_Slide.png`;
            fs.copyFileSync(path.join(src.ssDir, name), path.join(ssDir, name));
          }
          fs.copyFileSync(src.fgPath, fgPath);
          console.log(`✓ Android [${locale}] copied from ${baseLang}`);
          continue;
        }

        const { strings, arrays, fmt } = loadAndroidStrings(baseLang);
        const copy = BASE_LANG_COPY[baseLang];
        const weekdays = getLocalizedWeekdays(baseLang);
        const ctx = { isIos: false, s: strings, arrays, fmt, copy, weekdays, baseLang, width: 1080, height: 1920 };

        for (let i = 0; i < 8; i += 1) {
          const outFile = path.join(ssDir, `0${i + 1}_Slide.png`);
          await renderer.render(buildSlideHtml(i, ctx), 1080, 1920, outFile);
        }
        await renderer.render(buildFeatureGraphicHtml(ctx), 1024, 500, fgPath);
        renderedByBase.set(baseLang, { ssDir, fgPath });
        console.log(`✓ Android [${locale}] rendered (8 slides + featureGraphic)`);
      }
    }

    if (platform === 'all' || platform === 'ios') {
      const iosDevices = [
        { name: 'iPhone 17 Pro Max', width: 1290, height: 2796 },
        { name: 'iPhone 11 Pro Max', width: 1242, height: 2688 },
      ];
      const renderedByBase = new Map();
      for (const [locale, baseLang] of Object.entries(IOS_LOCALE_TO_BASE)) {
        if (localeFilter && !localeFilter.has(locale)) continue;
        const outLocDir = path.join(iosOutBase, locale);
        fs.mkdirSync(outLocDir, { recursive: true });
        cleanPngsInDir(outLocDir);

        if (renderedByBase.has(baseLang)) {
          const srcDir = renderedByBase.get(baseLang);
          for (const dev of iosDevices) {
            for (let i = 1; i <= 8; i += 1) {
              const name = `${dev.name}-0${i}_Slide.png`;
              fs.copyFileSync(path.join(srcDir, name), path.join(outLocDir, name));
            }
          }
          console.log(`✓ iOS [${locale}] copied from ${baseLang}`);
          continue;
        }

        const { strings, arrays, fmt } = loadAndroidStrings(baseLang);
        const copy = BASE_LANG_COPY[baseLang];
        const weekdays = getLocalizedWeekdays(baseLang);

        for (const dev of iosDevices) {
          const ctx = {
            isIos: true,
            s: strings,
            arrays,
            fmt,
            copy,
            weekdays,
            baseLang,
            width: dev.width,
            height: dev.height,
          };
          for (let i = 0; i < 8; i += 1) {
            const outFile = path.join(outLocDir, `${dev.name}-0${i + 1}_Slide.png`);
            await renderer.render(buildSlideHtml(i, ctx), dev.width, dev.height, outFile);
          }
        }
        renderedByBase.set(baseLang, outLocDir);
        console.log(`✓ iOS [${locale}] rendered (16 slides)`);
      }
    }
  } finally {
    await renderer.close();
  }
}

function parseCliArgs(argv) {
  let platform = 'all';
  let locales = null;
  let outDir = null;
  for (let i = 0; i < argv.length; i += 1) {
    const arg = argv[i];
    if (arg === '--platform' && argv[i + 1]) {
      platform = argv[++i];
    } else if (arg.startsWith('--platform=')) {
      platform = arg.split('=')[1];
    } else if (arg === '--locales' && argv[i + 1]) {
      locales = argv[++i].split(',').map((s) => s.trim()).filter(Boolean);
    } else if (arg.startsWith('--locales=')) {
      locales = arg.split('=')[1].split(',').map((s) => s.trim()).filter(Boolean);
    } else if (arg === '--out-dir' && argv[i + 1]) {
      outDir = path.resolve(argv[++i]);
    }
  }
  return { platform, locales, outDir };
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  const opts = parseCliArgs(process.argv.slice(2));
  generateAll(opts).catch((err) => {
    console.error(`::error::${err.message}`);
    process.exit(1);
  });
}
