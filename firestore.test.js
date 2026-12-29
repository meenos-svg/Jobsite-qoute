const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");
const { serverTimestamp } = require("firebase/firestore");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_admin_123";
const BOB_UID = "bob_member_456";
const CHARLIE_UID = "charlie_other_co_789";

const COMPANY_A_ID = "cmp_apex_builders";
const COMPANY_A_CODE = "APX74K";
const COMPANY_A_NEW_CODE = "NEW92M";

const COMPANY_B_ID = "cmp_rival_co";
const COMPANY_B_CODE = "RVL83P";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function pastDate(offsetMs = 5000) {
  return new Date(Date.now() - offsetMs);
}

function validUserProfile(uid, companyId, role, ts = pastDate()) {
  return {
    userId: uid,
    displayName: `User ${uid}`,
    email: `${uid}@example.com`,
    companyId,
    role,
    createdAt: ts,
    updatedAt: ts,
  };
}

function validCompany(companyId, ownerUid, inviteCode, name = "Apex Field Builders LLC", ts = pastDate()) {
  return {
    companyId,
    name,
    inviteCode,
    ownerUid,
    contractorPhone: "(555) 234-8910",
    contractorEmail: "office@apexbuilders.example",
    contractorLicenses: ["LIC #GC-40892"],
    hourlyLaborRate: 85.0,
    emergencyRateMultiplier: 1.0,
    materialMarkupPct: 15.0,
    laborMarkupPct: 10.0,
    taxRatePct: 8.25,
    taxMaterialsOnly: true,
    createdAt: ts,
    updatedAt: ts,
  };
}

function validCompanyInvite(inviteCode, companyId, createdByUid, companyName = "Apex Field Builders LLC", ts = pastDate()) {
  return {
    inviteCode,
    companyId,
    companyName,
    createdByUid,
    createdAt: ts,
  };
}

function validMember(uid, companyId, role, inviteCodeUsed, ts = pastDate()) {
  return {
    userId: uid,
    companyId,
    displayName: `Member ${uid}`,
    email: `${uid}@example.com`,
    role,
    inviteCodeUsed,
    joinedAt: ts,
    updatedAt: ts,
  };
}

function validEstimate(companyId, uid, localId = 1, ts = pastDate()) {
  return {
    companyId,
    updatedByUid: uid,
    updatedByName: `User ${uid}`,
    localId,
    clientName: "Jordan Miller",
    jobAddress: "1420 Oak Ridge Dr, Austin, TX",
    projectTitle: "Backyard Cedar Deck",
    scopeNotes: "12x16 raised deck with stairs",
    proposalScopeNarrative: "",
    archived: false,
    status: "pending",
    scopeStatus: "draft",
    clientUpdatedAtMs: Date.now(),
    createdAt: ts,
    updatedAt: ts,
  };
}

function validLineItem(companyId, uid, estimateLocalId = 1, localId = 10, ts = pastDate()) {
  return {
    companyId,
    updatedByUid: uid,
    estimateLocalId,
    localId,
    category: "Decking",
    itemName: "5/4x6x12 Pressure-Treated Deck Board",
    qty: 34.0,
    unit: "board",
    wastePct: 10.0,
    unitMaterialCost: 13.75,
    laborHours: 7.5,
    confidence: "high",
    needsVerification: false,
    verificationNote: "",
    matchedSkuCode: "DCK-54X6-12PT",
    hiddenInClientProposal: false,
    sortOrder: 0,
    createdAt: ts,
    updatedAt: ts,
  };
}

function validClient(companyId, uid, localId = 1, ts = pastDate()) {
  return {
    companyId,
    updatedByUid: uid,
    localId,
    name: "Jordan Miller",
    companyName: "Miller Properties",
    phone: "(555) 901-2233",
    email: "jordan@example.com",
    address: "1420 Oak Ridge Dr, Austin, TX",
    notes: "Prefers morning site visits",
    clientUpdatedAtMs: Date.now(),
    createdAt: ts,
    updatedAt: ts,
  };
}

function validPriceBookItem(companyId, uid, lowesItemNumber = "00142891", ts = pastDate()) {
  return {
    companyId,
    itemName: "5/4x6x12 Pressure-Treated Deck Board",
    category: "Decking",
    unit: "board",
    unit_price: 13.75,
    lowes_item_number: lowesItemNumber,
    defaultLaborHrs: 0.22,
    last_updated: ts,
    lastUpdatedMs: Date.now(),
    sourceNote: "Lowe's Receipt",
    updatedByUid: uid,
    createdAt: ts,
    updatedAt: ts,
  };
}

function validTemplate(companyId, uid, localId = 1, ts = pastDate()) {
  return {
    companyId,
    updatedByUid: uid,
    localId,
    name: "Deck Framing (12x16)",
    category: "Decking",
    description: "Standard 12x16 pressure-treated deck structure",
    starter: true,
    clientUpdatedAtMs: Date.now(),
    createdAt: ts,
    updatedAt: ts,
  };
}

function validTemplateItem(companyId, uid, templateLocalId = 1, localId = 5, ts = pastDate()) {
  return {
    companyId,
    updatedByUid: uid,
    templateLocalId,
    localId,
    category: "Decking",
    itemName: "80 lb. High-Strength Concrete Mix Bag",
    qty: 12.0,
    unit: "bag",
    wastePct: 0.0,
    unitMaterialCost: 6.85,
    laborHours: 4.0,
    matchedSkuCode: "DCK-CONC-80",
    needsVerification: true,
    verificationNote: "Verify frost-line depth",
    hiddenInClientProposal: false,
    sortOrder: 0,
    createdAt: ts,
    updatedAt: ts,
  };
}

function validCompanyRateLimit(companyId, uid, dateKey = "2026-11-20", count = 1, ts = pastDate()) {
  return {
    companyId,
    dateKey,
    batchRefreshCount: count,
    lastTriggeredByUid: uid,
    createdAt: ts,
    updatedAt: ts,
  };
}

async function createCompanyAsUser(db, uid, companyId, inviteCode, name) {
  const ts = pastDate(10000);
  const batch = db.batch();
  batch.set(db.collection("companies").doc(companyId), validCompany(companyId, uid, inviteCode, name, ts));
  batch.set(db.collection("companyInvites").doc(inviteCode), validCompanyInvite(inviteCode, companyId, uid, name, ts));
  batch.set(
    db.collection("companies").doc(companyId).collection("members").doc(uid),
    validMember(uid, companyId, "admin", inviteCode, ts)
  );
  batch.set(db.collection("users").doc(uid), validUserProfile(uid, companyId, "admin", ts));
  await batch.commit();
}

async function joinCompanyAsUser(db, uid, companyId, inviteCode) {
  const ts = pastDate(8000);
  const batch = db.batch();
  batch.set(
    db.collection("companies").doc(companyId).collection("members").doc(uid),
    validMember(uid, companyId, "member", inviteCode, ts)
  );
  batch.set(db.collection("users").doc(uid), validUserProfile(uid, companyId, "member", ts));
  await batch.commit();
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

test("Unauthenticated users are denied across users, invites, and company collections", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("companyInvites").doc(COMPANY_A_CODE).get());
  await assertFails(unauthDb.collection("companyInvites").get());
  await assertFails(unauthDb.collection("companies").doc(COMPANY_A_ID).get());
  await assertFails(unauthDb.collection("companies").get());
  await assertFails(unauthDb.collection("companies").doc(COMPANY_A_ID).collection("estimates").get());
  await assertFails(unauthDb.collection("companies").doc(COMPANY_A_ID).collection("price_book").get());
  await assertFails(unauthDb.collection("companies").doc(COMPANY_A_ID).collection("clients").get());
  await assertFails(unauthDb.collection("companies").doc(COMPANY_A_ID).collection("rateLimits").get());
});

test("Company onboarding: Alice creates company as admin; Bob looks up invite code and joins as member (no self-promotion)", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();

  // Alice creates Company A atomically
  await assertSucceeds(
    createCompanyAsUser(aliceDb, ALICE_UID, COMPANY_A_ID, COMPANY_A_CODE, "Apex Field Builders LLC")
  );

  // Listing /users, /companies, or /companyInvites MUST always fail (no enumeration / PII leak)
  await assertFails(bobDb.collection("users").get());
  await assertFails(bobDb.collection("companies").get());
  await assertFails(bobDb.collection("companyInvites").get());

  // Bob can point-lookup the exact 6-char invite code
  await assertSucceeds(bobDb.collection("companyInvites").doc(COMPANY_A_CODE).get());

  // Bob CANNOT join with a wrong invite code
  const wrongBatch = bobDb.batch();
  wrongBatch.set(
    bobDb.collection("companies").doc(COMPANY_A_ID).collection("members").doc(BOB_UID),
    validMember(BOB_UID, COMPANY_A_ID, "member", "WRONG9", pastDate(5000))
  );
  wrongBatch.set(bobDb.collection("users").doc(BOB_UID), validUserProfile(BOB_UID, COMPANY_A_ID, "member", pastDate(5000)));
  await assertFails(wrongBatch.commit());

  // Bob CANNOT self-promote to admin when joining an existing company
  const adminEscBatch = bobDb.batch();
  adminEscBatch.set(
    bobDb.collection("companies").doc(COMPANY_A_ID).collection("members").doc(BOB_UID),
    validMember(BOB_UID, COMPANY_A_ID, "admin", COMPANY_A_CODE, pastDate(5000))
  );
  adminEscBatch.set(bobDb.collection("users").doc(BOB_UID), validUserProfile(BOB_UID, COMPANY_A_ID, "admin", pastDate(5000)));
  await assertFails(adminEscBatch.commit());

  // Bob joins Company A cleanly as member with the valid invite code
  await assertSucceeds(joinCompanyAsUser(bobDb, BOB_UID, COMPANY_A_ID, COMPANY_A_CODE));

  // Bob can now read the company doc and member list
  await assertSucceeds(bobDb.collection("companies").doc(COMPANY_A_ID).get());
  await assertSucceeds(bobDb.collection("companies").doc(COMPANY_A_ID).collection("members").get());
});

