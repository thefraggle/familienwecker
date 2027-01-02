import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import crypto from 'node:crypto';
import zlib from 'node:zlib';
import { fileURLToPath } from 'node:url';

const SCRIPT_DIR = path.dirname(fileURLToPath(import.meta.url));
const REPO_ROOT = path.resolve(SCRIPT_DIR, '..', '..');

function makeChunk(type, data) {
  const len = Buffer.alloc(4);
  len.writeUInt32BE(data.length, 0);
  const typeBuf = Buffer.from(type, 'ascii');
  const crcBuf = Buffer.alloc(4);
  const crc = zlib.crc32(Buffer.concat([typeBuf, data])) >>> 0;
  crcBuf.writeUInt32BE(crc, 0);
  return Buffer.concat([len, typeBuf, data, crcBuf]);
}

function buildTestRgbaPng(width, height, rowsWithFilter) {
  const sig = Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]);
  const ihdr = Buffer.alloc(13);
  ihdr.writeUInt32BE(width, 0);
  ihdr.writeUInt32BE(height, 4);
  ihdr[8] = 8; // bitDepth
  ihdr[9] = 6; // RGBA
  ihdr[10] = 0;
  ihdr[11] = 0;
  ihdr[12] = 0;
  const raw = Buffer.concat(rowsWithFilter);
  const compressed = zlib.deflateSync(raw);
  return Buffer.concat([
    sig,
    makeChunk('IHDR', ihdr),
    makeChunk('IDAT', compressed),
    makeChunk('IEND', Buffer.alloc(0)),
  ]);
}

function parsePngInfo(buf) {
  const sig = Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]);
  assert.equal(buf.subarray(0, 8).equals(sig), true, 'Invalid PNG signature');
  let offset = 8;
  let width = 0;
  let height = 0;
  let bitDepth = 0;
  let colorType = -1;
  const idats = [];
  while (offset < buf.length) {
    const length = buf.readUInt32BE(offset);
    const type = buf.subarray(offset + 4, offset + 8).toString('ascii');
    const data = buf.subarray(offset + 8, offset + 8 + length);
    const expectedCrc = buf.readUInt32BE(offset + 8 + length);
    const actualCrc = zlib.crc32(buf.subarray(offset + 4, offset + 8 + length)) >>> 0;
    assert.equal(actualCrc, expectedCrc, `CRC mismatch in chunk ${type}`);
    if (type === 'IHDR') {
      width = data.readUInt32BE(0);
      height = data.readUInt32BE(4);
      bitDepth = data[8];
      colorType = data[9];
    } else if (type === 'IDAT') {
      idats.push(data);
    }
    offset += 12 + length;
  }
  return { width, height, bitDepth, colorType, idat: Buffer.concat(idats) };
}

test('rgbaPngToRgbPng converts RGBA (colorType 6) with filters to valid 24-bit RGB (colorType 2)', async () => {
  const { rgbaPngToRgbPng } = await import('./generate_store_screenshots.mjs');
  // 2x2 RGBA:
  // Row 0 (filter 0 None): (10,20,30,255), (40,50,60,128)
  // Row 1 (filter 1 Sub):  delta (5,5,5,0) -> (5,5,5,0) + (10,10,10,0) = (15,15,15,0)
  const row0 = Buffer.from([0, 10, 20, 30, 255, 40, 50, 60, 128]);
  const row1 = Buffer.from([1, 5, 5, 5, 255, 10, 10, 10, 0]);
  const rgbaPng = buildTestRgbaPng(2, 2, [row0, row1]);

  const rgbPng = rgbaPngToRgbPng(rgbaPng);
  const info = parsePngInfo(rgbPng);
  assert.equal(info.width, 2);
  assert.equal(info.height, 2);
  assert.equal(info.bitDepth, 8);
  assert.equal(info.colorType, 2);

  const inflated = zlib.inflateSync(info.idat);
  // 2 rows * (1 filter byte + 2 * 3 RGB bytes) = 14 bytes
  assert.equal(inflated.length, 14);
  assert.deepEqual(
    [...inflated],
    [
      0, 10, 20, 30, 40, 50, 60,
      0, 5, 5, 5, 15, 15, 15,
    ]
  );
});

