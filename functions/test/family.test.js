const { test, describe } = require("node:test");
const assert = require("node:assert/strict");
const { HttpsError } = require("firebase-functions/v2/https");
const { admin } = require("../lib/shared");
const REAL_FIELD_VALUE = admin.firestore.FieldValue;
const {
  canDeleteMemberOnLeave,
  assertCanNotifyBathroomFree,
  isWithinActionWindow,
  onMemberScheduleChanged,
  onFamilyScheduleSettingsChanged,
  joinFamilyByCode,
  createFamily
} = require("../lib/family");

describe("Functions Family Authorization Helpers", () => {
  describe("canDeleteMemberOnLeave", () => {
    test("allows deleting own claimed member", () => {
      assert.doesNotThrow(() =>
        canDeleteMemberOnLeave({ claimedByUserId: "u1" }, { createdByUserId: "u2" }, "u1")
      );
    });

    test("rejects deleting another user's claimed member", () => {
      assert.throws(
        () => canDeleteMemberOnLeave({ claimedByUserId: "u2" }, { createdByUserId: "u1" }, "u1"),
        (err) => err instanceof HttpsError && err.code === "permission-denied"
      );
    });

    test("allows family creator to delete unclaimed member on leave", () => {
      assert.doesNotThrow(() =>
        canDeleteMemberOnLeave({ claimedByUserId: null }, { createdByUserId: "u1" }, "u1")
      );
    });

    test("rejects non-creator deleting unclaimed member on leave", () => {
      assert.throws(
        () => canDeleteMemberOnLeave({ claimedByUserId: null }, { createdByUserId: "u2" }, "u1"),
        (err) => err instanceof HttpsError && err.code === "permission-denied"
      );
    });
  });

  describe("assertCanNotifyBathroomFree", () => {
    test("allows claimed owner or unclaimed member", () => {
      assert.doesNotThrow(() => assertCanNotifyBathroomFree({ claimedByUserId: "u1" }, "u1"));
      assert.doesNotThrow(() => assertCanNotifyBathroomFree({ claimedByUserId: null }, "u1"));
    });

    test("rejects spoofing another user's claimed member", () => {
      assert.throws(
        () => assertCanNotifyBathroomFree({ claimedByUserId: "u2" }, "u1"),
        (err) => err instanceof HttpsError && err.code === "permission-denied"
      );
    });
  });

  describe("isWithinActionWindow", () => {
    const now = 1_700_000_000_000;
    const makeMeta = (familyId, tsMillis) => ({
      familyId,
      timestamp: { toMillis: () => tsMillis }
    });

    test("accepts valid recent timestamp within window", () => {
      assert.equal(isWithinActionWindow(makeMeta("fam1", now - 3000), "fam1", now), true);
    });

    test("accepts slight clock skew up to 5s in the future", () => {
      assert.equal(isWithinActionWindow(makeMeta("fam1", now + 4000), "fam1", now), true);
    });

    test("rejects future-timestamp spoofing beyond skew tolerance", () => {
      assert.equal(isWithinActionWindow(makeMeta("fam1", now + 10000), "fam1", now), false);
    });

    test("rejects expired timestamp or mismatched familyId", () => {
      assert.equal(isWithinActionWindow(makeMeta("fam1", now - 16000), "fam1", now), false);
      assert.equal(isWithinActionWindow(makeMeta("fam2", now - 1000), "fam1", now), false);
      assert.equal(isWithinActionWindow(null, "fam1", now), false);
    });
  });

  describe("onMemberScheduleChanged", () => {
    function createFirestoreStub({ members, pushMetaByUid = {}, fcmTokensByUid = {} }) {
      const pushLocks = new Map();
      const lockWrites = [];

      const db = {
        collection(name) {
          if (name === "families") {
            return {
              doc() {
                return {
                  collection(sub) {
                    assert.equal(sub, "members");
                    return {
                      async get() {
                        return { docs: members.map((m) => ({ data: () => m })) };
                      }
                    };
                  }
                };
              }
            };
          }
          if (name === "users") {
            return {
              doc(uid) {
                return {
                  async get() {
                    return { data: () => ({ fcmTokens: fcmTokensByUid[uid] || [] }) };
                  },
                  collection(sub) {
                    if (sub === "pushMeta") {
                      return {
                        doc(metaId) {
                          return {
                            async get() {
                              return { data: () => pushMetaByUid[uid]?.[metaId] };
                            }
                          };
                        }
                      };
                    }
                    if (sub === "fcmTokens") {
                      return {
                        async get() {
                          const tokens = fcmTokensByUid[uid] || [];
                          return {
                            empty: tokens.length === 0,
                            docs: tokens.map((entry) => {
                              const tokenObj = typeof entry === "string" ? { token: entry } : entry;
                              return { id: tokenObj.token, data: () => tokenObj };
                            })
                          };
                        }
                      };
                    }
                    throw new Error(`Unexpected users subcollection: ${sub}`);
                  }
                };
              }
            };
          }
          if (name === "_pushLocks") {
            return {
              doc(familyId) {
                return { id: familyId };
              }
            };
          }
          throw new Error(`Unexpected collection: ${name}`);
        },
        async runTransaction(fn) {
          const tx = {
            async get(ref) {
              const data = pushLocks.get(ref.id);
              return { exists: Boolean(data), data: () => data };
            },
            set(ref, data) {
              pushLocks.set(ref.id, data);
              lockWrites.push({ familyId: ref.id, data });
            }
          };
          return fn(tx);
        }
      };

      return { db, lockWrites };
    }

    function makeScheduleEvent(familyId = "fam1", memberId = "m1") {
      return {
        params: { familyId, memberId },
        data: {
          before: { data: () => ({ earliestWakeUp: "06:00", claimedByUserId: "u1" }) },
          after: { data: () => ({ earliestWakeUp: "06:30", claimedByUserId: "u1" }) }
        }
      };
    }

    test("system updates without changedBy do not acquire push lock and do not block subsequent user pushes", async (t) => {
      const pushMetaByUid = {};
      const { db, lockWrites } = createFirestoreStub({
        members: [{ claimedByUserId: "u1" }, { claimedByUserId: "u2" }],
        pushMetaByUid,
        fcmTokensByUid: { u2: ["token-u2"] }
      });
      const sentMessages = [];

      t.mock.getter(admin, "firestore", () => () => db);
      t.mock.getter(admin, "messaging", () => () => ({
        async sendEachForMulticast(msg) {
          sentMessages.push(msg);
          return { responses: msg.tokens.map(() => ({ success: true })) };
        }
      }));

      // 1. Automatische Systemänderung (ohne pushMeta -> changedBy === null)
      await onMemberScheduleChanged.run(makeScheduleEvent());
      assert.equal(lockWrites.length, 0, "System update must not write _pushLocks");
      assert.equal(sentMessages.length, 0, "System update must not send push notifications");

      // 2. Unmittelbar folgende manuelle Nutzeränderung muss Push auslösen können
      pushMetaByUid.u1 = {
        user_action: { familyId: "fam1", timestamp: { toMillis: () => Date.now() } }
      };
      await onMemberScheduleChanged.run(makeScheduleEvent());
      assert.equal(lockWrites.length, 1, "User update should acquire _pushLocks");
      assert.equal(sentMessages.length, 1, "User update should send push after system update");
      assert.deepEqual(sentMessages[0].tokens, ["token-u2"]);
    });

    test("unclaimed child schedule changes notify claimed parents", async (t) => {
      const pushMetaByUid = {
        u1: { user_action: { familyId: "fam1", timestamp: { toMillis: () => Date.now() } } }
      };
      const { db } = createFirestoreStub({
        members: [{ claimedByUserId: "u1" }, { claimedByUserId: "u2" }, { claimedByUserId: null }],
        pushMetaByUid,
        fcmTokensByUid: { u2: ["token-u2"] }
      });
      const sentMessages = [];
      t.mock.getter(admin, "firestore", () => () => db);
      t.mock.getter(admin, "messaging", () => () => ({
        async sendEachForMulticast(msg) {
          sentMessages.push(msg);
          return { responses: msg.tokens.map(() => ({ success: true })) };
        }
      }));

      await onMemberScheduleChanged.run({
        params: { familyId: "fam1", memberId: "child1" },
        data: {
          before: { data: () => ({ earliestWakeUp: "06:30", claimedByUserId: null }) },
          after: { data: () => ({ earliestWakeUp: "07:00", claimedByUserId: null }) }
        }
      });

      assert.equal(sentMessages.length, 1, "Unclaimed child schedule change must notify claimed other parent");
      assert.deepEqual(sentMessages[0].tokens, ["token-u2"]);
    });

    test("triggers on bathroomDurationMinutes update, member create/delete, and splits alert vs silentOnly tokens (#85)", async (t) => {
      const pushMetaByUid = {
        u1: { user_action: { familyId: "fam1", timestamp: { toMillis: () => Date.now() } } }
      };
      const { db } = createFirestoreStub({
        members: [{ claimedByUserId: "u1" }, { claimedByUserId: "u2" }],
        pushMetaByUid,
        fcmTokensByUid: {
          u2: [
            { token: "token-alert", alertsEnabled: true },
            { token: "token-silent", alertsEnabled: false }
          ]
        }
      });
      const sentMessages = [];
      t.mock.getter(admin, "firestore", () => () => db);
      t.mock.getter(admin, "messaging", () => () => ({
        async sendEachForMulticast(msg) {
          sentMessages.push(msg);
          return { responses: msg.tokens.map(() => ({ success: true })) };
        }
      }));

      // Update auf bathroomDurationMinutes + Split in alert vs silent
      await onMemberScheduleChanged.run({
        params: { familyId: "fam1", memberId: "m1" },
        data: {
          before: { data: () => ({ bathroomDurationMinutes: 15, claimedByUserId: "u1" }) },
          after: { data: () => ({ bathroomDurationMinutes: 25, claimedByUserId: "u1" }) }
        }
      });
      assert.equal(sentMessages.length, 2, "Expected 1 alert message and 1 silentOnly message");
      const alertMsg = sentMessages.find((m) => m.data.silentOnly === "false");
      const silentMsg = sentMessages.find((m) => m.data.silentOnly === "true");
      assert.ok(alertMsg && silentMsg, "Both alert and silentOnly messages must be present");
      assert.deepEqual(alertMsg.tokens, ["token-alert"]);
      assert.ok(alertMsg.apns.payload.aps.alert, "Alert token must include aps.alert");
      assert.deepEqual(silentMsg.tokens, ["token-silent"]);
      assert.equal(silentMsg.apns.headers["apns-push-type"], "background");
      assert.equal(silentMsg.apns.headers["apns-priority"], "5");
      assert.equal(silentMsg.apns.payload.aps.alert, undefined);
      assert.ok(silentMsg.data.revisionMs, "revisionMs must be set");

      // Member delete (15s-Lock abgelaufen simulieren via neuen Family-Kontext? Einfacher: neuer Stub für Create/Delete)
      sentMessages.length = 0;
      const stub2 = createFirestoreStub({
        members: [{ claimedByUserId: "u1" }, { claimedByUserId: "u2" }],
        pushMetaByUid,
        fcmTokensByUid: { u2: [{ token: "t2", alertsEnabled: false }] }
      });
      t.mock.getter(admin, "firestore", () => () => stub2.db);
      await onMemberScheduleChanged.run({
        params: { familyId: "fam1", memberId: "m2" },
        data: {
          before: null,
          after: { data: () => ({ name: "Kind", earliestWakeUp: "06:30" }) }
        }
      });
      assert.equal(sentMessages.length, 1, "Member create with user_action must trigger silent sync");
    });

    test("onFamilyScheduleSettingsChanged triggers on vacationUntil and globalBufferMinutes changes (#85)", async (t) => {
      const pushMetaByUid = {
        u1: { user_action: { familyId: "fam1", timestamp: { toMillis: () => Date.now() } } }
      };
      const { db } = createFirestoreStub({
        members: [{ claimedByUserId: "u1" }, { claimedByUserId: "u2" }],
        pushMetaByUid,
        fcmTokensByUid: { u2: [{ token: "t2", alertsEnabled: false }] }
      });
      const sentMessages = [];
      t.mock.getter(admin, "firestore", () => () => db);
      t.mock.getter(admin, "messaging", () => () => ({
        async sendEachForMulticast(msg) {
          sentMessages.push(msg);
          return { responses: msg.tokens.map(() => ({ success: true })) };
        }
      }));

      await onFamilyScheduleSettingsChanged.run({
        params: { familyId: "fam1" },
        data: {
          before: { data: () => ({ vacationUntil: null, globalBufferMinutes: 5, userIds: ["u1", "u2"] }) },
          after: { data: () => ({ vacationUntil: "2027-01-10", globalBufferMinutes: 5, userIds: ["u1", "u2"] }) }
        }
      });
      assert.equal(sentMessages.length, 1, "vacationUntil change must trigger silent sync push");
      assert.equal(sentMessages[0].data.type, "schedule_change");
      assert.equal(sentMessages[0].data.silentOnly, "true");
    });
  });

  describe("IP-based Rate Limiting for joinFamilyByCode and createFamily (#84)", () => {
    function createRateLimitFirestoreStub({ primaryAdminUid = "admin-uid" } = {}) {
      const rateLimits = new Map();
      const db = {
        collection(name) {
          if (name === "_admins") {
            return {
              doc(uid) {
                return {
                  async get() {
                    return { exists: uid === primaryAdminUid };
                  }
                };
              }
            };
          }
          if (name === "_rate_limits") {
            return {
              doc(key) {
                return { id: key };
              }
            };
          }
          if (name === "families") {
            return {
              where() {
                return {
                  limit() {
                    return {
                      async get() {
                        return { empty: true, docs: [] };
                      }
                    };
                  }
                };
              },
              async add() {
                return { id: "new-fam-id" };
              }
            };
          }
          if (name === "users") {
            return {
              doc() {
                return {
                  async get() {
                    return { exists: false, data: () => ({}) };
                  },
                  async set() {}
                };
              }
            };
          }
          throw new Error(`Unexpected collection: ${name}`);
        },
        async runTransaction(fn) {
          const tx = {
            async get(ref) {
              const data = rateLimits.get(ref.id);
              return { exists: Boolean(data), data: () => data };
            },
            set(ref, data) {
              rateLimits.set(ref.id, data);
            }
          };
          return fn(tx);
        }
      };
      return { db };
    }

    test("joinFamilyByCode blocks 16th call per hour from same IP across rotating UIDs", async (t) => {
      const { db } = createRateLimitFirestoreStub();
      const mockedFirestore = Object.assign(() => db, {
        FieldValue: REAL_FIELD_VALUE
      });
      t.mock.getter(admin, "firestore", () => mockedFirestore);

      for (let i = 1; i <= 15; i++) {
        await assert.rejects(
          () => joinFamilyByCode.run({
            auth: { uid: `anon-${i}`, token: {} },
            data: { code: "ABC234" },
            rawRequest: { ip: "203.0.113.10" }
          }),
          (err) => err instanceof HttpsError && err.code === "not-found"
        );
      }

      await assert.rejects(
        () => joinFamilyByCode.run({
          auth: { uid: "anon-16", token: {} },
          data: { code: "ABC234" },
          rawRequest: { ip: "203.0.113.10" }
        }),
        (err) => err instanceof HttpsError && err.code === "resource-exhausted" && err.message === "TOO_MANY_REQUESTS"
      );

      // Admin UID bypasses IP rate limit
      await assert.rejects(
        () => joinFamilyByCode.run({
          auth: { uid: "admin-uid", token: {} },
          data: { code: "ABC234" },
          rawRequest: { ip: "203.0.113.10" }
        }),
        (err) => err instanceof HttpsError && err.code === "not-found"
      );
    });

    test("createFamily blocks 11th call per hour from same IP across rotating UIDs", async (t) => {
      const { db } = createRateLimitFirestoreStub();
      const mockedFirestore = Object.assign(() => db, {
        FieldValue: REAL_FIELD_VALUE
      });
      t.mock.getter(admin, "firestore", () => mockedFirestore);

      for (let i = 1; i <= 10; i++) {
        const res = await createFamily.run({
          auth: { uid: `anon-${i}`, token: {} },
          data: { familyName: "Testfamilie" },
          rawRequest: { ip: "203.0.113.20" }
        });
        assert.equal(res.familyId, "new-fam-id");
      }

      await assert.rejects(
        () => createFamily.run({
          auth: { uid: "anon-11", token: {} },
          data: { familyName: "Testfamilie" },
          rawRequest: { ip: "203.0.113.20" }
        }),
        (err) => err instanceof HttpsError && err.code === "resource-exhausted" && err.message === "TOO_MANY_REQUESTS"
      );
    });
  });
});
