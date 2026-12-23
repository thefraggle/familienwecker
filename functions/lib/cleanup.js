// cleanup.js – Scheduled Cleanup Jobs
const { onSchedule } = require("firebase-functions/v2/scheduler");
const { Resend } = require("resend");
const { admin, NOTIFY_EMAIL, BRAND_BLUE, withTimeout } = require("./shared");
const { SENDER } = require("./i18n");
const { cleanupUserFirestoreData } = require("./admin-reports");

// ─── Scheduled Function: Bereinigung unbestätigter User ──────────────────────

exports.cleanupUnverifiedUsers = onSchedule(
  {
    schedule: "every day 04:00",
    region: "europe-west3",
    timeZone: "Europe/Berlin",
    secrets: ["RESEND_API_KEY"],
  },
  async (event) => {
    const fortyEightHoursAgoMs = Date.now() - 48 * 60 * 60 * 1000;
    const staleUsers = [];

    console.log(`Running unverified users cleanup. Deleting users created before ${new Date(fortyEightHoursAgoMs).toISOString()}`);

    async function listAllUnverifiedUsers(nextPageToken) {
      const result = await admin.auth().listUsers(1000, nextPageToken);
      result.users.forEach((user) => {
        const createdAtMs = Date.parse(user.metadata.creationTime);
        if (!user.emailVerified && createdAtMs < fortyEightHoursAgoMs) {
          // Check if user has any other providers (e.g. Google) - if Google, email is usually verified automatically
          // but we check anyway to be safe. Password-only users are the main target.
          const isPasswordUser = user.providerData.some(p => p.providerId === 'password');
          if (isPasswordUser) {
            staleUsers.push(user.uid);
          }
        }
      });
      if (result.pageToken) {
        await listAllUnverifiedUsers(result.pageToken);
      }
    }

    await listAllUnverifiedUsers();

    if (staleUsers.length === 0) {
      console.log("No expired unverified users found.");
      return;
    }

    console.log(`Found ${staleUsers.length} users to delete. Starting batch deletion...`);

    // Delete in chunks of 1000 (limit of deleteUsers).
    // Wichtig: admin.auth().deleteUsers() triggert onUserDeleted NICHT, daher Firestore-Cleanup explizit ausführen.
    let deletedCount = 0;
    for (let i = 0; i < staleUsers.length; i += 1000) {
      const chunk = staleUsers.slice(i, i + 1000);
      const delResult = await admin.auth().deleteUsers(chunk);
      const failedIndices = new Set((delResult?.errors || []).map(e => e.index));
      const deletedUids = chunk.filter((_, idx) => !failedIndices.has(idx));
      deletedCount += deletedUids.length;
      await Promise.allSettled(deletedUids.map(uid => cleanupUserFirestoreData(uid)));
    }

    console.log(`Successfully deleted ${deletedCount}/${staleUsers.length} unverified users.`);

    // Admin-Benachrichtigung senden
    const resendKey = process.env.RESEND_API_KEY;
    if (resendKey && deletedCount > 0) {
      try {
        const resend = new Resend(resendKey);
        const { error: mailError } = await withTimeout(
          resend.emails.send({
            from: SENDER.de,
            to: [NOTIFY_EMAIL],
            subject: `🧹 User-Profile bereinigt: ${deletedCount} Accounts gelöscht`,
            html: `
            <div style="font-family: sans-serif; padding: 20px; border: 1px solid #eee; border-radius: 10px;">
              <h2 style="color: ${BRAND_BLUE};">🧹 User-Bereinigung abgeschlossen</h2>
              <p>Der tägliche Cleanup-Job hat nicht verifizierte Benutzerkonten entfernt, die älter als 48 Stunden waren.</p>
              <p><strong>Anzahl gelöschter Accounts:</strong> ${deletedCount}</p>
              <hr style="border: none; border-top: 1px solid #eee; margin: 20px 0;">
              <p style="font-size: 11px; color: #999;">Projekt: Familienwecker App</p>
            </div>
          `,
          }),
          10000,
          "RESEND"
        );
        if (mailError) {
          console.error("Failed to send admin notification for user cleanup:", mailError);
        } else {
          console.log("Admin notification sent for user cleanup.");
        }
      } catch (err) {
        console.error("Failed to send admin notification for user cleanup:", err);
      }
    }
  }
);