test('store_screenshot_copy covers all 29 Play locales, 25 iOS locales, and formats Android strings', async () => {
  const {
    ANDROID_LOCALE_TO_BASE,
    IOS_LOCALE_TO_BASE,
    BASE_LANG_COPY,
    loadAndroidStrings,
    formatAndroidString,
    getLocalizedWeekdays,
  } = await import('./store_screenshot_copy.mjs');

  assert.deepEqual(getLocalizedWeekdays('vi'), ['T2', 'T3', 'T4', 'T5', 'T6', 'T7', 'CN']);

  assert.equal(Object.keys(ANDROID_LOCALE_TO_BASE).length, 29);
  assert.equal(Object.keys(IOS_LOCALE_TO_BASE).length, 25);

  const allBases = new Set([
    ...Object.values(ANDROID_LOCALE_TO_BASE),
    ...Object.values(IOS_LOCALE_TO_BASE),
  ]);

  for (const base of allBases) {
    const copy = BASE_LANG_COPY[base];
    assert.ok(copy, `Missing BASE_LANG_COPY for ${base}`);
    assert.equal(copy.slides.length, 8, `Expected 8 slides for ${base}`);
    for (const s of copy.slides) {
      assert.ok(s.headline && s.headline.trim().length > 0, `Missing headline in ${base}`);
      assert.ok(s.subtitle && s.subtitle.trim().length > 0, `Missing subtitle in ${base}`);
    }
    const slide8Text = `${copy.slides[7].headline} ${copy.slides[7].subtitle}`;
    for (const forbidden of ['100%', '100 %', '%100', '১০০%', '१००%', '完全無料']) {
      assert.equal(slide8Text.includes(forbidden), false, `Slide 8 in ${base} must not contain "${forbidden}"`);
    }
    assert.ok(copy.featureGraphic.subtitle && copy.featureGraphic.desc, `Missing featureGraphic copy in ${base}`);
    assert.ok(copy.familyName && copy.familyName.trim().length >= 2, `Missing familyName in ${base}`);
    assert.notEqual(copy.familyName.trim().toLowerCase(), 'famille', `Bare "Famille" not allowed in ${base}`);
    assert.equal(copy.members.length, 4, `Expected 4 members in ${base}`);

    const strings = loadAndroidStrings(base, REPO_ROOT);
    assert.ok(strings.strings.main_alarm_enabled, `Missing main_alarm_enabled in ${base}`);
    assert.ok(strings.arrays.ringing_messages?.length > 0, `Missing ringing_messages in ${base}`);
  }

  assert.equal(
    formatAndroidString('Badezimmer: %1$s bis %2$s', '06:45', '07:00'),
    'Badezimmer: 06:45 bis 07:00'
  );
  assert.equal(
    formatAndroidString('Schlummern (%1$d/%2$d)', 1, 3),
    'Schlummern (1/3)'
  );
  assert.equal(
    formatAndroidString('"Sonntag\\"s &amp; Montag\\\'s %s"', 'Plan'),
    'Sonntag"s & Montag\'s Plan'
  );
});

