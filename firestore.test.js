const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_123";
const BOB_UID = "bob_456";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validControlPayload(overrides = {}) {
  return {
    appEnabled: true,
    appOffTitle: "APP TEMPORARILY OFF",
    appOffMessage: "App paused by admin",
    allWorksEnabled: true,
    workFacebookEnabled: true,
    workFbOldEnabled: true,
    workFbNewEnabled: true,
    workAiChatEnabled: true,
    workMetaEnabled: true,
    workInstagramEnabled: true,
    workMetaAiEnabled: true,
    workMetaCreatorEnabled: true,
    workMetaAiPaidEnabled: true,
    workNumberMetaV165Enabled: true,
    workMetaCreate7Enabled: true,
    workIgCreate8Enabled: true,
    workMetaCreateX68Enabled: true,
    workHorizonMeta10Enabled: true,
    horizonProxyEnabled: true,
    horizonProxyHost: "198.51.100.10",
    horizonProxyPort: 8080,
    horizonProxyUser: "proxyuser",
    horizonProxyPass: "proxypass",
    workOffMessage: "Work paused",
    minAppVersion: "1.0",
    updateMessage: "Update available",
    updateUrl: "https://example.com/app.apk",
    updatedAt: new Date(Date.now() - 1000),
    ...overrides,
  };
}

function validNoticePayload(overrides = {}) {
  return {
    noticeId: "notice_001",
    title: "System Update",
    body: "All servers normal.",
    link: "https://example.com/update",
    active: true,
    sentAt: new Date(Date.now() - 1000),
    ...overrides,
  };
}

function validApprovalPayload(email, overrides = {}) {
  const now = Date.now();
  return {
    email,
    userName: "Alice Vai",
    durationValue: 0,
    durationUnit: "LIFETIME",
    isLifetime: true,
    accountLimit: 0,
    accountsUsed: 0,
    approvedAt: new Date(now - 2000),
    expiresAt: new Date("2100-01-01T00:00:00Z"),
    active: true,
    ...overrides,
  };
}

function validUserSessionPayload(uid, overrides = {}) {
  const now = new Date(Date.now() - 3000);
  return {
    uid,
    displayName: "Alice",
    email: "alice@gmail.com",
    appVersion: "1.5",
    deviceId: "SEZ-1111-AAAA-BBBB",
    boundDeviceId: "SEZ-1111-AAAA-BBBB",
    deviceModel: "Samsung SM-A546E",
    banned: false,
    createdAt: now,
    lastSeenAt: now,
    ...overrides,
  };
}

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

test("Signed-in user: can get control & notice, denied admin writes/lists or unmatched paths", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("app_config").doc("control").set(validControlPayload());
    await db.collection("app_config").doc("notice").set(validNoticePayload());
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID, {
    email: "alice@gmail.com",
    email_verified: true,
  }).firestore();

  await assertSucceeds(aliceDb.collection("app_config").doc("control").get());
  await assertSucceeds(aliceDb.collection("app_config").doc("notice").get());

  await assertFails(aliceDb.collection("app_config").get());
  await assertFails(aliceDb.collection("users").get());
  await assertFails(aliceDb.collection("meta_paid_approvals").get());
  await assertFails(aliceDb.collection("horizon_suite_approvals").get());

  await assertFails(
    aliceDb.collection("app_config").doc("control").set(validControlPayload({ appEnabled: false }))
  );
  await assertFails(
    aliceDb.collection("app_config").doc("notice").set(validNoticePayload())
  );
  await assertFails(
    aliceDb.collection("unknown_col").doc("x").get()
  );
});

