const { test, describe } = require("node:test");
const assert = require("node:assert/strict");
const { HttpsError } = require("firebase-functions/v2/https");
const { admin } = require("../lib/shared");
const {
  canDeleteMemberOnLeave,
  assertCanNotifyBathroomFree,
  isWithinActionWindow,
  onMemberScheduleChanged,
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
                            docs: tokens.map((token) => ({ id: token, data: () => ({ token }) }))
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
      const originalFirestore = admin.firestore;
      const mockedFirestore = Object.assign(() => db, {
        FieldValue: originalFirestore.FieldValue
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
      const originalFirestore = admin.firestore;
      const mockedFirestore = Object.assign(() => db, {
        FieldValue: originalFirestore.FieldValue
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
