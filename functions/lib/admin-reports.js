// admin-reports.js – Admin Functions, Reports, User-Kontext
const { onCall, HttpsError } = require("firebase-functions/v2/https");
const crypto = require("crypto");
const { onSchedule } = require("firebase-functions/v2/scheduler");
const functions = require("firebase-functions/v1");
const { Resend } = require("resend");
const { admin, escapeHtml, checkSingleRateLimit, runFailClosedRateLimit, withTimeout, primaryAdminUidSecret, NOTIFY_EMAIL, BRAND_BLUE, sendEmail } = require("./shared");
const { SENDER } = require("./i18n");

// ─── Feedback-E-Mail via Resend ──────────────────────────────────────────────
exports.sendFeedbackEmail = onCall(
  {
    region: "europe-west3",
    secrets: ["RESEND_API_KEY", "PRIMARY_ADMIN_UID"],
    invoker: "public",
  },
  async (request) => {
    // Nur eingeloggte Nutzer dürfen Feedback senden
    if (!request.auth) {
      throw new HttpsError("unauthenticated", "LOGIN_REQUIRED");
    }
    const uid = request.auth.uid;

    // S8: Rate-Limiting – max. 3 Feedbacks/Stunde, max. 10/Tag pro UID (fail-closed)
    await runFailClosedRateLimit(async () => {
      const adminDoc = await admin.firestore().collection("_admins").doc(uid).get();
      const isAdmin = adminDoc.exists || uid === primaryAdminUidSecret.value();
      if (!isAdmin) {
        const hourLimited = await checkSingleRateLimit(`feedback_${uid}_h`, 60 * 60 * 1000, 3);
        if (hourLimited) throw new HttpsError("resource-exhausted", "TOO_MANY_REQUESTS");
        const dayLimited = await checkSingleRateLimit(`feedback_${uid}_d`, 24 * 60 * 60 * 1000, 10);
        if (dayLimited) throw new HttpsError("resource-exhausted", "TOO_MANY_REQUESTS");
      }
    });

    const { category, message, email, appVersion, device } = request.data || {};

    if (!message || typeof message !== "string" || message.trim().length === 0) {
      throw new HttpsError("invalid-argument", "INVALID_MESSAGE");
    }

    // S8: E-Mail-Format serverseitig validieren (replyTo ist optional, muss aber valide sein)
    const EMAIL_REGEX = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;
    if (email && email.trim() && !EMAIL_REGEX.test(email.trim())) {
      throw new HttpsError("invalid-argument", "INVALID_EMAIL");
    }

    const resendKey = process.env.RESEND_API_KEY;
    if (!resendKey) {
      throw new HttpsError("failed-precondition", "Email service not configured.");
    }

    // Filter Bot-Spam from Google Play Pre-Launch Report (Firebase Test Lab)
    const isBotMessage = (message?.trim() === "Great app!" || message?.trim() === "Test feedback") &&
      (device?.includes("OnePlus") || device?.includes("Pixel") || !device);
    if (isBotMessage) {
      console.log(`Suppressed bot feedback from device: ${device}, message: "${message?.trim()}"`);
      return { success: true, suppressed: true };
    }


    const sanitizedCategory = escapeHtml((category || "Sonstiges").slice(0, 100));
    const sanitizedMessage = escapeHtml(message?.trim().slice(0, 5000) || "");
    const sanitizedDevice = escapeHtml((device || "").slice(0, 200));
    const sanitizedAppVersion = escapeHtml((appVersion || "").slice(0, 50));

    const replyTo = email && email.trim() ? email.trim().slice(0, 254) : undefined;
    const sanitizedReplyTo = replyTo ? escapeHtml(replyTo) : undefined;
    const subject = `📬 FamWake Feedback: ${sanitizedCategory}`;
    const html = `
      <div style="font-family: sans-serif; max-width: 600px; margin: auto; padding: 20px; border: 1px solid #eee; border-radius: 10px;">
        <h2 style="color: ${BRAND_BLUE};">📬 Neues Feedback</h2>
        <table style="width:100%; border-collapse: collapse; font-size:14px;">
          <tr><td style="padding:6px 0; color:#666; width:130px;">Kategorie</td><td><strong>${sanitizedCategory}</strong></td></tr>
          <tr><td style="padding:6px 0; color:#666;">App-Version</td><td>${sanitizedAppVersion || "–"}</td></tr>
          <tr><td style="padding:6px 0; color:#666;">Gerät</td><td>${sanitizedDevice || "–"}</td></tr>
          ${sanitizedReplyTo ? `<tr><td style="padding:6px 0; color:#666;">Antwort-E-Mail</td><td><a href="mailto:${sanitizedReplyTo}">${sanitizedReplyTo}</a></td></tr>` : ""}
        </table>
        <hr style="border: none; border-top: 1px solid #eee; margin: 16px 0;">
        <h3 style="color: ${BRAND_BLUE};">Nachricht</h3>
        <p style="background:#f9f9f9; padding:12px; border-radius:6px; white-space: pre-wrap;">${sanitizedMessage}</p>
        <hr style="border: none; border-top: 1px solid #eee; margin: 16px 0;">
        <p style="font-size:11px; color:#999; text-align:center;">FamWake Familienwecker – automatisch generiert</p>
      </div>
    `;

    try {
      const resend = new Resend(resendKey);
      const { error } = await withTimeout(
        resend.emails.send({
          from: SENDER.de,
          to: [NOTIFY_EMAIL],
          subject,
          html,
          ...(replyTo ? { replyTo, reply_to: replyTo } : {}),
        }),
        10000,
        "RESEND"
      );

      if (error) {
        console.error("Resend Feedback Error:", error);
        throw new HttpsError("internal", "EMAIL_SEND_FAILED");
      }

      // Feedback auch in Firestore für Archiv speichern
      await admin.firestore().collection("feedback").add({
        uid,
        category: category || "",
        message: message.trim(),
        email: email?.trim() || "",
        appVersion: appVersion || "",
        device: device || "",
        createdAt: admin.firestore.FieldValue.serverTimestamp(),
      });

      return { success: true };

    } catch (err) {
      if (err instanceof HttpsError) throw err;
      console.error("Error in sendFeedbackEmail:", err);
      throw new HttpsError("internal", "INTERNAL_ERROR");
    }
  }
);

