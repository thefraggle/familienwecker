// family.js – Familien-Verwaltung und Push-Notifications
const { onCall, HttpsError } = require("firebase-functions/v2/https");
const { onDocumentWritten } = require("firebase-functions/v2/firestore");
const { randomInt } = require("crypto");
const { admin, checkSingleRateLimit, runFailClosedRateLimit, primaryAdminUidSecret, sendPushToUsers, resolveCallerIpBucket } = require("./shared");

/**
 * Prüft beim Verlassen einer Familie, ob das angegebene Member-Dokument
 * vom Aufrufer gelöscht werden darf (entspricht firestore.rules:245).
 */
function canDeleteMemberOnLeave(memberData, familyData, uid) {
  if (memberData?.claimedByUserId) {
    if (memberData.claimedByUserId !== uid) {
      throw new HttpsError("permission-denied", "CANNOT_DELETE_OTHER_MEMBER");
    }
    return;
  }
  if (familyData?.createdByUserId !== uid) {
    throw new HttpsError("permission-denied", "CANNOT_DELETE_OTHER_MEMBER");
  }
}

/**
 * Verhindert, dass ein Mitglied notifyBathroomFree unter der claimedByUserId
 * eines anderen Familienmitglieds auslöst.
 */
function assertCanNotifyBathroomFree(sender, uid) {
  if (sender?.claimedByUserId && sender.claimedByUserId !== uid) {
    throw new HttpsError("permission-denied", "NOT_OWNER");
  }
}

/**
 * Interner Helper: Trägt einen User sauber aus einer alten Familie aus,
 * wenn er einer neuen beitritt oder eine neue erstellt (H7).
 */
async function internalLeaveFamily(uid, familyId, memberId = null) {
  try {
    const familyDocRef = admin.firestore().collection("families").doc(familyId);
    const familyDoc = await familyDocRef.get();

    if (!familyDoc.exists) {
      return;
    }

    const familyData = familyDoc.data() || {};
    const membersSnapshot = await familyDocRef.collection("members").get();

    // Member-Dokument ermitteln und löschen
    let targetMemberRef = null;
    if (memberId) {
      const memberDocRef = familyDocRef.collection("members").doc(memberId);
      const memberDoc = await memberDocRef.get();
      if (memberDoc.exists) {
        canDeleteMemberOnLeave(memberDoc.data(), familyData, uid);
        targetMemberRef = memberDocRef;
      }
    } else {
      const claimedSnap = await familyDocRef.collection("members")
        .where("claimedByUserId", "==", uid)
        .limit(1)
        .get();
      if (!claimedSnap.empty) {
        targetMemberRef = claimedSnap.docs[0].ref;
      } else {
        const fallbackDoc = familyDocRef.collection("members").doc(uid);
        if ((await fallbackDoc.get()).exists) {
          targetMemberRef = fallbackDoc;
        }
      }
    }
    const deletedMemberId = targetMemberRef ? targetMemberRef.id : null;
    if (targetMemberRef) {
      await targetMemberRef.delete();
    }

    // Falls User der Ersteller war: Creator-Rolle an ein verbleibendes Mitglied übertragen oder null setzen
    if (familyData.createdByUserId === uid) {
      const remainingUserIds = (familyData.userIds || []).filter(id => id !== uid);
      let newCreatorUid = null;
      if (remainingUserIds.length > 0) {
        newCreatorUid = remainingUserIds[0];
      } else {
        const otherMembers = membersSnapshot.docs.filter(
          doc => doc.id !== deletedMemberId && doc.data().claimedByUserId && doc.data().claimedByUserId !== uid
        );
        newCreatorUid = otherMembers.length > 0 ? otherMembers[0].data().claimedByUserId : null;
      }
      await familyDocRef.update({ createdByUserId: newCreatorUid });
      console.log(`Reassigned creator of family ${familyId} from ${uid} to ${newCreatorUid}.`);
    }

    // UID aus userIds der Familie entfernen
    await familyDocRef.update({
      userIds: admin.firestore.FieldValue.arrayRemove(uid)
    });

    // Verbleibende Mitglieder informieren (fire-and-forget)
    const existingUserIds = familyData.userIds || [];
    notifyFamilyMemberLeft(existingUserIds, uid).catch(err =>
      console.warn("notifyFamilyMemberLeft failed (non-critical):", err?.message)
    );
  } catch (err) {
    if (err instanceof HttpsError) throw err;
    console.error(`Fehler bei internalLeaveFamily für User ${uid} in Familie ${familyId}:`, err);
    throw err;
  }
}

