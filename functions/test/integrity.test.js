const { test, describe } = require("node:test");
const assert = require("node:assert/strict");
const { HttpsError } = require("firebase-functions/v2/https");
const {
  validateIntegrityNonce,
  evaluateIntegrityPayload,
  consumeIntegrityNonce,
} = require("../lib/admin-reports");

describe("Play Integrity Nonce & Verification (#83)", () => {
  describe("validateIntegrityNonce", () => {
    test("rejects missing, empty, non-string or too-short nonce", () => {
      for (const bad of [undefined, null, "", "short", 12345, "a".repeat(15)]) {
        assert.throws(
          () => validateIntegrityNonce(bad),
          (err) => err instanceof HttpsError && err.code === "invalid-argument"
        );
      }
    });

    test("accepts valid nonce (16..128 chars)", () => {
      assert.doesNotThrow(() => validateIntegrityNonce("AbCdEfGh12345678"));
      assert.doesNotThrow(() => validateIntegrityNonce("x".repeat(24)));
    });
  });

  describe("evaluateIntegrityPayload", () => {
    const validPayload = {
      requestDetails: {
        requestPackageName: "de.familienwecker.famwake",
        timestampMillis: String(Date.now()),
        nonce: "validNonce1234567890",
      },
      appIntegrity: { appRecognitionVerdict: "PLAY_RECOGNIZED" },
      deviceIntegrity: { deviceRecognitionVerdict: ["MEETS_DEVICE_INTEGRITY"] },
    };

    test("returns trusted=true when package, freshness, strict nonce, app and device match", () => {
      const res = evaluateIntegrityPayload(validPayload, "validNonce1234567890", "de.familienwecker.famwake");
      assert.equal(res.trusted, true);
      assert.equal(res.nonceMatch, true);
    });

    test("returns trusted=false on nonce mismatch", () => {
      const res = evaluateIntegrityPayload(validPayload, "differentNonce123456", "de.familienwecker.famwake");
      assert.equal(res.trusted, false);
      assert.equal(res.nonceMatch, false);
    });
  });

  describe("consumeIntegrityNonce", () => {
    test("allows first-time nonce and rejects replay of same nonce", async () => {
      const store = new Map();
      const fakeDb = {
        collection: () => ({
          doc: (id) => ({ id }),
        }),
        runTransaction: async (fn) => {
          const tx = {
            get: async (ref) => ({
              exists: store.has(ref.id),
              data: () => store.get(ref.id),
            }),
            set: (ref, data) => {
              store.set(ref.id, data);
            },
          };
          return fn(tx);
        },
      };

      await consumeIntegrityNonce(fakeDb, "uid-1", "nonce-1234567890123456");
      assert.equal(store.size, 1);

      await assert.rejects(
        () => consumeIntegrityNonce(fakeDb, "uid-1", "nonce-1234567890123456"),
        (err) => err instanceof HttpsError && err.code === "already-exists"
      );
    });
  });
});
