// email.js – E-Mail-Functions (Reset, Bestätigung, Verifizierung)
const { onCall, HttpsError } = require("firebase-functions/v2/https");
const { Resend } = require("resend");
const { admin, checkSingleRateLimit, checkEmailRateLimit, runFailClosedRateLimit, maskEmailForLog, withTimeout, BRAND_BLUE, resolveLanguage } = require("./shared");
const { SENDER, LINK_LABELS, EMAIL_CONTENT, EMAIL_CONTENT_CONFIRM, EMAIL_CONTENT_VERIFY } = require("./i18n");

function renderEmailFooter(t, l, privacyUrl, imprintUrl) {
  const operatorName = process.env.OPERATOR_NAME || "FamWake Support";
  const operatorAddress = process.env.OPERATOR_ADDRESS || "";
  const addressLines = [operatorName, operatorAddress].filter(Boolean).join("<br>\n        ");
  return `<p style="font-size: 11px; color: #999; text-align: center;">
        <strong>${t.appName}</strong><br>
        ${addressLines ? `${addressLines}<br><br>` : "<br>"}
        <a href="https://www.familienwecker.de" style="color: #999; text-decoration: none;">${l.home}</a> &nbsp;|&nbsp;
        <a href="${privacyUrl}" style="color: #999; text-decoration: none;">${l.privacy}</a> &nbsp;|&nbsp;
        <a href="${imprintUrl}" style="color: #999; text-decoration: none;">${l.imprint}</a><br><br>
        ${t.footerNote}
      </p>`;
}

function buildEmailHtml(link, lang) {
  const t = EMAIL_CONTENT[lang] || EMAIL_CONTENT.en;
  const privacyUrl = `https://www.familienwecker.de/privacy-policy${lang === "de" ? "" : "-" + lang}.html`;
  const imprintUrl = `https://www.familienwecker.de/imprint${lang === "de" ? "" : "-" + lang}.html`;
  const l = LINK_LABELS[lang] || LINK_LABELS.en;

  return `
    <div style="font-family: sans-serif; max-width: 600px; margin: auto; padding: 20px; border: 1px solid #eee; border-radius: 10px;">
      <h2 style="color: ${BRAND_BLUE};">${t.greeting}</h2>
      <p>${t.intro}</p>
      <p>${t.instruction}</p>
      <div style="text-align: center; margin: 30px 0;">
        <a href="${link}" style="background-color: ${BRAND_BLUE}; color: white; padding: 14px 28px; text-decoration: none; border-radius: 6px; font-weight: bold; font-size: 15px;">${t.button}</a>
      </div>
      <p style="font-size: 12px; color: #666;">${t.fallback}</p>
      <p style="font-size: 12px; color: #888; word-break: break-all;">${link}</p>
      <hr style="border: none; border-top: 1px solid #eee; margin: 20px 0;">
      <p style="font-size: 12px; color: #888; background-color: #f9f9f9; padding: 12px; border-radius: 6px;">${t.security}</p>
      <hr style="border: none; border-top: 1px solid #eee; margin: 20px 0;">
      ${renderEmailFooter(t, l, privacyUrl, imprintUrl)}
    </div>
  `;
}

function resolveCallerIpBucket(rawIp) {
  return (rawIp || "").replace(/[^a-zA-Z0-9_.-]/g, "_") || "unknown";
}