// ─── Sicherer Join-Flow via Cloud Function ────────────────────────────────────
// Verhindert direkten Firestore-Zugriff auf alle Familien und ermöglicht
// serverseitiges Rate-Limiting gegen Brute-Force-Versuche auf Join-Codes.
// shortcut: enforceAppCheck: true deferred until v2.3.13+ client rollout reaches >95% adoption (#84)
exports.joinFamilyByCode = onCall(
  { region: "europe-west3", secrets: ["PRIMARY_ADMIN_UID"] },
  async (request) => {
    if (!request.auth) {
      throw new HttpsError("unauthenticated", "LOGIN_REQUIRED");
    }
    const uid = request.auth.uid;
    if (!request.app) {
      console.info("joinFamilyByCode: missing AppCheck token");
    }

    const rawCode = request.data?.code;
    if (!rawCode || typeof rawCode !== "string") {
      throw new HttpsError("invalid-argument", "INVALID_CODE");
    }
    const code = rawCode.toUpperCase().replace(/[^A-Z0-9]/g, "").slice(0, 6);
    if (code.length !== 6) {
      throw new HttpsError("invalid-argument", "INVALID_CODE");
    }

    // Rate-Limiting: max. 5 Join-Versuche pro UID/Min, 10/Tag sowie IP-Bucket gegen Anon-UID-Rotation (fail-closed)
    const callerIp = resolveCallerIpBucket(request.rawRequest?.ip);
    await runFailClosedRateLimit(async () => {
      const adminDoc = await admin.firestore().collection("_admins").doc(uid).get();
      const isAdmin = adminDoc.exists || uid === primaryAdminUidSecret.value();

      if (!isAdmin) {
        const minuteLimited = await checkSingleRateLimit(`join_${uid}_m`, 60 * 1000, 5);
        if (minuteLimited) throw new HttpsError("resource-exhausted", "TOO_MANY_REQUESTS");
        const dayLimited = await checkSingleRateLimit(`join_${uid}_d`, 24 * 60 * 60 * 1000, 10);
        if (dayLimited) throw new HttpsError("resource-exhausted", "TOO_MANY_REQUESTS");
        const ipHourLimited = await checkSingleRateLimit(`join_ip_${callerIp}_h`, 60 * 60 * 1000, 15);
        if (ipHourLimited) throw new HttpsError("resource-exhausted", "TOO_MANY_REQUESTS");
        const ipDayLimited = await checkSingleRateLimit(`join_ip_${callerIp}_d`, 24 * 60 * 60 * 1000, 30);
        if (ipDayLimited) throw new HttpsError("resource-exhausted", "TOO_MANY_REQUESTS");
      } else {
        console.log(`Bypassing join rate limit for admin UID: ${uid}`);
        // Bootstrap: _admins-Eintrag anlegen falls noch nicht vorhanden
        if (!adminDoc.exists && uid === primaryAdminUidSecret.value()) {
          await admin.firestore().collection("_admins").doc(uid).set({
            email: request.auth.token.email || "",
            promotedAt: admin.firestore.FieldValue.serverTimestamp()
          });
        }
      }
    });

    const snapshot = await admin.firestore()
      .collection("families")
      .where("joinCode", "==", code)
      .limit(1)
      .get();

    if (snapshot.empty) {
      throw new HttpsError("not-found", "FAMILY_NOT_FOUND");
    }

    const familyDocSnap = snapshot.docs[0];
    const familyId = familyDocSnap.id;
    const familyName = familyDocSnap.data()?.name || "";

    // H7: Falls der User bereits in einer anderen Familie war, sauber austragen
    const userDocRef = admin.firestore().collection("users").doc(uid);
    const userDoc = await userDocRef.get();
    const oldFamilyId = userDoc.exists ? userDoc.data()?.familyId : null;
    if (oldFamilyId && oldFamilyId !== familyId) {
      await internalLeaveFamily(uid, oldFamilyId);
    }

    // Security Fix: Write familyId to users collection server-side
    await userDocRef.set({ familyId }, { merge: true });
    // Keep userIds array in sync for Firestore Security Rules (read permission)
    await admin.firestore().collection("families").doc(familyId).update({
      userIds: admin.firestore.FieldValue.arrayUnion(uid)
    });

    // Feature #4: Bestehende Members über neuen Beitritt informieren (fire-and-forget)
    const displayName = request.auth.token.name || request.auth.token.email?.split("@")[0] || "Someone";
    notifyFamilyMemberJoined(familyId, displayName, uid).catch(err =>
      console.warn("notifyFamilyMemberJoined failed (non-critical):", err?.message)
    );

    return { familyId, joinCode: code, familyName };
  }
);

