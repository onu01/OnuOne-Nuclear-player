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

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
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

function validFavoritePayload(uid, trackKey = "audius_101") {
  const ts = new Date(Date.now() - 2000);
  return {
    userId: uid,
    trackKey,
    sourceId: "AUDIUS",
    title: "Neon Horizon",
    artist: "Synth Runner",
    album: "Midnight Grid",
    artworkUrl: "https://example.com/cover.jpg",
    streamUrl: "https://discoveryprovider.audius.co/v1/tracks/101/stream",
    durationSec: 215,
    liveStream: false,
    createdAt: ts,
    updatedAt: ts,
  };
}

test("Unauthenticated user: denied all reads and writes", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(
    unauthDb.collection(`users/${ALICE_UID}/favorites`).get()
  );
  await assertFails(
    unauthDb.collection(`users/${ALICE_UID}/playlists`).get()
  );
  await assertFails(
    unauthDb
      .collection(`users/${ALICE_UID}/favorites`)
      .doc("audius_101")
      .set(validFavoritePayload(ALICE_UID))
  );
});

test("Authenticated owner: favorites CRUD and validation", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const favRef = aliceDb
    .collection(`users/${ALICE_UID}/favorites`)
    .doc("audius_101");

  // Valid create (no @DocumentId id key)
  await assertSucceeds(favRef.set(validFavoritePayload(ALICE_UID)));

  // List & Get succeed
  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/favorites`).get()
  );
  await assertSucceeds(favRef.get());

  // Partial update of mutable fields succeeds
  await assertSucceeds(
    favRef.update({
      title: "Neon Horizon (Remastered)",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject ghost field / @DocumentId id injection on create
  await assertFails(
    aliceDb
      .collection(`users/${ALICE_UID}/favorites`)
      .doc("audius_102")
      .set({
        ...validFavoritePayload(ALICE_UID, "audius_102"),
        id: "audius_102",
      })
  );

  // Reject immutable createdAt mutation
  await assertFails(
    favRef.update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Valid YouTube Music, Spotify, and Podcast sourceIds succeed
  for (const src of ["YOUTUBE_MUSIC", "SPOTIFY", "PODCAST"]) {
    const docId = `${src.toLowerCase()}_track_1`;
    await assertSucceeds(
      aliceDb.collection(`users/${ALICE_UID}/favorites`).doc(docId).set({
        ...validFavoritePayload(ALICE_UID, docId),
        sourceId: src,
      })
    );
  }

  // Reject unsupported or removed sourceIds
  for (const badSrc of ["SOUNDCLOUD", "UNKNOWN_PROVIDER"]) {
    const docId = `bad_${badSrc.toLowerCase()}`;
    await assertFails(
      aliceDb
        .collection(`users/${ALICE_UID}/favorites`)
        .doc(docId)
        .set({
          ...validFavoritePayload(ALICE_UID, docId),
          sourceId: badSrc,
        })
    );
  }

  // Reject future timestamp
  await assertFails(
    aliceDb
      .collection(`users/${ALICE_UID}/favorites`)
      .doc("future_ts")
      .set({
        ...validFavoritePayload(ALICE_UID, "future_ts"),
        createdAt: new Date(Date.now() + 60000),
      })
  );

  // Delete succeeds
  await assertSucceeds(favRef.delete());
});

test("Authenticated owner: playlists and subcollection tracks CRUD + parent gate", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const ts = new Date(Date.now() - 2000);
  const playlistRef = aliceDb
    .collection(`users/${ALICE_UID}/playlists`)
    .doc("pl_chill");

  // Orphaned track create before parent playlist exists must fail
  await assertFails(
    playlistRef.collection("tracks").doc("entry_1").set({
      ...validFavoritePayload(ALICE_UID),
      playlistId: "pl_chill",
      position: 0,
    })
  );

  // Create parent playlist
  await assertSucceeds(
    playlistRef.set({
      userId: ALICE_UID,
      name: "Late Night Coding",
      description: "Synthwave and ambient focus",
      trackCount: 0,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Create playlist track entry after parent exists
  await assertSucceeds(
    playlistRef.collection("tracks").doc("entry_1").set({
      ...validFavoritePayload(ALICE_UID),
      playlistId: "pl_chill",
      position: 0,
    })
  );

  // List playlist tracks succeeds (even when querying as owner)
  await assertSucceeds(playlistRef.collection("tracks").get());

  // Update playlist trackCount, coverUrl, name, and empty description
  await assertSucceeds(
    playlistRef.update({
      trackCount: 1,
      coverUrl: "https://example.com/cover.jpg",
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertSucceeds(
    playlistRef.update({
      name: "Late Night Focus",
      description: "",
      updatedAt: new Date(Date.now() - 400),
    })
  );

  // Add second track at position 1 and reorder via batch/update
  await assertSucceeds(
    playlistRef.collection("tracks").doc("entry_2").set({
      ...validFavoritePayload(ALICE_UID, "spotify_track_2"),
      sourceId: "SPOTIFY",
      playlistId: "pl_chill",
      position: 1,
    })
  );
  await assertSucceeds(
    playlistRef.collection("tracks").doc("entry_1").update({
      position: 1,
      updatedAt: new Date(Date.now() - 300),
    })
  );
  await assertSucceeds(
    playlistRef.collection("tracks").doc("entry_2").update({
      position: 0,
      updatedAt: new Date(Date.now() - 300),
    })
  );

  // Exact Kotlin repository ordered queries must succeed
  await assertSucceeds(
    aliceDb
      .collection(`users/${ALICE_UID}/playlists`)
      .orderBy("updatedAt", "desc")
      .get()
  );
  await assertSucceeds(
    playlistRef.collection("tracks").orderBy("position", "asc").get()
  );

  // Reject negative trackCount or out-of-range position
  await assertFails(
    playlistRef.update({
      trackCount: -1,
      updatedAt: new Date(Date.now() - 200),
    })
  );
  await assertFails(
    playlistRef.collection("tracks").doc("entry_1").update({
      position: -1,
      updatedAt: new Date(Date.now() - 200),
    })
  );

  // Reject immutable field edits on playlist and track entry
  await assertFails(
    playlistRef.update({
      userId: BOB_UID,
      updatedAt: new Date(Date.now() - 200),
    })
  );
  await assertFails(
    playlistRef.collection("tracks").doc("entry_1").update({
      playlistId: "other_pl",
      updatedAt: new Date(Date.now() - 200),
    })
  );

  // Delete track and playlist succeeds
  await assertSucceeds(playlistRef.collection("tracks").doc("entry_1").delete());
  await assertSucceeds(playlistRef.collection("tracks").doc("entry_2").delete());
  await assertSucceeds(playlistRef.delete());
});

test("Cross-user isolation: Bob cannot read or write Alice's library or playlists", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const ts = new Date(Date.now() - 2000);

  await assertSucceeds(
    aliceDb
      .collection(`users/${ALICE_UID}/favorites`)
      .doc("audius_101")
      .set(validFavoritePayload(ALICE_UID))
  );

  const alicePlaylistRef = aliceDb
    .collection(`users/${ALICE_UID}/playlists`)
    .doc("pl_alice");
  await assertSucceeds(
    alicePlaylistRef.set({
      userId: ALICE_UID,
      name: "Alice Mix",
      trackCount: 1,
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertSucceeds(
    alicePlaylistRef.collection("tracks").doc("entry_1").set({
      ...validFavoritePayload(ALICE_UID),
      playlistId: "pl_alice",
      position: 0,
    })
  );

  await assertFails(
    bobDb.collection(`users/${ALICE_UID}/favorites`).get()
  );
  await assertFails(
    bobDb.collection(`users/${ALICE_UID}/favorites`).doc("audius_101").get()
  );
  await assertFails(
    bobDb
      .collection(`users/${ALICE_UID}/favorites`)
      .doc("audius_101")
      .update({ title: "Hijacked", updatedAt: new Date(Date.now() - 500) })
  );
  await assertFails(
    bobDb
      .collection(`users/${ALICE_UID}/favorites`)
      .doc("audius_101")
      .delete()
  );
  await assertFails(
    bobDb
      .collection(`users/${ALICE_UID}/history`)
      .doc("audius_101")
      .set(validFavoritePayload(BOB_UID))
  );

  // Playlist & subcollection isolation
  await assertFails(
    bobDb.collection(`users/${ALICE_UID}/playlists`).get()
  );
  await assertFails(
    bobDb.collection(`users/${ALICE_UID}/playlists`).doc("pl_alice").get()
  );
  await assertFails(
    bobDb.collection(`users/${ALICE_UID}/playlists`).doc("pl_bob").set({
      userId: BOB_UID,
      name: "Intruder Playlist",
      trackCount: 0,
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertFails(
    bobDb.collection(`users/${ALICE_UID}/playlists`).doc("pl_alice").update({
      name: "Hijacked Playlist",
      updatedAt: new Date(Date.now() - 400),
    })
  );
  await assertFails(
    bobDb.collection(`users/${ALICE_UID}/playlists`).doc("pl_alice").delete()
  );
  await assertFails(
    bobDb
      .collection(`users/${ALICE_UID}/playlists/pl_alice/tracks`)
      .get()
  );
  await assertFails(
    bobDb
      .collection(`users/${ALICE_UID}/playlists/pl_alice/tracks`)
      .doc("entry_2")
      .set({
        ...validFavoritePayload(BOB_UID),
        playlistId: "pl_alice",
        position: 1,
      })
  );
  await assertFails(
    bobDb
      .collection(`users/${ALICE_UID}/playlists/pl_alice/tracks`)
      .doc("entry_1")
      .update({ position: 5, updatedAt: new Date(Date.now() - 400) })
  );
  await assertFails(
    bobDb
      .collection(`users/${ALICE_UID}/playlists/pl_alice/tracks`)
      .doc("entry_1")
      .delete()
  );
});