// ─── Admin-Reports ──────────────────────────────────────────────────────────

/** Hilfsfunktion zur Generierung des Statistik-Reports */
async function getStatsReport() {
  let users = [];
  let pageToken = undefined;
  do {
    const listResult = await admin.auth().listUsers(1000, pageToken);
    users = users.concat(listResult.users);
    pageToken = listResult.pageToken;
  } while (pageToken);

  const [familiesSnapshot, allMembersSnapshot] = await Promise.all([
    admin.firestore().collection("families").select("createdAt", "userIds", "name", "isAlarmEnabled", "lastUpdatedAt").get(),
    admin.firestore().collectionGroup("members").select().get(),
  ]);

  const memberCountByFamily = new Map();
  for (const memberDoc of allMembersSnapshot.docs) {
    const familyId = memberDoc.ref.parent.parent?.id;
    if (!familyId) continue;
    memberCountByFamily.set(familyId, (memberCountByFamily.get(familyId) || 0) + 1);
  }

  let totalMembersCount = 0;
  let singleMemberFamilies = 0;
  let smallFamilies = 0; // 2-4
  let largeFamilies = 0; // 5+

  for (const doc of familiesSnapshot.docs) {
    const count = memberCountByFamily.get(doc.id) || 0;
    totalMembersCount += count;
    if (count <= 1) singleMemberFamilies++;
    else if (count <= 4) smallFamilies++;
    else largeFamilies++;
  }

  const avgMembers = familiesSnapshot.size > 0
    ? (totalMembersCount / familiesSnapshot.size).toFixed(1)
    : "0";

  return `
        <div style="font-family: sans-serif; max-width: 600px; color: #333;">
            <h2 style="color: ${BRAND_BLUE};">FamWake Admin Report</h2>
            <p>Stand: ${new Date().toLocaleString("de-DE", { timeZone: "Europe/Berlin" })}</p>
            
            <h3 style="border-bottom: 2px solid ${BRAND_BLUE}; padding-bottom: 4px;">Zusammenfassung (DSGVO-konform aggregiert)</h3>
            <ul>
                <li>Gesamt-Nutzer: <b>${users.length}</b></li>
                <li>Gesamt-Familien: <b>${familiesSnapshot.size}</b></li>
                <li>Gesamt-Mitglieder: <b>${totalMembersCount}</b></li>
                <li>Durchschnittliche Mitglieder pro Familie: <b>${avgMembers}</b></li>
            </ul>

            <h3 style="border-bottom: 2px solid ${BRAND_BLUE}; padding-bottom: 4px;">Familiengrößen-Verteilung</h3>
            <ul>
                <li>1 Mitglied (Single / Neu): <b>${singleMemberFamilies}</b></li>
                <li>2–4 Mitglieder (Standard): <b>${smallFamilies}</b></li>
                <li>5+ Mitglieder (Großfamilie): <b>${largeFamilies}</b></li>
            </ul>
            
            <hr style="margin-top: 24px; border: 0; border-top: 1px solid #ccc;">
            <p style="font-size: 0.8em; color: #999;">Dieser Report wurde automatisch generiert (100% anonymisiert & datenschutzkonform ohne Personenbezug).</p>
        </div>
    `;
}