// ─── Scheduled Function: Bereinigung inaktiver Familien (Müll-Sammlung) ───────
exports.cleanupInactiveFamilies = onSchedule(
  {
    schedule: "every sunday 04:00",
    region: "europe-west3",
    timeZone: "Europe/Berlin",
    timeoutSeconds: 1800, // 30 Min Timeout (Firebase Max) für wachsende Datenmengen
    secrets: ["RESEND_API_KEY"],
  },
  async (event) => {
    // 6 Monate (180 Tage) Inaktivität
    const sixMonthsAgoMs = Date.now() - 180 * 24 * 60 * 60 * 1000;
    const staleFamilies = [];

    console.log(`Running inactive families cleanup. Looking for activity before ${new Date(sixMonthsAgoMs).toISOString()}`);

    // Stream statt .get() verhindert Memory-Limits bei >10.000 Familien
    const familiesStream = admin.firestore().collection("families").stream();

    for await (const familyDoc of familiesStream) {
      // Höre auf das letzte Update eines Mitglieds
      const membersSnapshot = await familyDoc.ref.collection("members")
        .orderBy("lastUpdatedAt", "desc")
        .limit(1)
        .get();

      // Default: NICHT löschen – nur explizit als stale markieren wenn sicher veraltet
      let isStale = false;
      const familyData = familyDoc.data();

      // createdAt prüfen: Fehlendes createdAt deutet auf Legacy-Dokument hin (Fallback: 0)
      const createdAtMs = familyData.createdAt
        ? (typeof familyData.createdAt.toMillis === "function"
          ? familyData.createdAt.toMillis()
          : familyData.createdAt)
        : 0;

      if (createdAtMs <= sixMonthsAgoMs) {
        const familyUpdatedMs = familyData.lastUpdatedAt
          ? (typeof familyData.lastUpdatedAt.toMillis === "function"
            ? familyData.lastUpdatedAt.toMillis()
            : familyData.lastUpdatedAt)
          : 0;

        if (familyUpdatedMs > sixMonthsAgoMs) {
          isStale = false;
        } else if (membersSnapshot.empty) {
          // Keine Members UND Familie älter als 6 Monate (oder ohne Datum) → stale
          isStale = true;
        } else {
          const latestMember = membersSnapshot.docs[0].data();
          // Firestore Timestamps haben .toMillis()
          // Fallback 0 bei fehlendem lastUpdatedAt (Legacy)
          const lastUpdatedMs = latestMember.lastUpdatedAt
            ? (typeof latestMember.lastUpdatedAt.toMillis === "function"
              ? latestMember.lastUpdatedAt.toMillis()
              : latestMember.lastUpdatedAt)
            : 0;
          if (lastUpdatedMs <= sixMonthsAgoMs) {
            // Auch systemResetAt prüfen, da automatische Resets nach aktivem Wecker lastUpdatedAt nicht zwingend erhöhen
            const resetSnapshot = await familyDoc.ref.collection("members")
              .orderBy("systemResetAt", "desc")
              .limit(1)
              .get();
            const latestResetMs = !resetSnapshot.empty && resetSnapshot.docs[0].data().systemResetAt
              ? (typeof resetSnapshot.docs[0].data().systemResetAt.toMillis === "function"
                ? resetSnapshot.docs[0].data().systemResetAt.toMillis()
                : resetSnapshot.docs[0].data().systemResetAt)
              : 0;
            if (Math.max(lastUpdatedMs, latestResetMs) <= sixMonthsAgoMs) {
              isStale = true;
            }
          }
        }
      }

      if (isStale) {
        staleFamilies.push({ ref: familyDoc.ref, data: familyDoc.data() });
      }
    }

    if (staleFamilies.length === 0) {
      console.log("No inactive families found.");
      return;
    }

    console.log(`Found ${staleFamilies.length} families to delete. Starting deletion...`);
    let successfullyDeleted = 0;

    for (const item of staleFamilies) {
      try {
        const familyData = item.data;
        const membersSnapshot = await item.ref.collection("members").get();
        const userIdsToClean = new Set([
          ...(familyData.userIds || []),
          ...membersSnapshot.docs.map(d => d.data().claimedByUserId).filter(Boolean)
        ]);

        if (userIdsToClean.size > 0) {
          const uids = [...userIdsToClean];
          for (let i = 0; i < uids.length; i += 450) {
            const chunk = uids.slice(i, i + 450);
            const batch = admin.firestore().batch();
            for (const uid of chunk) {
              batch.set(admin.firestore().collection("users").doc(uid), {
                familyId: admin.firestore.FieldValue.delete()
              }, { merge: true });
            }
            await batch.commit();
          }
        }

        if (admin.firestore().recursiveDelete) {
          await admin.firestore().recursiveDelete(item.ref);
        } else {
          const batch = admin.firestore().batch();
          membersSnapshot.docs.forEach(doc => batch.delete(doc.ref));
          batch.delete(item.ref);
          await batch.commit();
        }
        successfullyDeleted++;
      } catch (err) {
        console.error(`Error deleting stale family ${item.ref.id}:`, err);
      }
    }

    console.log(`Successfully deleted ${successfullyDeleted} of ${staleFamilies.length} inactive families.`);

    // Admin-Benachrichtigung senden
    const resendKey = process.env.RESEND_API_KEY;
    if (resendKey && successfullyDeleted > 0) {
      try {
        const resend = new Resend(resendKey);
        const { error: mailError } = await withTimeout(
          resend.emails.send({
            from: SENDER.de,
            to: [NOTIFY_EMAIL],
            subject: `🧹 Familien-Bereinigung: ${successfullyDeleted} inaktive Familien gelöscht`,
            html: `
            <div style="font-family: sans-serif; padding: 20px; border: 1px solid #eee; border-radius: 10px;">
              <h2 style="color: ${BRAND_BLUE};">🧹 Müll-Sammlung abgeschlossen</h2>
              <p>Der wöchentliche Cleanup-Job hat inaktive Familien entfernt, auf die seit mehr als 6 Monaten (180 Tagen) nicht mehr zugegriffen wurde.</p>
              <p><strong>Anzahl gelöschter Familien:</strong> ${successfullyDeleted}</p>
              <hr style="border: none; border-top: 1px solid #eee; margin: 20px 0;">
              <p style="font-size: 11px; color: #999;">Projekt: Familienwecker App</p>
            </div>
          `,
          }),
          10000,
          "RESEND"
        );
        if (mailError) {
          console.error("Failed to send admin notification for family cleanup:", mailError);
        } else {
          console.log("Admin notification sent for family cleanup.");
        }
      } catch (err) {
        console.error("Failed to send admin notification for family cleanup:", err);
      }
    }
  }
);

