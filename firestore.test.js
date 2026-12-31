const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_uid_123";
const BOB_UID = "bob_uid_456";
const SAMPLE_SHA = "a".repeat(64);
const CONV_DOC_ID = "conv_" + SAMPLE_SHA.slice(0, 24);

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validConvPayload(uid = ALICE_UID, now = new Date(Date.now() - 2000)) {
  return {
    userId: uid,
    sha256: SAMPLE_SHA,
    fechaAdjudicacion: "2026-09-14",
    fechaDocumento: "14/09/2026 09:05",
    titulo: "Adjudicacio continua 14/09/2026",
    pdfUrl: "https://ceice.gva.es/ejemplo.pdf",
    pageCount: 4,
    versionNumber: 1,
    activeVersion: true,
    source: "WEB_MANUAL",
    totalRowsInPdf: 320,
    matchingRowsExtracted: 45,
    chunkCount: 0,
    createdAt: now,
    updatedAt: now,
  };
}

function validChunkPayload(uid = ALICE_UID, now = new Date(Date.now() - 1500)) {
  return {
    userId: uid,
    convSha256: SAMPLE_SHA,
    chunkIndex: 0,
    plazas: [
      {
        dedupKey: "128|46000001|1001|2026-09-14",
        especialidadGrupo: "PRIMARIA",
        especialidadCodigo: "128",
        especialidadNombre: "EDUCACIÓN PRIMARIA",
        cuerpo: "MAESTROS",
        provincia: "VALENCIA",
        localidad: "VALÈNCIA",
        pedania: "",
        centroCodigo: "46000001",
        centroNombre: "CEIP EJEMPLO",
        lloc: "1001",
        horasRaw: "23:00",
        horas: 23.0,
        horasInferidaCompleta: false,
        reqLing: "VAL",
        itinerante: false,
        itineranteDetalleJson: "[]",
        observaciones: "",
        tipoPlaza: "VACANTE",
        esSustitucionConfirmada: false,
        pdfPage: 1,
        pdfRowNumber: 1,
        fechaAdjudicacion: "2026-09-14",
      },
    ],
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

test("Unauthenticated user cannot read, list, create, or delete convocatorias or chunks", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("convocatorias").get()
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("convocatorias")
      .doc(CONV_DOC_ID)
      .set(validConvPayload(ALICE_UID))
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("convocatorias")
      .doc(CONV_DOC_ID)
      .collection("chunks")
      .doc("chunk_0")
      .set(validChunkPayload(ALICE_UID))
  );
});

test("Owner can list empty collection, create convocatoria + chunk, update chunkCount, and delete", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const convCol = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("convocatorias");

  // Unfiltered list on empty user-scoped subcollection must succeed
  await assertSucceeds(convCol.get());

  // Create convocatoria (without @DocumentId `id` field)
  await assertSucceeds(convCol.doc(CONV_DOC_ID).set(validConvPayload(ALICE_UID)));

  // Create chunk subcollection document linked to parent convocatoria
  await assertSucceeds(
    convCol
      .doc(CONV_DOC_ID)
      .collection("chunks")
      .doc("chunk_0")
      .set(validChunkPayload(ALICE_UID))
  );

  // List subcollections
  await assertSucceeds(convCol.orderBy("fechaAdjudicacion", "desc").get());
  await assertSucceeds(convCol.doc(CONV_DOC_ID).collection("chunks").get());

  // Partial update updating chunkCount + updatedAt while keeping createdAt/userId/sha256 immutable
  await assertSucceeds(
    convCol.doc(CONV_DOC_ID).update({
      chunkCount: 1,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Delete chunk then parent
  await assertSucceeds(
    convCol.doc(CONV_DOC_ID).collection("chunks").doc("chunk_0").delete()
  );
  await assertSucceeds(convCol.doc(CONV_DOC_ID).delete());
});

test("Cross-user isolation blocks Bob from reading or writing Alice convocatorias and chunks", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();

  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("convocatorias")
      .doc(CONV_DOC_ID)
      .set(validConvPayload(ALICE_UID))
  );

  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("convocatorias")
      .get()
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("convocatorias")
      .doc(CONV_DOC_ID)
      .get()
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("convocatorias")
      .doc(CONV_DOC_ID)
      .update({ chunkCount: 99, updatedAt: new Date(Date.now() - 500) })
  );
  // Spoofing Bob's payload inside Alice path or Alice's userId inside Bob path
  await assertFails(
    bobDb
      .collection("users")
      .doc(BOB_UID)
      .collection("convocatorias")
      .doc("conv_spoof")
      .set(validConvPayload(ALICE_UID))
  );
});

