#!/usr/bin/env node
import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';

const SCRIPT_DIR = path.dirname(fileURLToPath(import.meta.url));
const REPO_ROOT = path.resolve(SCRIPT_DIR, '..', '..');
const DEFAULT_PACKAGE_NAME = process.env.PLAY_PACKAGE_NAME || 'de.familienwecker.famwake';
const DEFAULT_METADATA_DIR = path.resolve(REPO_ROOT, 'android', 'fastlane', 'metadata', 'android');
const PNG_SIG = Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]);

function assertSafeRepoPath(targetPath) {
  const resolved = path.resolve(targetPath);
  const allowedRoots = [REPO_ROOT, fs.realpathSync(REPO_ROOT)];
  const tmpDir = process.env.TMPDIR || '/tmp';
  allowedRoots.push(path.resolve(tmpDir), '/tmp', '/private/tmp');
  const ok = allowedRoots.some((base) => resolved === base || resolved.startsWith(base + path.sep));
  if (!ok) {
    throw new Error(`Path outside allowed workspace: ${targetPath}`);
  }
  return resolved;
}

const LIMITS = {
  title: 30,
  shortDescription: 80,
  fullDescription: 4000,
};

function utf16Len(str) {
  return Buffer.byteLength(str, 'utf16le') / 2;
}

function assertValidRgbPng(filePath) {
  const safePath = assertSafeRepoPath(filePath);
  const buf = fs.readFileSync(safePath);
  if (buf.length < 26 || !buf.subarray(0, 8).equals(PNG_SIG)) {
    throw new Error(`Invalid PNG file: ${filePath}`);
  }
  const ihdrType = buf.subarray(12, 16).toString('ascii');
  if (ihdrType !== 'IHDR') {
    throw new Error(`Missing IHDR chunk in ${filePath}`);
  }
  const colorType = buf[25];
  if (colorType === 6 || colorType === 4) {
    throw new Error(`PNG has alpha channel (colorType=${colorType}), not allowed by Play Console: ${filePath}`);
  }
}

function readLocalPlayListings(metadataDir, localeFilter = null) {
  if (!fs.existsSync(metadataDir)) {
    throw new Error(`Missing fastlane metadata directory: ${metadataDir}`);
  }
  const locales = fs
    .readdirSync(metadataDir, { withFileTypes: true })
    .filter((d) => d.isDirectory())
    .map((d) => d.name)
    .filter((loc) => !localeFilter || localeFilter.has(loc))
    .sort();

  const listings = {};
  for (const locale of locales) {
    const dir = path.join(metadataDir, locale);
    const titlePath = path.join(dir, 'title.txt');
    const shortPath = path.join(dir, 'short_description.txt');
    const fullPath = path.join(dir, 'full_description.txt');

    if (!fs.existsSync(titlePath) || !fs.existsSync(shortPath) || !fs.existsSync(fullPath)) {
      continue;
    }

    const title = fs.readFileSync(assertSafeRepoPath(titlePath), 'utf8').trim();
    const shortDescription = fs.readFileSync(assertSafeRepoPath(shortPath), 'utf8').trim();
    const fullDescription = fs.readFileSync(assertSafeRepoPath(fullPath), 'utf8').trim();

    if (utf16Len(title) > LIMITS.title) {
      throw new Error(`[${locale}] title exceeds ${LIMITS.title} UTF-16 units (${utf16Len(title)})`);
    }
    if (utf16Len(shortDescription) > LIMITS.shortDescription) {
      throw new Error(`[${locale}] short_description exceeds ${LIMITS.shortDescription} UTF-16 units (${utf16Len(shortDescription)})`);
    }
    if (utf16Len(fullDescription) > LIMITS.fullDescription) {
      throw new Error(`[${locale}] full_description exceeds ${LIMITS.fullDescription} UTF-16 units (${utf16Len(fullDescription)})`);
    }

    const ssDir = path.join(dir, 'images', 'phoneScreenshots');
    const fgPath = path.join(dir, 'images', 'featureGraphic.png');
    const screenshots = fs.existsSync(ssDir)
      ? fs
          .readdirSync(ssDir)
          .filter((f) => f.endsWith('.png'))
          .sort()
          .map((f) => path.join(ssDir, f))
      : [];

    listings[locale] = {
      title,
      shortDescription,
      fullDescription,
      screenshots,
      featureGraphic: fs.existsSync(fgPath) ? fgPath : null,
    };
  }
  return listings;
}