// shortcut: enforceAppCheck: true deferred until Firebase App Check is enabled on iOS/Android clients
exports.sendBrandedResetEmail = onCall(
  {
    region: "europe-west3",
    secrets: ["RESEND_API_KEY"],
    invoker: "public",
  },
  async (request) => {
    const email = request.data?.email;
    if (typeof email !== "string" || email.trim().length === 0) {
      throw new HttpsError("invalid-argument", "INVALID_EMAIL");
    }
    const cleanEmail = email.trim();
    if (request.auth && request.auth.token.email &&
      cleanEmail.toLowerCase() !== request.auth.token.email.toLowerCase()) {
      throw new HttpsError("permission-denied", "EMAIL_MISMATCH");
    }
    const lang = resolveLanguage(request.data?.language);
    console.log(`Email request for ${maskEmailForLog(cleanEmail)} with language: ${request.data?.language} -> mapped to: ${lang}`);

    const resendKey = process.env.RESEND_API_KEY;
    if (!resendKey) {
      console.error("RESEND_API_KEY secret is not set.");
      throw new HttpsError("failed-precondition", "Email service is not configured.");
    }

    try {
      const callerIp = resolveCallerIpBucket(request.rawRequest?.ip);
      await runFailClosedRateLimit(async () => {
        const ipLimited = await checkSingleRateLimit(`reset_ip_${callerIp}`, 60 * 60 * 1000, 15);
        if (ipLimited) throw new HttpsError("resource-exhausted", "TOO_MANY_REQUESTS");
        await checkEmailRateLimit(cleanEmail, "reset");
      });
      const linkOriginal = await admin.auth().generatePasswordResetLink(cleanEmail);
      let link = linkOriginal.replace("deine-domain.de", "www.familienwecker.de");

      if (lang !== "de") {
        link = link.replace("reset-password.html", `reset-password-${lang}.html`);
      }

      const t = EMAIL_CONTENT[lang] || EMAIL_CONTENT.en;
      const resend = new Resend(resendKey);
      const { error } = await withTimeout(
        resend.emails.send({
          from: SENDER[lang] || SENDER.en,
          to: [cleanEmail],
          subject: t.subject,
          html: buildEmailHtml(link, lang),
        }),
        10000,
        "RESEND"
      );

      if (error) {
        console.error("Resend Error:", error);
        throw new HttpsError("internal", "EMAIL_SEND_FAILED");
      }

      return { success: true };

    } catch (err) {
      if (err instanceof HttpsError) throw err;
      console.error("Error in sendBrandedResetEmail:", err);
      const code = String(err.code || (err.errorInfo && err.errorInfo.code) || "");
      console.log("Extracted error code:", code);

      if (code.includes("invalid-email") || code.includes("argument")) {
        throw new HttpsError("invalid-argument", "INVALID_EMAIL");
      } else if (code.includes("user-not-found") || code.includes("not-found")) {
        // OWASP User-Enumeration-Schutz: Nach außen Erfolg melden, auch wenn die E-Mail nicht registriert ist
        console.log("User not found for password reset – returning generic success to prevent enumeration.");
        return { success: true };
      } else if (code.includes("too-many-requests") || code.includes("resource-exhausted")) {
        throw new HttpsError("resource-exhausted", "TOO_MANY_REQUESTS");
      }
      throw new HttpsError("internal", "INTERNAL_ERROR");
    }
  }
);

function buildConfirmEmailHtml(lang) {
  const t = EMAIL_CONTENT_CONFIRM[lang] || EMAIL_CONTENT_CONFIRM.en;
  const privacyUrl = `https://www.familienwecker.de/privacy-policy${lang === "de" ? "" : "-" + lang}.html`;
  const imprintUrl = `https://www.familienwecker.de/imprint${lang === "de" ? "" : "-" + lang}.html`;
  const l = LINK_LABELS[lang] || LINK_LABELS.en;

  return `
    <div style="font-family: sans-serif; max-width: 600px; margin: auto; padding: 20px; border: 1px solid #eee; border-radius: 10px;">
      <h2 style="color: ${BRAND_BLUE};">${t.greeting}</h2>
      <p>${t.intro}</p>
      <p>${t.instruction}</p>
      <hr style="border: none; border-top: 1px solid #eee; margin: 20px 0;">
      <p style="font-size: 12px; color: #888; background-color: #f9f9f9; padding: 12px; border-radius: 6px;">${t.security}</p>
      <hr style="border: none; border-top: 1px solid #eee; margin: 20px 0;">
      ${renderEmailFooter(t, l, privacyUrl, imprintUrl)}
    </div>
  `;
}

exports.sendBrandedConfirmationEmail = onCall(
  {
    region: "europe-west3",
    secrets: ["RESEND_API_KEY"],
    invoker: "public",
  },
  async (request) => {
    if (!request.auth || !request.auth.token.email) {
      throw new HttpsError("unauthenticated", "LOGIN_REQUIRED");
    }
    const email = request.data?.email;
    const lang = resolveLanguage(request.data?.language);

    if (!email || typeof email !== "string") {
      throw new HttpsError("invalid-argument", "INVALID_EMAIL");
    }
    if (email.trim().toLowerCase() !== request.auth.token.email.toLowerCase()) {
      throw new HttpsError("permission-denied", "EMAIL_MISMATCH");
    }

    const resendKey = process.env.RESEND_API_KEY;
    if (!resendKey) {
      console.error("RESEND_API_KEY secret is not set.");
      throw new HttpsError("failed-precondition", "Email service is not configured.");
    }

    try {
      await runFailClosedRateLimit(async () => {
        await checkEmailRateLimit(email.trim(), "confirm");
      });
      const t = EMAIL_CONTENT_CONFIRM[lang] || EMAIL_CONTENT_CONFIRM.en;
      const resend = new Resend(resendKey);
      const { error } = await withTimeout(
        resend.emails.send({
          from: SENDER[lang] || SENDER.en,
          to: [email.trim()],
          subject: t.subject,
          html: buildConfirmEmailHtml(lang),
        }),
        10000,
        "RESEND"
      );

      if (error) {
        console.error("Resend Error:", error);
        throw new HttpsError("internal", "EMAIL_SEND_FAILED");
      }

      return { success: true };

    } catch (err) {
      if (err instanceof HttpsError) throw err;
      console.error("Error in sendBrandedConfirmationEmail:", err);
      throw new HttpsError("internal", "INTERNAL_ERROR");
    }
  }
);