test("Direct-Open Admin Panel (request.auth == null): manages controls (incl. workHorizonMeta10Enabled) and notice; invalid schemas fail", async () => {
  const adminDb = testEnv.unauthenticatedContext().firestore();

  await assertSucceeds(
    adminDb.collection("app_config").doc("control").set(validControlPayload())
  );
  await assertSucceeds(
    adminDb.collection("app_config").doc("control").update({
      workHorizonMeta10Enabled: false,
      workMetaAiEnabled: false,
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertSucceeds(
    adminDb.collection("app_config").doc("notice").set(validNoticePayload())
  );
  await assertSucceeds(adminDb.collection("app_config").get());
  await assertSucceeds(adminDb.collection("users").get());

  // Schema validation rejects unknown keys, future updatedAt, non-bool Horizon toggle, or javascript: links
  await assertFails(
    adminDb.collection("app_config").doc("control").set(validControlPayload({ ghost: true }))
  );
  await assertFails(
    adminDb.collection("app_config").doc("control").set(
      validControlPayload({ workHorizonMeta10Enabled: "off" })
    )
  );
  await assertFails(
    adminDb.collection("app_config").doc("control").set(
      validControlPayload({ updatedAt: new Date(Date.now() + 60000) })
    )
  );
  await assertFails(
    adminDb.collection("app_config").doc("control").set(
      validControlPayload({ horizonProxyPort: 99999 })
    )
  );
  await assertFails(
    adminDb.collection("app_config").doc("control").set(
      validControlPayload({ horizonProxyPort: "8080" })
    )
  );
  await assertFails(
    adminDb.collection("app_config").doc("notice").set(
      validNoticePayload({ link: "javascript:alert(1)" })
    )
  );

  // Horizon Remote Config (/app_config/horizon_config): admin writes valid JSON, users read-only
  const validConfigJson = JSON.stringify({
    muse: { origin: "https://muse.ai" },
    meta: { home: "https://auth.meta.com" },
    mail: { api: "https://tempfastmail.com/api" },
    workers: { min: 1, max: 3 },
    names: { first: ["Rahim"], last: ["Khan"] }
  });
  await assertSucceeds(
    adminDb.collection("app_config").doc("horizon_config").set({
      configJson: validConfigJson,
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    adminDb.collection("app_config").doc("horizon_config").set({
      configJson: "tiny",
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    adminDb.collection("app_config").doc("horizon_config").set({
      configJson: validConfigJson,
      extraField: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );
  const signedInDb = testEnv.authenticatedContext(ALICE_UID, {
    email: "alice@gmail.com",
    email_verified: true,
  }).firestore();
  await assertSucceeds(signedInDb.collection("app_config").doc("horizon_config").get());
  await assertFails(
    signedInDb.collection("app_config").doc("horizon_config").set({
      configJson: validConfigJson,
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

test("Single-device-per-Gmail lock: binds first device, blocks device tampering, globally auto-bans on 2nd device, only admin can unban/reset", async () => {
  const adminDb = testEnv.unauthenticatedContext().firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, {
    email: "alice@gmail.com",
    email_verified: true,
  }).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID, {
    email: "bob@gmail.com",
    email_verified: true,
  }).firestore();

  // Creating user session WITHOUT boundDeviceId or with banned=true MUST fail
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).set(
      validUserSessionPayload(ALICE_UID, { boundDeviceId: "" })
    )
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).set(
      validUserSessionPayload(ALICE_UID, { banned: true })
    )
  );

  // Device #1 binds permanently on first login
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set(validUserSessionPayload(ALICE_UID))
  );

  // Same Device #1 heartbeat succeeds
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      displayName: "Alice Device 1",
      lastSeenAt: new Date(Date.now() - 1000),
    })
  );

  // User CANNOT change boundDeviceId or tamper createdAt
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      boundDeviceId: "SEZ-2222-XXXX-YYYY",
      lastSeenAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      createdAt: new Date(Date.now() - 500),
      lastSeenAt: new Date(Date.now() - 500),
    })
  );

  // Bob cannot read or hijack Alice's user record
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).update({
      displayName: "Hijacked",
      lastSeenAt: new Date(Date.now() - 500),
    })
  );

  // Self-ban with SAME deviceId is rejected (must be different deviceId)
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      banned: true,
      banReason: "Spoof",
      bannedDeviceId: "SEZ-1111-AAAA-BBBB",
      bannedAt: new Date(Date.now() - 400),
      lastSeenAt: new Date(Date.now() - 400),
    })
  );

  // 2nd device mismatch -> triggers global monotonic ban while keeping boundDeviceId intact
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      banned: true,
      banReason: "2nd device detected: SEZ-9999-DIFF-DEV",
      bannedDeviceId: "SEZ-9999-DIFF-DEV",
      bannedAt: new Date(Date.now() - 300),
      lastSeenAt: new Date(Date.now() - 300),
    })
  );

  // Once banned, user CANNOT unban themselves, CANNOT update heartbeat, CANNOT delete or overwrite
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      banned: false,
      lastSeenAt: new Date(Date.now() - 100),
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      displayName: "Bypass Attempt",
      lastSeenAt: new Date(Date.now() - 100),
    })
  );
  await assertFails(aliceDb.collection("users").doc(ALICE_UID).delete());

  // Admin CAN unban and reset boundDeviceId so user can bind a new device cleanly
  await assertSucceeds(
    adminDb.collection("users").doc(ALICE_UID).update({
      banned: false,
      banReason: "",
      bannedDeviceId: "",
      boundDeviceId: "",
      lastSeenAt: new Date(Date.now() - 50),
    })
  );

  // After Admin reset (boundDeviceId == "" and banned == false), user can bind once again
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      boundDeviceId: "SEZ-NEW1-DEVICE-2026",
      deviceId: "SEZ-NEW1-DEVICE-2026",
      banned: false,
      lastSeenAt: new Date(Date.now() - 10),
    })
  );

  // Admin can delete user doc
  await assertSucceeds(adminDb.collection("users").doc(ALICE_UID).delete());
});