// ─── Sicheres Familie-Erstellen via Cloud Function ────────────────────────────
// Generiert den joinCode serverseitig und schreibt das Familie-Dokument.
// Verhindert client-seitigen Query auf die families-Collection für Eindeutigkeitsprüfung.
// shortcut: enforceAppCheck: true deferred until v2.3.13+ client rollout reaches >95% adoption (#84)
exports.createFamily = onCall(
  { region: "europe-west3", secrets: ["PRIMARY_ADMIN_UID"] },
  async (request) => {
    if (!request.auth) {
      throw new HttpsError("unauthenticated", "LOGIN_REQUIRED");
    }
    const uid = request.auth.uid;
    if (!request.app) {
      console.info("createFamily: missing AppCheck token");
    }

    const familyName = request.data?.familyName;
    if (!familyName || typeof familyName !== "string" || familyName.trim().length === 0) {
      throw new HttpsError("invalid-argument", "INVALID_FAMILY_NAME");
    }
    const sanitizedName = familyName.trim().slice(0, 64);

    // Rate-Limiting: max. 3 Family-Erstellungen pro UID/h, 6/Tag sowie IP-Bucket (fail-closed)
    const callerIp = resolveCallerIpBucket(request.rawRequest?.ip);
    await runFailClosedRateLimit(async () => {
      const adminDoc = await admin.firestore().collection("_admins").doc(uid).get();
      const isAdmin = adminDoc.exists || uid === primaryAdminUidSecret.value();

      if (!isAdmin) {
        const hourLimited = await checkSingleRateLimit(`create_${uid}_h`, 60 * 60 * 1000, 3);
        if (hourLimited) throw new HttpsError("resource-exhausted", "TOO_MANY_REQUESTS");
        const dayLimited = await checkSingleRateLimit(`create_${uid}_d`, 24 * 60 * 60 * 1000, 6);
        if (dayLimited) throw new HttpsError("resource-exhausted", "TOO_MANY_REQUESTS");
        const ipHourLimited = await checkSingleRateLimit(`create_ip_${callerIp}_h`, 60 * 60 * 1000, 10);
        if (ipHourLimited) throw new HttpsError("resource-exhausted", "TOO_MANY_REQUESTS");
        const ipDayLimited = await checkSingleRateLimit(`create_ip_${callerIp}_d`, 24 * 60 * 60 * 1000, 20);
        if (ipDayLimited) throw new HttpsError("resource-exhausted", "TOO_MANY_REQUESTS");
      } else {
        console.log(`Bypassing create rate limit for admin UID: ${uid}`);
        // Bootstrap: _admins-Eintrag anlegen falls noch nicht vorhanden.
        // E-Mail-Prüfung entfällt – die äußere Bedingung (PRIMARY_ADMIN_UID) ist ausreichend.
        if (!adminDoc.exists && uid === primaryAdminUidSecret.value()) {
          await admin.firestore().collection("_admins").doc(uid).set({
            email: request.auth.token.email || "",
            promotedAt: admin.firestore.FieldValue.serverTimestamp()
          });
        }
      }
    });

    // Eindeutigen 6-stelligen alphanumerischen Join-Code generieren (max. 5 Versuche)
    const CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"; // ohne 0/O und 1/I zur Verwechslungsvermeidung
    let joinCode = null;
    let attempts = 0;

    while (attempts < 5) {
      const candidate = Array.from({ length: 6 }, () =>
        CHARS.charAt(randomInt(CHARS.length))
      ).join("");

      try {
        const existing = await admin.firestore()
          .collection("families")
          .where("joinCode", "==", candidate)
          .limit(1)
          .get();

        if (existing.empty) {
          joinCode = candidate;
          break;
        }
      } catch (queryErr) {
        console.error(`Code uniqueness check failed (attempt ${attempts}):`, queryErr.message);
        // Treat as if code is taken → try again
      }
      attempts++;
    }

    if (!joinCode) {
      throw new HttpsError("internal", "CODE_GENERATION_FAILED");
    }

    // Optionale IANA-Zeitzone validieren (Fallback: Europe/Berlin)
    let resolvedTimeZone = "Europe/Berlin";
    const rawTimeZone = request.data?.timeZone;
    if (typeof rawTimeZone === "string" && rawTimeZone.trim().length > 0 && rawTimeZone.length <= 64) {
      const candidateTz = rawTimeZone.trim();
      try {
        Intl.DateTimeFormat(undefined, { timeZone: candidateTz });
        resolvedTimeZone = candidateTz;
      } catch (tzErr) {
        console.warn(`Invalid timeZone '${candidateTz}' in createFamily, falling back to Europe/Berlin:`, tzErr.message);
      }
    }

    // H7: Falls der User bereits in einer anderen Familie war, VOR dem Erstellen der neuen Familie sauber austragen
    const userDocRef = admin.firestore().collection("users").doc(uid);
    const userDoc = await userDocRef.get();
    const oldFamilyId = userDoc.exists ? userDoc.data()?.familyId : null;
    if (oldFamilyId) {
      await internalLeaveFamily(uid, oldFamilyId);
    }

    // Familie-Dokument anlegen
    const familyData = {
      name: sanitizedName,
      joinCode,
      createdByUserId: uid,
      userIds: [uid],
      isAlarmEnabled: true,
      timeZone: resolvedTimeZone,
      createdAt: admin.firestore.FieldValue.serverTimestamp(),
    };

    const docRef = await admin.firestore().collection("families").add(familyData);
    const familyId = docRef.id;

    // Security Fix: Write familyId to users collection server-side
    await userDocRef.set({ familyId }, { merge: true });

    // Security: joinCode nicht loggen – ist ein Zugangsdaten-Äquivalent.
    console.log(`Family '${sanitizedName}' created by ${uid} with id ${familyId}`);

    return { familyId, joinCode };
  }
);