/** Manueller Report-Abruf aus der App */
exports.sendAdminStatsReport = onCall(
  { region: "europe-west3", secrets: ["RESEND_API_KEY", "PRIMARY_ADMIN_UID"] },
  async (request) => {
    if (!request.auth) throw new HttpsError("unauthenticated", "LOGIN_REQUIRED");

    // Admin check
    const uid = request.auth.uid;
    const adminDoc = await admin.firestore().collection("_admins").doc(uid).get();
    if (!adminDoc.exists && uid !== primaryAdminUidSecret.value()) {
      throw new HttpsError("permission-denied", "ADMIN_ONLY");
    }

    const html = await getStatsReport();
    await sendEmail(NOTIFY_EMAIL, "FamWake: Manueller Admin-Report", html);
    return { success: true };
  }
);

/** Wöchentlicher automatischer Report */
exports.scheduledAdminStatsReport = onSchedule(
  {
    schedule: "every sunday 20:00",
    timeZone: "Europe/Berlin",
    region: "europe-west3",
    secrets: ["RESEND_API_KEY"]
  },
  async (event) => {
    const html = await getStatsReport();
    await sendEmail(NOTIFY_EMAIL, "FamWake: Wöchentlicher Admin-Report", html);
    console.log("Weekly admin stats report sent.");
  }
);

// ─── Startup-Kontext: Familie des Users in einem Batch-Read ─────────────────
// Ersetzt den 3-fachen sequenziellen Firestore-Read im Client.
// Gibt { familyId, joinCode } zurück oder null wenn kein Familien-Kontext gefunden.
exports.getUserContext = onCall(
  { region: "europe-west3" },
  async (request) => {
    if (!request.auth) {
      throw new HttpsError("unauthenticated", "LOGIN_REQUIRED");
    }
    const uid = request.auth.uid;

    try {
      // Schritt 1: users/{uid} lesen
      const userDoc = await admin.firestore().collection("users").doc(uid).get();
      let familyId = userDoc.exists ? userDoc.data().familyId : null;

      if (!familyId) {
        // Fallback: Suche in families nach userIds array-contains uid oder createdByUserId == uid
        const byUserIds = await admin.firestore().collection("families")
          .where("userIds", "array-contains", uid)
          .limit(1)
          .get();
        if (!byUserIds.empty) {
          familyId = byUserIds.docs[0].id;
        } else {
          const byCreator = await admin.firestore().collection("families")
            .where("createdByUserId", "==", uid)
            .limit(1)
            .get();
          if (!byCreator.empty) {
            familyId = byCreator.docs[0].id;
          }
        }
        if (familyId) {
          // Selbstheilung: users/{uid}.familyId reparieren
          await admin.firestore().collection("users").doc(uid).set(
            { familyId },
            { merge: true }
          );
          console.log(`getUserContext: Auto-repaired users/${uid}.familyId -> ${familyId}`);
        }
      }

      if (!familyId) {
        return { familyId: null, joinCode: null };
      }

      // Schritt 2: families/{familyId} lesen
      const familyDoc = await admin.firestore().collection("families").doc(familyId).get();

      if (!familyDoc.exists) {
        // Familie gelöscht – users/{uid}.familyId bereinigen
        await admin.firestore().collection("users").doc(uid).update({
          familyId: admin.firestore.FieldValue.delete()
        });
        console.log(`getUserContext: Family ${familyId} not found, cleaned up user doc for ${uid}`);
        return { familyId: null, joinCode: null };
      }

      const familyData = familyDoc.data() || {};
      const joinCode = familyData.joinCode || null;
      const familyName = familyData.name || "";
      return { familyId, joinCode, familyName };

    } catch (err) {
      console.error(`getUserContext error for ${uid}:`, err);
      throw new HttpsError("internal", "INTERNAL_ERROR");
    }
  }
);