test("Legacy user doc without boundDeviceId: migrates once on first device, then locks permanently", async () => {
  const LEGACY_UID = "legacy_user_01";
  const created = new Date(Date.now() - 10000);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("users").doc(LEGACY_UID).set({
      uid: LEGACY_UID,
      displayName: "Legacy User",
      email: "legacy@gmail.com",
      appVersion: "1.4",
      deviceId: "OLD-DEV-0001",
      createdAt: created,
      lastSeenAt: created,
    });
  });

  const legacyDb = testEnv.authenticatedContext(LEGACY_UID, {
    email: "legacy@gmail.com",
    email_verified: true,
  }).firestore();

  // First bind succeeds
  await assertSucceeds(
    legacyDb.collection("users").doc(LEGACY_UID).update({
      boundDeviceId: "SEZ-LEG1-BIND-0001",
      deviceId: "SEZ-LEG1-BIND-0001",
      deviceModel: "Xiaomi Redmi Note 12",
      banned: false,
      lastSeenAt: new Date(Date.now() - 1000),
    })
  );

  // Second attempt to change boundDeviceId MUST fail
  await assertFails(
    legacyDb.collection("users").doc(LEGACY_UID).update({
      boundDeviceId: "SEZ-LEG2-HIJK-9999",
      lastSeenAt: new Date(Date.now() - 500),
    })
  );
});