test('sync_playstore_metadata uploads texts and images sequentially via edits.images.upload', async () => {
  const { runSync } = await import('./sync_playstore_metadata.mjs');
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), 'famwake-sync-test-'));
  try {
    const deDir = path.join(tmpDir, 'de-DE');
    const ssDir = path.join(deDir, 'images', 'phoneScreenshots');
    fs.mkdirSync(ssDir, { recursive: true });
    fs.writeFileSync(path.join(deDir, 'title.txt'), 'FamWake: Familienwecker\n');
    fs.writeFileSync(path.join(deDir, 'short_description.txt'), 'Smarter Familienwecker.\n');
    fs.writeFileSync(path.join(deDir, 'full_description.txt'), 'Beschreibung.\n');

    const rgbPng = (() => {
      const sig = Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]);
      const ihdr = Buffer.alloc(13);
      ihdr.writeUInt32BE(1, 0);
      ihdr.writeUInt32BE(1, 4);
      ihdr[8] = 8;
      ihdr[9] = 2; // RGB
      const idat = zlib.deflateSync(Buffer.from([0, 255, 0, 0]));
      return Buffer.concat([sig, makeChunk('IHDR', ihdr), makeChunk('IDAT', idat), makeChunk('IEND', Buffer.alloc(0))]);
    })();
    fs.writeFileSync(path.join(ssDir, '01_Slide.png'), rgbPng);
    fs.writeFileSync(path.join(ssDir, '02_Slide.png'), rgbPng);
    fs.writeFileSync(path.join(deDir, 'images', 'featureGraphic.png'), rgbPng);

    const { privateKey } = crypto.generateKeyPairSync('rsa', { modulusLength: 2048 });
    const sa = {
      client_email: 'test@example.iam.gserviceaccount.com',
      private_key: privateKey.export({ type: 'pkcs8', format: 'pem' }),
    };

    const calls = [];
    let inFlight = 0;
    let maxInFlight = 0;
    const mockFetch = async (url, init = {}) => {
      inFlight += 1;
      maxInFlight = Math.max(maxInFlight, inFlight);
      calls.push({ method: init.method || 'GET', url, headers: init.headers || {}, body: init.body });
      await new Promise((r) => setTimeout(r, 2));
      inFlight -= 1;

      if (url === 'https://oauth2.googleapis.com/token') {
        return new Response(JSON.stringify({ access_token: 'mock-token' }), { status: 200 });
      }
      if (url.endsWith('/edits') && init.method === 'POST') {
        return new Response(JSON.stringify({ id: 'edit-123' }), { status: 200 });
      }
      if (url.endsWith('/edits/edit-123/listings') && (!init.method || init.method === 'GET')) {
        return new Response(JSON.stringify({ listings: [{ language: 'de-DE' }] }), { status: 200 });
      }
      if (init.method === 'DELETE' && url.includes('/phoneScreenshots')) {
        return new Response(JSON.stringify({ error: { code: 404, message: 'No images' } }), { status: 404 });
      }
      return new Response(JSON.stringify({ ok: true }), { status: 200 });
    };

    await runSync({
      withImages: true,
      metadataDir: tmpDir,
      serviceAccount: sa,
      fetchImpl: mockFetch,
    });

    assert.equal(maxInFlight, 1, 'API calls on an edit must be strictly sequential');
    const ops = calls.map((c) => `${c.method} ${c.url}`);
    const putIdx = ops.findIndex((o) => o.includes('PUT ') && o.endsWith('/listings/de-DE'));
    const delSsIdx = ops.findIndex((o) => o.includes('DELETE ') && o.endsWith('/listings/de-DE/phoneScreenshots'));
    const postSs1Idx = ops.findIndex((o) => o.includes('POST ') && o.includes('/listings/de-DE/phoneScreenshots?uploadType=media'));
    const postSs2Idx = ops.findLastIndex((o) => o.includes('POST ') && o.includes('/listings/de-DE/phoneScreenshots?uploadType=media'));
    const delFgIdx = ops.findIndex((o) => o.includes('DELETE ') && o.endsWith('/listings/de-DE/featureGraphic'));
    const postFgIdx = ops.findIndex((o) => o.includes('POST ') && o.includes('/listings/de-DE/featureGraphic?uploadType=media'));
    const commitIdx = ops.findIndex((o) => o.includes('POST ') && o.endsWith('/edits/edit-123:commit'));

    assert.ok(putIdx > 0);
    assert.ok(delSsIdx > putIdx);
    assert.ok(postSs1Idx > delSsIdx);
    assert.ok(postSs2Idx > postSs1Idx);
    assert.ok(delFgIdx > postSs2Idx);
    assert.ok(postFgIdx > delFgIdx);
    assert.ok(commitIdx > postFgIdx);
    assert.equal(calls[postFgIdx].headers['Content-Type'], 'image/png');
    assert.ok(Buffer.isBuffer(calls[postFgIdx].body));
  } finally {
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
});