const INTEGRITY_NONCE_TTL_MS = 15 * 60 * 1000;

function validateIntegrityNonce(nonce) {
  if (!nonce || typeof nonce !== "string" || nonce.length < 16 || nonce.length > 128) {
    throw new HttpsError("invalid-argument", "Valid nonce required");
  }
}

async function consumeIntegrityNonce(db, uid, nonce, nowMs = Date.now()) {
  const nonceHash = crypto.createHash("sha256").update(nonce).digest("hex");
  const nonceRef = db.collection("_integrity_nonces").doc(nonceHash);
  await db.runTransaction(async (tx) => {
    const snap = await tx.get(nonceRef);
    if (snap.exists) {
      const expiresAtMs = snap.data()?.expiresAtMs ?? Number.MAX_SAFE_INTEGER;
      if (expiresAtMs > nowMs) {
        throw new HttpsError("already-exists", "NONCE_ALREADY_USED");
      }
    }
    tx.set(nonceRef, {
      uid,
      createdAtMs: nowMs,
      expiresAtMs: nowMs + INTEGRITY_NONCE_TTL_MS,
    });
  });
}

function evaluateIntegrityPayload(payload, nonce, packageName, nowMs = Date.now()) {
  const reqDetails = payload?.requestDetails;
  const pkgMatch = reqDetails?.requestPackageName === packageName;
  const tokenTs = Number(reqDetails?.timestampMillis);
  const isFresh = Number.isFinite(tokenTs) && Math.abs(nowMs - tokenTs) <= 5 * 60 * 1000;
  const nonceMatch = reqDetails?.nonce === nonce;

  const appVerdict = payload?.appIntegrity?.appRecognitionVerdict;
  const appRecognized = appVerdict === "PLAY_RECOGNIZED";

  const verdictArray = payload?.deviceIntegrity?.deviceRecognitionVerdict ?? [];
  const deviceTrusted = Array.isArray(verdictArray) && verdictArray.includes("MEETS_DEVICE_INTEGRITY");
  const trusted = pkgMatch && isFresh && nonceMatch && appRecognized && deviceTrusted;

  return { trusted, verdictArray, appVerdict, pkgMatch, isFresh, nonceMatch };
}

exports.validateIntegrityNonce = validateIntegrityNonce;
exports.consumeIntegrityNonce = consumeIntegrityNonce;
exports.evaluateIntegrityPayload = evaluateIntegrityPayload;

/**
 * Verifiziert ein Play Integrity Token serverseitig via Google API.
 * Client-seitiges Base64-Decoding liefert immer UNKNOWN (JWT ist signiert und
 * kann client-seitig nicht zuverlässig verifiziert werden). Diese Function ruft
 * die offizielle Google Play Integrity API auf und gibt das echte Verdict zurück.
 */