test("Same-company collaboration: Alice & Bob share estimates, lineItems, clients, Price Book, and templates in real time", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = pastDate(10000);

  await createCompanyAsUser(aliceDb, ALICE_UID, COMPANY_A_ID, COMPANY_A_CODE, "Apex Field Builders LLC");
  await joinCompanyAsUser(bobDb, BOB_UID, COMPANY_A_ID, COMPANY_A_CODE);

  // Alice creates an estimate + line item + client + price book SKU + template + template item
  const coA = (db) => db.collection("companies").doc(COMPANY_A_ID);

  // Orphaned line item without parent estimate fails
  await assertFails(
    coA(aliceDb).collection("estimates").doc("est_1").collection("lineItems").doc("li_10").set(
      validLineItem(COMPANY_A_ID, ALICE_UID, 1, 10, created)
    )
  );

  await assertSucceeds(
    coA(aliceDb).collection("estimates").doc("est_1").set(validEstimate(COMPANY_A_ID, ALICE_UID, 1, created))
  );
  await assertSucceeds(
    coA(aliceDb).collection("estimates").doc("est_1").collection("lineItems").doc("li_10").set(
      validLineItem(COMPANY_A_ID, ALICE_UID, 1, 10, created)
    )
  );
  await assertSucceeds(
    coA(aliceDb).collection("clients").doc("cli_1").set(validClient(COMPANY_A_ID, ALICE_UID, 1, created))
  );
  await assertSucceeds(
    coA(aliceDb).collection("price_book").doc("00142891").set(
      validPriceBookItem(COMPANY_A_ID, ALICE_UID, "00142891", created),
      { merge: true }
    )
  );
  await assertSucceeds(
    coA(aliceDb).collection("templates").doc("tpl_1").set(validTemplate(COMPANY_A_ID, ALICE_UID, 1, created))
  );
  await assertSucceeds(
    coA(aliceDb).collection("templates").doc("tpl_1").collection("items").doc("tpli_5").set(
      validTemplateItem(COMPANY_A_ID, ALICE_UID, 1, 5, created)
    )
  );

  // Bob (same company) reads & updates Alice's estimate, line item, client, and Price Book item
  await assertSucceeds(coA(bobDb).collection("estimates").get());
  await assertSucceeds(
    coA(bobDb).collection("estimates").doc("est_1").update({
      status: "accepted",
      updatedByUid: BOB_UID,
      clientUpdatedAtMs: Date.now(),
      updatedAt: pastDate(1000),
    })
  );
  await assertSucceeds(
    coA(bobDb).collection("price_book").doc("00142891").set(
      {
        companyId: COMPANY_A_ID,
        itemName: "5/4x6x12 Pressure-Treated Deck Board",
        category: "Decking",
        unit: "board",
        unit_price: 15.25,
        lowes_item_number: "00142891",
        defaultLaborHrs: 0.22,
        last_updated: pastDate(1000),
        lastUpdatedMs: Date.now(),
        sourceNote: "Lowe's Receipt",
        updatedByUid: BOB_UID,
        updatedAt: pastDate(1000),
      },
      { merge: true }
    )
  );
  await assertSucceeds(
    coA(bobDb).collection("clients").doc("cli_1").update({
      phone: "(555) 888-7777",
      updatedByUid: BOB_UID,
      clientUpdatedAtMs: Date.now(),
      updatedAt: pastDate(1000),
    })
  );

  // Forged updatedByUid is rejected
  await assertFails(
    coA(bobDb).collection("price_book").doc("00142891").update({
      unit_price: 16.0,
      updatedByUid: ALICE_UID,
      updatedAt: pastDate(500),
    })
  );
});

test("Cross-company isolation: Charlie (Company B) cannot read, list, write, or delete anything in Company A", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const created = pastDate(10000);

  await createCompanyAsUser(aliceDb, ALICE_UID, COMPANY_A_ID, COMPANY_A_CODE, "Apex Field Builders LLC");
  await createCompanyAsUser(charlieDb, CHARLIE_UID, COMPANY_B_ID, COMPANY_B_CODE, "Rival Contractors");

  const coAAlice = aliceDb.collection("companies").doc(COMPANY_A_ID);
  await coAAlice.collection("estimates").doc("est_1").set(validEstimate(COMPANY_A_ID, ALICE_UID, 1, created));
  await coAAlice.collection("clients").doc("cli_1").set(validClient(COMPANY_A_ID, ALICE_UID, 1, created));
  await coAAlice.collection("price_book").doc("00142891").set(
    validPriceBookItem(COMPANY_A_ID, ALICE_UID, "00142891", created),
    { merge: true }
  );
  await coAAlice.collection("rateLimits").doc("batch_refresh_2026-11-20").set(
    validCompanyRateLimit(COMPANY_A_ID, ALICE_UID, "2026-11-20", 1, created)
  );

  const coACharlie = charlieDb.collection("companies").doc(COMPANY_A_ID);
  await assertFails(coACharlie.get());
  await assertFails(coACharlie.collection("members").get());
  await assertFails(coACharlie.collection("estimates").get());
  await assertFails(coACharlie.collection("estimates").doc("est_1").get());
  await assertFails(coACharlie.collection("estimates").doc("est_1").delete());
  await assertFails(coACharlie.collection("clients").get());
  await assertFails(coACharlie.collection("price_book").get());
  await assertFails(
    coACharlie.collection("price_book").doc("00142891").update({
      unit_price: 99.99,
      updatedByUid: CHARLIE_UID,
      updatedAt: pastDate(500),
    })
  );
  await assertFails(coACharlie.collection("rateLimits").doc("batch_refresh_2026-11-20").get());
});

test("Admin-only team management: regenerate invite code and remove member immediately revokes access", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();

  await createCompanyAsUser(aliceDb, ALICE_UID, COMPANY_A_ID, COMPANY_A_CODE, "Apex Field Builders LLC");
  await joinCompanyAsUser(bobDb, BOB_UID, COMPANY_A_ID, COMPANY_A_CODE);

  // Member (Bob) CANNOT regenerate invite code
  const bobRegenBatch = bobDb.batch();
  bobRegenBatch.set(
    bobDb.collection("companyInvites").doc(COMPANY_A_NEW_CODE),
    validCompanyInvite(COMPANY_A_NEW_CODE, COMPANY_A_ID, BOB_UID, "Apex Field Builders LLC", pastDate(2000))
  );
  bobRegenBatch.update(bobDb.collection("companies").doc(COMPANY_A_ID), {
    inviteCode: COMPANY_A_NEW_CODE,
    updatedAt: pastDate(2000),
  });
  bobRegenBatch.delete(bobDb.collection("companyInvites").doc(COMPANY_A_CODE));
  await assertFails(bobRegenBatch.commit());

  // Member (Bob) CANNOT remove Alice (admin)
  await assertFails(
    bobDb.collection("companies").doc(COMPANY_A_ID).collection("members").doc(ALICE_UID).delete()
  );

  // Member (Bob) CANNOT self-escalate role via member update
  await assertFails(
    bobDb.collection("companies").doc(COMPANY_A_ID).collection("members").doc(BOB_UID).update({
      role: "admin",
      updatedAt: pastDate(1000),
    })
  );

  // Admin (Alice) CAN regenerate invite code atomically
  const aliceRegenBatch = aliceDb.batch();
  aliceRegenBatch.set(
    aliceDb.collection("companyInvites").doc(COMPANY_A_NEW_CODE),
    validCompanyInvite(COMPANY_A_NEW_CODE, COMPANY_A_ID, ALICE_UID, "Apex Field Builders LLC", pastDate(2000))
  );
  aliceRegenBatch.update(aliceDb.collection("companies").doc(COMPANY_A_ID), {
    inviteCode: COMPANY_A_NEW_CODE,
    updatedAt: pastDate(2000),
  });
  aliceRegenBatch.delete(aliceDb.collection("companyInvites").doc(COMPANY_A_CODE));
  await assertSucceeds(aliceRegenBatch.commit());

  // Admin (Alice) CAN remove Bob atomically (deletes member doc + clears Bob's user profile)
  const removeBobBatch = aliceDb.batch();
  removeBobBatch.delete(
    aliceDb.collection("companies").doc(COMPANY_A_ID).collection("members").doc(BOB_UID)
  );
  removeBobBatch.update(aliceDb.collection("users").doc(BOB_UID), {
    companyId: null,
    role: "none",
    updatedAt: pastDate(1000),
  });
  await assertSucceeds(removeBobBatch.commit());

  // Immediately after removal, Bob is blocked from reading Company A's data!
  await assertFails(bobDb.collection("companies").doc(COMPANY_A_ID).get());
  await assertFails(bobDb.collection("companies").doc(COMPANY_A_ID).collection("estimates").get());
  await assertFails(bobDb.collection("companies").doc(COMPANY_A_ID).collection("price_book").get());
});

test("Company Daily Batch Price Refresh Rate Limit: strictly enforces max 15/day shared across team members", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = pastDate(30000);
  const docId = "batch_refresh_2026-11-20";

  await createCompanyAsUser(aliceDb, ALICE_UID, COMPANY_A_ID, COMPANY_A_CODE, "Apex Field Builders LLC");
  await joinCompanyAsUser(bobDb, BOB_UID, COMPANY_A_ID, COMPANY_A_CODE);

  const aliceLimitRef = aliceDb
    .collection("companies")
    .doc(COMPANY_A_ID)
    .collection("rateLimits")
    .doc(docId);
  const bobLimitRef = bobDb
    .collection("companies")
    .doc(COMPANY_A_ID)
    .collection("rateLimits")
    .doc(docId);

  // Cannot create starting at 0 or > 1
  await assertFails(aliceLimitRef.set(validCompanyRateLimit(COMPANY_A_ID, ALICE_UID, "2026-11-20", 0, created)));
  await assertFails(aliceLimitRef.set(validCompanyRateLimit(COMPANY_A_ID, ALICE_UID, "2026-11-20", 2, created)));

  // 1st refresh by Alice creates counter at 1
  await assertSucceeds(aliceLimitRef.set(validCompanyRateLimit(COMPANY_A_ID, ALICE_UID, "2026-11-20", 1, created)));

  // Jumping +2 is rejected
  await assertFails(
    bobLimitRef.update({
      batchRefreshCount: 3,
      lastTriggeredByUid: BOB_UID,
      updatedAt: pastDate(25000),
    })
  );

  // Shared increments 2..15 alternating between Alice and Bob MUST succeed
  for (let count = 2; count <= 15; count++) {
    const useBob = count % 2 === 0;
    const ref = useBob ? bobLimitRef : aliceLimitRef;
    const actorUid = useBob ? BOB_UID : ALICE_UID;
    await assertSucceeds(
      ref.update({
        batchRefreshCount: count,
        lastTriggeredByUid: actorUid,
        updatedAt: pastDate(25000 - count * 500),
      })
    );
  }

  // 16th refresh MUST fail
  await assertFails(
    aliceLimitRef.update({
      batchRefreshCount: 16,
      lastTriggeredByUid: ALICE_UID,
      updatedAt: pastDate(500),
    })
  );

  // Deleting counter to reset cap MUST fail (even for admin)
  await assertFails(aliceLimitRef.delete());
});

