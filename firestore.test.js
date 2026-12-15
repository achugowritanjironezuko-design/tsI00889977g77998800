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

function buildValidTrackPayload(uid, overrides = {}) {
  const now = new Date(Date.now() - 2000);
  return {
    userId: uid,
    uriKey: "ytmusic://track/dQw4w9WgXcQ?title=Demo&artist=Artist",
    trackId: -412345,
    title: "Demo Lossless Track",
    artist: "Studio Artist",
    album: "Reference Masters",
    albumArtUrl: "https://example.com/art.jpg",
    mimeType: "audio/flac",
    formatLabel: "FLAC",
    sampleRateHz: 96000,
    bitDepth: 24,
    bitrateKbps: 2800,
    channels: 2,
    durationMs: 215000,
    fileSizeBytes: 75000000,
    sourceType: "DOWNLOADED",
    streamSourceLabel: "CLOUD HI-FI",
    liked: true,
    downloaded: true,
    uploaded: false,
    remoteStream: true,
    createdAt: now,
    updatedAt: now,
    ...overrides,
  };
}

test("Unauthenticated user cannot read or write any Meld sync collections", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/library_tracks`).get());
  await assertFails(
    unauthDb.collection(`users/${ALICE_UID}/library_tracks`).doc("trk_abc123").set(buildValidTrackPayload(ALICE_UID))
  );
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/saved_albums`).get());
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/playlists`).get());
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/eq_presets`).get());
});

test("Owner can create, update, list, and delete library_tracks with valid payload", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const trackDoc = aliceDb.collection(`users/${ALICE_UID}/library_tracks`).doc("trk_demo_1");

  await assertSucceeds(trackDoc.set(buildValidTrackPayload(ALICE_UID)));

  // Partial update preserving createdAt and userId
  await assertSucceeds(
    trackDoc.update({
      liked: false,
      downloaded: true,
      sourceType: "DOWNLOADED",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Scoped subcollection list succeeds
  await assertSucceeds(aliceDb.collection(`users/${ALICE_UID}/library_tracks`).get());

  // Reject ghost field
  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/library_tracks`).doc("trk_ghost").set(
      buildValidTrackPayload(ALICE_UID, { id: "trk_ghost" })
    )
  );

  // Reject immutable createdAt mutation
  await assertFails(
    trackDoc.update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject invalid sourceType enum
  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/library_tracks`).doc("trk_bad_enum").set(
      buildValidTrackPayload(ALICE_UID, { sourceType: "PIRATED" })
    )
  );

  await assertSucceeds(trackDoc.delete());
});

test("Cross-user isolation blocks Bob from Alice library, albums, playlists, and EQ presets", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 2000);

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/saved_albums`).doc("alb_1").set({
      userId: ALICE_UID,
      title: "Midnight Vinyl",
      artist: "Studio Artist",
      trackCount: 10,
      totalDurationMs: 2400000,
      hiRes: true,
      saved: true,
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/playlists`).doc("pl_1").set({
      userId: ALICE_UID,
      name: "DAC Reference",
      trackKeys: ["ytmusic://track/abc"],
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/eq_presets`).doc("eq_1").set({
      userId: ALICE_UID,
      name: "Harman Target",
      preampDb: -1.5,
      bassBoostStrength: 200,
      bandsDb: [1.5, 1.0, 0.0, -0.5, 0.0, 0.5, 1.2, 1.5, 1.0, 0.5],
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertFails(bobDb.collection(`users/${ALICE_UID}/saved_albums`).get());
  await assertFails(bobDb.collection(`users/${ALICE_UID}/saved_albums`).doc("alb_1").get());
  await assertFails(bobDb.collection(`users/${ALICE_UID}/playlists`).doc("pl_1").update({ name: "Hacked" }));
  await assertFails(bobDb.collection(`users/${ALICE_UID}/eq_presets`).doc("eq_1").delete());
});