/**
 * Täglicher Reset-Job für Familienmitglieder (alle 1h).
 * Setzt "isAwakeToday", "snoozeState" und "isPaused" (nur bei ungeclaimten) gezielt zurück.
 * Nutzt collectionGroup-Queries statt Full-Table-Scans (O(Dirty_Members) statt O(Families * Members)).
 */
exports.scheduledMemberReset = onSchedule(
  {
    schedule: "every 1 hours",
    region: "europe-west3",
    timeZone: "Europe/Berlin",
  },
  async (event) => {
    const now = new Date();
    const DOW_MAP = { Mon: 1, Tue: 2, Wed: 3, Thu: 4, Fri: 5, Sat: 6, Sun: 7 };
    const resolveTimeContext = (tz) => {
      let effectiveTz = tz || "Europe/Berlin";
      try {
        new Intl.DateTimeFormat("en-US", { timeZone: effectiveTz }).format(now);
      } catch {
        effectiveTz = "Europe/Berlin";
      }
      const options = { timeZone: effectiveTz, hourCycle: "h23" };
      const todayStr = now.toLocaleDateString("en-CA", options); // YYYY-MM-DD
      const currentTimeStr = now.toLocaleTimeString("en-GB", options).slice(0, 5); // HH:mm
      const [currH, currM] = currentTimeStr.split(":").map(Number);
      const currentMinutes = currH * 60 + currM;
      const dowShort = new Intl.DateTimeFormat("en-US", { timeZone: effectiveTz, weekday: "short" }).format(now);
      const currentDow = DOW_MAP[dowShort] || (now.getDay() === 0 ? 7 : now.getDay());
      return { todayStr, currentTimeStr, currentMinutes, currentDow };
    };

    const defaultCtx = resolveTimeContext("Europe/Berlin");
    console.log(`Running optimized scheduled reset check at ${defaultCtx.currentTimeStr} (${defaultCtx.todayStr}, DOW: ${defaultCtx.currentDow} Europe/Berlin).`);

    // 1. Nur Member abfragen, die tatsächlich im modifizierten Zustand sind
    const [awakeSnap, snoozeSnap, pausedSnap] = await Promise.all([
      admin.firestore().collectionGroup("members").where("isAwakeToday", "==", true).get(),
      admin.firestore().collectionGroup("members").where("snoozeCount", ">", 0).get(),
      admin.firestore().collectionGroup("members").where("isPaused", "==", true).get(),
    ]);

    const docsToProcessMap = new Map();
    [...awakeSnap.docs, ...snoozeSnap.docs, ...pausedSnap.docs].forEach(doc => {
      docsToProcessMap.set(doc.ref.path, doc);
    });

    if (docsToProcessMap.size === 0) {
      console.log("No dirty member documents to reset.");
      return;
    }

    console.log(`Evaluating ${docsToProcessMap.size} potentially dirty member documents.`);

    // Zeitzonen einmalig pro betroffener Familie cachen
    const familyRefsById = new Map();
    for (const memberDoc of docsToProcessMap.values()) {
      const familyRef = memberDoc.ref.parent.parent;
      if (familyRef && !familyRefsById.has(familyRef.id)) {
        familyRefsById.set(familyRef.id, familyRef);
      }
    }
    const familyTimeContextById = new Map();
    await Promise.all(
      [...familyRefsById.entries()].map(async ([familyId, familyRef]) => {
        try {
          const familyDoc = await familyRef.get();
          const tz = familyDoc.data()?.timeZone || "Europe/Berlin";
          familyTimeContextById.set(familyId, resolveTimeContext(tz));
        } catch (err) {
          console.warn(`Could not read timezone for family ${familyId}:`, err?.message || err);
          familyTimeContextById.set(familyId, defaultCtx);
        }
      })
    );

    let batch = admin.firestore().batch();
    let batchCount = 0;
    let totalResetCount = 0;

    for (const memberDoc of docsToProcessMap.values()) {
      const member = memberDoc.data();
      const familyId = memberDoc.ref.parent.parent?.id;
      const { todayStr, currentMinutes, currentDow } =
        (familyId && familyTimeContextById.get(familyId)) || defaultCtx;
      
      // Tagesprofil für den heutigen Wochentag berücksichtigen (Fallback auf Standardfeld)
      const dayProfile = member.dayProfiles?.[currentDow] || member.dayProfiles?.[String(currentDow)];
      const latestWakeUp = dayProfile?.latestWakeUp || member.latestWakeUp || "07:30";

      if (!latestWakeUp || typeof latestWakeUp !== "string" || !latestWakeUp.includes(":")) continue;

      const [hours, minutes] = latestWakeUp.split(":").map(Number);
      if (isNaN(hours) || isNaN(minutes)) continue;

      const resetThresholdMinutes = ((hours + 2) * 60 + minutes) % 1440;
      const isPastResetThreshold = hours + 2 >= 24
        ? (currentMinutes >= resetThresholdMinutes && currentMinutes < (hours * 60 + minutes))
        : (currentMinutes >= resetThresholdMinutes);
      // Vortags-Catchup (inkl. Spätschichten >= 22:00): liegt lastResetDate vor heute
      // und wir befinden uns am neuen Morgen noch vor der heutigen Weckzeit, trotzdem zurücksetzen.
      const isStaleFromPreviousDay = Boolean(member.lastResetDate && member.lastResetDate < todayStr && currentMinutes < (hours * 60 + minutes));
      const needsDailyReset = (isPastResetThreshold || isStaleFromPreviousDay) && member.lastResetDate !== todayStr;

      // Abgelaufenen Snooze immer aufräumen
      const snoozeUntilMs = member.snoozeUntil
        ? (typeof member.snoozeUntil.toMillis === "function" ? member.snoozeUntil.toMillis() : member.snoozeUntil)
        : null;
      const isSnoozeExpired = snoozeUntilMs && snoozeUntilMs < Date.now();

      if (needsDailyReset || isSnoozeExpired) {
        const isUnclaimed = !member.claimedByUserId;
        const updates = {
          systemResetAt: admin.firestore.FieldValue.serverTimestamp(),
        };

        if (needsDailyReset) {
          updates.isAwakeToday = false;
          updates.lastResetDate = todayStr;
          updates.snoozeUntil = null;
          updates.snoozeCount = 0;
          if (isUnclaimed) {
            updates.isPaused = false;
          }
        } else if (isSnoozeExpired) {
          updates.snoozeUntil = null;
        }

        batch.update(memberDoc.ref, updates);
        batchCount++;
        totalResetCount++;

        if (batchCount >= 450) {
          await batch.commit();
          batch = admin.firestore().batch();
          batchCount = 0;
        }
      }
    }

    if (batchCount > 0) {
      await batch.commit();
    }

    console.log(`Scheduled member reset completed: ${totalResetCount} members reset.`);
  }
);