test("Company member upsert flow: get() on non-existent docs succeeds, create via set(), then update via update()", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = pastDate(5000);

  await createCompanyAsUser(aliceDb, ALICE_UID, COMPANY_A_ID, COMPANY_A_CODE, "Apex Field Builders LLC");

  const co = aliceDb.collection("companies").doc(COMPANY_A_ID);

  // Non-existent estimate, template, and template item: get() must succeed with exists === false
  const estRef = co.collection("estimates").doc("est_1");
  const tplRef = co.collection("templates").doc("tpl_1");
  const tplItemRef = tplRef.collection("items").doc("tpli_1");

  const estSnapBefore = await assertSucceeds(estRef.get());
  if (estSnapBefore.exists) throw new Error("Expected est_1 not to exist before create");
  const tplSnapBefore = await assertSucceeds(tplRef.get());
  if (tplSnapBefore.exists) throw new Error("Expected tpl_1 not to exist before create");

  // Create via set() (what upsertPreservingCreatedAt now executes when !exists)
  await assertSucceeds(estRef.set(validEstimate(COMPANY_A_ID, ALICE_UID, 1, created)));
  await assertSucceeds(tplRef.set(validTemplate(COMPANY_A_ID, ALICE_UID, 1, created)));
  await assertSucceeds(tplItemRef.set(validTemplateItem(COMPANY_A_ID, ALICE_UID, 1, 1, created)));

  // Subsequent get() returns exists === true, and update() preserves immutable createdAt
  const estSnapAfter = await assertSucceeds(estRef.get());
  if (!estSnapAfter.exists) throw new Error("Expected est_1 to exist after create");
  await assertSucceeds(
    estRef.update({
      updatedByUid: ALICE_UID,
      projectTitle: "Updated Walkthrough",
      clientUpdatedAtMs: Date.now(),
      updatedAt: pastDate(500),
    })
  );
  await assertSucceeds(
    tplRef.update({
      updatedByUid: ALICE_UID,
      name: "Updated Deck Template",
      clientUpdatedAtMs: Date.now(),
      updatedAt: pastDate(500),
    })
  );
  await assertSucceeds(
    tplItemRef.update({
      updatedByUid: ALICE_UID,
      qty: 16,
      updatedAt: pastDate(500),
    })
  );
});

function validCompanyFinancial(companyId, updatedByUid, createdAt = pastDate(5000)) {
  return {
    companyId,
    recordType: "summary",
    title: "Company P&L & Overhead Summary",
    totalRevenue: 48500.0,
    totalMaterialCost: 22000.0,
    totalLaborCost: 14500.0,
    monthlyOverheadCost: 3200.0,
    totalNetProfit: 12000.0,
    profitMarginPct: 24.74,
    targetMarginPct: 25.0,
    jobCount: 6,
    lowMarginCount: 1,
    notes: "Truck insurance, warehouse rent, software",
    updatedByUid,
    createdAt,
    updatedAt: createdAt,
  };
}

test("Admin-only financials isolation: only company admins can read/write companies/{companyId}/financials", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const created = pastDate(5000);

  await createCompanyAsUser(aliceDb, ALICE_UID, COMPANY_A_ID, COMPANY_A_CODE, "Apex Field Builders LLC");
  await joinCompanyAsUser(bobDb, BOB_UID, COMPANY_A_ID, COMPANY_A_CODE);
  await createCompanyAsUser(charlieDb, CHARLIE_UID, COMPANY_B_ID, COMPANY_B_CODE, "Beacon Builders");

  const aliceFinRef = aliceDb.collection("companies").doc(COMPANY_A_ID).collection("financials").doc("pnl_summary");
  const bobFinRef = bobDb.collection("companies").doc(COMPANY_A_ID).collection("financials").doc("pnl_summary");
  const charlieFinRef = charlieDb.collection("companies").doc(COMPANY_A_ID).collection("financials").doc("pnl_summary");

  // Crew Member (Bob) CANNOT create, read, list, update, or delete financial records
  await assertFails(bobFinRef.set(validCompanyFinancial(COMPANY_A_ID, BOB_UID, created)));
  await assertFails(bobFinRef.get());
  await assertFails(bobDb.collection("companies").doc(COMPANY_A_ID).collection("financials").get());

  // Admin (Alice) CAN create, read, list, and update financial records
  await assertSucceeds(aliceFinRef.set(validCompanyFinancial(COMPANY_A_ID, ALICE_UID, created)));
  await assertSucceeds(aliceFinRef.get());
  await assertSucceeds(aliceDb.collection("companies").doc(COMPANY_A_ID).collection("financials").get());
  await assertSucceeds(
    aliceFinRef.update({
      monthlyOverheadCost: 3800.0,
      notes: "Added second work truck",
      updatedByUid: ALICE_UID,
      updatedAt: pastDate(1000),
    })
  );

  // Crew Member (Bob) & Other Company Admin (Charlie) are strictly DENIED
  await assertFails(bobFinRef.get());
  await assertFails(
    bobFinRef.update({
      monthlyOverheadCost: 0.0,
      updatedByUid: BOB_UID,
      updatedAt: pastDate(500),
    })
  );
  await assertFails(bobFinRef.delete());
  await assertFails(charlieFinRef.get());
  await assertFails(charlieDb.collection("companies").doc(COMPANY_A_ID).collection("financials").get());

  // Crew Member (Bob) CANNOT tamper with company profit markup percentages
  await assertFails(
    bobDb.collection("companies").doc(COMPANY_A_ID).update({
      materialMarkupPct: 0.0,
      updatedAt: pastDate(500),
    })
  );
  // Crew Member (Bob) CANNOT modify company settings, labor rates, or branding
  await assertFails(
    bobDb.collection("companies").doc(COMPANY_A_ID).update({
      contractorPhone: "555-0199",
      updatedAt: pastDate(500),
    })
  );
  await assertFails(
    bobDb.collection("companies").doc(COMPANY_A_ID).update({
      hourlyLaborRate: 50.0,
      updatedAt: pastDate(450),
    })
  );
  // Admin (Alice) CAN update company settings and labor rates
  await assertSucceeds(
    aliceDb.collection("companies").doc(COMPANY_A_ID).update({
      contractorPhone: "555-0199",
      hourlyLaborRate: 95.0,
      updatedAt: pastDate(400),
    })
  );
});

test("Admin role management: promote crew member to admin and demote back immediately updates financials access", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = pastDate(5000);

  await createCompanyAsUser(aliceDb, ALICE_UID, COMPANY_A_ID, COMPANY_A_CODE, "Apex Field Builders LLC");
  await joinCompanyAsUser(bobDb, BOB_UID, COMPANY_A_ID, COMPANY_A_CODE);

  const aliceFinRef = aliceDb.collection("companies").doc(COMPANY_A_ID).collection("financials").doc("pnl_summary");
  const bobFinRef = bobDb.collection("companies").doc(COMPANY_A_ID).collection("financials").doc("pnl_summary");
  await assertSucceeds(aliceFinRef.set(validCompanyFinancial(COMPANY_A_ID, ALICE_UID, created)));

  // Before promotion: Bob is denied financials
  await assertFails(bobFinRef.get());

  // Admin (Alice) promotes Bob to admin atomically
  const promoteBatch = aliceDb.batch();
  promoteBatch.update(aliceDb.collection("companies").doc(COMPANY_A_ID).collection("members").doc(BOB_UID), {
    role: "admin",
    updatedAt: pastDate(2000),
  });
  promoteBatch.update(aliceDb.collection("users").doc(BOB_UID), {
    role: "admin",
    updatedAt: pastDate(2000),
  });
  await assertSucceeds(promoteBatch.commit());

  // After promotion: Bob CAN read & update company financials
  await assertSucceeds(bobFinRef.get());
  await assertSucceeds(
    bobFinRef.update({
      targetMarginPct: 28.0,
      updatedByUid: BOB_UID,
      updatedAt: pastDate(1500),
    })
  );

  // Even as admin, Bob CANNOT demote or remove founding owner (Alice)
  const badDemoteOwner = bobDb.batch();
  badDemoteOwner.update(bobDb.collection("companies").doc(COMPANY_A_ID).collection("members").doc(ALICE_UID), {
    role: "member",
    updatedAt: pastDate(1000),
  });
  badDemoteOwner.update(bobDb.collection("users").doc(ALICE_UID), {
    role: "member",
    updatedAt: pastDate(1000),
  });
  await assertFails(badDemoteOwner.commit());

  // Founding admin (Alice) demotes Bob back to member atomically
  const demoteBatch = aliceDb.batch();
  demoteBatch.update(aliceDb.collection("companies").doc(COMPANY_A_ID).collection("members").doc(BOB_UID), {
    role: "member",
    updatedAt: pastDate(800),
  });
  demoteBatch.update(aliceDb.collection("users").doc(BOB_UID), {
    role: "member",
    updatedAt: pastDate(800),
  });
  await assertSucceeds(demoteBatch.commit());

  // Immediately after demotion: Bob loses financials access again
  await assertFails(bobFinRef.get());
});

function validJobReceipt(companyId, updatedByUid, localId = 1, estimateLocalId = 1, createdAt = pastDate(5000)) {
  return {
    companyId,
    updatedByUid,
    localId,
    estimateLocalId,
    vendorName: "Lowe's Home Improvement",
    receiptDate: "2026-11-19",
    totalAmount: 342.85,
    itemCount: 3,
    itemsSummary: "12x 2x8x12 PT Joist ($16.95), 2x Deck Screws ($34.50)",
    notes: "Deck framing run #1",
    loggedByName: "Bob Crew",
    clientUpdatedAtMs: Date.now(),
    createdAt,
    updatedAt: createdAt,
  };
}

