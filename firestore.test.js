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
const BOB_UID = "bob_worker_456";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validSettingsPayload(uid, overrides = {}) {
  const now = new Date(Date.now() - 5000);
  return {
    userId: uid,
    employeeName: "Ana Paula Silva",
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
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const ref = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("settings")
    .doc("profile");

  await assertSucceeds(ref.set(validSettingsPayload(ALICE_UID)));
  await assertSucceeds(ref.get());

  // Partial update switching to TIME_BANK and cycleResetDay 15
  await assertSucceeds(
    ref.update({
      overtimeMode: "TIME_BANK",
      cycleResetDay: 15,
      dailyShiftMinutes: 440,
      mealBreakMinutes: 90,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject immutable createdAt modification
  await assertFails(
    ref.update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject out-of-range cycleResetDay (> 28)
  await assertFails(
    ref.update({
      cycleResetDay: 31,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject ghost field ("shadow update")
  await assertFails(
    ref.update({
      isAdmin: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

test("Owner can create, list, update, and delete punches (with and without optional fields)", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const punchesCol = aliceDb.collection("users").doc(ALICE_UID).collection("punches");

  // Full payload
  await assertSucceeds(punchesCol.doc("p_001").set(validPunchPayload(ALICE_UID)));

  // Payload omitting optional latitude, longitude, note (mirrors Kotlin .filterValues { it != null })
  const minimal = validPunchPayload(ALICE_UID, { punchType: "CLOCK_OUT", manualEntry: true });
  delete minimal.latitude;
  delete minimal.longitude;
  delete minimal.note;
  await assertSucceeds(punchesCol.doc("p_002").set(minimal));

  // Ordered list query matching PontoRepository.observePunches
  await assertSucceeds(punchesCol.orderBy("epochMillis", "desc").get());

  // Partial update
  await assertSucceeds(
    punchesCol.doc("p_001").update({
      punchType: "BREAK_START",
      note: "Ajuste para intervalo",
      manualEntry: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject future timestamp
  await assertFails(
    punchesCol.doc("p_003").set(
      validPunchPayload(ALICE_UID, {
        createdAt: new Date(Date.now() + 120000),
        updatedAt: new Date(Date.now() + 120000),
      })
    )
  );

  // Reject extra @DocumentId 'id' key
  await assertFails(
    punchesCol.doc("p_004").set({
      id: "p_004",
      ...validPunchPayload(ALICE_UID),
    })
  );

  // Reject invalid dateKey format
  await assertFails(
    punchesCol.doc("p_005").set(validPunchPayload(ALICE_UID, { dateKey: "07/12/2026" }))
  );

  // Owner can delete own punch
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
      .set(validSettingsPayload(BOB_UID));
    await db
      .collection("users")
      .doc(BOB_UID)
      .collection("punches")
      .doc("bob_p1")
      .set(validPunchPayload(BOB_UID));
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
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
  // Spoofed userId inside own subcollection
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("punches")
      .doc("spoof_1")
      .set(validPunchPayload(BOB_UID))
  );
});