// ─── Familie verlassen ───────────────────────────────────────────────────────
exports.leaveFamily = onCall(
  { region: "europe-west3" },
  async (request) => {
    if (!request.auth) {
      throw new HttpsError("unauthenticated", "LOGIN_REQUIRED");
    }
    const uid = request.auth.uid;

    const { familyId, memberId } = request.data || {};
    if (!familyId || typeof familyId !== "string") {
      throw new HttpsError("invalid-argument", "INVALID_FAMILY_ID");
    }

    const userDocRef = admin.firestore().collection("users").doc(uid);
    const userDoc = await userDocRef.get();

    if (!userDoc.exists || userDoc.data().familyId !== familyId) {
      throw new HttpsError("failed-precondition", "NOT_A_MEMBER_OF_THIS_FAMILY");
    }

    await internalLeaveFamily(uid, familyId, memberId);

    // Remove familyId from user's document
    await userDocRef.update({ familyId: admin.firestore.FieldValue.delete() });

    console.log(`User ${uid} successfully left family ${familyId}.`);

    return { success: true, familyDeleted: false };
  }
);

// ─── Familie löschen (Ersteller oder Global Admin) ───────────────────────────
exports.deleteFamily = onCall(
  { region: "europe-west3", secrets: ["PRIMARY_ADMIN_UID"] },
  async (request) => {
    if (!request.auth) {
      throw new HttpsError("unauthenticated", "LOGIN_REQUIRED");
    }
    const uid = request.auth.uid;

    const { familyId } = request.data || {};
    if (!familyId || typeof familyId !== "string") {
      throw new HttpsError("invalid-argument", "INVALID_FAMILY_ID");
    }

    const familyDocRef = admin.firestore().collection("families").doc(familyId);
    const familyDoc = await familyDocRef.get();

    if (!familyDoc.exists) {
      throw new HttpsError("not-found", "FAMILY_NOT_FOUND");
    }

    const familyData = familyDoc.data();

    // Global Admin Check
    const adminDoc = await admin.firestore().collection("_admins").doc(uid).get();
    const isGlobalAdmin = adminDoc.exists || uid === primaryAdminUidSecret.value();
    const isCreator = familyData.createdByUserId === uid;
    const isMember = (familyData.userIds || []).includes(uid);

    if (!isGlobalAdmin && !isCreator && !isMember) {
      throw new HttpsError("permission-denied", "NON_MEMBER_CANNOT_DELETE_FAMILY");
    }

    // Delete all member documents and remove familyId from their user profiles
    const membersSnapshot = await familyDocRef.collection("members").get();

    // Der Ersteller oder Admin kann die Familie immer löschen.
    // Andere Mitglieder können die Familie nur löschen, wenn keine anderen beanspruchten Accounts beteiligt sind.
    const otherClaimedMembers = membersSnapshot.docs.filter(doc => {
      const claimedUid = doc.data().claimedByUserId;
      return Boolean(claimedUid && claimedUid !== uid);
    });
    const otherUserIds = (familyData.userIds || []).filter(id => id !== uid);

    if (!isGlobalAdmin && !isCreator && (otherClaimedMembers.length > 0 || otherUserIds.length > 0)) {
      throw new HttpsError("permission-denied", "NON_CREATOR_CANNOT_DELETE_NON_EMPTY_FAMILY");
    }

    const userIdsToClean = new Set([
      ...(familyData.userIds || []),
      ...membersSnapshot.docs.map(d => d.data().claimedByUserId).filter(Boolean)
    ]);

    const batchOps = [];

    for (const memberDoc of membersSnapshot.docs) {
      batchOps.push((b) => b.delete(memberDoc.ref)); // Delete member document
    }

    for (const cleanUid of userIdsToClean) {
      batchOps.push((b) =>
        b.set(
          admin.firestore().collection("users").doc(cleanUid),
          { familyId: admin.firestore.FieldValue.delete() },
          { merge: true }
        )
      );
    }

    // Firestore-Batch-Limit (max 500 Ops) durch Chunking auf 450 sicher einhalten
    for (let i = 0; i < batchOps.length; i += 450) {
      const batch = admin.firestore().batch();
      for (const applyOp of batchOps.slice(i, i + 450)) {
        applyOp(batch);
      }
      await batch.commit();
    }

    // Recursively delete the family document and its subcollections
    // This is the robust way to ensure everything inside matches/members is gone
    await admin.firestore().recursiveDelete(familyDocRef);

    console.log(`Family ${familyId} and all its members deleted by ${isGlobalAdmin ? "admin" : "creator"} ${uid}.`);
    return { success: true };
  }
);