test('sync_playstore_metadata retries transient 503/429 responses and extracts single-line Google API error messages', async () => {
  const { runSync } = await import('./sync_playstore_metadata.mjs');
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), 'famwake-retry-test-'));
  try {
    const deDir = path.join(tmpDir, 'de-DE');
    const ssDir = path.join(deDir, 'images', 'phoneScreenshots');
    fs.mkdirSync(ssDir, { recursive: true });
    fs.writeFileSync(path.join(deDir, 'title.txt'), 'FamWake: Familienwecker\n');
    fs.writeFileSync(path.join(deDir, 'short_description.txt'), 'Smarter Familienwecker.\n');
    fs.writeFileSync(path.join(deDir, 'full_description.txt'), 'Beschreibung.\n');

    const rgbPng = (() => {
      const sig = Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]);
      const ihdr = Buffer.alloc(13);
      ihdr.writeUInt32BE(1, 0);
      ihdr.writeUInt32BE(1, 4);
      ihdr[8] = 8;
      ihdr[9] = 2;
      const idat = zlib.deflateSync(Buffer.from([0, 255, 0, 0]));
      return Buffer.concat([sig, makeChunk('IHDR', ihdr), makeChunk('IDAT', idat), makeChunk('IEND', Buffer.alloc(0))]);
    })();
    fs.writeFileSync(path.join(ssDir, '01_Slide.png'), rgbPng);
    fs.writeFileSync(path.join(ssDir, '02_Slide.png'), rgbPng);
    fs.writeFileSync(path.join(deDir, 'images', 'featureGraphic.png'), rgbPng);

    const { privateKey } = crypto.generateKeyPairSync('rsa', { modulusLength: 2048 });
    const sa = {
      client_email: 'test@example.iam.gserviceaccount.com',
      private_key: privateKey.export({ type: 'pkcs8', format: 'pem' }),
    };

    let delAttempts = 0;
    let postSsAttempts = 0;
    let committed = false;
    const mockFetchRetry = async (url, init = {}) => {
      if (url === 'https://oauth2.googleapis.com/token') {
        return new Response(JSON.stringify({ access_token: 'mock-token' }), { status: 200 });
      }
      if (url.endsWith('/edits') && init.method === 'POST') {
        return new Response(JSON.stringify({ id: 'edit-retry' }), { status: 200 });
      }
      if (url.endsWith('/edits/edit-retry/listings') && (!init.method || init.method === 'GET')) {
        return new Response(JSON.stringify({ listings: [{ language: 'de-DE' }] }), { status: 200 });
      }
      if (init.method === 'DELETE' && url.includes('/phoneScreenshots')) {
        delAttempts += 1;
        if (delAttempts <= 2) {
          return new Response('{\n  "error": {\n    "code": 503,\n    "message": "The service is currently unavailable."\n  }\n}', { status: 503 });
        }
        return new Response(JSON.stringify({ ok: true }), { status: 200 });
      }
      if (init.method === 'POST' && url.includes('/phoneScreenshots?uploadType=media')) {
        postSsAttempts += 1;
        if (postSsAttempts === 1) {
          return new Response('{\n  "error": {\n    "code": 429,\n    "message": "Too many requests"\n  }\n}', { status: 429 });
        }
        return new Response(JSON.stringify({ ok: true }), { status: 200 });
      }
      if (url.endsWith('/edits/edit-retry:commit')) {
        committed = true;
      }
      return new Response(JSON.stringify({ ok: true }), { status: 200 });
    };

    await runSync({
      withImages: true,
      metadataDir: tmpDir,
      serviceAccount: sa,
      fetchImpl: mockFetchRetry,
      retryBaseDelayMs: 1,
    });

    assert.equal(delAttempts, 3, 'Should retry 503 twice and succeed on 3rd attempt');
    assert.equal(postSsAttempts, 3, 'Should retry 429 once and upload both screenshots');
    assert.equal(committed, true, 'Should commit edit after transient retries');

    const mockFetchPerm500 = async (url, init = {}) => {
      if (url === 'https://oauth2.googleapis.com/token') {
        return new Response(JSON.stringify({ access_token: 'mock-token' }), { status: 200 });
      }
      if (url.endsWith('/edits') && init.method === 'POST') {
        return new Response(JSON.stringify({ id: 'edit-perm' }), { status: 200 });
      }
      if (url.endsWith('/edits/edit-perm/listings') && (!init.method || init.method === 'GET')) {
        return new Response(JSON.stringify({ listings: [{ language: 'de-DE' }] }), { status: 200 });
      }
      if (init.method === 'PUT' && url.includes('/listings/de-DE')) {
        return new Response('{\n  "error": {\n    "code": 500,\n    "message": "Backend transient failure"\n  }\n}', { status: 500 });
      }
      return new Response(JSON.stringify({ ok: true }), { status: 200 });
    };

    await assert.rejects(
      () =>
        runSync({
          withImages: false,
          metadataDir: tmpDir,
          serviceAccount: sa,
          fetchImpl: mockFetchPerm500,
          retryBaseDelayMs: 1,
        }),
      (err) => {
        assert.equal(err.message.includes('\n'), false, 'Error message must be single-line');
        assert.equal(err.message.includes('{'), false, 'Error message must not contain raw JSON braces');
        assert.ok(err.message.includes('Backend transient failure'), 'Should extract Google error message');
        return true;
      }
    );
  } finally {
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
});