// ─── Scheduled Function: Bereinigung unlinked anonymer User (jeden Sonntag 03:00) ───
exports.cleanupAnonymousUsers = onSchedule(
  {
    schedule: "0 3 * * 0",
    region: "europe-west3",
    timeZone: "Europe/Berlin",
  },
  async (event) => {
    console.log("Running weekly anonymous users cleanup...");
    const thirtyDaysAgoMs = Date.now() - 30 * 24 * 60 * 60 * 1000;
    const staleAnonymousUsers = [];

    async function listAnonymousUsers(nextPageToken) {
      const result = await admin.auth().listUsers(1000, nextPageToken);
      result.users.forEach((user) => {
        // Anonyme User haben keine verknüpften Provider (providerData ist leer)
        const isAnonymous = user.providerData.length === 0;
        const lastActivityMs = Date.parse(
          user.metadata.lastRefreshTime || user.metadata.lastSignInTime || user.metadata.creationTime
        );
        if (isAnonymous && lastActivityMs < thirtyDaysAgoMs) {
          staleAnonymousUsers.push(user.uid);
        }
      });
      if (result.pageToken) {
        await listAnonymousUsers(result.pageToken);
      }
    }

    await listAnonymousUsers();

    if (staleAnonymousUsers.length === 0) {
      console.log("No expired anonymous users found.");
      return;
    }

    console.log(`Found ${staleAnonymousUsers.length} expired anonymous users. Starting batch deletion...`);

    // In Chunks von 1000 löschen (Limit von deleteUsers).
    // Wichtig: admin.auth().deleteUsers() triggert onUserDeleted NICHT → Firestore-Cleanup explizit ausführen.
    let deletedCount = 0;
    for (let i = 0; i < staleAnonymousUsers.length; i += 1000) {
      const chunk = staleAnonymousUsers.slice(i, i + 1000);
      const delResult = await admin.auth().deleteUsers(chunk);
      const failedIndices = new Set((delResult?.errors || []).map(e => e.index));
      const deletedUids = chunk.filter((_, idx) => !failedIndices.has(idx));
      deletedCount += deletedUids.length;
      await Promise.allSettled(deletedUids.map(uid => cleanupUserFirestoreData(uid)));
    }

    console.log(`Successfully deleted ${deletedCount}/${staleAnonymousUsers.length} anonymous users.`);
  }
);