async function resolveChangedByUid(candidateUids, familyId, now) {
  for (const uid of candidateUids) {
    if (!uid) continue;

    // 1. user_action Subcollection-Dokument prüfen
    let metaSnap = await admin.firestore()
      .collection("users").doc(uid)
      .collection("pushMeta").doc("user_action")
      .get();
    let meta = metaSnap.data();

    // 2. reorder Subcollection-Dokument prüfen (Fallback)
    if (!meta) {
      metaSnap = await admin.firestore()
        .collection("users").doc(uid)
        .collection("pushMeta").doc("reorder")
        .get();
      meta = metaSnap.data();
    }

    // 3. Altes reorder-Map-Feld im User-Dokument prüfen (Fallback)
    if (!meta) {
      const userSnap = await admin.firestore().collection("users").doc(uid).get();
      meta = userSnap.data()?.pushMeta?.reorder;
    }

    if (isWithinActionWindow(meta, familyId, now)) {
      return uid;
    }
  }
  return null;
}

async function acquirePushLock(familyId, lockField, now) {
  const lockRef = admin.firestore().collection("_pushLocks").doc(familyId);
  let shouldSend = false;
  await admin.firestore().runTransaction(async t => {
    const lockSnap = await t.get(lockRef);
    const prev = lockSnap.exists ? (lockSnap.data()[lockField] ?? lockSnap.data().lastPush ?? 0) : 0;
    if (!lockSnap.exists || (now - prev) >= 15000) {
      t.set(lockRef, { [lockField]: now }, { merge: true });
      shouldSend = true;
    }
  });
  return shouldSend;
}