test("Company-scoped job receipts: crew members and admins log/sync receipts while outsiders are blocked", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const created = pastDate(5000);

  await createCompanyAsUser(aliceDb, ALICE_UID, COMPANY_A_ID, COMPANY_A_CODE, "Apex Field Builders LLC");
  await joinCompanyAsUser(bobDb, BOB_UID, COMPANY_A_ID, COMPANY_A_CODE);
  await createCompanyAsUser(charlieDb, CHARLIE_UID, COMPANY_B_ID, COMPANY_B_CODE, "Beacon Builders");

  const bobRecRef = bobDb.collection("companies").doc(COMPANY_A_ID).collection("receipts").doc("rec_1");
  const aliceRecRef = aliceDb.collection("companies").doc(COMPANY_A_ID).collection("receipts").doc("rec_1");
  const charlieRecRef = charlieDb.collection("companies").doc(COMPANY_A_ID).collection("receipts").doc("rec_1");

  // Crew member (Bob) logs a material receipt against estimate 1
  await assertSucceeds(bobRecRef.set(validJobReceipt(COMPANY_A_ID, BOB_UID, 1, 1, created)));

  // Negative totalAmount MUST fail
  await assertFails(
    bobDb.collection("companies").doc(COMPANY_A_ID).collection("receipts").doc("rec_bad").set({
      ...validJobReceipt(COMPANY_A_ID, BOB_UID, 2, 1, created),
      totalAmount: -10.0,
    })
  );

  // Admin (Alice) reads, lists, and updates notes on Bob's receipt
  await assertSucceeds(aliceRecRef.get());
  await assertSucceeds(aliceDb.collection("companies").doc(COMPANY_A_ID).collection("receipts").get());
  await assertSucceeds(
    aliceRecRef.update({
      notes: "Verified against deck framing budget",
      updatedByUid: ALICE_UID,
      clientUpdatedAtMs: Date.now(),
      updatedAt: pastDate(1000),
    })
  );

  // Outsider (Charlie) CANNOT read, list, create, update, or delete Company A receipts
  await assertFails(charlieRecRef.get());
  await assertFails(charlieDb.collection("companies").doc(COMPANY_A_ID).collection("receipts").get());
  await assertFails(charlieRecRef.delete());

  // Admin can delete receipt
  await assertSucceeds(aliceRecRef.delete());
});

test("Estimate Scope Status & Last-Updated Attribution: valid transitions succeed, invalid scopeStatus & outsiders fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const created = pastDate(5000);

  await createCompanyAsUser(aliceDb, ALICE_UID, COMPANY_A_ID, COMPANY_A_CODE, "Apex Field Builders LLC");
  await joinCompanyAsUser(bobDb, BOB_UID, COMPANY_A_ID, COMPANY_A_CODE);
  await createCompanyAsUser(charlieDb, CHARLIE_UID, COMPANY_B_ID, COMPANY_B_CODE, "Beacon Builders");

  const aliceEstRef = aliceDb.collection("companies").doc(COMPANY_A_ID).collection("estimates").doc("est_scope_1");
  const bobEstRef = bobDb.collection("companies").doc(COMPANY_A_ID).collection("estimates").doc("est_scope_1");
  const charlieEstRef = charlieDb.collection("companies").doc(COMPANY_A_ID).collection("estimates").doc("est_scope_1");

  // Create with valid scopeStatus ("draft") and updatedByName
  await assertSucceeds(
    aliceEstRef.set({
      ...validEstimate(COMPANY_A_ID, ALICE_UID, 42, created),
      scopeStatus: "draft",
      updatedByName: "Alice Admin",
    })
  );

  // Admin transitions scopeStatus to "finalized" with attribution
  await assertSucceeds(
    aliceEstRef.update({
      scopeStatus: "finalized",
      updatedByUid: ALICE_UID,
      updatedByName: "Alice Admin",
      clientUpdatedAtMs: Date.now(),
      updatedAt: pastDate(2000),
    })
  );

  // Crew member (Bob) transitions scopeStatus to "in_progress" with attribution
  await assertSucceeds(
    bobEstRef.update({
      scopeStatus: "in_progress",
      updatedByUid: BOB_UID,
      updatedByName: "Bob Crew",
      clientUpdatedAtMs: Date.now(),
      updatedAt: pastDate(1000),
    })
  );

  // Invalid scopeStatus MUST fail on update and create
  await assertFails(
    bobEstRef.update({
      scopeStatus: "shipped_invalid",
      updatedByUid: BOB_UID,
      updatedByName: "Bob Crew",
      clientUpdatedAtMs: Date.now(),
      updatedAt: pastDate(500),
    })
  );
  await assertFails(
    aliceDb.collection("companies").doc(COMPANY_A_ID).collection("estimates").doc("est_scope_bad").set({
      ...validEstimate(COMPANY_A_ID, ALICE_UID, 43, created),
      scopeStatus: "unknown_status",
    })
  );

  // Overlong updatedByName (> 120 chars) MUST fail
  await assertFails(
    bobEstRef.update({
      updatedByName: "X".repeat(121),
      updatedByUid: BOB_UID,
      clientUpdatedAtMs: Date.now(),
      updatedAt: pastDate(400),
    })
  );

  // Outsider (Charlie) CANNOT read or update scopeStatus
  await assertFails(charlieEstRef.get());
  await assertFails(
    charlieEstRef.update({
      scopeStatus: "finalized",
      updatedByUid: CHARLIE_UID,
      updatedByName: "Charlie Outsider",
      clientUpdatedAtMs: Date.now(),
      updatedAt: pastDate(300),
    })
  );
});

function validApprovedScope(uid, lockedAtMs = Date.now() - 5000) {
  return {
    lockedAtMs,
    lockedByUid: uid,
    lockedByName: "Alice Admin",
    projectTitle: "Backyard Cedar Deck",
    clientName: "Jordan Miller",
    jobAddress: "1420 Oak Ridge Dr, Austin, TX",
    scopeNotes: "12x16 raised deck with stairs",
    quotedMaterialCost: 1850.0,
    quotedLaborHours: 16.0,
    quotedLaborCost: 1360.0,
    quotedPreTaxTotal: 3683.5,
    quotedTotal: 3859.0,
    itemCount: 1,
    items: [
      {
        category: "Decking",
        itemName: "5/4x6x12 PT Deck Board",
        qty: 34.0,
        billedQty: 37.4,
        unit: "board",
        wastePct: 10.0,
        unitMaterialCost: 13.75,
        laborHours: 7.5,
        matchedSkuCode: "DCK-54X6-12PT",
        lowesItemNumber: "142891",
        needsVerification: false,
        verificationNote: "",
      },
    ],
  };
}

function validActiveJob(companyId, uid, estimateLocalId = 1, createdAt = pastDate(5000)) {
  const wonAtMs = Date.now() - 5000;
  return {
    companyId,
    estimateLocalId,
    updatedByUid: uid,
    updatedByName: "Alice Admin",
    status: "won_in_progress",
    scopeStatus: "in_progress",
    projectTitle: "Backyard Cedar Deck",
    clientName: "Jordan Miller",
    jobAddress: "1420 Oak Ridge Dr, Austin, TX",
    scopeNotes: "12x16 raised deck with stairs",
    proposalScopeNarrative: "",
    wonAtMs,
    clientUpdatedAtMs: Date.now(),
    approved_scope: validApprovedScope(uid, wonAtMs),
    materialShoppingList: [
      {
        category: "Decking",
        itemName: "5/4x6x12 PT Deck Board",
        orderQty: 37.4,
        unit: "board",
        wastePct: 10.0,
        laborHours: 7.5,
        matchedSkuCode: "DCK-54X6-12PT",
        lowesItemNumber: "142891",
        needsVerification: false,
        verificationNote: "",
      },
    ],
    createdAt,
    updatedAt: createdAt,
  };
}

test("Convert Quote to Active Job (companies/{companyId}/jobs): locked approved_scope syncs to crew, blocks tampering & outsiders", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const created = pastDate(5000);

  await createCompanyAsUser(aliceDb, ALICE_UID, COMPANY_A_ID, COMPANY_A_CODE, "Apex Field Builders LLC");
  await joinCompanyAsUser(bobDb, BOB_UID, COMPANY_A_ID, COMPANY_A_CODE);
  await createCompanyAsUser(charlieDb, CHARLIE_UID, COMPANY_B_ID, COMPANY_B_CODE, "Beacon Builders");

  const aliceEstRef = aliceDb.collection("companies").doc(COMPANY_A_ID).collection("estimates").doc("est_77");
  const aliceJobRef = aliceDb.collection("companies").doc(COMPANY_A_ID).collection("jobs").doc("job_77");
  const bobJobRef = bobDb.collection("companies").doc(COMPANY_A_ID).collection("jobs").doc("job_77");
  const charlieJobRef = charlieDb.collection("companies").doc(COMPANY_A_ID).collection("jobs").doc("job_77");

  // 1. Estimate starts in Draft, moves to Proposal Sent, then locks approvedScopeJson on Won / In Progress
  await assertSucceeds(
    aliceEstRef.set({
      ...validEstimate(COMPANY_A_ID, ALICE_UID, 77, created),
      status: "draft",
      approvedScopeJson: "",
    })
  );
  await assertSucceeds(
    aliceEstRef.update({
      status: "proposal_sent",
      updatedByUid: ALICE_UID,
      clientUpdatedAtMs: Date.now(),
      updatedAt: pastDate(3000),
    })
  );
  const lockedJson = JSON.stringify(validApprovedScope(ALICE_UID));
  const lockedAt = Date.now() - 2500;
  await assertSucceeds(
    aliceEstRef.update({
      status: "won_in_progress",
      scopeStatus: "in_progress",
      approvedScopeJson: lockedJson,
      approvedAtMs: lockedAt,
      updatedByUid: ALICE_UID,
      clientUpdatedAtMs: Date.now(),
      updatedAt: pastDate(2000),
    })
  );

  // Tampering with locked approvedScopeJson on estimate MUST fail
  await assertFails(
    aliceEstRef.update({
      approvedScopeJson: "{\"tampered\":true}",
      updatedByUid: ALICE_UID,
      clientUpdatedAtMs: Date.now(),
      updatedAt: pastDate(1500),
    })
  );

  // 2. Publish active job to companies/{companyId}/jobs/job_77
  await assertSucceeds(aliceJobRef.set(validActiveJob(COMPANY_A_ID, ALICE_UID, 77, created)));

  // Crew member (Bob) can immediately read and list active company jobs & update status to completed
  await assertSucceeds(bobJobRef.get());
  await assertSucceeds(bobDb.collection("companies").doc(COMPANY_A_ID).collection("jobs").get());
  await assertSucceeds(
    bobJobRef.update({
      status: "completed",
      scopeStatus: "finalized",
      updatedByUid: BOB_UID,
      updatedByName: "Bob Crew",
      clientUpdatedAtMs: Date.now(),
      updatedAt: pastDate(1000),
    })
  );

  // Attempting to overwrite immutable approved_scope on active job MUST fail (even for admin!)
  await assertFails(
    aliceJobRef.update({
      approved_scope: { ...validApprovedScope(ALICE_UID), quotedTotal: 99999.0 },
      updatedByUid: ALICE_UID,
      updatedByName: "Alice Admin",
      clientUpdatedAtMs: Date.now(),
      updatedAt: pastDate(800),
    })
  );

  // Crew member (Bob) CANNOT delete an active job; Admin (Alice) CAN
  await assertFails(bobJobRef.delete());

  // Outsider (Charlie) CANNOT read, list, create, or delete Company A active jobs
  await assertFails(charlieJobRef.get());
  await assertFails(charlieDb.collection("companies").doc(COMPANY_A_ID).collection("jobs").get());
  await assertFails(charlieJobRef.delete());

  await assertSucceeds(aliceJobRef.delete());
});