function validateListingImages(listings) {
  for (const [locale, item] of Object.entries(listings)) {
    if (item.screenshots.length < 2 || item.screenshots.length > 8) {
      throw new Error(`[${locale}] phoneScreenshots count must be 2..8 (got ${item.screenshots.length})`);
    }
    for (const ssPath of item.screenshots) {
      assertValidRgbPng(ssPath);
    }
    if (!item.featureGraphic) {
      throw new Error(`[${locale}] missing images/featureGraphic.png`);
    }
    assertValidRgbPng(item.featureGraphic);
  }
}

async function getGoogleAccessToken(serviceAccount, fetchImpl = fetch) {
  const now = Math.floor(Date.now() / 1000);
  const b64u = (obj) => Buffer.from(JSON.stringify(obj)).toString('base64url');
  const header = b64u({ alg: 'RS256', typ: 'JWT' });
  const claim = b64u({
    iss: serviceAccount.client_email,
    scope: 'https://www.googleapis.com/auth/androidpublisher',
    aud: 'https://oauth2.googleapis.com/token',
    iat: now,
    exp: now + 3600,
  });
  const signingInput = `${header}.${claim}`;
  const signature = crypto
    .sign('RSA-SHA256', Buffer.from(signingInput), serviceAccount.private_key)
    .toString('base64url');

  const res = await fetchImpl('https://oauth2.googleapis.com/token', {
    method: 'POST',
    headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
    body: new URLSearchParams({
      grant_type: 'urn:ietf:params:oauth:grant-type:jwt-bearer',
      assertion: `${signingInput}.${signature}`,
    }),
  });
  const data = await res.json();
  if (!res.ok || !data.access_token) {
    throw new Error(`Google OAuth token exchange failed (${res.status}): ${JSON.stringify(data)}`);
  }
  return data.access_token;
}

const TRANSIENT_HTTP_STATUSES = new Set([429, 500, 502, 503, 504]);

function formatPlayApiErrorText(text) {
  if (!text) return 'Unknown error';
  try {
    const parsed = JSON.parse(text);
    const msg = parsed?.error?.message;
    if (typeof msg === 'string' && msg.trim().length > 0) {
      return msg.replace(/\s+/g, ' ').trim();
    }
  } catch {
    // Non-JSON response body
  }
  return String(text).replace(/[{}]/g, '').replace(/\s+/g, ' ').trim();
}

async function playApi(
  token,
  method,
  url,
  { body, contentType, fetchImpl = fetch, maxRetries = 4, retryBaseDelayMs = 1500 } = {}
) {
  const headers = { Authorization: `Bearer ${token}` };
  let payload = body;
  if (Buffer.isBuffer(body)) {
    headers['Content-Type'] = contentType || 'image/png';
  } else if (body !== undefined) {
    headers['Content-Type'] = contentType || 'application/json';
    payload = JSON.stringify(body);
  }

  for (let attempt = 0; attempt <= maxRetries; attempt += 1) {
    try {
      const res = await fetchImpl(url, {
        method,
        headers,
        body: payload,
      });
      const text = await res.text();
      if (!res.ok) {
        if (TRANSIENT_HTTP_STATUSES.has(res.status) && attempt < maxRetries) {
          const delayMs = retryBaseDelayMs * (2 ** attempt);
          console.warn(`Transient Google Play API ${res.status} on ${method} ${url} — retrying in ${delayMs}ms (${attempt + 1}/${maxRetries})`);
          await new Promise((resolve) => setTimeout(resolve, delayMs));
          continue;
        }
        const err = new Error(`Google Play API ${method} ${url} failed (${res.status}): ${formatPlayApiErrorText(text)}`);
        err.status = res.status;
        err.responseText = text;
        throw err;
      }
      return text ? JSON.parse(text) : {};
    } catch (err) {
      if (err?.status !== undefined) {
        throw err;
      }
      if (attempt < maxRetries) {
        const delayMs = retryBaseDelayMs * (2 ** attempt);
        console.warn(`Network error on ${method} ${url} (${err?.message || err}) — retrying in ${delayMs}ms (${attempt + 1}/${maxRetries})`);
        await new Promise((resolve) => setTimeout(resolve, delayMs));
        continue;
      }
      throw err;
    }
  }
}

