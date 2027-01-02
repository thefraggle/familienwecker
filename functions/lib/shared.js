// shared.js – Firebase Admin Init, Konstanten, Helpers
const { HttpsError } = require("firebase-functions/v2/https");
const { defineSecret } = require("firebase-functions/params");
const admin = require("firebase-admin");
const { Resend } = require("resend");

// Einmaliger Init – wird beim ersten require() ausgeführt
admin.initializeApp();

const db = admin.firestore();

// Zirkuläre Abhängigkeit vermeiden: i18n wird lazy geladen
let _i18n;
function getI18n() {
  if (!_i18n) _i18n = require("./i18n");
  return _i18n;
}

/**
 * Escapes HTML special characters to prevent XSS.
 */
function escapeHtml(unsafe) {
  if (!unsafe || typeof unsafe !== "string") return "";
  return unsafe
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;")
    .replace(/'/g, "&#039;");
}

/**
 * Normalisiert einen Sprach-String auf einen unterstützten IETF-Code.
 * Dialekte (gsw, swg, ksh) werden auf "de" gemappt; unbekannte Sprachen auf "en".
 */
function resolveLanguage(rawInput) {
  const { SUPPORTED_LANGS, DIALECT_TO_LANG } = getI18n();
  const raw = (typeof rawInput === "string" ? rawInput.trim() : "").toLowerCase() || "de";
  const primary = raw.split(/[-_]/)[0];
  if (primary === "zh") return "zh-CN";
  if (primary === "in") return "id";
  const requested = DIALECT_TO_LANG[raw] || DIALECT_TO_LANG[primary] || primary.slice(0, 2);
  return SUPPORTED_LANGS.includes(requested) ? requested : "en";
}

/**
 * Prüft ein einzelnes Rate-Limit-Fenster.
 * Gibt true zurück wenn das Limit erreicht ist, false wenn OK (und Zähler wird erhöht).
 */
async function checkSingleRateLimit(key, windowMs, maxAttempts) {
  const ref = admin.firestore().collection("_rate_limits").doc(key);
  const now = Date.now();
  return admin.firestore().runTransaction(async (tx) => {
    const doc = await tx.get(ref);
    const data = doc.exists ? doc.data() : { count: 0, windowStart: now };
    if (now - data.windowStart > windowMs) {
      tx.set(ref, { count: 1, windowStart: now });
      return false;
    }
    if (data.count >= maxAttempts) return true;
    tx.set(ref, { count: data.count + 1, windowStart: data.windowStart }, { merge: true });
    return false;
  });
}

function resolveCallerIpBucket(rawIp) {
  return (rawIp || "").replace(/[^a-zA-Z0-9_.-]/g, "_") || "unknown";
}

function maskEmailForLog(email) {
  if (typeof email !== "string" || !email.includes("@")) return "***";
  const [local, domain] = email.trim().split("@");
  const maskedLocal = local.length <= 1 ? "*" : `${local[0]}***`;
  return `${maskedLocal}@${domain}`;
}

async function withTimeout(promise, ms, label = "Operation") {
  let timer;
  const timeoutPromise = new Promise((_, reject) => {
    timer = setTimeout(() => {
      reject(new HttpsError("deadline-exceeded", `${label}_TIMEOUT`));
    }, ms);
  });
  try {
    return await Promise.race([promise, timeoutPromise]);
  } finally {
    clearTimeout(timer);
  }
}

/**
 * Dual Rate-Limit auf E-Mail-Adresse, getrennt nach Typ (reset/verify/confirm).
 * Prüft und inkrementiert Stunden- und Tageslimit atomar in einer gemeinsamen Transaktion.
 * max. 5 Versuche pro Stunde UND max. 10 pro Tag – je Typ unabhängig.
 */
async function checkEmailRateLimit(email, type = "email") {
  const emailKey = email.toLowerCase().replace(/[^a-z0-9]/g, "_").slice(0, 70);
  const key = `${type}_${emailKey}`;
  const hourRef = admin.firestore().collection("_rate_limits").doc(`${key}_h`);
  const dayRef = admin.firestore().collection("_rate_limits").doc(`${key}_d`);
  const now = Date.now();
  const HOUR_MS = 60 * 60 * 1000;
  const DAY_MS = 24 * 60 * 60 * 1000;

  const isLimited = await admin.firestore().runTransaction(async (tx) => {
    const [hourSnap, daySnap] = await Promise.all([tx.get(hourRef), tx.get(dayRef)]);
    const hourData = hourSnap.exists ? hourSnap.data() : { count: 0, windowStart: now };
    const dayData = daySnap.exists ? daySnap.data() : { count: 0, windowStart: now };

    const effHour = now - hourData.windowStart > HOUR_MS ? { count: 0, windowStart: now } : hourData;
    const effDay = now - dayData.windowStart > DAY_MS ? { count: 0, windowStart: now } : dayData;

    if (effHour.count >= 5 || effDay.count >= 10) {
      return true;
    }

    tx.set(hourRef, { count: effHour.count + 1, windowStart: effHour.windowStart }, { merge: true });
    tx.set(dayRef, { count: effDay.count + 1, windowStart: effDay.windowStart }, { merge: true });
    return false;
  });

  if (isLimited) throw new HttpsError("resource-exhausted", "TOO_MANY_REQUESTS");
}

const NOTIFY_EMAIL = process.env.NOTIFY_EMAIL || "hey@goork.de";
// Security: PRIMARY_ADMIN_UID aus Firebase Secret Manager – nicht hartkodiert.
const primaryAdminUidSecret = defineSecret("PRIMARY_ADMIN_UID");
const BRAND_BLUE = "#1A3A5C";

/** Hilfsfunktion zum Mail-Versand via Resend (mit Secret-Handling) */
async function sendEmail(to, subject, html) {
  const { SENDER } = getI18n();
  const resendKey = process.env.RESEND_API_KEY;
  if (!resendKey) {
    console.error("RESEND_API_KEY secret is not set.");
    throw new Error("RESEND_API_KEY secret is not set.");
  }
  const resend = new Resend(resendKey);
  const { data, error } = await withTimeout(
    resend.emails.send({
      from: SENDER.de,
      to: [to],
      subject: subject,
      html: html,
    }),
    10000,
    "RESEND"
  );
  if (error) {
    console.error(`Fehler beim Senden der E-Mail an ${maskEmailForLog(to)}:`, error);
    throw new Error(error.message || "Failed to send email");
  }
  return data;
}

/**
 * Liest alle FCM-Tokens eines Users und sendet eine Multicast-Nachricht.
 * Entfernt automatisch abgelaufene Tokens (HTTP 404 von FCM → Token ungültig).
 */
async function sendPushToUser(uid, payload) {
  const tokensSnap = await admin.firestore()
    .collection("users").doc(uid)
    .collection("fcmTokens")
    .get();

  if (tokensSnap.empty) return;

  // Token ist als Feld gespeichert (Dokument-ID ist SHA-256-Hash, da FCM-Token ':' enthält)
  const tokenDocs = tokensSnap.docs
    .map(d => ({
      token: d.data().token,
      docId: d.id,
      alertsEnabled: d.data().alertsEnabled !== false,
    }))
    .filter(t => !!t.token);

  if (tokenDocs.length === 0) return;

  let titleLocKey = "";
  let bodyLocKey = "";
  if (payload.type === "schedule_change") {
    titleLocKey = "notif_schedule_changed_title";
    bodyLocKey = "notif_schedule_changed_body";
  } else if (payload.type === "family_joined") {
    titleLocKey = "notif_member_joined_title";
    bodyLocKey = "notif_member_joined_body";
  } else if (payload.type === "family_left") {
    titleLocKey = "notif_member_left_title";
    bodyLocKey = "notif_member_left_body";
  } else if (payload.type === "bathroom_free") {
    titleLocKey = "notif_bathroom_free_title";
    bodyLocKey = payload.senderName ? "notif_bathroom_free_body_arg" : "notif_bathroom_free_body";
  }

  const alertDocs = tokenDocs.filter(t => t.alertsEnabled);
  const silentDocs = payload.type === "schedule_change"
    ? tokenDocs.filter(t => !t.alertsEnabled)
    : [];

  // FCM sendEachForMulticast unterstützt maximal 500 Tokens pro Aufruf
  const deleteOps = [];
  const sendBatches = async (docs, buildMessage) => {
    for (let i = 0; i < docs.length; i += 500) {
      const chunkDocs = docs.slice(i, i + 500);
      const chunkTokens = chunkDocs.map(t => t.token);
      const response = await admin.messaging().sendEachForMulticast(buildMessage(chunkTokens));
      response.responses.forEach((res, idx) => {
        if (!res.success) {
          const code = res.error?.code || "";
          if (
            code === "messaging/registration-token-not-registered" ||
            code === "messaging/invalid-registration-token" ||
            code === "messaging/mismatched-credential" ||
            code === "messaging/invalid-argument"
          ) {
            deleteOps.push(
              admin.firestore()
                .collection("users").doc(uid)
                .collection("fcmTokens").doc(chunkDocs[idx].docId)
                .delete()
            );
          }
        }
      });
    }
  };

  if (alertDocs.length > 0) {
    await sendBatches(alertDocs, (chunkTokens) => ({
      tokens: chunkTokens,
      data: {
        type: payload.type || "info",
        title: payload.title || "",
        body: payload.body || "",
        senderName: payload.senderName || "",
        silentOnly: "false",
        revisionMs: payload.revisionMs ? String(payload.revisionMs) : "",
      },
      android: { priority: "high" },
      apns: {
        headers: {
          "apns-priority": "10"
        },
        payload: {
          aps: {
            alert: titleLocKey ? {
              "title-loc-key": titleLocKey,
              "loc-key": bodyLocKey,
              ...(payload.senderName ? { "loc-args": [payload.senderName] } : {})
            } : undefined,
            ...(payload.type === "bathroom_free" ? { sound: "default" } : {}),
            "content-available": 1
          }
        }
      }
    }));
  }

  if (silentDocs.length > 0) {
    await sendBatches(silentDocs, (chunkTokens) => ({
      tokens: chunkTokens,
      data: {
        type: "schedule_change",
        title: "",
        body: "",
        senderName: "",
        silentOnly: "true",
        revisionMs: payload.revisionMs ? String(payload.revisionMs) : "",
      },
      android: { priority: "high" },
      apns: {
        headers: {
          "apns-push-type": "background",
          "apns-priority": "5"
        },
        payload: {
          aps: {
            "content-available": 1
          }
        }
      }
    }));
  }

  if (deleteOps.length > 0) await Promise.allSettled(deleteOps);
}

async function sendPushToUsers(uids, payload) {
  await Promise.allSettled(uids.map(uid => sendPushToUser(uid, payload)));
}

/**
 * Führt einen Rate-Limit-Check fail-closed aus: HttpsErrors werden durchgereicht,
 * transiente/Contention-Fehler werden als 'unavailable' abgewiesen statt ignoriert.
 */
async function runFailClosedRateLimit(checkFn) {
  try {
    await checkFn();
  } catch (err) {
    if (err instanceof HttpsError) throw err;
    console.error("Rate-Limit-Check fehlgeschlagen:", err);
    throw new HttpsError("unavailable", "RATE_LIMIT_UNAVAILABLE");
  }
}

module.exports = {
  admin,
  db,
  escapeHtml,
  resolveCallerIpBucket,
  maskEmailForLog,
  withTimeout,
  resolveLanguage,
  checkSingleRateLimit,
  checkEmailRateLimit,
  runFailClosedRateLimit,
  NOTIFY_EMAIL,
  BRAND_BLUE,
  primaryAdminUidSecret,
  sendEmail,
  sendPushToUser,
  sendPushToUsers,
};