function validChangeOrder(companyId, uid, localId = 1, estimateLocalId = 77, createdAt = pastDate(5000)) {
  return {
    companyId,
    updatedByUid: uid,
    localId,
    estimateLocalId,
    co_number: `CO-${localId}`,
    title: "Add Cedar Privacy Lattice Screen",
    reason_note: "Homeowner requested extra privacy along east railing",
    status: "pending_approval",
    items: [
      {
        category: "Decking",
        itemName: "4x8 Cedar Lattice Panel",
        qty: 3.0,
        unit: "panel",
        wastePct: 5.0,
        unitMaterialCost: 42.0,
        laborHours: 3.5,
        matchedSkuCode: "DCK-LAT-4X8",
        lowesItemNumber: "482190",
      },
    ],
    created_by: "Alice Admin",
    created_by_uid: uid,
    created_at_ms: Date.now() - 4000,
    clientUpdatedAtMs: Date.now() - 4000,
    createdAt,
    updatedAt: createdAt,
  };
}

test("Change Orders (companies/{companyId}/changeOrders): create, approve/unapprove toggle, immutability & tenant isolation", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const created = pastDate(5000);

  await createCompanyAsUser(aliceDb, ALICE_UID, COMPANY_A_ID, COMPANY_A_CODE, "Apex Field Builders LLC");
  await joinCompanyAsUser(bobDb, BOB_UID, COMPANY_A_ID, COMPANY_A_CODE);
  await createCompanyAsUser(charlieDb, CHARLIE_UID, COMPANY_B_ID, COMPANY_B_CODE, "Beacon Builders");

  const aliceCoRef = aliceDb.collection("companies").doc(COMPANY_A_ID).collection("changeOrders").doc("co_1");
  const bobCoRef = bobDb.collection("companies").doc(COMPANY_A_ID).collection("changeOrders").doc("co_1");
  const charlieCoRef = charlieDb.collection("companies").doc(COMPANY_A_ID).collection("changeOrders").doc("co_1");

  // 1. Admin creates CO-1 in pending_approval status
  await assertSucceeds(aliceCoRef.set(validChangeOrder(COMPANY_A_ID, ALICE_UID, 1, 77, created)));

  // 2. Crew member (Bob) reads and lists Company A change orders
  await assertSucceeds(bobCoRef.get());
  await assertSucceeds(bobDb.collection("companies").doc(COMPANY_A_ID).collection("changeOrders").get());

  // 3. Crew member (Bob) CANNOT approve CO-1; Admin (Alice) CAN approve with approved_at_ms
  await assertFails(
    bobCoRef.update({
      status: "approved",
      approved_at_ms: Date.now() - 2000,
      updatedByUid: BOB_UID,
      clientUpdatedAtMs: Date.now() - 2000,
      updatedAt: pastDate(2000),
    })
  );
  await assertSucceeds(
    aliceCoRef.update({
      status: "approved",
      approved_at_ms: Date.now() - 2000,
      updatedByUid: ALICE_UID,
      clientUpdatedAtMs: Date.now() - 2000,
      updatedAt: pastDate(2000),
    })
  );

  // 4. Admin toggles back to pending_approval and clears approved_at_ms
  await assertSucceeds(
    aliceCoRef.update({
      status: "pending_approval",
      approved_at_ms: null,
      updatedByUid: ALICE_UID,
      clientUpdatedAtMs: Date.now() - 1000,
      updatedAt: pastDate(1000),
    })
  );

  // 5. Reject invalid status value
  await assertFails(
    aliceCoRef.update({
      status: "auto_billed_invalid",
      updatedByUid: ALICE_UID,
      clientUpdatedAtMs: Date.now() - 500,
      updatedAt: pastDate(500),
    })
  );

  // 6. Reject tampering with immutable co_number
  await assertFails(
    aliceCoRef.update({
      co_number: "CO-999",
      updatedByUid: ALICE_UID,
      clientUpdatedAtMs: Date.now() - 400,
      updatedAt: pastDate(400),
    })
  );

  // 7. Reject outsider (Charlie from Company B) reading, listing, updating, or deleting Company A change orders
  await assertFails(charlieCoRef.get());
  await assertFails(charlieDb.collection("companies").doc(COMPANY_A_ID).collection("changeOrders").get());
  await assertFails(
    charlieCoRef.update({
      status: "approved",
      updatedByUid: CHARLIE_UID,
      clientUpdatedAtMs: Date.now() - 300,
      updatedAt: pastDate(300),
    })
  );
  await assertFails(charlieCoRef.delete());

  // 8. Crew member (Bob) CANNOT delete a change order; Admin (Alice) CAN
  await assertFails(bobCoRef.delete());
  await assertSucceeds(aliceCoRef.delete());
});

test("14. Company jobPhotos enforce company isolation, valid Storage paths, and crew caption collaboration", async () => {
  const created = pastDate(10000);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("users").doc(ALICE_UID).set(validUserProfile(ALICE_UID, COMPANY_A_ID, "admin", created));
    await db.collection("users").doc(BOB_UID).set(validUserProfile(BOB_UID, COMPANY_A_ID, "member", created));
    await db.collection("users").doc(CHARLIE_UID).set(validUserProfile(CHARLIE_UID, COMPANY_B_ID, "admin", created));
    await db.collection("companies").doc(COMPANY_A_ID).set(validCompany(COMPANY_A_ID, ALICE_UID, COMPANY_A_CODE, "Apex Field Builders LLC", created));
    await db.collection("companies").doc(COMPANY_A_ID).collection("members").doc(ALICE_UID).set(validMember(ALICE_UID, COMPANY_A_ID, "admin", COMPANY_A_CODE, created));
    await db.collection("companies").doc(COMPANY_A_ID).collection("members").doc(BOB_UID).set(validMember(BOB_UID, COMPANY_A_ID, "member", COMPANY_A_CODE, created));
    await db.collection("companies").doc(COMPANY_B_ID).set(validCompany(COMPANY_B_ID, CHARLIE_UID, COMPANY_B_CODE, "Rival Co", created));
    await db.collection("companies").doc(COMPANY_B_ID).collection("members").doc(CHARLIE_UID).set(validMember(CHARLIE_UID, COMPANY_B_ID, "admin", COMPANY_B_CODE, created));
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();

  const photoId = "pho_abc123def456";
  const validPhotoPayload = {
    companyId: COMPANY_A_ID,
    photoId,
    updatedByUid: BOB_UID,
    estimateLocalId: 77,
    lineItemLocalId: 12,
    lineItemName: "Cedar Deck Ledger Board",
    category: "issue",
    caption: "Existing ledger rot behind deck",
    storagePath: `companies/${COMPANY_A_ID}/jobs/job_77/photos/${photoId}.jpg`,
    downloadUrl: "https://firebasestorage.googleapis.com/v0/b/demo/o/photo.jpg?alt=media",
    thumbnailBase64: "dGVzdA==",
    widthPx: 1200,
    heightPx: 900,
    sizeBytes: 184320,
    uploadedByUid: BOB_UID,
    uploadedByName: "Bob Crew",
    takenAtMs: Date.now() - 5000,
    sortOrder: 0,
    syncStatus: "synced",
    createdAt: created,
    updatedAt: created,
  };

  const bobPhotoRef = bobDb.collection("companies").doc(COMPANY_A_ID).collection("jobPhotos").doc(photoId);
  const alicePhotoRef = aliceDb.collection("companies").doc(COMPANY_A_ID).collection("jobPhotos").doc(photoId);
  const charliePhotoRef = charlieDb.collection("companies").doc(COMPANY_A_ID).collection("jobPhotos").doc(photoId);

  // 1. Crew member (Bob) creates a job-site line-item photo with valid company Storage path
  await assertSucceeds(bobPhotoRef.set(validPhotoPayload));

  // 2. Estimator/Admin (Alice) reads, lists, and edits the photo caption
  await assertSucceeds(alicePhotoRef.get());
  await assertSucceeds(aliceDb.collection("companies").doc(COMPANY_A_ID).collection("jobPhotos").get());
  await assertSucceeds(
    alicePhotoRef.update({
      caption: "Existing ledger rot behind deck — needs full replacement",
      category: "issue",
      updatedByUid: ALICE_UID,
      updatedAt: pastDate(2000),
    })
  );

  // 3. Reject cross-company Storage path spoofing
  await assertFails(
    bobDb.collection("companies").doc(COMPANY_A_ID).collection("jobPhotos").doc("pho_spoof").set({
      ...validPhotoPayload,
      photoId: "pho_spoof",
      storagePath: `companies/${COMPANY_B_ID}/jobs/job_77/photos/pho_spoof.jpg`,
    })
  );

  // 4. Reject tampering with immutable uploader attribution or storagePath
  await assertFails(
    alicePhotoRef.update({
      uploadedByName: "Someone Else",
      updatedByUid: ALICE_UID,
      updatedAt: pastDate(1000),
    })
  );

  // 5. Reject outsider (Charlie from Company B) reading, listing, updating, or deleting Company A photos
  await assertFails(charliePhotoRef.get());
  await assertFails(charlieDb.collection("companies").doc(COMPANY_A_ID).collection("jobPhotos").get());
  await assertFails(
    charliePhotoRef.update({
      caption: "Hacked caption",
      updatedByUid: CHARLIE_UID,
      updatedAt: pastDate(500),
    })
  );
  await assertFails(charliePhotoRef.delete());

  // 6. Company member can delete a job photo
  await assertSucceeds(alicePhotoRef.delete());
});