async function commitEdit(token, baseUrl, editId, { fetchImpl = fetch, retryBaseDelayMs = 1500 } = {}) {
  try {
    await playApi(token, 'POST', `${baseUrl}/edits/${editId}:commit`, { fetchImpl, retryBaseDelayMs });
    console.log(`Committed Google Play edit ${editId} cleanly.`);
  } catch (err) {
    if (err.status === 400 && String(err.responseText || '').includes('changesNotSentForReview')) {
      await playApi(token, 'POST', `${baseUrl}/edits/${editId}:commit?changesNotSentForReview=true`, {
        fetchImpl,
        retryBaseDelayMs,
      });
      console.log(`Committed Google Play edit ${editId} (changesNotSentForReview=true).`);
    } else {
      throw err;
    }
  }
}

async function replaceLocaleImages({
  token,
  baseUrl,
  uploadBaseUrl,
  editId,
  locale,
  imageType,
  filePaths,
  fetchImpl,
  retryBaseDelayMs = 1500,
}) {
  const listingImgUrl = `${baseUrl}/edits/${editId}/listings/${encodeURIComponent(locale)}/${imageType}`;
  try {
    await playApi(token, 'DELETE', listingImgUrl, { fetchImpl, retryBaseDelayMs });
  } catch (err) {
    if (err.status !== 404) throw err;
  }

  const uploadUrl = `${uploadBaseUrl}/edits/${editId}/listings/${encodeURIComponent(locale)}/${imageType}?uploadType=media`;
  for (const filePath of filePaths) {
    const bytes = fs.readFileSync(assertSafeRepoPath(filePath));
    await playApi(token, 'POST', uploadUrl, {
      body: bytes,
      contentType: 'image/png',
      fetchImpl,
      retryBaseDelayMs,
    });
  }
}

function parseCliArgs(argv) {
  const dryRun = argv.includes('--dry-run');
  const imagesOnly = argv.includes('--images-only');
  const withImages = imagesOnly || argv.includes('--with-images');
  let locales = null;
  for (let i = 0; i < argv.length; i += 1) {
    if (argv[i] === '--locales' && argv[i + 1]) {
      locales = argv[++i].split(',').map((s) => s.trim()).filter(Boolean);
    } else if (argv[i].startsWith('--locales=')) {
      locales = argv[i].split('=')[1].split(',').map((s) => s.trim()).filter(Boolean);
    }
  }
  return { dryRun, withImages, imagesOnly, locales };
}

