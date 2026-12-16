const test = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const admin = require("firebase-admin");

const RULES_PATH = path.resolve(__dirname, "../../firestore.rules");

function buildFullDayProfiles() {
  const dp = {};
  for (let d = 1; d <= 7; d++) {
    dp[String(d)] = {
      isActive: true,
      earliestWakeUp: "06:00",
      latestWakeUp: "07:30",
      bathroomDurationMinutes: 20,
      wantsBreakfast: true,
      leaveHomeTime: "08:15",
      bufferMinutes: 5,
      breakfastDurationMinutes: 25,
      isSimpleMode: false,
      sequenceOrder: d - 1,
      shiftName: "Early",
      isPaused: false,
    };
  }
  return dp;
}

function buildFullMember(overrides = {}) {
  return {
    name: "Dad",
    earliestWakeUp: "06:00",
    latestWakeUp: "07:30",
    bathroomDurationMinutes: 20,
    wantsBreakfast: true,
    leaveHomeTime: "08:15",
    breakfastDurationMinutes: 25,
    isPaused: false,
    isAwakeToday: false,
    lastResetDate: "2026-12-10",
    sequenceOrder: 0,
    createdAt: "2026-12-10T10:30:00Z",
    lastUpdatedAt: "2026-12-10T10:30:00Z",
    isSimpleMode: false,
    snoozeCount: 0,
    snoozeUntil: "2026-12-10T10:35:00Z",
    claimedByUserId: "memberUid",
    claimedByUserName: "Dad",
    claimedByDeviceId: "dev-1",
    deviceAlarmEnabled: true,
    soundUri: "default",
    wakeWindowMinutes: 30,
    bathroomMinutes: 20,
    systemResetAt: "2026-12-10T10:00:00Z",
    dayProfiles: buildFullDayProfiles(),
    ...overrides,
  };
}

function memberMocks(uid, familyId = "fam1", creatorUid = "creatorUid", inFamily = true) {
  return [
    { function: "exists", args: [{ exactValue: `/databases/(default)/documents/_admins/${uid}` }], result: { value: false } },
    { function: "exists", args: [{ exactValue: `/databases/(default)/documents/users/${uid}` }], result: { value: inFamily } },
    ...(inFamily
      ? [{ function: "get", args: [{ exactValue: `/databases/(default)/documents/users/${uid}` }], result: { value: { data: { familyId } } } }]
      : []),
    { function: "exists", args: [{ exactValue: `/databases/(default)/documents/families/${familyId}` }], result: { value: true } },
    {
      function: "get",
      args: [{ exactValue: `/databases/(default)/documents/families/${familyId}` }],
      result: { value: { data: { userIds: [creatorUid, "memberUid"], createdByUserId: creatorUid } } },
    },
  ];
}