test("15. Job Milestones & Inspection Checklist syncs audit trail across company estimates and active jobs, blocking oversized lists & outsiders", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const created = pastDate(10000);

  await createCompanyAsUser(aliceDb, ALICE_UID, COMPANY_A_ID, COMPANY_A_CODE, "Apex Field Builders LLC");
  await joinCompanyAsUser(bobDb, BOB_UID, COMPANY_A_ID, COMPANY_A_CODE);
  await createCompanyAsUser(charlieDb, CHARLIE_UID, COMPANY_B_ID, COMPANY_B_CODE, "Rival Co");

  const now = Date.now() - 2000;
  const initialChecklist = [
    {
      id: "default_site_measurements",
      title: "Site Measurements & Photos Verified",
      status: "completed",
      isCustom: false,
      completedByUid: ALICE_UID,
      completedByName: "Alice Admin",
      completedAtMs: now,
      note: "",
    },
    {
      id: "default_permit_pulled",
      title: "Permit Pulled (if required)",
      status: "na",
      isCustom: false,
      completedByUid: ALICE_UID,
      completedByName: "Alice Admin",
      completedAtMs: now,
      note: "Repair under threshold",
    },
  ];

  const aliceEstRef = aliceDb.collection("companies").doc(COMPANY_A_ID).collection("estimates").doc("est_88");
  const bobEstRef = bobDb.collection("companies").doc(COMPANY_A_ID).collection("estimates").doc("est_88");
  const aliceJobRef = aliceDb.collection("companies").doc(COMPANY_A_ID).collection("jobs").doc("job_88");
  const bobJobRef = bobDb.collection("companies").doc(COMPANY_A_ID).collection("jobs").doc("job_88");
  const charlieJobRef = charlieDb.collection("companies").doc(COMPANY_A_ID).collection("jobs").doc("job_88");

  // 1. Admin creates estimate and active job with checklistItems + audit trail
  await assertSucceeds(
    aliceEstRef.set({
      ...validEstimate(COMPANY_A_ID, ALICE_UID, 88, created),
      checklistJson: JSON.stringify(initialChecklist),
      checklistItems: initialChecklist,
    })
  );
  await assertSucceeds(
    aliceJobRef.set({
      ...validActiveJob(COMPANY_A_ID, ALICE_UID, 88, created),
      checklistItems: initialChecklist,
    })
  );

  // 2. Crew member (Bob) checks off a custom milestone on both estimate and active job
  const updatedChecklist = [
    ...initialChecklist,
    {
      id: "custom_rough_elec",
      title: "Rough-In Inspection Passed",
      status: "completed",
      isCustom: false,
      completedByUid: BOB_UID,
      completedByName: "Bob Crew",
      completedAtMs: Date.now() - 1000,
      note: "Passed by City Inspector",
    },
  ];
  await assertSucceeds(
    bobEstRef.update({
      checklistJson: JSON.stringify(updatedChecklist),
      checklistItems: updatedChecklist,
      updatedByUid: BOB_UID,
      updatedByName: "Bob Crew",
      clientUpdatedAtMs: Date.now() - 1000,
      updatedAt: pastDate(1000),
    })
  );
  await assertSucceeds(
    bobJobRef.update({
      checklistItems: updatedChecklist,
      updatedByUid: BOB_UID,
      updatedByName: "Bob Crew",
      clientUpdatedAtMs: Date.now() - 1000,
      updatedAt: pastDate(1000),
    })
  );

  // 3. Reject oversized checklistItems (> 50 items)
  const oversizedChecklist = Array.from({ length: 51 }, (_, idx) => ({
    id: `custom_${idx}`,
    title: `Step ${idx}`,
    status: "pending",
    isCustom: true,
    completedByUid: "",
    completedByName: "",
    note: "",
  }));
  await assertFails(
    bobJobRef.update({
      checklistItems: oversizedChecklist,
      updatedByUid: BOB_UID,
      updatedByName: "Bob Crew",
      clientUpdatedAtMs: Date.now() - 500,
      updatedAt: pastDate(500),
    })
  );

  // 4. Reject outsider (Charlie) updating Company A checklist
  await assertFails(
    charlieJobRef.update({
      checklistItems: updatedChecklist,
      updatedByUid: CHARLIE_UID,
      updatedByName: "Charlie Rival",
      clientUpdatedAtMs: Date.now() - 400,
      updatedAt: pastDate(400),
    })
  );
});

test("16. Price Book companies/{companyId}/price_book supports uppercase SKU doc IDs with { merge: true } and lowes_item_number normalization", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const created = pastDate(8000);

  await createCompanyAsUser(aliceDb, ALICE_UID, COMPANY_A_ID, COMPANY_A_CODE, "Apex Field Builders LLC");
  await joinCompanyAsUser(bobDb, BOB_UID, COMPANY_A_ID, COMPANY_A_CODE);
  await createCompanyAsUser(charlieDb, CHARLIE_UID, COMPANY_B_ID, COMPANY_B_CODE, "Rival Contractors");

  const priceBookCol = (db) => db.collection("companies").doc(COMPANY_A_ID).collection("price_book");

  // 1. Create using lowes_item_number as doc ID (preserving leading zeros) AND custom fallback ID (CUSTOM-XXXX)
  await assertSucceeds(
    priceBookCol(aliceDb).doc("00006014").set(
      validPriceBookItem(COMPANY_A_ID, ALICE_UID, "00006014", created),
      { merge: true }
    )
  );
  await assertSucceeds(
    priceBookCol(aliceDb).doc("CUSTOM-4F2A").set(
      validPriceBookItem(COMPANY_A_ID, ALICE_UID, "CUSTOM-4F2A", created),
      { merge: true }
    )
  );

  // 2. Reject doc ID mismatch on create (lowes_item_number MUST equal itemDocId)
  await assertFails(
    priceBookCol(aliceDb).doc("00006014").set(
      validPriceBookItem(COMPANY_A_ID, ALICE_UID, "99999999", created),
      { merge: true }
    )
  );

  // 3. Seed a legacy doc (bypassing rules) that stored skuCode + lowesItemNumber without lowes_item_number
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore()
      .collection("companies").doc(COMPANY_A_ID)
      .collection("price_book").doc("PLY-34-CDX")
      .set({
        companyId: COMPANY_A_ID,
        skuCode: "PLY-34-CDX",
        itemName: "3/4 CDX Plywood",
        category: "Framing",
        unit: "sheet",
        unit_price: 42.5,
        lowesItemNumber: "12212",
        defaultLaborHrs: 0.4,
        last_updated: created,
        lastUpdatedMs: Date.now() - 8000,
        sourceNote: "Legacy Import",
        updatedByUid: ALICE_UID,
        updatedAt: created,
      });
  });

  // 4. Crew member (Bob) normalizes the legacy doc via { merge: true } writing canonical lowes_item_number
  await assertSucceeds(
    priceBookCol(bobDb).doc("PLY-34-CDX").set(
      {
        companyId: COMPANY_A_ID,
        itemName: "3/4 in. x 4x8 CDX Plywood",
        category: "Framing",
        unit: "sheet",
        unit_price: 44.0,
        lowes_item_number: "00012212",
        defaultLaborHrs: 0.4,
        last_updated: pastDate(1000),
        lastUpdatedMs: Date.now(),
        sourceNote: "CSV Import",
        updatedByUid: BOB_UID,
        createdAt: pastDate(1000),
        updatedAt: pastDate(1000),
      },
      { merge: true }
    )
  );

  // 5. Reject unknown/legacy key writes on create (must NOT write lowesItemNumber or skuCode on new docs)
  await assertFails(
    priceBookCol(aliceDb).doc("00099999").set(
      {
        ...validPriceBookItem(COMPANY_A_ID, ALICE_UID, "00099999", created),
        lowesItemNumber: "00099999",
      },
      { merge: true }
    )
  );
  await assertFails(
    priceBookCol(aliceDb).doc("00088888").set(
      {
        ...validPriceBookItem(COMPANY_A_ID, ALICE_UID, "00088888", created),
        skuCode: "LEGACY-SKU",
      },
      { merge: true }
    )
  );

  // 6. Reject outsider (Charlie) writing to Company A price_book
  await assertFails(
    priceBookCol(charlieDb).doc("00006014").set(
      validPriceBookItem(COMPANY_A_ID, CHARLIE_UID, "00006014", pastDate(500)),
      { merge: true }
    )
  );
});

test("17. Hub scheduled_date on estimates and active jobs: set, update, clear, reject negative values & outsiders", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const created = pastDate(8000);
  const scheduledTargetMs = Date.now() + 3 * 24 * 60 * 60 * 1000;
  const rescheduledTargetMs = Date.now() + 7 * 24 * 60 * 60 * 1000;

  await createCompanyAsUser(aliceDb, ALICE_UID, COMPANY_A_ID, COMPANY_A_CODE, "Apex Field Builders LLC");
  await joinCompanyAsUser(bobDb, BOB_UID, COMPANY_A_ID, COMPANY_A_CODE);
  await createCompanyAsUser(charlieDb, CHARLIE_UID, COMPANY_B_ID, COMPANY_B_CODE, "Rival Contractors");

  const aliceEstRef = aliceDb.collection("companies").doc(COMPANY_A_ID).collection("estimates").doc("est_sched_99");
  const bobEstRef = bobDb.collection("companies").doc(COMPANY_A_ID).collection("estimates").doc("est_sched_99");
  const aliceJobRef = aliceDb.collection("companies").doc(COMPANY_A_ID).collection("jobs").doc("job_sched_99");
  const bobJobRef = bobDb.collection("companies").doc(COMPANY_A_ID).collection("jobs").doc("job_sched_99");
  const charlieJobRef = charlieDb.collection("companies").doc(COMPANY_A_ID).collection("jobs").doc("job_sched_99");

  // 1. Create estimate and active job with valid scheduled_date
  await assertSucceeds(
    aliceEstRef.set({
      ...validEstimate(COMPANY_A_ID, ALICE_UID, 99, created),
      status: "won_in_progress",
      scheduled_date: scheduledTargetMs,
    })
  );
  await assertSucceeds(
    aliceJobRef.set({
      ...validActiveJob(COMPANY_A_ID, ALICE_UID, 99, created),
      scheduled_date: scheduledTargetMs,
    })
  );

  // 2. Crew member (Bob) updates scheduled_date on both estimate and active job
  await assertSucceeds(
    bobEstRef.update({
      scheduled_date: rescheduledTargetMs,
      updatedByUid: BOB_UID,
      updatedByName: "Bob Crew",
      clientUpdatedAtMs: Date.now() - 1000,
      updatedAt: pastDate(1000),
    })
  );
  await assertSucceeds(
    bobJobRef.update({
      scheduled_date: rescheduledTargetMs,
      updatedByUid: BOB_UID,
      updatedByName: "Bob Crew",
      clientUpdatedAtMs: Date.now() - 1000,
      updatedAt: pastDate(1000),
    })
  );

  // 3. Clearing scheduled_date via null or FieldValue.delete() succeeds
  await assertSucceeds(
    aliceEstRef.update({
      scheduled_date: null,
      updatedByUid: ALICE_UID,
      clientUpdatedAtMs: Date.now() - 800,
      updatedAt: pastDate(800),
    })
  );
  await assertSucceeds(
    aliceJobRef.update({
      scheduled_date: null,
      updatedByUid: ALICE_UID,
      clientUpdatedAtMs: Date.now() - 800,
      updatedAt: pastDate(800),
    })
  );

  // 4. Reject negative scheduled_date on estimates and jobs
  await assertFails(
    aliceEstRef.update({
      scheduled_date: -5000,
      updatedByUid: ALICE_UID,
      clientUpdatedAtMs: Date.now() - 500,
      updatedAt: pastDate(500),
    })
  );
  await assertFails(
    aliceJobRef.update({
      scheduled_date: -1,
      updatedByUid: ALICE_UID,
      clientUpdatedAtMs: Date.now() - 500,
      updatedAt: pastDate(500),
    })
  );

  // 5. Reject outsider (Charlie) modifying Company A job scheduled_date
  await assertFails(
    charlieJobRef.update({
      scheduled_date: rescheduledTargetMs,
      updatedByUid: CHARLIE_UID,
      clientUpdatedAtMs: Date.now() - 400,
      updatedAt: pastDate(400),
    })
  );
});

