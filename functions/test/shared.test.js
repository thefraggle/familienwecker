const { test, describe } = require("node:test");
const assert = require("node:assert/strict");
const { HttpsError } = require("firebase-functions/v2/https");
const { escapeHtml, resolveLanguage, runFailClosedRateLimit } = require("../lib/shared");

describe("Functions Shared Helpers", () => {
  describe("escapeHtml", () => {
    test("escapes HTML special characters correctly", () => {
      const input = '<script>alert("XSS & attack\'s")</script>';
      const expected = '&lt;script&gt;alert(&quot;XSS &amp; attack&#039;s&quot;)&lt;/script&gt;';
      assert.equal(escapeHtml(input), expected);
    });

    test("handles empty and non-string values gracefully", () => {
      assert.equal(escapeHtml(""), "");
      assert.equal(escapeHtml(null), "");
      assert.equal(escapeHtml(undefined), "");
      assert.equal(escapeHtml(123), "");
    });
  });

  describe("resolveLanguage", () => {
    test("resolves supported standard languages", () => {
      assert.equal(resolveLanguage("de"), "de");
      assert.equal(resolveLanguage("en"), "en");
      assert.equal(resolveLanguage("es"), "es");
      assert.equal(resolveLanguage("fr"), "fr");
    });

    test("maps German dialects to standard German 'de' and Norwegian/Indonesian variants", () => {
      assert.equal(resolveLanguage("gsw"), "de");
      assert.equal(resolveLanguage("gsw-CH"), "de");
      assert.equal(resolveLanguage("swg"), "de");
      assert.equal(resolveLanguage("ksh-DE"), "de");
      assert.equal(resolveLanguage("nb"), "no");
      assert.equal(resolveLanguage("nb-NO"), "no");
      assert.equal(resolveLanguage("nn-NO"), "no");
      assert.equal(resolveLanguage("in"), "id");
      assert.equal(resolveLanguage("in-ID"), "id");
    });

    test("handles Chinese locale mapping to zh-CN including zh-Hans", () => {
      assert.equal(resolveLanguage("zh"), "zh-CN");
      assert.equal(resolveLanguage("zh-cn"), "zh-CN");
      assert.equal(resolveLanguage("zh-CN"), "zh-CN");
      assert.equal(resolveLanguage("zh-Hans"), "zh-CN");
      assert.equal(resolveLanguage("zh-Hans-CN"), "zh-CN");
    });

    test("falls back to 'en' for unknown or unsupported languages", () => {
      assert.equal(resolveLanguage("xx"), "en");
      assert.equal(resolveLanguage("klingon"), "en");
    });

    test("falls back to 'de' if input is null or undefined", () => {
      assert.equal(resolveLanguage(null), "de");
      assert.equal(resolveLanguage(undefined), "de");
      assert.equal(resolveLanguage(""), "de");
    });
  });

  describe("runFailClosedRateLimit", () => {
    test("rethrows HttpsError unchanged", async () => {
      await assert.rejects(
        () => runFailClosedRateLimit(async () => { throw new HttpsError("resource-exhausted", "TOO_MANY_REQUESTS"); }),
        (err) => err instanceof HttpsError && err.code === "resource-exhausted"
      );
    });

    test("converts non-HttpsError transaction contention errors into unavailable HttpsError", async () => {
      await assert.rejects(
        () => runFailClosedRateLimit(async () => { throw new Error("10 ABORTED: cross-transaction contention"); }),
        (err) => err instanceof HttpsError && err.code === "unavailable"
      );
    });
  });
});