test("firestore.rules passes worst-case member create/update/claim/delete under 1000 expressions", async (t) => {
  let token;
  try {
    const app = admin.apps.length ? admin.app() : admin.initializeApp({ projectId: "familienwecker" });
    token = await app.options.credential.getAccessToken();
  } catch (err) {
    t.skip(`Skipping live Firebase Rules API test (no GCP credentials): ${err.message}`);
    return;
  }

  const source = fs.readFileSync(RULES_PATH, "utf8");
  const baseDoc = buildFullMember();

  const testCases = [
    {
      expectation: "ALLOW",
      request: {
        auth: { uid: "memberUid", token: { sub: "memberUid" } },
        path: "/databases/(default)/documents/families/fam1/members/m1",
        method: "create",
        time: "2026-12-10T10:30:00Z",
        resource: { data: baseDoc },
      },
      functionMocks: memberMocks("memberUid"),
    },
    {
      expectation: "ALLOW",
      request: {
        auth: { uid: "memberUid", token: { sub: "memberUid" } },
        path: "/databases/(default)/documents/families/fam1/members/m1",
        method: "update",
        time: "2026-12-10T10:35:00Z",
        resource: { data: { ...baseDoc, lastUpdatedAt: "2026-12-10T10:35:00Z", name: "Dad 2" } },
      },
      resource: { data: baseDoc },
      functionMocks: memberMocks("memberUid"),
    },
    {
      expectation: "ALLOW",
      request: {
        auth: { uid: "creatorUid", token: { sub: "creatorUid" } },
        path: "/databases/(default)/documents/families/fam1/members/m1",
        method: "update",
        time: "2026-12-10T10:36:00Z",
        resource: {
          data: {
            ...baseDoc,
            claimedByUserId: "creatorUid",
            claimedByUserName: "Creator",
            claimedByDeviceId: "dev-2",
            deviceAlarmEnabled: true,
            isPaused: false,
            lastUpdatedAt: "2026-12-10T10:36:00Z",
          },
        },
      },
      resource: { data: baseDoc },
      functionMocks: memberMocks("creatorUid"),
    },
    {
      expectation: "DENY",
      request: {
        auth: { uid: "outsiderUid", token: { sub: "outsiderUid" } },
        path: "/databases/(default)/documents/families/fam1/members/m1",
        method: "update",
        time: "2026-12-10T10:36:00Z",
        resource: {
          data: {
            ...baseDoc,
            claimedByUserId: "outsiderUid",
            lastUpdatedAt: "2026-12-10T10:36:00Z",
          },
        },
      },
      resource: { data: baseDoc },
      functionMocks: memberMocks("outsiderUid", "fam1", "creatorUid", false),
    },
    {
      expectation: "ALLOW",
      request: {
        auth: { uid: "memberUid", token: { sub: "memberUid" } },
        path: "/databases/(default)/documents/families/fam1/members/m2",
        method: "delete",
        time: "2026-12-10T10:40:00Z",
      },
      resource: { data: buildFullMember({ claimedByUserId: null, claimedByUserName: null, claimedByDeviceId: null }) },
      functionMocks: memberMocks("memberUid"),
    },
    {
      expectation: "DENY",
      request: {
        auth: { uid: "creatorUid", token: { sub: "creatorUid" } },
        path: "/databases/(default)/documents/families/fam1/members/m1",
        method: "delete",
        time: "2026-12-10T10:40:00Z",
      },
      resource: { data: baseDoc },
      functionMocks: memberMocks("creatorUid"),
    },
    {
      expectation: "ALLOW",
      request: {
        auth: { uid: "memberUid", token: { sub: "memberUid" } },
        path: "/databases/(default)/documents/families/fam1/members/m_num",
        method: "create",
        time: "2026-12-10T10:30:00Z",
        resource: {
          data: {
            ...baseDoc,
            createdAt: 1765362600000,
            lastUpdatedAt: 1765362600000,
          },
        },
      },
      functionMocks: memberMocks("memberUid"),
    },
    {
      expectation: "DENY",
      request: {
        auth: { uid: "memberUid", token: { sub: "memberUid" } },
        path: "/databases/(default)/documents/families/fam1/members/m_bad_dp_key",
        method: "create",
        time: "2026-12-10T10:30:00Z",
        resource: {
          data: {
            ...baseDoc,
            dayProfiles: {
              ...baseDoc.dayProfiles,
              "1": { ...baseDoc.dayProfiles["1"], evilKey: "x" },
            },
          },
        },
      },
      functionMocks: memberMocks("memberUid"),
    },
    {
      expectation: "DENY",
      request: {
        auth: { uid: "memberUid", token: { sub: "memberUid" } },
        path: "/databases/(default)/documents/families/fam1/members/m_bad_dp_len",
        method: "create",
        time: "2026-12-10T10:30:00Z",
        resource: {
          data: {
            ...baseDoc,
            dayProfiles: {
              ...baseDoc.dayProfiles,
              "1": { ...baseDoc.dayProfiles["1"], shiftName: "x".repeat(101) },
            },
          },
        },
      },
      functionMocks: memberMocks("memberUid"),
    },
    {
      expectation: "DENY",
      request: {
        auth: { uid: "memberUid", token: { sub: "memberUid" } },
        path: "/databases/(default)/documents/families/fam1/members/m_bad_member_fields",
        method: "create",
        time: "2026-12-10T10:30:00Z",
        resource: {
          data: {
            ...baseDoc,
            createdAt: "not-a-timestamp",
            bathroomMinutes: 250,
          },
        },
      },
      functionMocks: memberMocks("memberUid"),
    },
    {
      expectation: "DENY",
      request: {
        auth: { uid: "creatorUid", token: { sub: "creatorUid" } },
        path: "/databases/(default)/documents/families/fam1/members/m1",
        method: "update",
        time: "2026-12-10T10:35:00Z",
        resource: {
          data: {
            ...baseDoc,
            createdAt: 12345,
            lastUpdatedAt: "2026-12-10T10:35:00Z",
          },
        },
      },
      resource: { data: baseDoc },
      functionMocks: memberMocks("creatorUid"),
    },
    {
      expectation: "ALLOW",
      request: {
        auth: { uid: "orphanUid", token: { sub: "orphanUid" } },
        path: "/databases/(default)/documents/families/fam1",
        method: "list",
        time: "2026-12-10T10:40:00Z",
      },
      resource: {
        data: {
          name: "Test",
          userIds: ["creatorUid", "orphanUid"],
          createdByUserId: "creatorUid",
        },
      },
      functionMocks: [
        { function: "exists", args: [{ exactValue: "/databases/(default)/documents/_admins/orphanUid" }], result: { value: false } },
      ],
    },
    {
      expectation: "DENY",
      request: {
        auth: { uid: "outsiderUid", token: { sub: "outsiderUid" } },
        path: "/databases/(default)/documents/families/fam1",
        method: "list",
        time: "2026-12-10T10:40:00Z",
      },
      resource: {
        data: {
          name: "Test",
          userIds: ["creatorUid", "orphanUid"],
          createdByUserId: "creatorUid",
        },
      },
      functionMocks: [
        { function: "exists", args: [{ exactValue: "/databases/(default)/documents/_admins/outsiderUid" }], result: { value: false } },
      ],
    },
  ];

  const res = await fetch("https://firebaserules.googleapis.com/v1/projects/familienwecker:test", {
    method: "POST",
    headers: {
      Authorization: `Bearer ${token.access_token}`,
      "Content-Type": "application/json",
    },
    body: JSON.stringify({
      source: { files: [{ name: "firestore.rules", content: source }] },
      testSuite: { testCases },
    }),
  });
  const json = await res.json();
  assert.equal(res.status, 200, `Unexpected API status: ${JSON.stringify(json)}`);
  assert.ok(Array.isArray(json.testResults), "Expected testResults array");
  json.testResults.forEach((r, idx) => {
    assert.equal(r.state, "SUCCESS", `Rule test case ${idx} failed: ${JSON.stringify(r.debugMessages)}`);
  });
});