// 18. Admin-only deletion across all collections + Crew Change Order Request -> Admin Review & Approval workflow
test("Admin-only delete enforcement across all collections and Crew Change Order Request -> Admin execution flow", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = pastDate(8000);

  await createCompanyAsUser(aliceDb, ALICE_UID, COMPANY_A_ID, COMPANY_A_CODE, "Apex Field Builders LLC");
  await joinCompanyAsUser(bobDb, BOB_UID, COMPANY_A_ID, COMPANY_A_CODE);

  // Seed one document in every deletable company collection as Admin (Alice)
  const estId = "est_del_1";
  const itemId = "item_del_1";
  const clientId = "cli_del_1";
  const priceBookItemId = "00550123";
  const tplId = "tpl_del_1";
  const tplItemId = "titem_del_1";
  const receiptId = "rec_del_1";
  const jobId = "job_del_1";
  const photoId = "pho_del_1";

  const compA = (db) => db.collection("companies").doc(COMPANY_A_ID);

  await assertSucceeds(compA(aliceDb).collection("estimates").doc(estId).set(validEstimate(COMPANY_A_ID, ALICE_UID, 1, created)));
  await assertSucceeds(
    compA(aliceDb).collection("estimates").doc(estId).collection("lineItems").doc(itemId)
      .set(validLineItem(COMPANY_A_ID, ALICE_UID, 1, 10, created))
  );
  await assertSucceeds(compA(aliceDb).collection("clients").doc(clientId).set(validClient(COMPANY_A_ID, ALICE_UID, 1, created)));
  await assertSucceeds(compA(aliceDb).collection("price_book").doc(priceBookItemId).set(validPriceBookItem(COMPANY_A_ID, ALICE_UID, priceBookItemId, created)));
  await assertSucceeds(compA(aliceDb).collection("templates").doc(tplId).set(validTemplate(COMPANY_A_ID, ALICE_UID, 1, created)));
  await assertSucceeds(
    compA(aliceDb).collection("templates").doc(tplId).collection("items").doc(tplItemId)
      .set(validTemplateItem(COMPANY_A_ID, ALICE_UID, 1, 5, created))
  );
  await assertSucceeds(compA(aliceDb).collection("receipts").doc(receiptId).set(validJobReceipt(COMPANY_A_ID, ALICE_UID, 1, 1, created)));
  await assertSucceeds(compA(aliceDb).collection("jobs").doc(jobId).set(validActiveJob(COMPANY_A_ID, ALICE_UID, 1, created)));
  await assertSucceeds(
    compA(bobDb).collection("jobPhotos").doc(photoId).set({
      companyId: COMPANY_A_ID,
      photoId,
      updatedByUid: BOB_UID,
      estimateLocalId: 1,
      lineItemLocalId: 10,
      lineItemName: "Ledger Board",
      category: "issue",
      caption: "Rotted rim joist discovered during demo",
      storagePath: `companies/${COMPANY_A_ID}/jobs/${jobId}/photos/${photoId}.jpg`,
      downloadUrl: "https://firebasestorage.googleapis.com/v0/b/demo/o/pho_del_1.jpg?alt=media",
      thumbnailBase64: "dGVzdA==",
      widthPx: 1200,
      heightPx: 900,
      sizeBytes: 120000,
      uploadedByUid: BOB_UID,
      uploadedByName: "Bob Crew",
      takenAtMs: Date.now() - 6000,
      sortOrder: 0,
      syncStatus: "synced",
      createdAt: created,
      updatedAt: created,
    })
  );

  // 1. Crew Member (Bob) is DENIED deleting any company entity (even his own uploaded photo)
  await assertFails(compA(bobDb).collection("estimates").doc(estId).delete());
  await assertFails(compA(bobDb).collection("estimates").doc(estId).collection("lineItems").doc(itemId).delete());
  await assertFails(compA(bobDb).collection("clients").doc(clientId).delete());
  await assertFails(compA(bobDb).collection("price_book").doc(priceBookItemId).delete());
  await assertFails(compA(bobDb).collection("templates").doc(tplId).delete());
  await assertFails(compA(bobDb).collection("templates").doc(tplId).collection("items").doc(tplItemId).delete());
  await assertFails(compA(bobDb).collection("receipts").doc(receiptId).delete());
  await assertFails(compA(bobDb).collection("jobs").doc(jobId).delete());
  await assertFails(compA(bobDb).collection("jobPhotos").doc(photoId).delete());

  // 2. Crew Change Order Request -> Admin Review & Execution Flow
  const coReqId = "co_req_crew_1";
  const bobCoRef = compA(bobDb).collection("changeOrders").doc(coReqId);
  const aliceCoRef = compA(aliceDb).collection("changeOrders").doc(coReqId);

  const crewCoRequest = {
    companyId: COMPANY_A_ID,
    updatedByUid: BOB_UID,
    localId: 50,
    estimateLocalId: 1,
    co_number: "CO-1",
    title: "Replace rotted rim joist",
    reason_note: "Found hidden water damage behind ledger; see attached site photo",
    status: "pending_approval",
    items: [],
    photo_ids: [photoId],
    created_by: "Bob Crew",
    created_by_uid: BOB_UID,
    created_at_ms: Date.now() - 5000,
    clientUpdatedAtMs: Date.now() - 5000,
    createdAt: created,
    updatedAt: created,
  };

  // 2a. Crew CANNOT create an already-approved change order directly
  await assertFails(
    bobCoRef.set({
      ...crewCoRequest,
      status: "approved",
      approved_at_ms: Date.now() - 4000,
    })
  );

  // 2b. Crew CAN submit a Pending Approval Change Order Request with site photo_ids and optional empty items
  await assertSucceeds(bobCoRef.set(crewCoRequest));

  // 2b2. Crew CANNOT decline their own request; an Admin CAN say no, and crew can't edit it after that
  const decline = (uid) => ({ status: "declined", approved_at_ms: null, updatedByUid: uid, clientUpdatedAtMs: Date.now() - 3500, updatedAt: pastDate(3500) });
  await assertFails(bobCoRef.update(decline(BOB_UID)));
  await assertSucceeds(aliceCoRef.update(decline(ALICE_UID)));
  await assertFails(bobCoRef.update({ reason_note: "Please?", updatedByUid: BOB_UID, clientUpdatedAtMs: Date.now() - 3400, updatedAt: pastDate(3400) }));
  await assertSucceeds(aliceCoRef.update({ ...decline(ALICE_UID), status: "pending_approval" }));

  // 2c. Crew CAN refine their own still-pending request keeping status = pending_approval
  await assertSucceeds(
    bobCoRef.update({
      reason_note: "Found 8ft of rot behind ledger; need two 2x10 PT boards",
      photo_ids: [photoId],
      updatedByUid: BOB_UID,
      clientUpdatedAtMs: Date.now() - 3500,
      updatedAt: pastDate(3500),
    })
  );

  // 2d. Crew CANNOT self-approve their own Change Order Request
  await assertFails(
    bobCoRef.update({
      status: "approved",
      approved_at_ms: Date.now() - 3000,
      updatedByUid: BOB_UID,
      clientUpdatedAtMs: Date.now() - 3000,
      updatedAt: pastDate(3000),
    })
  );

  // 2e. Admin reviews, attaches priced items & labor, and approves the Change Order
  await assertSucceeds(
    aliceCoRef.update({
      items: [
        {
          category: "Framing",
          itemName: "2x10x12 PT Rim Joist",
          qty: 2,
          unit: "board",
          wastePct: 10,
          unitMaterialCost: 26.5,
          laborHours: 3.0,
          matchedSkuCode: "FRM-2X10-12PT",
          lowesItemNumber: "304112",
        },
      ],
      status: "approved",
      approved_at_ms: Date.now() - 2000,
      updatedByUid: ALICE_UID,
      clientUpdatedAtMs: Date.now() - 2000,
      updatedAt: pastDate(2000),
    })
  );

  // 2f. Once approved, Crew CANNOT modify or delete the approved Change Order
  await assertFails(
    bobCoRef.update({
      reason_note: "Post-approval tamper attempt",
      updatedByUid: BOB_UID,
      clientUpdatedAtMs: Date.now() - 1500,
      updatedAt: pastDate(1500),
    })
  );
  await assertFails(bobCoRef.delete());

  // 3. Admin (Alice) CAN delete across all company collections
  await assertSucceeds(aliceCoRef.delete());
  await assertSucceeds(compA(aliceDb).collection("jobPhotos").doc(photoId).delete());
  await assertSucceeds(compA(aliceDb).collection("jobs").doc(jobId).delete());
  await assertSucceeds(compA(aliceDb).collection("receipts").doc(receiptId).delete());
  await assertSucceeds(compA(aliceDb).collection("templates").doc(tplId).collection("items").doc(tplItemId).delete());
  await assertSucceeds(compA(aliceDb).collection("templates").doc(tplId).delete());
  await assertSucceeds(compA(aliceDb).collection("price_book").doc(priceBookItemId).delete());
  await assertSucceeds(compA(aliceDb).collection("clients").doc(clientId).delete());
  await assertSucceeds(compA(aliceDb).collection("estimates").doc(estId).collection("lineItems").doc(itemId).delete());
  await assertSucceeds(compA(aliceDb).collection("estimates").doc(estId).delete());
});

