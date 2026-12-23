const { test, describe } = require("node:test");
const assert = require("node:assert/strict");
const { cleanupExpiredCollections } = require("../lib/cleanup");

function createDoc(id, data, deletedIds) {
  return {
    id,
    data: () => data,
    ref: { id, path: id },
    _markDeleted: () => deletedIds.push(id),
  };
}

function createFakeDb({ feedback = [], nonces = [], rateLimits = [] }) {
  const deleted = { feedback: [], nonces: [], rateLimits: [] };

  const makeQuery = (docs, bucket) => ({
    limit() { return this; },
    async get() {
      return {
        empty: docs.length === 0,
        size: docs.length,
        docs,
      };
    },
    _bucket: bucket,
  });

  return {
    deleted,
    collection(name) {
      if (name === "feedback") {
        return {
          where(_field, _op, cutoffDate) {
            const cutoffMs = cutoffDate.toMillis ? cutoffDate.toMillis() : cutoffDate.getTime();
            const matching = feedback
              .filter((d) => d.createdAtMs < cutoffMs)
              .map((d) => createDoc(d.id, d, deleted.feedback));
            return makeQuery(matching, "feedback");
          },
        };
      }
      if (name === "_integrity_nonces") {
        return {
          where(_field, _op, nowMs) {
            const matching = nonces
              .filter((d) => d.expiresAtMs <= nowMs)
              .map((d) => createDoc(d.id, d, deleted.nonces));
            return makeQuery(matching, "nonces");
          },
        };
      }
      if (name === "_rate_limits") {
        return {
          where(_field, _op, cutoffMs) {
            const matching = rateLimits
              .filter((d) => d.windowStart < cutoffMs)
              .map((d) => createDoc(d.id, d, deleted.rateLimits));
            return makeQuery(matching, "rateLimits");
          },
        };
      }
      throw new Error(`Unexpected collection: ${name}`);
    },
    batch() {
      const ops = [];
      return {
        delete(ref) {
          ops.push(ref);
        },
        async commit() {
          for (const ref of ops) {
            if (feedback.some((d) => d.id === ref.id)) deleted.feedback.push(ref.id);
            if (nonces.some((d) => d.id === ref.id)) deleted.nonces.push(ref.id);
            if (rateLimits.some((d) => d.id === ref.id)) deleted.rateLimits.push(ref.id);
          }
        },
      };
    },
  };
}

describe("Functions Retention & TTL Cleanup", () => {
  test("deletes expired feedback (>365d), expired nonces, and stale rate limits while keeping fresh entries", async () => {
    const nowMs = Date.UTC(2026, 11, 23, 3, 30, 0);
    const dayMs = 24 * 60 * 60 * 1000;

    const db = createFakeDb({
      feedback: [
        { id: "fb_old", createdAtMs: nowMs - 366 * dayMs },
        { id: "fb_fresh", createdAtMs: nowMs - 30 * dayMs },
      ],
      nonces: [
        { id: "n_expired", expiresAtMs: nowMs - 1000 },
        { id: "n_active", expiresAtMs: nowMs + 60000 },
      ],
      rateLimits: [
        { id: "rl_old", windowStart: nowMs - 49 * 60 * 60 * 1000 },
        { id: "rl_recent", windowStart: nowMs - 2 * 60 * 60 * 1000 },
      ],
    });

    const result = await cleanupExpiredCollections(db, nowMs);

    assert.deepEqual(db.deleted.feedback, ["fb_old"]);
    assert.deepEqual(db.deleted.nonces, ["n_expired"]);
    assert.deepEqual(db.deleted.rateLimits, ["rl_old"]);
    assert.deepEqual(result, { feedbackDeleted: 1, noncesDeleted: 1, rateLimitsDeleted: 1 });
  });
});