test('panda_mascot.png exists and renderer contains no fabricated UI feature blocks', () => {
  const mascotPath = path.join(REPO_ROOT, 'distribution', 'assets', 'icons', 'panda_mascot.png');
  assert.ok(fs.existsSync(mascotPath), 'Missing distribution/assets/icons/panda_mascot.png');
  const genSrc = fs.readFileSync(path.join(SCRIPT_DIR, 'generate_store_screenshots.mjs'), 'utf8');
  for (const forbidden of ['routineLabel', 'freeBadge', 'privacyBadge', 'kidsBadge']) {
    assert.equal(genSrc.includes(forbidden), false, `Fabricated UI token ${forbidden} must not be rendered`);
  }
});

test('generate_store_screenshots renders 24-bit RGB Light-Theme PNGs across complex scripts via Chrome', async () => {
  const { generateAll } = await import('./generate_store_screenshots.mjs');
  const tmpOut = fs.mkdtempSync(path.join(os.tmpdir(), 'famwake-render-test-'));
  try {
    await generateAll({
      platform: 'all',
      locales: ['de-DE', 'en-US', 'vi', 'ru-RU', 'ja-JP', 'bn-BD'],
      outDir: tmpOut,
    });

    for (const loc of ['de-DE', 'en-US', 'vi', 'ru-RU', 'ja-JP', 'bn-BD']) {
      const androidSlide1 = path.join(tmpOut, 'android', loc, 'images', 'phoneScreenshots', '01_Slide.png');
      const androidFg = path.join(tmpOut, 'android', loc, 'images', 'featureGraphic.png');
      for (const [file, w, h] of [
        [androidSlide1, 1080, 1920],
        [androidFg, 1024, 500],
      ]) {
        assert.ok(fs.existsSync(file), `Missing output: ${file}`);
        const buf = fs.readFileSync(file);
        assert.ok(buf.length > 20 * 1024, `File too small (${buf.length} B): ${file}`);
        const info = parsePngInfo(buf);
        assert.equal(info.width, w, `Wrong width for ${file}`);
        assert.equal(info.height, h, `Wrong height for ${file}`);
        assert.equal(info.colorType, 2, `Alpha channel must be stripped (colorType 2) in ${file}`);
      }
      // Verify Light-Theme screen background (unfilter scanlines since Chrome PNG uses row filters)
      const info1 = parsePngInfo(fs.readFileSync(androidSlide1));
      const raw1 = zlib.inflateSync(info1.idat);
      const bpp = 3;
      const srcStride = info1.width * bpp;
      let prevRow = Buffer.alloc(srcStride);
      let rgbAtSample = null;
      for (let y = 0; y <= 560; y += 1) {
        const rowStart = y * (srcStride + 1);
        const filter = raw1[rowStart];
        const curRow = Buffer.alloc(srcStride);
        for (let i = 0; i < srcStride; i += 1) {
          const x = raw1[rowStart + 1 + i];
          const a = i >= bpp ? curRow[i - bpp] : 0;
          const b = prevRow[i];
          const c = i >= bpp ? prevRow[i - bpp] : 0;
          let val = x;
          if (filter === 1) val = (x + a) & 0xff;
          else if (filter === 2) val = (x + b) & 0xff;
          else if (filter === 3) val = (x + ((a + b) >> 1)) & 0xff;
          else if (filter === 4) {
            const p = a + b - c;
            const pa = Math.abs(p - a), pb = Math.abs(p - b), pc = Math.abs(p - c);
            const pr = (pa <= pb && pa <= pc) ? a : (pb <= pc ? b : c);
            val = (x + pr) & 0xff;
          }
          curRow[i] = val;
        }
        if (y === 560) {
          const p = 300 * 3;
          rgbAtSample = [curRow[p], curRow[p + 1], curRow[p + 2]];
        }
        prevRow = curRow;
      }
      const [r, g, b] = rgbAtSample;
      assert.ok(r > 220 && g > 220 && b > 220, `Expected bright Light-Theme screen at (300,560) in ${loc}, got rgb(${r},${g},${b})`);
    }

    const ios17Slide1 = path.join(tmpOut, 'ios', 'en-US', 'iPhone 17 Pro Max-01_Slide.png');
    const ios11Slide1 = path.join(tmpOut, 'ios', 'en-US', 'iPhone 11 Pro Max-01_Slide.png');
    for (const [file, w, h] of [
      [ios17Slide1, 1290, 2796],
      [ios11Slide1, 1242, 2688],
    ]) {
      assert.ok(fs.existsSync(file), `Missing output: ${file}`);
      const info = parsePngInfo(fs.readFileSync(file));
      assert.equal(info.width, w, `Wrong width for ${file}`);
      assert.equal(info.height, h, `Wrong height for ${file}`);
      assert.equal(info.colorType, 2, `Alpha channel must be stripped (colorType 2) in ${file}`);
    }
  } finally {
    fs.rmSync(tmpOut, { recursive: true, force: true });
  }
});