test("Business Info & Settings: admin updates full contractor profile + logo, crew reads read-only, oversized logo rejected", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();

  await createCompanyAsUser(aliceDb, ALICE_UID, COMPANY_A_ID, COMPANY_A_CODE, "PPM Construction LLC");
  await joinCompanyAsUser(bobDb, BOB_UID, COMPANY_A_ID, COMPANY_A_CODE);

  const aliceCompanyRef = aliceDb.collection("companies").doc(COMPANY_A_ID);
  const bobCompanyRef = bobDb.collection("companies").doc(COMPANY_A_ID);

  const compactLogoDataUrl = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=";

  // 1. Admin CAN update full business profile + multi-state licenses + compact logo data URL
  await assertSucceeds(
    aliceCompanyRef.update({
      name: "PPM Construction LLC",
      contractorPhone: "+1 (240) 284-2465",
      contractorEmail: "office@ppmconstruction.com",
      contractorAddress: "1240 Builders Way, Suite B",
      contractorCity: "Frederick",
      contractorState: "MD",
      contractorZip: "21701",
      contractorLicenses: ["MHIC 137356", "MD 118502", "PA PA161294", "WV WV060862"],
      contractorWebsite: "https://ppmconstruction.com",
      contractorLogoDataUrl: compactLogoDataUrl,
      updatedAt: pastDate(2000),
    })
  );

  // 2. Crew Member CAN read the saved business contact & credentials card
  const bobSnap = await assertSucceeds(bobCompanyRef.get());
  const data = bobSnap.data();
  if (!data || data.contractorZip !== "21701" || data.contractorLogoDataUrl !== compactLogoDataUrl) {
    throw new Error("Expected crew read to see updated business profile and logo");
  }

  // 3. Crew Member CANNOT edit business profile fields or logo
  await assertFails(
    bobCompanyRef.update({
      contractorZip: "90210",
      contractorWebsite: "https://evil.example",
      updatedAt: pastDate(1500),
    })
  );
  await assertFails(
    bobCompanyRef.update({
      contractorLogoDataUrl: "",
      updatedAt: pastDate(1400),
    })
  );

  // 4. Oversized logo (>250,000 chars) is rejected even for Admin
  const oversizedLogo = "data:image/jpeg;base64," + "A".repeat(255000);
  await assertFails(
    aliceCompanyRef.update({
      contractorLogoDataUrl: oversizedLogo,
      updatedAt: pastDate(1000),
    })
  );

  // 5. Admin CAN clear the company logo cleanly
  await assertSucceeds(
    aliceCompanyRef.update({
      contractorLogoDataUrl: "",
      updatedAt: pastDate(500),
    })
  );
});

function validPrivateAiConfig(companyId, updatedByUid, customApiKey, createdAt = pastDate(5000)) {
  return {
    companyId,
    customApiKey,
    keyHintLast4: customApiKey.slice(-4),
    lastTestStatus: "untested",
    lastTestMessage: "",
    updatedByUid,
    createdAt,
    updatedAt: createdAt,
  };
}

test("Admin-only private/ai_config BYOK isolation: only company admins can manage custom Gemini API keys", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const created = pastDate(5000);

  await createCompanyAsUser(aliceDb, ALICE_UID, COMPANY_A_ID, COMPANY_A_CODE, "Apex Field Builders LLC");
  await joinCompanyAsUser(bobDb, BOB_UID, COMPANY_A_ID, COMPANY_A_CODE);
  await createCompanyAsUser(charlieDb, CHARLIE_UID, COMPANY_B_ID, COMPANY_B_CODE, "Beacon Builders");

  const aliceCfgRef = aliceDb.collection("companies").doc(COMPANY_A_ID).collection("private").doc("ai_config");
  const bobCfgRef = bobDb.collection("companies").doc(COMPANY_A_ID).collection("private").doc("ai_config");
  const charlieCfgRef = charlieDb.collection("companies").doc(COMPANY_A_ID).collection("private").doc("ai_config");
  const unauthCfgRef = unauthDb.collection("companies").doc(COMPANY_A_ID).collection("private").doc("ai_config");

  const sampleAqKey = "AQ.Ab8RN6TestSampleKey9988";
  const sampleAizaKey = "AIzaSyTestSampleKey1234567890ABCD";

  // Unauthenticated, Crew Member (Bob), and Other Company Admin (Charlie) are denied
  await assertFails(unauthCfgRef.get());
  await assertFails(bobCfgRef.get());
  await assertFails(bobCfgRef.set(validPrivateAiConfig(COMPANY_A_ID, BOB_UID, sampleAqKey, created)));
  await assertFails(charlieCfgRef.get());
  await assertFails(charlieCfgRef.set(validPrivateAiConfig(COMPANY_A_ID, CHARLIE_UID, sampleAqKey, created)));

  // Invalid prefix or arbitrary doc ID is rejected even for Admin
  await assertFails(aliceCfgRef.set(validPrivateAiConfig(COMPANY_A_ID, ALICE_UID, "sk-invalid-key-1234", created)));
  await assertFails(
    aliceDb
      .collection("companies")
      .doc(COMPANY_A_ID)
      .collection("private")
      .doc("other_doc")
      .set(validPrivateAiConfig(COMPANY_A_ID, ALICE_UID, sampleAqKey, created))
  );

  // Admin (Alice) CAN create & read ai_config with AQ. key
  await assertSucceeds(aliceCfgRef.set(validPrivateAiConfig(COMPANY_A_ID, ALICE_UID, sampleAqKey, created)));
  const snap = await assertSucceeds(aliceCfgRef.get());
  if (!snap.exists || snap.data().keyHintLast4 !== "9988") {
    throw new Error("Expected admin read of ai_config to return saved AQ. key metadata");
  }

  // Listing /private collection is denied even for Admin (no enumeration)
  await assertFails(aliceDb.collection("companies").doc(COMPANY_A_ID).collection("private").get());

  // Admin (Alice) CAN update to AIza key + record test result
  await assertSucceeds(
    aliceCfgRef.update({
      customApiKey: sampleAizaKey,
      keyHintLast4: "ABCD",
      lastTestStatus: "connected",
      lastTestMessage: "Connected (200 OK) • gemini-3.8-flash",
      lastTestedAtMs: Date.now(),
      updatedByUid: ALICE_UID,
      updatedAt: pastDate(1000),
    })
  );

  // Crew Member (Bob) & Other Company Admin (Charlie) still CANNOT read, update, or delete
  await assertFails(bobCfgRef.get());
  await assertFails(bobCfgRef.update({ lastTestStatus: "error", updatedByUid: BOB_UID, updatedAt: pastDate(500) }));
  await assertFails(bobCfgRef.delete());
  await assertFails(charlieCfgRef.get());
  await assertFails(charlieCfgRef.delete());

  // Admin (Alice) CAN delete ai_config (Clear / Use Default)
  await assertSucceeds(aliceCfgRef.delete());
});

async function seedCompanyAAndMemberBob() {
  const db = (uid) => testEnv.authenticatedContext(uid).firestore();
  await createCompanyAsUser(db(ALICE_UID), ALICE_UID, COMPANY_A_ID, COMPANY_A_CODE, "Apex Field Builders LLC");
  await joinCompanyAsUser(db(BOB_UID), BOB_UID, COMPANY_A_ID, COMPANY_A_CODE);
  await createCompanyAsUser(db(CHARLIE_UID), CHARLIE_UID, COMPANY_B_ID, COMPANY_B_CODE, "Beacon Builders");
}

test("Clock-in records: workers add their own, only admins read them, and nobody can change one", async () => {
  await seedCompanyAAndMemberBob();
  const punches = (uid) => testEnv.authenticatedContext(uid).firestore().collection("companies").doc(COMPANY_A_ID).collection("clockPunches");
  const punch = (extra = {}) => ({
    companyId: COMPANY_A_ID, workerUid: BOB_UID, laborLocalId: 77, estimateLocalId: 1, kind: "in", atMs: Date.now(), gps: "ok",
    lat: 39.63, lng: -79.95, accuracyM: 12, address: "12 High St, Morgantown, West Virginia", jobMiles: 0.02, reason: "",
    createdAt: serverTimestamp(), ...extra,
  });

  await assertSucceeds(punches(BOB_UID).doc("lab_77_in").set(punch()));
  await assertSucceeds(punches(BOB_UID).doc("lab_78_out").set({
    companyId: COMPANY_A_ID, workerUid: BOB_UID, laborLocalId: 78, estimateLocalId: 1, kind: "out", atMs: Date.now(), gps: "denied",
    reason: "I can't turn location on", createdAt: serverTimestamp(),
  }));

  // Not changed, replaced or removed by the worker, and not even changed by an admin
  await assertFails(punches(BOB_UID).doc("lab_77_in").set(punch({ lat: 40 })));
  await assertFails(punches(BOB_UID).doc("lab_77_in").update({ atMs: 1 }));
  await assertFails(punches(BOB_UID).doc("lab_77_in").delete());
  await assertFails(punches(ALICE_UID).doc("lab_77_in").update({ atMs: 1 }));

  // Not for someone else, not backdated on the server's clock, not under another punch's id, not "ok" with no location
  await assertFails(punches(BOB_UID).doc("lab_79_in").set(punch({ laborLocalId: 79, workerUid: ALICE_UID })));
  await assertFails(punches(BOB_UID).doc("lab_79_in").set(punch({ laborLocalId: 79, createdAt: pastDate(3600000) })));
  await assertFails(punches(BOB_UID).doc("lab_80_in").set(punch({ laborLocalId: 79 })));
  const { lat, ...noLat } = punch({ laborLocalId: 79 });
  await assertFails(punches(BOB_UID).doc("lab_79_in").set(noLat));

  await assertFails(punches(BOB_UID).get());
  await assertSucceeds(punches(ALICE_UID).get());
  await assertFails(punches(CHARLIE_UID).get());
  await assertFails(punches(CHARLIE_UID).doc("lab_79_in").set(punch({ laborLocalId: 79, workerUid: CHARLIE_UID })));
  await assertSucceeds(punches(ALICE_UID).doc("lab_77_in").delete());
});

test("Admins add hours for a worker with no account; crew can't add someone else's", async () => {
  await seedCompanyAAndMemberBob();
  const labor = (uid) => testEnv.authenticatedContext(uid).firestore().collection("companies").doc(COMPANY_A_ID).collection("laborEntries");
  const entry = (uid) => ({
    companyId: COMPANY_A_ID, updatedByUid: uid, localId: 90, estimateLocalId: 1, workerUid: "name:mike smith", workerName: "Mike Smith",
    startedAtMs: 1000, endedAtMs: 9000, note: "Added manually", clientUpdatedAtMs: Date.now(), createdAt: pastDate(), updatedAt: pastDate(),
  });
  await assertFails(labor(BOB_UID).doc("lab_90").set(entry(BOB_UID)));
  await assertSucceeds(labor(ALICE_UID).doc("lab_90").set(entry(ALICE_UID)));
});