test("Independent Email Approvals: meta_paid_approvals vs horizon_suite_approvals isolation & verification enforcement", async () => {
  const adminDb = testEnv.unauthenticatedContext().firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, {
    email: "Alice@Gmail.com",
    email_verified: true,
  }).firestore();
  const unverifiedAliceDb = testEnv.authenticatedContext("unverified_alice", {
    email: "alice@gmail.com",
    email_verified: false,
  }).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID, {
    email: "bob@gmail.com",
    email_verified: true,
  }).firestore();

  const aliceEmail = "alice@gmail.com";

  // Non-admin cannot create or list either approval collection
  await assertFails(
    aliceDb.collection("meta_paid_approvals").doc(aliceEmail).set(validApprovalPayload(aliceEmail))
  );
  await assertFails(
    aliceDb.collection("horizon_suite_approvals").doc(aliceEmail).set(validApprovalPayload(aliceEmail))
  );
  await assertFails(aliceDb.collection("meta_paid_approvals").get());
  await assertFails(aliceDb.collection("horizon_suite_approvals").get());

  // Admin approves Alice ONLY in horizon_suite_approvals
  await assertSucceeds(
    adminDb.collection("horizon_suite_approvals").doc(aliceEmail).set(validApprovalPayload(aliceEmail))
  );

  // Verified Alice reads her Horizon approval (case-insensitive email claim), unverified & Bob denied
  await assertSucceeds(aliceDb.collection("horizon_suite_approvals").doc(aliceEmail).get());
  await assertFails(unverifiedAliceDb.collection("horizon_suite_approvals").doc(aliceEmail).get());
  await assertFails(bobDb.collection("horizon_suite_approvals").doc(aliceEmail).get());

  // Alice still cannot update or delete either approval collection
  await assertFails(
    aliceDb.collection("horizon_suite_approvals").doc(aliceEmail).update({ active: false })
  );
  await assertFails(
    aliceDb.collection("horizon_suite_approvals").doc(aliceEmail).delete()
  );

  // Admin can toggle active or delete
  await assertSucceeds(
    adminDb.collection("horizon_suite_approvals").doc(aliceEmail).update({ active: false })
  );
  await assertSucceeds(
    adminDb.collection("horizon_suite_approvals").doc(aliceEmail).delete()
  );

  // Admin can manage meta_paid_approvals independently
  await assertSucceeds(
    adminDb.collection("meta_paid_approvals").doc(aliceEmail).set(validApprovalPayload(aliceEmail))
  );
  await assertSucceeds(aliceDb.collection("meta_paid_approvals").doc(aliceEmail).get());
  await assertSucceeds(adminDb.collection("meta_paid_approvals").doc(aliceEmail).delete());

  // Legacy/uppercase doc IDs can also be deleted by admin
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("meta_paid_approvals").doc("LegacyUpper@Gmail.com").set(validApprovalPayload("legacyupper@gmail.com"));
    await ctx.firestore().collection("horizon_suite_approvals").doc("LegacyUpper@Gmail.com").set(validApprovalPayload("legacyupper@gmail.com"));
  });
  await assertSucceeds(adminDb.collection("meta_paid_approvals").doc("LegacyUpper@Gmail.com").delete());
  await assertSucceeds(adminDb.collection("horizon_suite_approvals").doc("LegacyUpper@Gmail.com").delete());
});