// ─── Feature #2 & #85: Reihenfolge / Weckzeit / Member-Bestand geändert ──────
exports.onMemberScheduleChanged = onDocumentWritten(
  {
    document: "families/{familyId}/members/{memberId}",
    region: "europe-west3",
  },
  async (event) => {
    const before = event.data.before?.data();
    const after = event.data.after?.data();

    const isCreate = !before && Boolean(after);
    const isDelete = Boolean(before) && !after;
    if (!isCreate && !isDelete) {
      if (!before || !after) return;
      const scheduleFields = [
        "earliestWakeUp",
        "latestWakeUp",
        "sequenceOrder",
        "dayProfiles",
        "bathroomDurationMinutes",
        "breakfastDurationMinutes",
        "wantsBreakfast",
        "leaveHomeTime",
        "isSimpleMode",
      ];
      const scheduleChanged = scheduleFields.some(f => JSON.stringify(before[f]) !== JSON.stringify(after[f]));
      const statusChanged = before.isPaused !== after.isPaused ||
        before.deviceAlarmEnabled !== after.deviceAlarmEnabled;
      if (!scheduleChanged && !statusChanged) return;
    }

    const familyId = event.params.familyId;
    const now = Date.now();

    const membersSnap = await admin.firestore()
      .collection("families").doc(familyId)
      .collection("members")
      .get();

    const claimedUids = [...new Set(membersSnap.docs.map(d => d.data().claimedByUserId).filter(Boolean))];
    if (claimedUids.length === 0) return;

    const changedBy = await resolveChangedByUid(claimedUids, familyId, now);
    // Wenn kein Auslöser gefunden wurde -> Automatische Systemänderung (z.B. Daily Reset) -> Stumm abbrechen
    if (!changedBy) return;

    const shouldSend = await acquirePushLock(familyId, "lastMemberPush", now);
    if (!shouldSend) return;

    const recipientUids = claimedUids.filter(uid => uid !== changedBy);
    if (recipientUids.length === 0) return;

    await sendPushToUsers(recipientUids, {
      type: "schedule_change",
      revisionMs: String(now),
    });
  }
);