// ─── Helper & Scheduled Function: Bereinigung abgelaufener Feedback-, Nonce- & Rate-Limit-Daten ───
async function deleteQueryInBatches(db, query, batchSize = 450) {
  let totalDeleted = 0;
  // Loop until no matching docs remain (safe for large collections)
  while (true) {
    const snap = await query.limit(batchSize).get();
    if (snap.empty) break;
    const batch = db.batch();
    snap.docs.forEach((doc) => batch.delete(doc.ref));
    await batch.commit();
    totalDeleted += snap.size;
    if (snap.size < batchSize) break;
  }
  return totalDeleted;
}

async function cleanupExpiredCollections(db, nowMs = Date.now()) {
  const feedbackCutoffDate = new Date(nowMs - 365 * 24 * 60 * 60 * 1000);
  const rateLimitCutoffMs = nowMs - 48 * 60 * 60 * 1000;

  const [feedbackDeleted, noncesDeleted, rateLimitsDeleted] = await Promise.all([
    deleteQueryInBatches(
      db,
      db.collection("feedback").where("createdAt", "<", feedbackCutoffDate)
    ),
    deleteQueryInBatches(
      db,
      db.collection("_integrity_nonces").where("expiresAtMs", "<=", nowMs)
    ),
    deleteQueryInBatches(
      db,
      db.collection("_rate_limits").where("windowStart", "<", rateLimitCutoffMs)
    ),
  ]);

  return { feedbackDeleted, noncesDeleted, rateLimitsDeleted };
}

exports.cleanupExpiredCollections = cleanupExpiredCollections;

exports.cleanupExpiredInternalData = onSchedule(
  {
    schedule: "30 3 * * 0",
    region: "europe-west3",
    timeZone: "Europe/Berlin",
  },
  async () => {
    const db = admin.firestore();
    const { feedbackDeleted, noncesDeleted, rateLimitsDeleted } = await cleanupExpiredCollections(db);
    console.log(
      `Expired internal data cleanup completed: feedback=${feedbackDeleted}, nonces=${noncesDeleted}, rateLimits=${rateLimitsDeleted}`
    );
  }
);