test("AI daily quota: owner can increment up to 30/day, cannot reset or exceed 30, Bob isolated", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, {
    email: "alice@gmail.com",
    email_verified: true,
  }).firestore();
  const dateKey = "2026-12-04";
  const quotaRef = aliceDb.collection("users").doc(ALICE_UID).collection("ai_quota").doc(dateKey);

  await assertSucceeds(
    quotaRef.set({
      dateKey,
      count: 1,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertSucceeds(
    quotaRef.update({
      count: 2,
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    quotaRef.update({
      count: 0,
      updatedAt: new Date(Date.now() - 200),
    })
  );
  await assertFails(
    quotaRef.update({
      count: 4,
      updatedAt: new Date(Date.now() - 200),
    })
  );

  const bobDb = testEnv.authenticatedContext(BOB_UID, {
    email: "bob@gmail.com",
    email_verified: true,
  }).firestore();
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("ai_quota").doc(dateKey).get()
  );
});

function getBdDateKey(offsetDays = 0) {
  const nowMs = Date.now() + 6 * 3600 * 1000 + offsetDays * 86400 * 1000;
  const d = new Date(nowMs);
  const y = d.getUTCFullYear();
  const m = String(d.getUTCMonth() + 1).padStart(2, "0");
  const day = String(d.getUTCDate()).padStart(2, "0");
  return `${y}-${m}-${day}`;
}

test("Horizon Pro Max quota: total limit, expiry, daily cap with Asia/Dhaka midnight reset, and anti-tampering", async () => {
  const adminDb = testEnv.unauthenticatedContext().firestore();
  const aliceEmail = "alice@gmail.com";
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, {
    email: aliceEmail,
    email_verified: true,
  }).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID, {
    email: "bob@gmail.com",
    email_verified: true,
  }).firestore();
  const appCompat = require("/usr/local/lib/node_modules/@firebase/rules-unit-testing/node_modules/@firebase/app-compat").default;
  const serverTimestamp = () => appCompat.firestore.FieldValue.serverTimestamp();

  const todayBd = getBdDateKey(0);
  const yesterdayBd = getBdDateKey(-1);
  const tomorrowBd = getBdDateKey(1);

  // 1. Daily limit = 2, Total limit = 50, Duration = 2 Days
  await assertSucceeds(
    adminDb.collection("horizon_suite_approvals").doc(aliceEmail).set(
      validApprovalPayload(aliceEmail, {
        durationValue: 2,
        durationUnit: "DAY",
        isLifetime: false,
        accountLimit: 50,
        accountsUsed: 0,
        dailyLimit: 2,
        dailyUsed: 0,
        dailyDateKey: yesterdayBd, // Simulating yesterday's count -> today should reset to 1
        expiresAt: new Date(Date.now() + 2 * 86400 * 1000),
      })
    )
  );

  // First success today (resets dailyUsed to 1)
  await assertSucceeds(
    aliceDb.collection("horizon_suite_approvals").doc(aliceEmail).update({
      accountsUsed: 1,
      dailyUsed: 1,
      dailyDateKey: todayBd,
      lastUsedAt: serverTimestamp(),
    })
  );

  // Second success today (dailyUsed -> 2, hits dailyLimit=2)
  await assertSucceeds(
    aliceDb.collection("horizon_suite_approvals").doc(aliceEmail).update({
      accountsUsed: 2,
      dailyUsed: 2,
      dailyDateKey: todayBd,
      lastUsedAt: serverTimestamp(),
    })
  );

  // Third attempt today MUST fail (exceeds dailyLimit=2)
  await assertFails(
    aliceDb.collection("horizon_suite_approvals").doc(aliceEmail).update({
      accountsUsed: 3,
      dailyUsed: 3,
      dailyDateKey: todayBd,
      lastUsedAt: serverTimestamp(),
    })
  );

  // Spoofing tomorrow's dateKey to reset dailyUsed MUST fail!
  await assertFails(
    aliceDb.collection("horizon_suite_approvals").doc(aliceEmail).update({
      accountsUsed: 3,
      dailyUsed: 1,
      dailyDateKey: tomorrowBd,
      lastUsedAt: serverTimestamp(),
    })
  );

  // Trying to tamper accountLimit / active / dailyLimit MUST fail!
  await assertFails(
    aliceDb.collection("horizon_suite_approvals").doc(aliceEmail).update({
      accountsUsed: 3,
      dailyLimit: 99,
      dailyUsed: 3,
      dailyDateKey: todayBd,
      lastUsedAt: serverTimestamp(),
    })
  );

  // Bob cannot consume Alice's quota
  await assertFails(
    bobDb.collection("horizon_suite_approvals").doc(aliceEmail).update({
      accountsUsed: 3,
      dailyUsed: 3,
      dailyDateKey: todayBd,
      lastUsedAt: serverTimestamp(),
    })
  );

  // 2. Total limit reached (accountLimit = 2, accountsUsed = 2, dailyLimit = 0) -> MUST fail
  await assertSucceeds(
    adminDb.collection("horizon_suite_approvals").doc(aliceEmail).set(
      validApprovalPayload(aliceEmail, {
        durationValue: 0,
        durationUnit: "LIFETIME",
        isLifetime: true,
        accountLimit: 2,
        accountsUsed: 2,
        dailyLimit: 0,
        dailyUsed: 2,
        dailyDateKey: todayBd,
      })
    )
  );
  await assertFails(
    aliceDb.collection("horizon_suite_approvals").doc(aliceEmail).update({
      accountsUsed: 3,
      dailyUsed: 3,
      dailyDateKey: todayBd,
      lastUsedAt: serverTimestamp(),
    })
  );

  // 3. Expired approval -> MUST fail
  await assertSucceeds(
    adminDb.collection("horizon_suite_approvals").doc(aliceEmail).set(
      validApprovalPayload(aliceEmail, {
        durationValue: 10,
        durationUnit: "MIN",
        isLifetime: false,
        accountLimit: 50,
        accountsUsed: 0,
        dailyLimit: 10,
        dailyUsed: 0,
        dailyDateKey: "",
        expiresAt: new Date(Date.now() - 10000),
      })
    )
  );
  await assertFails(
    aliceDb.collection("horizon_suite_approvals").doc(aliceEmail).update({
      accountsUsed: 1,
      dailyUsed: 1,
      dailyDateKey: todayBd,
      lastUsedAt: serverTimestamp(),
    })
  );
});