// ─── #85: Familienweite Plan-Settings (Urlaub, Puffer, Zeitzone) geändert ─────
exports.onFamilyScheduleSettingsChanged = onDocumentWritten(
  {
    document: "families/{familyId}",
    region: "europe-west3",
  },
  async (event) => {
    const before = event.data.before?.data();
    const after = event.data.after?.data();
    if (!before || !after) return;

    const settingsFields = ["vacationUntil", "globalBufferMinutes", "timeZone"];
    const changed = settingsFields.some(f => JSON.stringify(before[f] ?? null) !== JSON.stringify(after[f] ?? null));
    if (!changed) return;

    const familyId = event.params.familyId;
    const now = Date.now();

    const membersSnap = await admin.firestore()
      .collection("families").doc(familyId)
      .collection("members")
      .get();

    const claimedUids = membersSnap.docs.map(d => d.data().claimedByUserId).filter(Boolean);
    const candidateUids = [...new Set([...claimedUids, ...(after.userIds || [])])];
    if (candidateUids.length === 0) return;

    const changedBy = await resolveChangedByUid(candidateUids, familyId, now);
    if (!changedBy) return;

    const shouldSend = await acquirePushLock(familyId, "lastSettingsPush", now);
    if (!shouldSend) return;

    const recipientUids = claimedUids.filter(uid => uid !== changedBy);
    if (recipientUids.length === 0) return;

    await sendPushToUsers(recipientUids, {
      type: "schedule_change",
      revisionMs: String(now),
    });
  }
);

// ─── Feature #4: Hilfsfunktionen für Join/Leave-Notifications ─────────────────
async function notifyFamilyMemberJoined(familyId, newMemberName, newUid) {
  const membersSnap = await admin.firestore()
    .collection("families").doc(familyId)
    .collection("members")
    .get();

  const recipientUids = [];
  for (const doc of membersSnap.docs) {
    const uid = doc.data().claimedByUserId;
    if (!uid || uid === newUid) continue;
    recipientUids.push(uid);
  }
  if (recipientUids.length === 0) return;

  await sendPushToUsers(recipientUids, {
    type: "family_joined",
    // Android lokalisiert self via type
  });
}

// leftUids: bereits bekannte Liste der verbleibenden UIDs (wird von Caller übergeben)
// Spart einen extra Firestore-Read nach dem arrayRemove.
async function notifyFamilyMemberLeft(recipientUids, leftUid) {
  const filtered = recipientUids.filter(uid => uid !== leftUid);
  if (filtered.length === 0) return;

  await sendPushToUsers(filtered, {
    type: "family_left",
    // Android lokalisiert self via type
  });
}