test("Schema, Ghost fields, @DocumentId id trap, orphan chunks, oversized arrays, and future timestamps fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const convCol = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("convocatorias");

  // 1. Reject `id` field when @DocumentId is used
  await assertFails(
    convCol.doc("conv_with_id").set({
      ...validConvPayload(ALICE_UID),
      id: "conv_with_id",
    })
  );

  // 2. Reject ghost field (shadow update)
  await assertFails(
    convCol.doc("conv_ghost").set({
      ...validConvPayload(ALICE_UID),
      isAdmin: true,
    })
  );

  // 3. Reject tampered future timestamp
  await assertFails(
    convCol.doc("conv_future").set(
      validConvPayload(ALICE_UID, new Date(Date.now() + 60000))
    )
  );

  // 4. Reject invalid document ID with illegal characters
  await assertFails(
    convCol.doc("bad.id$char").set(validConvPayload(ALICE_UID))
  );

  // 5. Reject orphan chunk whose parent convocatoria does not exist
  await assertFails(
    convCol
      .doc("conv_nonexistent")
      .collection("chunks")
      .doc("chunk_0")
      .set(validChunkPayload(ALICE_UID))
  );

  // 6. Reject oversized chunk (>150 items)
  await assertSucceeds(convCol.doc(CONV_DOC_ID).set(validConvPayload(ALICE_UID)));
  const tooManyPlazas = Array.from({ length: 151 }, (_, idx) => ({
    dedupKey: `k_${idx}`,
  }));
  await assertFails(
    convCol
      .doc(CONV_DOC_ID)
      .collection("chunks")
      .doc("chunk_big")
      .set({
        ...validChunkPayload(ALICE_UID),
        plazas: tooManyPlazas,
      })
  );

  // 7. Reject immutable createdAt / sha256 mutation on update
  await assertFails(
    convCol.doc(CONV_DOC_ID).update({
      sha256: "b".repeat(64),
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    convCol.doc(CONV_DOC_ID).update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

test("Owner can store optional historical Maestros metadata and AI analysis fields", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const convRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("convocatorias")
    .doc("conv_hist_1234567890abcdef");
  const now = new Date(Date.now() - 2000);
  await assertSucceeds(
    convRef.set({
      ...validConvPayload(ALICE_UID, now),
      nombreArchivo: "240913_pue_def.pdf",
      tipoProcedimiento: "DIFICIL_COBERTURA",
      tipoDocumento: "PUESTOS_DEFINITIVOS",
      caracter: "DEFINITIVO",
      cuerpoDocente: "CUERPO DE MAESTROS",
      fechaPublicacion: "2024-09-13",
      esDificilCobertura: true,
      aiAnalyzed: true,
      aiSummary: "Listado definitivo de difícil cobertura del Cuerpo de Maestros.",
      notaValidacion: "Verificado por IA sin incidencias.",
      duplicadoDe: "",
    })
  );
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("convocatorias")
      .doc("conv_hist_bad_type")
      .set({
        ...validConvPayload(ALICE_UID, now),
        aiAnalyzed: "yes",
      })
  );
});

test("Shared convocatorias_publicas allows read for any authenticated user and denies unauth reads and all client writes", async () => {
  const now = new Date(Date.now() - 2000);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const pubRef = ctx.firestore().collection("convocatorias_publicas").doc(CONV_DOC_ID);
    await pubRef.set({
      ...validConvPayload("gva_admin_sync", now),
      hasTrimmedPdf: true,
      trimmedPdfChunkCount: 1,
      trimmedPdfSizeBytes: 1200,
      trimmedPdfPageCount: 2,
      aiModelUsed: "gemini-4-hydrogen",
    });
    await pubRef.collection("chunks").doc("chunk_0").set(validChunkPayload("gva_admin_sync", now));
    await pubRef.collection("pdf_chunks").doc("chunk_0").set({
      userId: "gva_admin_sync",
      convSha256: SAMPLE_SHA,
      chunkIndex: 0,
      dataBase64: "JVBERi0xLjQK",
      rawByteLength: 9,
      createdAt: now,
      updatedAt: now,
    });
  });

  // Unauthenticated reads & writes must fail
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("convocatorias_publicas").get());
  await assertFails(unauthDb.collection("convocatorias_publicas").doc(CONV_DOC_ID).get());
  await assertFails(unauthDb.collection("convocatorias_publicas").doc(CONV_DOC_ID).collection("chunks").get());
  await assertFails(unauthDb.collection("convocatorias_publicas").doc(CONV_DOC_ID).collection("pdf_chunks").get());
  await assertFails(
    unauthDb.collection("convocatorias_publicas").doc("conv_hack").set(validConvPayload("hacker", now))
  );

  // Any Google-authenticated user (Alice or Bob) can read metadata, plaza chunks, and trimmed PDF chunks
  for (const uid of [ALICE_UID, BOB_UID]) {
    const db = testEnv.authenticatedContext(uid).firestore();
    await assertSucceeds(
      db.collection("convocatorias_publicas").orderBy("fechaAdjudicacion", "desc").get()
    );
    await assertSucceeds(db.collection("convocatorias_publicas").doc(CONV_DOC_ID).get());
    await assertSucceeds(
      db.collection("convocatorias_publicas").doc(CONV_DOC_ID).collection("chunks").orderBy("chunkIndex", "asc").get()
    );
    await assertSucceeds(
      db.collection("convocatorias_publicas").doc(CONV_DOC_ID).collection("pdf_chunks").orderBy("chunkIndex", "asc").get()
    );

    // Client writes must ALL fail
    await assertFails(
      db.collection("convocatorias_publicas").doc("conv_client_write").set(validConvPayload(uid, now))
    );
    await assertFails(
      db.collection("convocatorias_publicas").doc(CONV_DOC_ID).update({ titulo: "Tampered" })
    );
    await assertFails(
      db.collection("convocatorias_publicas").doc(CONV_DOC_ID).delete()
    );
    await assertFails(
      db.collection("convocatorias_publicas").doc(CONV_DOC_ID).collection("chunks").doc("chunk_1").set(validChunkPayload(uid, now))
    );
    await assertFails(
      db.collection("convocatorias_publicas").doc(CONV_DOC_ID).collection("pdf_chunks").doc("chunk_1").set({
        userId: uid,
        convSha256: SAMPLE_SHA,
        chunkIndex: 1,
        dataBase64: "AAAA",
        rawByteLength: 3,
        createdAt: now,
        updatedAt: now,
      })
    );
  }
});

