const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_worker_123";
const ALICE_EMAIL = "alice@pontocert.com";
const BOB_UID = "bob_worker_456";
const BOB_EMAIL = "bob@pontocert.com";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validSettingsPayload(uid, overrides = {}) {
  const now = new Date(Date.now() - 5000);
  return {
    userId: uid,
    employeeName: "Ana Paula Silva",
    username: "ana.silva",
    dailyShiftMinutes: 480,
    mealBreakMinutes: 60,
    cycleResetDay: 10,
    overtimeMode: "OVERTIME_PAY",
    requireBiometrics: true,
    themeMode: "SYSTEM",
    remindersEnabled: true,
    reminderEntryMinute: 480,
    reminderBreakStartMinute: 720,
    reminderBreakEndMinute: 780,
    reminderExitMinute: 1020,
    createdAt: now,
    updatedAt: now,
    ...overrides,
  };
}

function validPunchPayload(uid, overrides = {}) {
  const now = new Date(Date.now() - 5000);
  return {
    userId: uid,
    epochMillis: Date.now() - 60000,
    dateKey: "2026-12-07",
    punchType: "CLOCK_IN",
    latitude: -23.55052,
    longitude: -46.633308,
    addressLabel: "Av. Paulista, 1000 - São Paulo, SP",
    biometricVerified: true,
    manualEntry: false,
    note: "Entrada no escritório",
    createdAt: now,
    updatedAt: now,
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

test("Username lookup: exact get allowed, listing blocked, spoofed email or hijack denied", async () => {
  const aliceDb = testEnv
    .authenticatedContext(ALICE_UID, { email: ALICE_EMAIL })
    .firestore();
  const bobDb = testEnv
    .authenticatedContext(BOB_UID, { email: BOB_EMAIL })
    .firestore();
  const unauthDb = testEnv.unauthenticatedContext().firestore();

  // Alice registers her unique username with matching auth token email
  await assertSucceeds(
    aliceDb.collection("usernames").doc("ana.silva").set({
      userId: ALICE_UID,
      email: ALICE_EMAIL,
      createdAt: new Date(Date.now() - 2000),
    })
  );

  // Exact single-doc get works for login resolution
  await assertSucceeds(unauthDb.collection("usernames").doc("ana.silva").get());

  // Listing / scraping all usernames is strictly blocked even for signed-in users
  await assertFails(unauthDb.collection("usernames").get());
  await assertFails(aliceDb.collection("usernames").get());

  // Spoofing another email on create is blocked
  await assertFails(
    bobDb.collection("usernames").doc("bob.user").set({
      userId: BOB_UID,
      email: ALICE_EMAIL,
      createdAt: new Date(Date.now() - 2000),
    })
  );

  // Hijacking / updating existing username is blocked
  await assertFails(
    bobDb.collection("usernames").doc("ana.silva").set({
      userId: BOB_UID,
      email: BOB_EMAIL,
      createdAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(
    aliceDb.collection("usernames").doc("ana.silva").update({
      email: "new@pontocert.com",
    })
  );

  // Non-owner cannot delete username; owner can
  await assertFails(bobDb.collection("usernames").doc("ana.silva").delete());
  await assertSucceeds(aliceDb.collection("usernames").doc("ana.silva").delete());
});

test("Unauthenticated user cannot read or write settings or punches", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("settings").doc("profile").get()
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("settings")
      .doc("profile")
      .set(validSettingsPayload(ALICE_UID))
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("punches").get()
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("punches")
      .doc("punch_1")
      .set(validPunchPayload(ALICE_UID))
  );
});

test("Owner can create, read, and partially update settings; immutable fields & bad bounds fail", async () => {
  const aliceDb = testEnv
    .authenticatedContext(ALICE_UID, { email: ALICE_EMAIL })
    .firestore();
  const ref = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("settings")
    .doc("profile");

  await assertSucceeds(ref.set(validSettingsPayload(ALICE_UID)));
  await assertSucceeds(ref.get());

  await assertSucceeds(
    ref.update({
      overtimeMode: "TIME_BANK",
      cycleResetDay: 15,
      dailyShiftMinutes: 440,
      mealBreakMinutes: 90,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  await assertFails(
    ref.update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  await assertFails(
    ref.update({
      cycleResetDay: 31,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  await assertFails(
    ref.update({
      isAdmin: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

test("Owner can create, list, update, and delete punches (with and without optional fields)", async () => {
  const aliceDb = testEnv
    .authenticatedContext(ALICE_UID, { email: ALICE_EMAIL })
    .firestore();
  const punchesCol = aliceDb.collection("users").doc(ALICE_UID).collection("punches");

  await assertSucceeds(punchesCol.doc("p_001").set(validPunchPayload(ALICE_UID)));

  const minimal = validPunchPayload(ALICE_UID, { punchType: "CLOCK_OUT", manualEntry: true });
  delete minimal.latitude;
  delete minimal.longitude;
  delete minimal.note;
  await assertSucceeds(punchesCol.doc("p_002").set(minimal));

  await assertSucceeds(punchesCol.orderBy("epochMillis", "desc").get());

  await assertSucceeds(
    punchesCol.doc("p_001").update({
      punchType: "BREAK_START",
      note: "Ajuste para intervalo",
      manualEntry: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  await assertFails(
    punchesCol.doc("p_003").set(
      validPunchPayload(ALICE_UID, {
        createdAt: new Date(Date.now() + 120000),
        updatedAt: new Date(Date.now() + 120000),
      })
    )
  );

  await assertFails(
    punchesCol.doc("p_004").set({
      id: "p_004",
      ...validPunchPayload(ALICE_UID),
    })
  );

  await assertSucceeds(punchesCol.doc("p_002").delete());
});

test("Cross-user isolation: Alice cannot access or modify Bob's settings or punches", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db
      .collection("users")
      .doc(BOB_UID)
      .collection("settings")
      .doc("profile")
      .set(validSettingsPayload(BOB_UID, { username: "bob.work" }));
    await db
      .collection("users")
      .doc(BOB_UID)
      .collection("punches")
      .doc("bob_p1")
      .set(validPunchPayload(BOB_UID));
  });

  const aliceDb = testEnv
    .authenticatedContext(ALICE_UID, { email: ALICE_EMAIL })
    .firestore();
  await assertFails(
    aliceDb.collection("users").doc(BOB_UID).collection("settings").doc("profile").get()
  );
  await assertFails(
    aliceDb.collection("users").doc(BOB_UID).collection("punches").get()
  );
  await assertFails(
    aliceDb.collection("users").doc(BOB_UID).collection("punches").doc("bob_p1").get()
  );
  await assertFails(
    aliceDb
      .collection("users")
      .doc(BOB_UID)
      .collection("punches")
      .doc("bob_p1")
      .update({ note: "Hijacked", updatedAt: new Date(Date.now() - 1000) })
  );
  await assertFails(
    aliceDb.collection("users").doc(BOB_UID).collection("punches").doc("bob_p1").delete()
  );
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("punches")
      .doc("spoof_1")
      .set(validPunchPayload(BOB_UID))
  );
});
