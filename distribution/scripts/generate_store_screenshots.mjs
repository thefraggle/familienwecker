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
    outRaw[outRowOffset] = 0; // Filter 0 (None)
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
  ihdr[9] = 2; // 24-bit RGB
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
    background: #07111F;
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
    const copy = stage.querySelector('.copy-block[data-max-h]');
    if (copy) {
      const maxH = Number(copy.dataset.maxH);
      const hEl = copy.querySelector('.headline');
      const sEl = copy.querySelector('.subtitle');
      let scale = 1.0;
      const baseH = hEl ? parseFloat(getComputedStyle(hEl).fontSize) : 0;
      const baseS = sEl ? parseFloat(getComputedStyle(sEl).fontSize) : 0;
      while (copy.scrollHeight > maxH && scale > 0.62) {
        scale -= 0.04;
        if (hEl) hEl.style.fontSize = (baseH * scale).toFixed(1) + 'px';
        if (sEl) sEl.style.fontSize = (baseS * Math.max(0.76, scale)).toFixed(1) + 'px';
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
        fs.mkdirSync(path.dirname(outPath), { recursive: true });
        fs.writeFileSync(outPath, rgbBuffer);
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

function pandaSvg(sizePx = 220) {
  return `<svg width="${sizePx}" height="${sizePx}" viewBox="0 0 240 240" fill="none" xmlns="http://www.w3.org/2000/svg">
    <ellipse cx="120" cy="212" rx="68" ry="12" fill="#0D0824" fill-opacity="0.28"/>
    <circle cx="72" cy="54" r="24" fill="#1F244A"/>
    <circle cx="72" cy="54" r="11" fill="#464E7A"/>
    <circle cx="168" cy="54" r="24" fill="#1F244A"/>
    <circle cx="168" cy="54" r="11" fill="#464E7A"/>
    <path d="M55 102C40 86 38 66 49 58C60 50 74 63 81 84" fill="#1F244A"/>
    <circle cx="54" cy="66" r="6" fill="#F6F8FF"/>
    <circle cx="46" cy="74" r="3" fill="#F6F8FF"/>
    <circle cx="53" cy="79" r="3" fill="#F6F8FF"/>
    <circle cx="62" cy="76" r="3" fill="#F6F8FF"/>
    <ellipse cx="120" cy="156" rx="58" ry="52" fill="#1F244A"/>
    <ellipse cx="120" cy="154" rx="40" ry="38" fill="#FFFFFF"/>
    <ellipse cx="120" cy="96" rx="58" ry="48" fill="#FFFFFF" stroke="#1F244A" stroke-width="6"/>
    <ellipse cx="94" cy="94" rx="16" ry="19" transform="rotate(-14 94 94)" fill="#242952"/>
    <ellipse cx="146" cy="94" rx="16" ry="19" transform="rotate(14 146 94)" fill="#242952"/>
    <circle cx="96" cy="93" r="6.5" fill="#0B0F26"/>
    <circle cx="144" cy="93" r="6.5" fill="#0B0F26"/>
    <circle cx="99" cy="90" r="2.6" fill="#FFFFFF"/>
    <circle cx="147" cy="90" r="2.6" fill="#FFFFFF"/>
    <ellipse cx="76" cy="108" rx="8" ry="4.5" fill="#FFB0C2" fill-opacity="0.7"/>
    <ellipse cx="164" cy="108" rx="8" ry="4.5" fill="#FFB0C2" fill-opacity="0.7"/>
    <ellipse cx="120" cy="106" rx="8" ry="5.5" fill="#1F244A"/>
    <path d="M111 115C114 121 126 121 129 115" stroke="#1F244A" stroke-width="4" stroke-linecap="round"/>
    <path d="M115 117C116 124 124 124 125 117Z" fill="#FF6E8A"/>
    <ellipse cx="70" cy="186" rx="18" ry="20" fill="#1F244A"/>
    <ellipse cx="70" cy="186" rx="9" ry="10" fill="#FFFFFF"/>
    <ellipse cx="170" cy="186" rx="18" ry="20" fill="#1F244A"/>
    <ellipse cx="170" cy="186" rx="9" ry="10" fill="#FFFFFF"/>
    <path d="M68 138L172 138L164 196L76 196Z" fill="#2297EC" stroke="#182252" stroke-width="5" stroke-linejoin="round"/>
    <path d="M150 138L172 138L164 196L116 196C136 178 148 158 150 138Z" fill="#114C9D" fill-opacity="0.45"/>
    <circle cx="120" cy="167" r="9.5" fill="#FFFFFF"/>
    <circle cx="124" cy="166" r="7.5" fill="#2297EC"/>
    <rect x="64" y="194" width="112" height="8" rx="4" fill="#182252"/>
    <ellipse cx="169" cy="162" rx="11" ry="13" fill="#1F244A"/>
  </svg>`;
}

function commonStyles(isIos) {
  return `<style>
    .canvas {
      position: relative;
      width: 100%;
      height: 100%;
      overflow: hidden;
      background:
        radial-gradient(circle at 86% 84%, rgba(245, 163, 76, 0.92) 0%, rgba(224, 122, 46, 0.56) 28%, rgba(28, 49, 74, 0) 64%),
        radial-gradient(circle at 18% 12%, rgba(44, 78, 118, 0.42) 0%, rgba(7, 17, 31, 0) 58%),
        linear-gradient(155deg, #07111F 0%, #0D1E33 48%, #1C314A 100%);
      color: #FFFFFF;
      display: flex;
      flex-direction: column;
      align-items: center;
    }
    .copy-block {
      width: 100%;
      padding: ${isIos ? '106px 84px 0 84px' : '74px 72px 0 72px'};
      z-index: 2;
    }
    .copy-block.bottom {
      padding: ${isIos ? '0 84px 78px 84px' : '0 72px 54px 72px'};
      margin-top: auto;
    }
    .headline {
      font-size: ${isIos ? '94px' : '78px'};
      line-height: 1.08;
      font-weight: 900;
      letter-spacing: -0.02em;
      color: #FF8C42;
      white-space: pre-line;
      text-shadow: 0 6px 24px rgba(0, 0, 0, 0.35);
    }
    .subtitle {
      margin-top: ${isIos ? '22px' : '16px'};
      font-size: ${isIos ? '40px' : '34px'};
      line-height: 1.32;
      font-weight: 600;
      color: rgba(243, 247, 251, 0.94);
    }
    .phone-wrap {
      position: absolute;
      left: 50%;
      transform: translateX(-50%);
      width: ${isIos ? '1008px' : '846px'};
      height: ${isIos ? '2110px' : '1770px'};
      border-radius: ${isIos ? '118px' : '84px'};
      background: linear-gradient(145deg, #323740 0%, #15181E 50%, #242830 100%);
      padding: ${isIos ? '22px' : '18px'};
      box-shadow: 0 42px 96px rgba(0, 0, 0, 0.62), 0 0 0 2px rgba(255, 255, 255, 0.1);
    }
    .phone-wrap.pos-bottom {
      top: ${isIos ? '556px' : '426px'};
    }
    .phone-wrap.pos-top {
      top: ${isIos ? '-260px' : '-205px'};
    }
    .phone-screen {
      width: 100%;
      height: 100%;
      border-radius: ${isIos ? '96px' : '66px'};
      background: #000000;
      overflow: hidden;
      display: flex;
      flex-direction: column;
      position: relative;
      color: #E8EDF2;
    }
    .phone-screen.ringing {
      background: linear-gradient(180deg, #2D1B69 0%, #6B3FA0 52%, #FFB347 100%);
    }
    .status-bar {
      height: ${isIos ? '92px' : '74px'};
      padding: ${isIos ? '26px 52px 0 52px' : '18px 38px 0 38px'};
      display: flex;
      align-items: center;
      justify-content: space-between;
      font-size: ${isIos ? '27px' : '22px'};
      font-weight: 700;
      color: #FFFFFF;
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
      border: 1px solid rgba(255,255,255,0.08);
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
      box-shadow: 0 0 0 2px #1C2026;
    }
    .status-icons { display: flex; align-items: center; gap: 10px; }
    .app-body {
      flex: 1;
      padding: ${isIos ? '14px 36px 40px 36px' : '10px 28px 32px 28px'};
      display: flex;
      flex-direction: column;
      gap: ${isIos ? '20px' : '15px'};
    }
    .top-bar {
      display: flex;
      align-items: center;
      justify-content: space-between;
      padding: 6px 4px;
    }
    .brand-title {
      font-size: ${isIos ? '40px' : '33px'};
      font-weight: 800;
      color: #FFFFFF;
      letter-spacing: -0.01em;
    }
    .brand-title span { font-weight: 400; color: #E3EDF7; }
    .screen-title {
      font-size: ${isIos ? '34px' : '28px'};
      font-weight: 800;
      color: #FFFFFF;
    }
    .icon-btn {
      width: ${isIos ? '64px' : '54px'};
      height: ${isIos ? '64px' : '54px'};
      border-radius: 50%;
      background: #161F2A;
      border: 1px solid rgba(141, 175, 200, 0.22);
      display: flex;
      align-items: center;
      justify-content: center;
      color: #E3EDF7;
      font-size: ${isIos ? '28px' : '24px'};
    }
    .card {
      background: #161F2A;
      border: 1px solid rgba(141, 175, 200, 0.2);
      border-radius: ${isIos ? '32px' : '26px'};
      padding: ${isIos ? '24px 26px' : '18px 22px'};
    }
    .card-soft {
      background: rgba(22, 31, 42, 0.85);
      border: 1px solid rgba(141, 175, 200, 0.18);
      border-radius: ${isIos ? '24px' : '20px'};
      padding: ${isIos ? '20px 22px' : '15px 18px'};
    }
    .row-between {
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: 14px;
    }
    .row { display: flex; align-items: center; gap: 12px; }
    .section-h {
      font-size: ${isIos ? '33px' : '27px'};
      font-weight: 900;
      color: #FFFFFF;
      margin-top: 4px;
    }
    .card-title {
      font-size: ${isIos ? '31px' : '25px'};
      font-weight: 800;
      color: #FFFFFF;
    }
    .card-sub {
      font-size: ${isIos ? '23px' : '19px'};
      color: #B9CBE0;
      margin-top: 4px;
    }
    .toggle {
      width: ${isIos ? '86px' : '74px'};
      height: ${isIos ? '50px' : '42px'};
      border-radius: 999px;
      background: #52B788;
      padding: 4px;
      display: flex;
      justify-content: flex-end;
      align-items: center;
      flex-shrink: 0;
    }
    .toggle.off {
      background: #303E4E;
      justify-content: flex-start;
    }
    .toggle-knob {
      width: ${isIos ? '42px' : '34px'};
      height: ${isIos ? '42px' : '34px'};
      border-radius: 50%;
      background: #FFFFFF;
      box-shadow: 0 2px 6px rgba(0,0,0,0.3);
    }
    .day-row {
      display: flex;
      justify-content: space-between;
      gap: 8px;
    }
    .day-pill {
      flex: 1;
      height: ${isIos ? '68px' : '56px'};
      border-radius: 50%;
      background: #121A24;
      border: 1px solid rgba(141,175,200,0.18);
      display: flex;
      align-items: center;
      justify-content: center;
      font-size: ${isIos ? '22px' : '18px'};
      font-weight: 800;
      color: #9FB5CC;
    }
    .day-pill.active {
      background: #E3EDF7;
      color: #080C11;
      border-color: #E3EDF7;
    }
    .day-chip-row { display: flex; gap: 8px; }
    .day-chip {
      flex: 1;
      height: ${isIos ? '56px' : '46px'};
      border-radius: 14px;
      background: #121A24;
      border: 1px solid rgba(141,175,200,0.22);
      display: flex;
      align-items: center;
      justify-content: center;
      font-size: ${isIos ? '21px' : '17px'};
      font-weight: 700;
      color: #9FB5CC;
    }
    .day-chip.active {
      background: #E3EDF7;
      color: #080C11;
      border-color: #E3EDF7;
    }
    .slot-card {
      background: #141D28;
      border: 1px solid rgba(141,175,200,0.2);
      border-radius: ${isIos ? '24px' : '20px'};
      padding: ${isIos ? '18px 22px' : '14px 18px'};
    }
    .slot-card.me {
      background: rgba(227, 237, 247, 0.1);
      border: 1.5px solid rgba(227, 237, 247, 0.45);
    }
    .slot-time {
      font-size: ${isIos ? '27px' : '22px'};
      font-weight: 800;
      color: #FFFFFF;
    }
    .you-badge {
      padding: 3px 10px;
      border-radius: 8px;
      background: rgba(227, 237, 247, 0.16);
      color: #E3EDF7;
      font-size: ${isIos ? '19px' : '15px'};
      font-weight: 800;
    }
    .slot-meta {
      margin-top: 6px;
      font-size: ${isIos ? '22px' : '18px'};
      color: #B9CBE0;
    }
    .buffer-line {
      display: flex;
      align-items: center;
      gap: 10px;
      color: #7E96AE;
      font-size: ${isIos ? '19px' : '16px'};
      font-weight: 700;
      padding: 0 8px;
    }
    .buffer-line::before, .buffer-line::after {
      content: '';
      flex: 1;
      height: 1px;
      background: rgba(141,175,200,0.2);
    }
    .primary-btn {
      width: 100%;
      height: ${isIos ? '76px' : '64px'};
      border-radius: 18px;
      background: #E3EDF7;
      color: #080C11;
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
      border-radius: 18px;
      background: #52B788;
      color: #082918;
      display: flex;
      align-items: center;
      justify-content: center;
      gap: 10px;
      font-size: ${isIos ? '26px' : '21px'};
      font-weight: 900;
    }
    .outline-btn {
      padding: 12px 18px;
      border-radius: 14px;
      border: 1px solid rgba(141,175,200,0.38);
      color: #E3EDF7;
      font-size: ${isIos ? '21px' : '17px'};
      font-weight: 700;
      white-space: nowrap;
    }
    .avatar {
      width: ${isIos ? '64px' : '52px'};
      height: ${isIos ? '64px' : '52px'};
      border-radius: 50%;
      display: flex;
      align-items: center;
      justify-content: center;
      color: #FFFFFF;
      font-weight: 800;
      font-size: ${isIos ? '24px' : '20px'};
      flex-shrink: 0;
    }
    .pill-chip {
      padding: 10px 16px;
      border-radius: 14px;
      border: 1px solid rgba(141,175,200,0.3);
      background: #101822;
      color: #E3EDF7;
      font-size: ${isIos ? '21px' : '17px'};
      font-weight: 700;
      text-align: center;
    }
    .pill-chip.accent {
      background: #E3EDF7;
      color: #080C11;
      border-color: #E3EDF7;
    }
    .divider {
      height: 1px;
      background: rgba(141, 175, 200, 0.16);
      margin: ${isIos ? '14px 0' : '10px 0'};
    }
    .time-pill {
      padding: 8px 18px;
      border-radius: 999px;
      background: #233040;
      color: #FFFFFF;
      font-size: ${isIos ? '24px' : '20px'};
      font-weight: 800;
    }
    .stepper { display: flex; align-items: center; gap: 14px; }
    .step-btn {
      width: ${isIos ? '46px' : '38px'};
      height: ${isIos ? '46px' : '38px'};
      border-radius: 50%;
      background: #E3EDF7;
      color: #080C11;
      display: flex;
      align-items: center;
      justify-content: center;
      font-weight: 900;
      font-size: ${isIos ? '26px' : '22px'};
    }
    .home-pill {
      position: absolute;
      bottom: 14px;
      left: 50%;
      transform: translateX(-50%);
      width: ${isIos ? '320px' : '240px'};
      height: 6px;
      border-radius: 99px;
      background: rgba(255, 255, 255, 0.85);
    }
    .home-pill.dark { background: rgba(15, 21, 28, 0.75); }
  </style>`;
}

function statusBarHtml(isIos, darkText = false) {
  const col = darkText ? '#0F151C' : '#FFFFFF';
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
  const min25 = fmt('minutes_suffix', 25);

  if (slideIndex === 0) {
    // Slide 1: 4-Personen-Timeline
    const slots = [
      { time: '06:30', name: mMom, bath: '06:30', bathEnd: '06:45', leave: '07:50', me: false },
      { time: '06:45', name: mDad, bath: '06:45', bathEnd: '07:05', leave: '08:00', me: true },
      { time: '07:05', name: mLeo, bath: '07:05', bathEnd: '07:20', leave: '07:55', me: false },
      { time: '07:20', name: mMia, bath: '07:20', bathEnd: '07:35', leave: '08:05', me: false },
    ];
    return `${statusBarHtml(isIos)}
      <div class="app-body">
        <div class="top-bar">
          <div class="brand-title">FamWake <span>${esc(s.app_name_short || 'Familienwecker')}</span></div>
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
        <div class="card-soft">
          <div style="font-weight:800;font-size:${isIos ? '25px' : '21px'}">✓ ${esc(s.main_optimal_plan)}</div>
          <div class="card-sub" style="margin-top:4px">${esc(getLocalizedLongDate(baseLang, 2026, 12, 14))}</div>
          <div style="margin-top:8px;font-size:${isIos ? '24px' : '19px'};font-weight:700;color:#E3EDF7">${esc(fmt('main_shared_breakfast', '07:35'))}</div>
        </div>
        ${slots.map((sl, idx) => `
          <div class="slot-card ${sl.me ? 'me' : ''}">
            <div class="row-between">
              <div class="row">
                <span style="color:#FF8C42;font-size:${isIos ? '24px' : '20px'}">⏰</span>
                <span class="slot-time">${sl.time} – ${esc(sl.name)}</span>
                ${sl.me ? `<span class="you-badge">${esc(s.schedule_you_badge)}</span>` : ''}
              </div>
              <span style="color:#7E96AE">≡</span>
            </div>
            <div class="slot-meta">🛁 ${esc(fmt('main_schedule_bathroom', sl.bath, sl.bathEnd))} · 🏃 ${esc(fmt('main_schedule_leave', sl.leave))}</div>
          </div>
          ${idx < slots.length - 1 ? `<div class="buffer-line">${esc(fmt('buffer_between_display', 5))}</div>` : ''}
        `).join('')}
      </div>
      <div class="home-pill"></div>`;
  }

  if (slideIndex === 1) {
    // Slide 2: Weckfenster, Baddauer & Tage kopieren (Mo-Fr)
    return `${statusBarHtml(isIos)}
      <div class="app-body">
        <div class="top-bar">
          <div class="row">
            <div class="icon-btn">‹</div>
            <div class="screen-title">${esc(s.add_member_title_edit)}</div>
          </div>
        </div>
        <div class="card-soft" style="border-color:rgba(141,175,200,0.4)">
          <div style="font-size:${isIos ? '19px' : '15px'};color:#9FB5CC">${esc(s.add_member_name_label)}</div>
          <div style="font-size:${isIos ? '29px' : '24px'};font-weight:800;margin-top:4px">${esc(mDad)}</div>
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
              <span style="font-size:${isIos ? '25px' : '20px'};font-weight:800">${esc(min15)}</span>
              <span class="step-btn">+</span>
            </div>
          </div>
          <div class="row-between">
            <span style="font-size:${isIos ? '24px' : '20px'};font-weight:600">⏱ ${esc(s.buffer_after_bath)}</span>
            <div class="stepper">
              <span class="step-btn">−</span>
              <span style="font-size:${isIos ? '25px' : '20px'};font-weight:800">${esc(min5)}</span>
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
          <div class="outline-btn" style="text-align:center">📋 ${esc(fmt('add_member_copy_to_days', copy.mondayLabel))}</div>
          <div class="day-chip-row">
            <div class="pill-chip accent" style="flex:1">${esc(copy.workdaysChip)}</div>
            <div class="pill-chip" style="flex:1">${esc(copy.weekendChip)}</div>
            <div class="pill-chip" style="flex:1">${esc(copy.allDaysChip)}</div>
          </div>
        </div>
        <div class="primary-btn">${esc(s.add_member_submit)}</div>
      </div>
      <div class="home-pill"></div>`;
  }

  if (slideIndex === 2) {
    // Slide 3: Morgen-Check-In & Bad-Freigabe
    const cards = [
      { name: mMom, status: `${s.main_member_alarm_on} ☀️`, bath: min15 },
      { name: mDad, status: `${s.main_member_alarm_on} ☀️`, bath: min20 },
      { name: mLeo, status: s.main_member_alarm_on, bath: min15 },
      { name: mMia, status: s.main_member_alarm_on, bath: min15 },
    ];
    return `${statusBarHtml(isIos)}
      <div class="app-body">
        <div class="top-bar">
          <div class="brand-title">FamWake <span>${esc(s.app_name_short || 'Familienwecker')}</span></div>
          <div class="icon-btn">⚙</div>
        </div>
        <div class="card" style="display:flex;flex-direction:column;gap:14px">
          <div class="row-between">
            <div>
              <div class="card-title">${esc(s.main_alarm_enabled)}</div>
              <div class="card-sub">${esc(s.main_alarm_enabled_desc)}</div>
            </div>
            <div class="toggle"><div class="toggle-knob"></div></div>
          </div>
          <div class="primary-btn">☀️ ${esc(s.awake_today_desc)}</div>
          <div class="mint-btn">${esc(s.bathroom_free_button)}</div>
          <div class="card-soft" style="border-color:rgba(82,183,136,0.45);background:rgba(82,183,136,0.14)">
            <div style="font-size:${isIos ? '23px' : '19px'};font-weight:700;color:#8CE0B4">✓ ${esc(fmt('notif_bathroom_free_body_arg', mMom))}</div>
          </div>
        </div>
        <div class="section-h">${esc(s.main_family_members)}</div>
        <div class="card-soft row-between">
          <span style="font-size:${isIos ? '24px' : '20px'};font-weight:700">⏱ ${esc(s.buffer_after_bath)}</span>
          <span class="time-pill">${esc(min5)}</span>
        </div>
        ${cards.map((c) => `
          <div class="card-soft row-between">
            <div class="row">
              <div class="avatar" style="background:${avatarColorForName(c.name)}">${esc(initialsForName(c.name))}</div>
              <div>
                <div style="font-size:${isIos ? '26px' : '21px'};font-weight:800">${esc(c.name)}</div>
                <div style="font-size:${isIos ? '21px' : '17px'};color:#8CE0B4;font-weight:700">${esc(c.status)} · 🛁 ${esc(c.bath)}</div>
              </div>
            </div>
            <span style="color:#9FB5CC;font-size:${isIos ? '24px' : '20px'}">✎</span>
          </div>
        `).join('')}
      </div>
      <div class="home-pill"></div>`;
  }

  if (slideIndex === 3) {
    // Slide 4: Aktiver Urlaubsmodus
    const vacEnd = getLocalizedShortDate(baseLang, 2026, 12, 27);
    const firstAlarm = getLocalizedLongDate(baseLang, 2026, 12, 28);
    return `${statusBarHtml(isIos)}
      <div class="app-body">
        <div class="top-bar">
          <div class="brand-title">FamWake <span>${esc(s.app_name_short || 'Familienwecker')}</span></div>
          <div class="icon-btn">⚙</div>
        </div>
        <div class="card" style="border-color:rgba(255,140,66,0.45)">
          <div class="row-between">
            <div class="row">
              <span style="font-size:${isIos ? '34px' : '28px'}">🌴</span>
              <span class="card-title">${esc(s.vacation_mode_banner_title)}</span>
            </div>
            <span class="outline-btn">${esc(s.vacation_mode_end_button)}</span>
          </div>
          <div class="divider"></div>
          <div style="font-size:${isIos ? '25px' : '20px'};font-weight:600">${esc(fmt('vacation_mode_last_day_off', vacEnd))}</div>
          <div style="font-size:${isIos ? '25px' : '20px'};font-weight:800;color:#FF8C42;margin-top:8px">${esc(fmt('vacation_mode_first_alarm', firstAlarm))}</div>
        </div>
        <div class="card">
          <div class="row-between">
            <div class="row">
              <span style="font-size:${isIos ? '28px' : '23px'}">🌴</span>
              <span class="card-title">${esc(s.vacation_mode_title)}</span>
            </div>
            <span class="you-badge" style="background:rgba(82,183,136,0.2);color:#8CE0B4">${esc(s.vacation_mode_active_badge)}</span>
          </div>
          <div class="card-sub" style="margin-top:8px">${esc(s.vacation_mode_duration_subtitle)}</div>
          <div style="display:grid;grid-template-columns:1fr 1fr;gap:10px;margin-top:14px">
            <div class="pill-chip accent">${esc(s.vacation_mode_preset_1week)}</div>
            <div class="pill-chip">${esc(s.vacation_mode_preset_2weeks)}</div>
            <div class="pill-chip">${esc(s.vacation_mode_preset_month_end)}</div>
            <div class="pill-chip">${esc(s.vacation_mode_select_custom_date)}</div>
          </div>
        </div>
        <div class="card-soft" style="flex:1;display:flex;flex-direction:column;align-items:center;justify-content:center;text-align:center;padding:30px">
          <svg width="${isIos ? '150' : '124'}" height="${isIos ? '150' : '124'}" viewBox="0 0 120 120">
            <circle cx="60" cy="60" r="52" fill="#1E3552"/>
            <path d="M72 28C54 32 42 48 44 68C46 84 58 95 75 97C56 102 36 89 32 69C28 46 46 26 72 28Z" fill="#FFD166"/>
            <circle cx="84" cy="40" r="3" fill="#FFF3C4"/>
            <circle cx="94" cy="62" r="2.2" fill="#FFF3C4"/>
            <circle cx="38" cy="36" r="2.2" fill="#FFF3C4"/>
          </svg>
          <div style="font-size:${isIos ? '28px' : '23px'};font-weight:800;margin-top:16px">${esc(s.empty_schedule_title)}</div>
          <div class="card-sub" style="max-width:90%">${esc(s.empty_schedule_description)}</div>
        </div>
      </div>
      <div class="home-pill"></div>`;
  }

  if (slideIndex === 4) {
    // Slide 5: Familien-Einladung mit lokalisiertem Familiennamen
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
          <div class="card-soft row-between" style="margin-top:14px">
            <span style="font-size:${isIos ? '25px' : '21px'};font-weight:700">${esc(mDad)}</span>
            <span style="color:#9FB5CC">👤</span>
          </div>
          <div class="divider"></div>
          <div style="font-size:${isIos ? '21px' : '17px'};color:#9FB5CC">${esc(s.settings_alarm_title)}</div>
          <div class="card-soft row-between" style="margin-top:8px">
            <span style="font-size:${isIos ? '24px' : '20px'};font-weight:600">${esc(fmt('settings_alarm_select', s.settings_alarm_default))}</span>
            <span style="color:#9FB5CC">🔊</span>
          </div>
        </div>
        <div class="card" style="border-color:rgba(227,237,247,0.35)">
          <div class="row">
            <span style="font-size:${isIos ? '26px' : '22px'}">👨‍👩‍👧‍👦</span>
            <span class="card-title">${esc(s.settings_account_title)}</span>
          </div>
          <div class="card-sub" style="margin-top:10px;font-size:${isIos ? '24px' : '20px'};color:#E3EDF7">${esc(fmt('settings_join_code', copy.familyName))}</div>
          <div style="text-align:center;font-size:${isIos ? '52px' : '42px'};font-weight:900;letter-spacing:0.06em;color:#E3EDF7;margin:18px 0">FW-482-FAM</div>
          <div class="primary-btn">👥 ${esc(s.settings_share_code)}</div>
        </div>
        <div class="card row-between">
          <div>
            <div style="font-size:${isIos ? '25px' : '21px'};font-weight:800">${esc(s.settings_gentle_wake_title)}</div>
            <div class="card-sub">${esc(s.settings_gentle_wake_desc)}</div>
          </div>
          <div class="toggle"><div class="toggle-knob"></div></div>
        </div>
      </div>
      <div class="home-pill"></div>`;
  }

  if (slideIndex === 5) {
    // Slide 6: Persönlicher Panda-Weckruf (Phone oben, Text unten, Panda komplett sichtbar)
    const msg = ctx.arrays.ringing_messages?.[0] || '';
    const snoozeTxt = fmt('snooze_counter', 1, 3);
    return `${statusBarHtml(isIos)}
      <div class="app-body" style="justify-content:flex-end;padding-bottom:${isIos ? '64px' : '48px'};gap:${isIos ? '26px' : '18px'}">
        <div style="display:flex;justify-content:center;align-items:center;margin-top:${isIos ? '220px' : '170px'}">
          ${pandaSvg(isIos ? 340 : 280)}
        </div>
        <div style="text-align:center;padding:0 16px">
          <div style="font-size:${isIos ? '54px' : '44px'};font-weight:900;color:#FFFFFF;line-height:1.15">${esc(fmt('ringing_wake_up', mDad))}</div>
          <div style="font-size:${isIos ? '28px' : '22px'};color:rgba(255,255,255,0.92);margin-top:12px;line-height:1.35">${esc(msg)}</div>
        </div>
        <div style="display:flex;flex-direction:column;gap:14px;margin-top:18px">
          <div style="height:${isIos ? '82px' : '68px'};border-radius:18px;background:rgba(45,27,105,0.82);border:1.5px solid rgba(255,255,255,0.5);display:flex;align-items:center;justify-content:center;gap:10px;font-size:${isIos ? '27px' : '22px'};font-weight:700;color:#FFFFFF">
            ⏰ ${esc(snoozeTxt)}
          </div>
          <div style="height:${isIos ? '82px' : '68px'};border-radius:18px;background:rgba(255,255,255,0.94);display:flex;align-items:center;justify-content:center;gap:10px;font-size:${isIos ? '28px' : '23px'};font-weight:800;color:#2D1B69">
            🔕 ${esc(s.ringing_stop)}
          </div>
        </div>
      </div>
      <div class="home-pill dark"></div>`;
  }

  if (slideIndex === 6) {
    // Slide 7: Kinderprofile ohne eigenes Smartphone & Visuelle Morgenroutine
    const kids = [
      { name: mLeo, time: '07:05', bath: min15, leave: '07:55' },
      { name: mMia, time: '07:20', bath: min15, leave: '08:05' },
    ];
    return `${statusBarHtml(isIos)}
      <div class="app-body">
        <div class="top-bar">
          <div class="brand-title">FamWake <span>${esc(s.app_name_short || 'Familienwecker')}</span></div>
          <div class="icon-btn">⚙</div>
        </div>
        <div class="row-between">
          <div class="section-h">${esc(s.main_family_members)}</div>
          <span class="you-badge" style="background:rgba(255,140,66,0.2);color:#FFB37A">${esc(copy.kidsBadge)}</span>
        </div>
        ${kids.map((k) => `
          <div class="card row-between">
            <div class="row">
              <div class="avatar" style="background:${avatarColorForName(k.name)}">${esc(initialsForName(k.name))}</div>
              <div>
                <div style="font-size:${isIos ? '28px' : '23px'};font-weight:800">${esc(k.name)}</div>
                <div class="card-sub">⏰ ${k.time} · 🛁 ${esc(k.bath)} · 🏃 ${k.leave}</div>
              </div>
            </div>
            <div class="row" style="color:#9FB5CC;font-size:${isIos ? '24px' : '20px'}">
              <span>⏸</span><span>✎</span>
            </div>
          </div>
        `).join('')}
        <div class="card" style="flex:1;display:flex;flex-direction:column;gap:14px">
          <div class="card-title">✨ ${esc(copy.routineLabel)} – ${esc(mLeo)}</div>
          <div class="card-soft row-between">
            <span style="font-size:${isIos ? '24px' : '20px'};font-weight:700">1. ⏰ ${esc(mLeo)}</span>
            <span class="time-pill">07:05</span>
          </div>
          <div class="card-soft row-between">
            <span style="font-size:${isIos ? '24px' : '20px'};font-weight:700">2. 🛁 ${esc(s.add_member_bathroom_duration)}</span>
            <span class="time-pill">${esc(min15)}</span>
          </div>
          <div class="card-soft row-between">
            <span style="font-size:${isIos ? '24px' : '20px'};font-weight:700">3. ☕ ${esc(s.add_member_wants_breakfast)}</span>
            <span class="time-pill">07:35</span>
          </div>
          <div class="card-soft row-between">
            <span style="font-size:${isIos ? '24px' : '20px'};font-weight:700">4. 🏃 ${esc(s.add_member_leave_home)}</span>
            <span class="time-pill">07:55</span>
          </div>
        </div>
      </div>
      <div class="home-pill"></div>`;
  }

  // Slide 8: 100 % kostenlos, werbefrei & ohne Abo
  return `${statusBarHtml(isIos)}
    <div class="app-body">
      <div class="top-bar">
        <div class="row">
          <div class="icon-btn">‹</div>
          <div class="screen-title">${esc(s.settings_title)}</div>
        </div>
      </div>
      <div class="card" style="background:linear-gradient(135deg, rgba(82,183,136,0.22), rgba(22,31,42,0.95));border-color:rgba(82,183,136,0.45)">
        <div style="font-size:${isIos ? '28px' : '23px'};font-weight:900;color:#8CE0B4">✓ ${esc(copy.freeBadge)}</div>
        <div class="card-sub" style="margin-top:8px;color:#E3EDF7">${esc(copy.privacyBadge)}</div>
      </div>
      <div class="card">
        <div class="row-between">
          <div>
            <div class="card-title">🌅 ${esc(s.settings_gentle_wake_title)}</div>
            <div class="card-sub">${esc(s.settings_gentle_wake_desc)}</div>
          </div>
          <div class="toggle"><div class="toggle-knob"></div></div>
        </div>
        <div class="divider"></div>
        <div class="row-between">
          <div>
            <div class="card-title">🌙 ${esc(s.settings_evening_reminder_title)}</div>
            <div class="card-sub">${esc(s.settings_evening_reminder_desc)}</div>
          </div>
          <div class="toggle"><div class="toggle-knob"></div></div>
        </div>
      </div>
      <div class="card">
        <div class="row-between">
          <span class="card-title">⏱ ${esc(s.buffer_after_bath)}</span>
          <span class="time-pill">${esc(min5)}</span>
        </div>
        <div class="divider"></div>
        <div class="row-between">
          <span class="card-title">👨‍👩‍👧‍👦 ${esc(copy.familyName)}</span>
          <span class="you-badge">4 / 6</span>
        </div>
        <div class="divider"></div>
        <div class="row-between">
          <span class="card-title">🔔 ${esc(s.settings_alarm_title)}</span>
          <span class="card-sub" style="margin:0">${esc(s.settings_alarm_default)}</span>
        </div>
      </div>
      <div class="card-soft" style="text-align:center">
        <div style="font-size:${isIos ? '24px' : '20px'};font-weight:800;color:#FF8C42">FamWake · v2.3.7</div>
      </div>
    </div>
    <div class="home-pill"></div>`;
}

function buildSlideHtml(slideIndex, ctx) {
  const { isIos, copy, width, height } = ctx;
  const slideCopy = copy.slides[slideIndex];
  const isTopPhone = slideIndex === 5;
  const maxCopyH = isIos ? (isTopPhone ? 430 : 420) : (isTopPhone ? 340 : 310);

  return `
    ${commonStyles(isIos)}
    <div class="canvas" style="width:${width}px;height:${height}px">
      ${!isTopPhone ? `
        <div class="copy-block" data-max-h="${maxCopyH}">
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
        <div class="copy-block bottom" data-max-h="${maxCopyH}">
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
          radial-gradient(circle at 76% 52%, rgba(245, 163, 76, 0.72) 0%, rgba(224, 122, 46, 0.34) 32%, rgba(28, 49, 74, 0) 64%),
          linear-gradient(135deg, #07111F 0%, #0D1E33 52%, #1C314A 100%);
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
        font-weight: 900;
        line-height: 1.05;
        color: #FF8C42;
      }
      .fg-app {
        font-size: 46px;
        font-weight: 900;
        line-height: 1.1;
        color: #FFFFFF;
      }
      .fg-sub {
        margin-top: 22px;
        font-size: 32px;
        font-weight: 800;
        line-height: 1.18;
        color: #FFFFFF;
      }
      .fg-desc {
        margin-top: 12px;
        font-size: 21px;
        font-weight: 600;
        line-height: 1.35;
        color: rgba(243, 247, 251, 0.9);
      }
      .fg-phone {
        position: absolute;
        right: -52px;
        top: -80px;
        width: 500px;
        height: 1040px;
        transform: rotate(-10deg) scale(0.54);
        transform-origin: top center;
        border-radius: 68px;
        background: linear-gradient(145deg, #323740 0%, #15181E 50%, #242830 100%);
        padding: 16px;
        box-shadow: 0 32px 72px rgba(0,0,0,0.65);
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