export async function runSync(options = {}) {
  const cli = options.fromCli ? parseCliArgs(process.argv.slice(2)) : {};
  const dryRun = options.dryRun ?? cli.dryRun ?? false;
  const imagesOnly = options.imagesOnly ?? cli.imagesOnly ?? false;
  const withImages = options.withImages ?? cli.withImages ?? imagesOnly;
  const metadataDir = options.metadataDir || DEFAULT_METADATA_DIR;
  const packageName = options.packageName || DEFAULT_PACKAGE_NAME;
  const fetchImpl = options.fetchImpl || fetch;
  const localeFilter = options.locales || cli.locales ? new Set(options.locales || cli.locales) : null;

  const listings = readLocalPlayListings(metadataDir, localeFilter);
  const localeKeys = Object.keys(listings);

  console.log(`Validated ${localeKeys.length} local Play Store listings (UTF-16 limits OK).`);
  if (withImages) {
    validateListingImages(listings);
    console.log(`Validated 24-bit RGB screenshots (8x) + featureGraphic for ${localeKeys.length} locales.`);
  }
  if (dryRun) {
    console.log('Dry run complete; skipping Google Play API calls.');
    return;
  }

  let serviceAccount = options.serviceAccount;
  if (!serviceAccount) {
    const saRaw = process.env.SERVICE_ACCOUNT_JSON || process.env.GOOGLE_PLAY_SERVICE_ACCOUNT_JSON;
    if (!saRaw) {
      throw new Error('Missing SERVICE_ACCOUNT_JSON (or GOOGLE_PLAY_SERVICE_ACCOUNT_JSON)');
    }
    serviceAccount = JSON.parse(saRaw);
  }

  const token = await getGoogleAccessToken(serviceAccount, fetchImpl);
  const encodedPkg = encodeURIComponent(packageName);
  const baseUrl = `https://androidpublisher.googleapis.com/androidpublisher/v3/applications/${encodedPkg}`;
  const uploadBaseUrl = `https://androidpublisher.googleapis.com/upload/androidpublisher/v3/applications/${encodedPkg}`;
  const retryBaseDelayMs = options.retryBaseDelayMs ?? 1500;
  const batchSize = options.batchSize ?? (withImages ? 10 : 50);

  const probeEdit = await playApi(token, 'POST', `${baseUrl}/edits`, { body: {}, fetchImpl, retryBaseDelayMs });
  let activePlayLocales = new Set();
  try {
    const existing = await playApi(token, 'GET', `${baseUrl}/edits/${probeEdit.id}/listings`, {
      fetchImpl,
      retryBaseDelayMs,
    });
    for (const item of existing.listings || []) {
      if (item.language) activePlayLocales.add(item.language);
    }
    console.log(`Active Play Console listings: ${activePlayLocales.size} locales`);
  } catch (err) {
    console.warn(`Could not list existing Play Store locales (${err.message}); attempting all local folders.`);
  }

  const targetLocales = localeKeys.filter((loc) => activePlayLocales.size === 0 || activePlayLocales.has(loc));
  for (const loc of localeKeys) {
    if (!targetLocales.includes(loc)) {
      console.log(`Skipping ${loc} (not active in Play Console listings)`);
    }
  }

  let totalUpdated = 0;
  for (let start = 0; start < targetLocales.length; start += batchSize) {
    const batch = targetLocales.slice(start, start + batchSize);
    const editId = start === 0
      ? probeEdit.id
      : (await playApi(token, 'POST', `${baseUrl}/edits`, { body: {}, fetchImpl, retryBaseDelayMs })).id;
    console.log(`Opened Google Play edit ${editId} for ${packageName} (${batch.length} locales: ${batch[0]}..${batch[batch.length - 1]})`);

    let batchUpdated = 0;
    for (const locale of batch) {
      const listing = listings[locale];
      try {
        if (!imagesOnly) {
          await playApi(token, 'PUT', `${baseUrl}/edits/${editId}/listings/${encodeURIComponent(locale)}`, {
            body: {
              language: locale,
              title: listing.title,
              shortDescription: listing.shortDescription,
              fullDescription: listing.fullDescription,
            },
            fetchImpl,
            retryBaseDelayMs,
          });
        }

        if (withImages) {
          await replaceLocaleImages({
            token,
            baseUrl,
            uploadBaseUrl,
            editId,
            locale,
            imageType: 'phoneScreenshots',
            filePaths: listing.screenshots,
            fetchImpl,
            retryBaseDelayMs,
          });
          if (listing.featureGraphic) {
            await replaceLocaleImages({
              token,
              baseUrl,
              uploadBaseUrl,
              editId,
              locale,
              imageType: 'featureGraphic',
              filePaths: [listing.featureGraphic],
              fetchImpl,
              retryBaseDelayMs,
            });
          }
        }

        batchUpdated += 1;
        totalUpdated += 1;
        console.log(`✓ Updated ${locale} (${!imagesOnly ? 'texts' : ''}${!imagesOnly && withImages ? ' + ' : ''}${withImages ? `${listing.screenshots.length} screenshots + featureGraphic` : ''})`);
      } catch (err) {
        const resp = String(err.responseText || '').toLowerCase();
        const isEditLevel = resp.includes('edit') && (resp.includes('expired') || resp.includes('not found') || resp.includes('deleted'));
        if ((err.status === 400 || err.status === 404) && !isEditLevel) {
          console.warn(`⚠️ Skipping ${locale}: ${err.message}`);
          continue;
        }
        throw err;
      }
    }

    if (batchUpdated > 0) {
      console.log(`Prepared ${batchUpdated} listing updates in edit ${editId}.`);
      await commitEdit(token, baseUrl, editId, { fetchImpl, retryBaseDelayMs });
    }
  }
  console.log(`Finished Play Store sync (${totalUpdated} locales updated).`);
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  runSync({ fromCli: true }).catch((err) => {
    console.error(`::error::${err.message}`);
    process.exit(1);
  });
}