// ─── Feature #20: Bad ist frei! ──────────────────────────────────────────────
exports.notifyBathroomFree = onCall(
  { region: "europe-west3" },
  async (request) => {
    if (!request.auth) {
      throw new HttpsError("unauthenticated", "LOGIN_REQUIRED");
    }
    const uid = request.auth.uid;
    const { familyId, memberId } = request.data || {};
    if (typeof familyId !== "string" || !familyId || typeof memberId !== "string" || !memberId) {
      throw new HttpsError("invalid-argument", "MISSING_PARAMETERS");
    }

    // Rate-Limiting (fail-closed): max. 1 Ruf alle 15 Sekunden pro UID
    await runFailClosedRateLimit(async () => {
      const isLimited = await checkSingleRateLimit(`bath_${uid}`, 15 * 1000, 1);
      if (isLimited) {
        throw new HttpsError("resource-exhausted", "TOO_MANY_REQUESTS");
      }
    });

    // Prüfen, ob User zur Familie gehört
    const familyRef = admin.firestore().collection("families").doc(familyId);
    const familyDoc = await familyRef.get();
    if (!familyDoc.exists) {
      throw new HttpsError("not-found", "FAMILY_NOT_FOUND");
    }
    const userIds = familyDoc.data().userIds || [];
    if (!userIds.includes(uid)) {
      throw new HttpsError("permission-denied", "NOT_A_MEMBER");
    }

    // Mitglieder abrufen und sortieren
    const membersSnap = await familyRef.collection("members").get();
    const members = membersSnap.docs.map(d => ({ id: d.id, ...d.data() }));

    const sender = members.find(m => m.id === memberId);
    if (!sender) {
      throw new HttpsError("not-found", "MEMBER_NOT_FOUND");
    }
    assertCanNotifyBathroomFree(sender, uid);

    const familyTimeZone = familyDoc.data().timeZone || "Europe/Berlin";
    let dowShort;
    try {
      dowShort = new Intl.DateTimeFormat("en-US", { timeZone: familyTimeZone, weekday: "short" }).format(new Date());
    } catch {
      dowShort = new Intl.DateTimeFormat("en-US", { timeZone: "Europe/Berlin", weekday: "short" }).format(new Date());
    }
    const DOW_MAP = { Mon: 1, Tue: 2, Wed: 3, Thu: 4, Fri: 5, Sat: 6, Sun: 7 };
    const todayDow = DOW_MAP[dowShort] || (new Date().getDay() === 0 ? 7 : new Date().getDay());

    const getEffectiveOrder = (m) => {
      const dp = m.dayProfiles?.[todayDow] || m.dayProfiles?.[String(todayDow)];
      return dp?.sequenceOrder ?? m.sequenceOrder ?? 0;
    };
    const toCreatedMillis = (ts) => {
      if (!ts) return 0;
      if (typeof ts.toMillis === "function") return ts.toMillis();
      if (typeof ts === "number") return ts;
      if (typeof ts._seconds === "number") return ts._seconds * 1000;
      return 0;
    };

    // Aktive Bad-nutzende Mitglieder für den heutigen Tag nach Tagesreihenfolge filtern & sortieren
    const activeMembers = members
      .filter(m => {
        if (m.isPaused) return false;
        if (m.deviceAlarmEnabled === false) return false;
        const dp = m.dayProfiles?.[todayDow] || m.dayProfiles?.[String(todayDow)];
        const effectiveSimple = dp?.isSimpleMode ?? m.isSimpleMode ?? false;
        if (effectiveSimple) return false;
        if (dp && (dp.isActive === false || dp.isPaused === true)) return false;
        return true;
      })
      .sort((a, b) => getEffectiveOrder(a) - getEffectiveOrder(b) || toCreatedMillis(a.createdAt) - toCreatedMillis(b.createdAt));

    const senderIdx = activeMembers.findIndex(m => m.id === memberId);
    // Nächstes aktives Mitglied in der Reihe
    let nextMember = null;
    if (senderIdx !== -1 && senderIdx < activeMembers.length - 1) {
      nextMember = activeMembers[senderIdx + 1];
    }

    const now = Date.now();
    // Firestore Familien-Dokument aktualisieren für Live-Sync
    await familyRef.update({
      bathroomFreeInfo: {
        freedByMemberId: memberId,
        freedByName: sender.name || "",
        nextMemberId: nextMember ? nextMember.id : null,
        nextMemberName: nextMember ? nextMember.name : null,
        timestamp: now,
      }
    });

    // Wenn nachfolgende Person geclaimt ist und eine UID hat: Gezielten Push senden!
    if (nextMember && nextMember.claimedByUserId && nextMember.claimedByUserId !== uid) {
      await sendPushToUsers([nextMember.claimedByUserId], {
        type: "bathroom_free",
        senderName: sender.name || "",
      });
    }

    return {
      success: true,
      nextMemberName: nextMember ? nextMember.name : null,
    };
  }
);

function isWithinActionWindow(meta, familyId, now, windowMs = 15000, maxFutureSkewMs = 5000) {
  if (!meta || meta.familyId !== familyId) return false;
  const ts = meta.timestamp?.toMillis?.() || 0;
  const diff = now - ts;
  return diff >= -maxFutureSkewMs && diff < windowMs;
}

exports.canDeleteMemberOnLeave = canDeleteMemberOnLeave;
exports.assertCanNotifyBathroomFree = assertCanNotifyBathroomFree;
exports.isWithinActionWindow = isWithinActionWindow;
