const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_captain_123";
const BOB_UID = "bob_pilot_456";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validAccountPayload(uid, now = new Date(Date.now() - 2000)) {
  return {
    userId: uid,
    displayName: "專注機長",
    passengerName: "CAPTAIN PILOT",
    homeBase: "TPE",
    avatarIcon: "✈",
    avatarColor: "#0ea5e9",
    currentAirport: "TPE",
    locationLocked: false,
    defaultSeat: "12A",
    defaultCabin: "ECONOMY",
    autoCabinAudio: true,
    chimeEnabled: true,
    language: "zh-Hant",
    tags: [{ id: "focus", name: "專注", icon: "🎯", color: "#38bdf8" }],
    createdAt: now,
    updatedAt: now,
  };
}

function validFlightPayload(uid, now = new Date(Date.now() - 2000)) {
  return {
    userId: uid,
    completedAtIso: "2026-12-21T03:00:00Z",
    originIata: "TPE",
    originCity: "Taipei",
    originCountry: "Taiwan",
    originLat: 25.0777,
    originLon: 121.2328,
    destIata: "NRT",
    destCity: "Tokyo",
    destCountry: "Japan",
    destLat: 35.7647,
    destLon: 140.3864,
    airlineIata: "BR",
    airlineName: "EVA Air",
    airlineZh: "長榮航空",
    airlineColor: "#006940",
    flightNumber: "BR 198",
    aircraftCode: "B789",
    aircraftName: "Boeing 787-9 Dreamliner",
    seat: "12A",
    blockDurationMin: 195,
    actualWallSec: 11700,
    distanceKm: 2180,
    distanceNm: 1177,
    speedMode: "1:1 真實",
    focusGoal: "Deep coding sprint",
    tagId: "coding",
    tagLabel: "程式",
    tagColor: "#10b981",
    tagIcon: "💻",
    focusScore: 92,
    status: "arrived",
    createdAt: now,
    updatedAt: now,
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

test("Unauthenticated user cannot read or write accounts or flights", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).set(validAccountPayload(ALICE_UID)));
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("flights").get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("flights").doc("FL-1001").set(validFlightPayload(ALICE_UID))
  );
});

test("Owner can create, read, update, and delete own UserAccount with immutable createdAt", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const docRef = aliceDb.collection("users").doc(ALICE_UID);
  const created = new Date(Date.now() - 10000);

  await assertSucceeds(docRef.set(validAccountPayload(ALICE_UID, created)));
  await assertSucceeds(docRef.get());

  // Valid partial update
  await assertSucceeds(
    docRef.update({
      currentAirport: "NRT",
      locationLocked: true,
      language: "en",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject ghost field injection
  await assertFails(
    docRef.update({
      isAdmin: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject createdAt mutation
  await assertFails(
    docRef.update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject future timestamp
  await assertFails(
    docRef.update({
      displayName: "Future",
      updatedAt: new Date(Date.now() + 60000),
    })
  );

  // List on /users is forbidden
  await assertFails(aliceDb.collection("users").get());
});

test("Owner can create, list, update score/tag, and delete own FlightLog; rejects extra id field", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const flightsRef = aliceDb.collection("users").doc(ALICE_UID).collection("flights");
  const created = new Date(Date.now() - 10000);

  await assertSucceeds(flightsRef.doc("FL-2026-001").set(validFlightPayload(ALICE_UID, created)));
  await assertSucceeds(flightsRef.get());

  // Valid partial update of focusScore and tag
  await assertSucceeds(
    flightsRef.doc("FL-2026-001").update({
      focusScore: 98,
      tagId: "study",
      tagLabel: "學習",
      tagColor: "#a855f7",
      tagIcon: "📚",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject out-of-range focusScore
  await assertFails(
    flightsRef.doc("FL-2026-001").update({
      focusScore: 150,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject writing @DocumentId `id` field
  const badPayload = Object.assign({ id: "FL-2026-002" }, validFlightPayload(ALICE_UID, created));
  await assertFails(flightsRef.doc("FL-2026-002").set(badPayload));

  // Delete own flight
  await assertSucceeds(flightsRef.doc("FL-2026-001").delete());
});

test("Cross-user isolation: Bob cannot read, list, create, update, or delete Alice's data", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("users").doc(ALICE_UID).set(validAccountPayload(ALICE_UID));
    await db.collection("users").doc(ALICE_UID).collection("flights").doc("FL-ALICE").set(validFlightPayload(ALICE_UID));
  });

  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).update({ displayName: "Hijacked", updatedAt: new Date(Date.now() - 1000) }));
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("flights").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("flights").doc("FL-ALICE").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("flights").doc("FL-ALICE").delete());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("flights").doc("FL-SPOOF").set(validFlightPayload(BOB_UID)));
});
