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

test("Unauthenticated users cannot read or write medicines or bills", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const now = new Date(Date.now() - 1000);
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("medicines").get()
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("medicines")
      .doc("med_1")
      .set({
        userId: ALICE_UID,
        name: "Paracetamol 500mg",
        packUnit: "Strip of 10",
        price: 20,
        stockQty: 50,
        createdAt: now,
        updatedAt: now,
      })
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("bills").get()
  );
});

test("Owner can create, update, list, and delete medicines with Kotlin payload shape", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);
  const medRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("medicines")
    .doc("med_1");

  await assertSucceeds(
    medRef.set({
      userId: ALICE_UID,
      name: "Dolo 650",
      packUnit: "Strip of 15",
      price: 34.5,
      stockQty: 120,
      hsnCode: "30049099",
      expiryDate: "09/2027",
      mfg: "Micro Labs",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("medicines")
      .orderBy("name")
      .get()
  );

  // Partial update preserves createdAt and userId, and allows updating optional fields
  await assertSucceeds(
    medRef.update({
      price: 36.0,
      stockQty: 118,
      hsnCode: "30049011",
      expiryDate: "10/2027",
      mfg: "Micro Labs Ltd",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject oversized hsnCode (> 20 chars)
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("medicines")
      .doc("med_bad_hsn")
      .set({
        userId: ALICE_UID,
        name: "Bad HSN Med",
        packUnit: "Strip",
        price: 10,
        stockQty: 5,
        hsnCode: "123456789012345678901",
        createdAt: created,
        updatedAt: created,
      })
  );

  // Reject ghost field on create
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("medicines")
      .doc("med_bad")
      .set({
        id: "med_bad",
        userId: ALICE_UID,
        name: "Extra ID",
        packUnit: "Strip",
        price: 10,
        stockQty: 5,
        createdAt: created,
        updatedAt: created,
      })
  );

  // Reject future timestamp
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("medicines")
      .doc("med_future")
      .set({
        userId: ALICE_UID,
        name: "Future Med",
        packUnit: "Strip",
        price: 10,
        stockQty: 5,
        createdAt: new Date(Date.now() + 60000),
        updatedAt: created,
      })
  );

  await assertSucceeds(medRef.delete());
});

test("Cross-user access to medicines and bills is denied", async () => {
  const created = new Date(Date.now() - 10000);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx
      .firestore()
      .collection("users")
      .doc(BOB_UID)
      .collection("medicines")
      .doc("bob_med")
      .set({
        userId: BOB_UID,
        name: "Azithromycin 500",
        packUnit: "Strip of 5",
        price: 115,
        stockQty: 20,
        createdAt: created,
        updatedAt: created,
      });
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertFails(
    aliceDb
      .collection("users")
      .doc(BOB_UID)
      .collection("medicines")
      .doc("bob_med")
      .get()
  );
  await assertFails(
    aliceDb.collection("users").doc(BOB_UID).collection("medicines").get()
  );
  await assertFails(
    aliceDb
      .collection("users")
      .doc(BOB_UID)
      .collection("medicines")
      .doc("bob_med")
      .update({ price: 1, updatedAt: new Date(Date.now() - 1000) })
  );
});

test("Owner can create valid bills, query by createdAt, update paymentMode, and reject invalid totals", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);
  const billRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("bills")
    .doc("bill_1");

  await assertSucceeds(
    billRef.set({
      userId: ALICE_UID,
      billNumber: "MB-2412-101",
      customerName: "Ramesh Kumar",
      items: [
        {
          medicineName: "Dolo 650",
          packUnit: "Strip of 15",
          unitPrice: 34.5,
          quantity: 2,
          lineTotal: 69.0,
          expiryDate: "09/2027",
        },
      ],
      itemCount: 2,
      subtotal: 69.0,
      discountPercent: 10.0,
      discountAmount: 6.9,
      grandTotal: 62.1,
      paymentMode: "UPI",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Query ordered by createdAt desc
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("bills")
      .orderBy("createdAt", "desc")
      .get()
  );

  // Update paymentMode succeeds
  await assertSucceeds(
    billRef.update({
      paymentMode: "CASH",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Mutating grandTotal on saved bill fails
  await assertFails(
    billRef.update({
      grandTotal: 1.0,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Invalid payment mode fails on create
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("bills")
      .doc("bill_invalid")
      .set({
        userId: ALICE_UID,
        billNumber: "MB-2412-102",
        items: [
          {
            medicineName: "ORS Pack",
            packUnit: "Sachet",
            unitPrice: 20,
            quantity: 1,
            lineTotal: 20,
          },
        ],
        itemCount: 1,
        subtotal: 20,
        discountPercent: 0,
        discountAmount: 0,
        grandTotal: 20,
        paymentMode: "CRYPTO",
        createdAt: created,
        updatedAt: created,
      })
  );
});

test("Owner can save shop settings document only at docId shop", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);
  const shopRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("settings")
    .doc("shop");

  await assertSucceeds(
    shopRef.set({
      userId: ALICE_UID,
      shopName: "Sharma Medical Store",
      shopPhone: "9876543210",
      licenseNumber: "DL-MH-20B-12345",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    shopRef.update({
      shopAddress: "Main Market Road",
      licenseNumber: "DL-MH-20B-99999",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject oversized licenseNumber (> 50 chars)
  await assertFails(
    shopRef.update({
      licenseNumber: "X".repeat(51),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Disallow arbitrary settings docId
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("settings")
      .doc("other")
      .set({
        userId: ALICE_UID,
        shopName: "Hack",
        createdAt: created,
        updatedAt: created,
      })
  );
});