function buildVerifyEmailHtml(link, lang) {
  const t = EMAIL_CONTENT_VERIFY[lang] || EMAIL_CONTENT_VERIFY.en;
  const privacyUrl = `https://www.familienwecker.de/privacy-policy${lang === "de" ? "" : "-" + lang}.html`;
  const imprintUrl = `https://www.familienwecker.de/imprint${lang === "de" ? "" : "-" + lang}.html`;
  const l = LINK_LABELS[lang] || LINK_LABELS.en;

  return `
    <div style="font-family: sans-serif; max-width: 600px; margin: auto; padding: 20px; border: 1px solid #eee; border-radius: 10px;">
      <h2 style="color: ${BRAND_BLUE};">${t.greeting}</h2>
      <p>${t.intro}</p>
      <p>${t.instruction}</p>
      <div style="text-align: center; margin: 30px 0;">
        <a href="${link}" style="background-color: ${BRAND_BLUE}; color: white; padding: 14px 28px; text-decoration: none; border-radius: 6px; font-weight: bold; font-size: 15px;">${t.button}</a>
      </div>
      <p style="font-size: 12px; color: #666;">${t.fallback}</p>
      <p style="font-size: 12px; color: #888; word-break: break-all;">${link}</p>
      <hr style="border: none; border-top: 1px solid #eee; margin: 20px 0;">
      <p style="font-size: 12px; color: #888; background-color: #f9f9f9; padding: 12px; border-radius: 6px;">${t.privacy}</p>
      <p style="font-size: 12px; color: #888;">${t.security}</p>
      <hr style="border: none; border-top: 1px solid #eee; margin: 20px 0;">
      ${renderEmailFooter(t, l, privacyUrl, imprintUrl)}
    </div>
  `;
}

exports.sendVerificationEmail = onCall(
  {
    region: "europe-west3",
    secrets: ["RESEND_API_KEY"],
    invoker: "public",
  },
  async (request) => {
    // Security: Nur eingeloggte User dürfen für ihre eigene E-Mail-Adresse eine Verifikations-Mail anfordern.
    if (!request.auth || !request.auth.token.email) {
      throw new HttpsError("unauthenticated", "LOGIN_REQUIRED");
    }
    const email = request.data?.email;
    if (!email || typeof email !== "string") {
      throw new HttpsError("invalid-argument", "INVALID_EMAIL");
    }
    if (email.trim().toLowerCase() !== request.auth.token.email.toLowerCase()) {
      throw new HttpsError("permission-denied", "EMAIL_MISMATCH");
    }
    const lang = resolveLanguage(request.data?.language);

    if (!email) {
      throw new HttpsError("invalid-argument", "INVALID_EMAIL");
    }

    const resendKey = process.env.RESEND_API_KEY;
    if (!resendKey) {
      console.error("RESEND_API_KEY secret is not set.");
      throw new HttpsError("failed-precondition", "Email service is not configured.");
    }

    try {
      await runFailClosedRateLimit(async () => {
        await checkEmailRateLimit(email.trim(), "verify");
      });
      const linkOriginal = await admin.auth().generateEmailVerificationLink(email.trim());
      // Firebase uses a single global Action URL configured in the console (currently reset-password.html)
      // So we must string-replace it back to verify-email.html for verification links.
      let link = linkOriginal.replace("deine-domain.de", "www.familienwecker.de");
      link = link.replace("reset-password.html", "verify-email.html");

      // Dynamically switch to localized HTML page
      if (lang !== "de") {
        link = link.replace("verify-email.html", `verify-email-${lang}.html`);
      }

      const t = EMAIL_CONTENT_VERIFY[lang] || EMAIL_CONTENT_VERIFY.en;
      const resend = new Resend(resendKey);
      const { error } = await withTimeout(
        resend.emails.send({
          from: SENDER[lang] || SENDER.en,
          to: [email.trim()],
          subject: t.subject,
          html: buildVerifyEmailHtml(link, lang),
        }),
        10000,
        "RESEND"
      );

      if (error) {
        console.error("Resend Error:", error);
        throw new HttpsError("internal", "EMAIL_SEND_FAILED");
      }

      return { success: true };

    } catch (err) {
      if (err instanceof HttpsError) throw err;
      console.error("Error in sendVerificationEmail:", err);
      throw new HttpsError("internal", "INTERNAL_ERROR");
    }
  }
);

exports.renderEmailFooter = renderEmailFooter;
exports.buildEmailHtml = buildEmailHtml;
exports.buildConfirmEmailHtml = buildConfirmEmailHtml;
exports.buildVerifyEmailHtml = buildVerifyEmailHtml;
exports.resolveCallerIpBucket = resolveCallerIpBucket;