test('cleanupChromeSession awaits process exit before deleting userDataDir', async () => {
  const { cleanupChromeSession } = await import('./generate_store_screenshots.mjs');
  const { EventEmitter } = await import('node:events');

  const tmpUserDir = fs.mkdtempSync(path.join(os.tmpdir(), 'famwake-cleanup-test-'));
  const defaultDir = path.join(tmpUserDir, 'Default');
  fs.mkdirSync(defaultDir, { recursive: true });

  const proc = new EventEmitter();
  proc.exitCode = null;
  proc.killed = false;
  proc.kill = () => {
    setTimeout(() => {
      fs.writeFileSync(path.join(defaultDir, 'Preferences'), '{"ok":true}');
      proc.exitCode = 0;
      proc.emit('exit', 0);
    }, 60);
    return true;
  };

  await cleanupChromeSession({ proc, userDataDir: tmpUserDir });
  assert.equal(fs.existsSync(tmpUserDir), false, 'userDataDir must be removed after proc exits');
});

test('all 29 Play Store full_description.txt omit 100% free / forever promises and respect byte limits', () => {
  const metaBase = path.join(REPO_ROOT, 'android', 'fastlane', 'metadata', 'android');
  const locales = fs.readdirSync(metaBase).filter((d) => fs.statSync(path.join(metaBase, d)).isDirectory()).sort();
  assert.equal(locales.length, 29);

  const forbiddenForever = [
    'free forever',
    'gratuitas para siempre',
    'bezpłatne na zawsze',
    'gratis selamanya',
    'miễn phí mãi mãi',
    '평생 무료',
    '永久免费',
    'ずっと完全無料',
    'sonsuza kadar ücretsizdir',
    'навсегда бесплатны',
    'назавжди безкоштовні',
    'हमेशा के लिए मुफ़्त',
    'कायम मोफत',
    'চিরকাল সম্পূর্ণ ফ্রি',
  ];

  for (const loc of locales) {
    const fullPath = path.join(metaBase, loc, 'full_description.txt');
    const txt = fs.readFileSync(fullPath, 'utf8');
    const utf8Bytes = Buffer.byteLength(txt, 'utf8');
    const utf16Units = Buffer.byteLength(txt, 'utf16le') / 2;
    assert.ok(utf8Bytes <= 3900, `${loc} full_description.txt exceeds 3900 UTF-8 bytes (${utf8Bytes})`);
    assert.ok(utf16Units <= 4000, `${loc} full_description.txt exceeds 4000 UTF-16 units (${utf16Units})`);

    const withoutAuto = txt.replace(/Reprise 100%\s*automatique/gi, '');
    assert.equal(
      /(100\s*%|%\s*100|১০০%|१००%)/.test(withoutAuto),
      false,
      `${loc} full_description.txt must not contain 100% price/free claim`
    );
    const lower = txt.toLowerCase();
    for (const phrase of forbiddenForever) {
      assert.equal(lower.includes(phrase.toLowerCase()), false, `${loc} must not contain "${phrase}"`);
    }
  }
});