exports.verifyIntegrityToken = onCall(
  {
    region: "europe-west3",
    invoker: "public",
  },
  async (request) => {
    if (!request.auth) {
      throw new HttpsError("unauthenticated", "LOGIN_REQUIRED");
    }

    await runFailClosedRateLimit(async () => {
      const isLimited = await checkSingleRateLimit(`integrity_${request.auth.uid}`, 60 * 60 * 1000, 15);
      if (isLimited) {
        throw new HttpsError("resource-exhausted", "TOO_MANY_REQUESTS");
      }
    });

    const token = request.data?.token;
    const nonce = request.data?.nonce;
    if (!token || typeof token !== "string") {
      throw new HttpsError("invalid-argument", "Token required");
    }
    validateIntegrityNonce(nonce);
    await consumeIntegrityNonce(admin.firestore(), request.auth.uid, nonce);

    try {
      const { GoogleAuth } = require("google-auth-library");
      const auth = new GoogleAuth({
        scopes: ["https://www.googleapis.com/auth/playintegrity"],
      });
      const client = await auth.getClient();

      const packageName = "de.familienwecker.famwake";
      const url = `https://playintegrity.googleapis.com/v1/${packageName}:decodeIntegrityToken`;

      const response = await withTimeout(
        client.request({
          url,
          method: "POST",
          data: { integrity_token: token },
        }),
        10000,
        "PLAY_INTEGRITY"
      );

      const payload = response.data?.tokenPayloadExternal;
      const { trusted, verdictArray, appVerdict, pkgMatch, isFresh, nonceMatch } =
        evaluateIntegrityPayload(payload, nonce, packageName);

      console.log(
        `Play Integrity verdict: ${JSON.stringify(verdictArray)}, app=${appVerdict}, pkgMatch=${pkgMatch}, isFresh=${isFresh}, nonceMatch=${nonceMatch}, trusted=${trusted}`
      );
      return { trusted, verdict: verdictArray };

    } catch (err) {
      // Fail-open (UNKNOWN) bei API-Ausfällen: trusted: null signalisiert dem Client DeviceTrustLevel.UNKNOWN
      console.error("verifyIntegrityToken error:", err?.message ?? err);
      return { trusted: null, verdict: [], error: "API_ERROR" };
    }
  }
);

async function cleanupUserFirestoreData(uid) {
  console.log(`Cleaning up Firestore data for deleted user ${uid}...`);
  const db = admin.firestore();
  const userRef = db.collection("users").doc(uid);

  try {
    const userDoc = await userRef.get();
    if (userDoc.exists) {
      const familyId = userDoc.data().familyId;
      if (familyId) {
        const familyDocRef = db.collection("families").doc(familyId);
        const familyDoc = await familyDocRef.get();
        if (familyDoc.exists) {
          const familyData = familyDoc.data();
          const currentUsers = familyData.userIds || [];
          const remainingUsers = currentUsers.filter(id => id !== uid);

          const familyUpdates = {
            userIds: admin.firestore.FieldValue.arrayRemove(uid)
          };

          if (familyData.createdByUserId === uid) {
            familyUpdates.createdByUserId = remainingUsers.length > 0 ? remainingUsers[0] : null;
          }

          await familyDocRef.update(familyUpdates);
        }

        const membersSnap = await db.collection("families").doc(familyId)
          .collection("members")
          .where("claimedByUserId", "==", uid)
          .get();

        if (!membersSnap.empty) {
          const batch = db.batch();
          membersSnap.docs.forEach((doc) => {
            batch.update(doc.ref, {
              claimedByUserId: null,
              claimedByUserName: null,
              claimedByDeviceId: null,
              deviceAlarmEnabled: false,
              lastUpdatedAt: admin.firestore.FieldValue.serverTimestamp()
            });
          });
          await batch.commit();
          console.log(`Unclaimed ${membersSnap.size} members in family ${familyId} for deleted user ${uid}`);
        }
      }
    }

    if (db.recursiveDelete) {
      await db.recursiveDelete(userRef);
      console.log(`Recursively deleted user doc users/${uid} (including subcollections)`);
    } else {
      const fcmTokens = await userRef.collection("fcmTokens").get();
      const pushMeta = await userRef.collection("pushMeta").get();
      const batch = db.batch();
      fcmTokens.docs.forEach(doc => batch.delete(doc.ref));
      pushMeta.docs.forEach(doc => batch.delete(doc.ref));
      batch.delete(userRef);
      await batch.commit();
      console.log(`Fallback-deleted user doc users/${uid} and subcollections`);
    }
  } catch (err) {
    console.error(`Error in cleanupUserFirestoreData for ${uid}:`, err);
  }
}

exports.cleanupUserFirestoreData = cleanupUserFirestoreData;

exports.onUserDeleted = functions.region("europe-west3").auth.user().onDelete(
  async (user) => {
    await cleanupUserFirestoreData(user.uid);
  }
);
