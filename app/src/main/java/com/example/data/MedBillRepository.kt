package com.example.data

import android.content.Context
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class MedBillRepository(private val db: FirebaseFirestore) {

    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private val auth = Firebase.auth

    private fun requireUserId(): String {
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            throw IllegalStateException("Please sign in with Google to continue.")
        }
        return uid
    }

    private fun medicinesCollection(uid: String) =
        db.collection("users").document(uid).collection("medicines")

    private fun billsCollection(uid: String) =
        db.collection("users").document(uid).collection("bills")

    private fun shopDoc(uid: String) =
        db.collection("users").document(uid).collection("settings").document("shop")

    // ---- Medicines ----

    fun observeMedicines(): Flow<List<Medicine>> = flow {
        val uid = requireUserId()
        val path = "users/$uid/medicines"
        emitAll(
            medicinesCollection(uid)
                .orderBy("name", Query.Direction.ASCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        Medicine::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun addMedicine(
        name: String,
        packUnit: String,
        price: Double,
        stockQty: Long,
        hsnCode: String = "",
        expiryDate: String = "",
        mfg: String = ""
    ): Result<String> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/medicines"
        return try {
            val uid = requireUserId()
            val cleanName = name.trim()
            val cleanPack = packUnit.trim().ifBlank { "Strip of 10" }
            val cleanHsn = hsnCode.trim().take(20)
            val cleanExp = expiryDate.trim().take(20)
            val cleanMfg = mfg.trim().take(80)
            require(cleanName.isNotEmpty() && cleanName.length <= 80) { "Enter a medicine name (max 80 chars)." }
            require(cleanPack.length <= 30) { "Pack/unit max 30 chars." }
            require(price in 0.0..1_000_000.0) { "Enter a valid price." }
            require(stockQty in 0L..1_000_000L) { "Enter a valid stock quantity." }

            val docRef = medicinesCollection(uid).document()
            docPath = docRef.path
            val payload = buildMap<String, Any> {
                put("userId", uid)
                put("name", cleanName)
                put("packUnit", cleanPack)
                put("price", roundMoney(price))
                put("stockQty", stockQty)
                if (cleanHsn.isNotEmpty()) put("hsnCode", cleanHsn)
                if (cleanExp.isNotEmpty()) put("expiryDate", cleanExp)
                if (cleanMfg.isNotEmpty()) put("mfg", cleanMfg)
                put("createdAt", FieldValue.serverTimestamp())
                put("updatedAt", FieldValue.serverTimestamp())
            }
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun addMedicinesBatch(drafts: List<ExtractedMedicineDraft>): Result<Int> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/medicines"
        return try {
            val uid = requireUserId()
            val validDrafts = drafts.filter { it.name.trim().isNotEmpty() }
            require(validDrafts.isNotEmpty()) { "No valid medicines to save." }

            val collection = medicinesCollection(uid)
            docPath = collection.path

            validDrafts.chunked(450).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { item ->
                    val cleanName = item.name.trim().take(80)
                    val cleanPack = item.packUnit.trim().ifBlank { "Strip of 10" }.take(30)
                    val safePrice = roundMoney(item.price.coerceIn(0.0, 1_000_000.0))
                    val safeStock = item.stockQty.coerceIn(0L, 1_000_000L)
                    val cleanHsn = item.hsnCode.trim().take(20)
                    val cleanExp = item.expiryDate.trim().take(20)
                    val cleanMfg = item.mfg.trim().take(80)

                    val docRef = collection.document()
                    val payload = buildMap<String, Any> {
                        put("userId", uid)
                        put("name", cleanName)
                        put("packUnit", cleanPack)
                        put("price", safePrice)
                        put("stockQty", safeStock)
                        if (cleanHsn.isNotEmpty()) put("hsnCode", cleanHsn)
                        if (cleanExp.isNotEmpty()) put("expiryDate", cleanExp)
                        if (cleanMfg.isNotEmpty()) put("mfg", cleanMfg)
                        put("createdAt", FieldValue.serverTimestamp())
                        put("updatedAt", FieldValue.serverTimestamp())
                    }
                    batch.set(docRef, payload)
                }
                batch.commit().await()
            }
            Result.success(validDrafts.size)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateMedicine(
        medicineId: String,
        name: String,
        packUnit: String,
        price: Double,
        stockQty: Long,
        hsnCode: String = "",
        expiryDate: String = "",
        mfg: String = ""
    ): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/medicines/$medicineId"
        return try {
            val uid = requireUserId()
            require(medicineId.isNotBlank()) { "Medicine ID is missing." }
            val cleanName = name.trim()
            val cleanPack = packUnit.trim().ifBlank { "Strip of 10" }
            val cleanHsn = hsnCode.trim().take(20)
            val cleanExp = expiryDate.trim().take(20)
            val cleanMfg = mfg.trim().take(80)
            require(cleanName.isNotEmpty() && cleanName.length <= 80) { "Enter a medicine name (max 80 chars)." }
            require(cleanPack.length <= 30) { "Pack/unit max 30 chars." }
            require(price in 0.0..1_000_000.0) { "Enter a valid price." }
            require(stockQty in 0L..1_000_000L) { "Enter a valid stock quantity." }

            val docRef = medicinesCollection(uid).document(medicineId)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "name" to cleanName,
                    "packUnit" to cleanPack,
                    "price" to roundMoney(price),
                    "stockQty" to stockQty,
                    "hsnCode" to cleanHsn.ifEmpty { FieldValue.delete() },
                    "expiryDate" to cleanExp.ifEmpty { FieldValue.delete() },
                    "mfg" to cleanMfg.ifEmpty { FieldValue.delete() },
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteMedicine(medicineId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/medicines/$medicineId"
        return try {
            val uid = requireUserId()
            require(medicineId.isNotBlank()) { "Medicine ID is missing." }
            val docRef = medicinesCollection(uid).document(medicineId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    // ---- Bills ----

    fun observeBills(): Flow<List<Bill>> = flow {
        val uid = requireUserId()
        val path = "users/$uid/bills"
        emitAll(
            billsCollection(uid)
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        Bill::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    /**
     * Atomically creates the saved Bill and decrements stockQty for any catalog medicines in the cart.
     */
    suspend fun saveBill(
        cartItems: List<CartItem>,
        customerName: String,
        discountPercent: Double,
        paymentMode: PaymentMode,
        catalogById: Map<String, Medicine>
    ): Result<Bill> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/bills"
        return try {
            val uid = requireUserId()
            require(cartItems.isNotEmpty()) { "Add at least one medicine to the bill." }
            require(cartItems.size <= 50) { "Maximum 50 items per bill." }
            val clampedDiscount = discountPercent.coerceIn(0.0, 100.0)
            val subtotal = roundMoney(cartItems.sumOf { it.lineTotal })
            val discountAmount = roundMoney(subtotal * clampedDiscount / 100.0)
            val grandTotal = roundMoney((subtotal - discountAmount).coerceAtLeast(0.0))
            val itemCount = cartItems.sumOf { it.quantity.toLong() }.coerceIn(1L, 5000L)
            val billNumber = BillFormatters.generateBillNumber()
            val cleanCustomer = customerName.trim().take(80)

            val docRef = billsCollection(uid).document()
            docPath = docRef.path

            val itemMaps = cartItems.map { item ->
                buildMap<String, Any> {
                    put("medicineName", item.medicineName.trim().take(80))
                    put("packUnit", item.packUnit.trim().ifBlank { "Unit" }.take(30))
                    put("unitPrice", roundMoney(item.unitPrice))
                    put("quantity", item.quantity.toLong())
                    put("lineTotal", item.lineTotal)
                    val cleanExp = item.expiryDate.trim().take(20)
                    if (cleanExp.isNotEmpty()) put("expiryDate", cleanExp)
                }
            }

            val payload = buildMap<String, Any> {
                put("userId", uid)
                put("billNumber", billNumber)
                if (cleanCustomer.isNotEmpty()) {
                    put("customerName", cleanCustomer)
                }
                put("items", itemMaps)
                put("itemCount", itemCount)
                put("subtotal", subtotal)
                put("discountPercent", roundMoney(clampedDiscount))
                put("discountAmount", discountAmount)
                put("grandTotal", grandTotal)
                put("paymentMode", paymentMode.name)
                put("createdAt", FieldValue.serverTimestamp())
                put("updatedAt", FieldValue.serverTimestamp())
            }

            val batch = db.batch()
            batch.set(docRef, payload)

            // Decrement stock only for catalog items that exist in current snapshot
            cartItems.forEach { cartItem ->
                val medId = cartItem.medicineId
                if (!medId.isNullOrBlank()) {
                    val existingMed = catalogById[medId]
                    if (existingMed != null && existingMed.stockQty > 0L) {
                        val nextQty = (existingMed.stockQty - cartItem.quantity.toLong()).coerceAtLeast(0L)
                        batch.update(
                            medicinesCollection(uid).document(medId),
                            mapOf(
                                "stockQty" to nextQty,
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        )
                    }
                }
            }

            batch.commit().await()

            val createdBill = Bill(
                id = docRef.id,
                userId = uid,
                billNumber = billNumber,
                customerName = cleanCustomer,
                items = cartItems.map {
                    BillLineItem(
                        medicineName = it.medicineName,
                        packUnit = it.packUnit,
                        unitPrice = it.unitPrice,
                        quantity = it.quantity.toLong(),
                        lineTotal = it.lineTotal,
                        expiryDate = it.expiryDate.trim().take(20)
                    )
                },
                itemCount = itemCount,
                subtotal = subtotal,
                discountPercent = roundMoney(clampedDiscount),
                discountAmount = discountAmount,
                grandTotal = grandTotal,
                paymentMode = paymentMode.name,
                createdAt = com.google.firebase.Timestamp.now(),
                updatedAt = com.google.firebase.Timestamp.now()
            )
            Result.success(createdBill)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateBillPaymentMode(billId: String, paymentMode: PaymentMode): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/bills/$billId"
        return try {
            val uid = requireUserId()
            require(billId.isNotBlank()) { "Bill ID is missing." }
            val docRef = billsCollection(uid).document(billId)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "paymentMode" to paymentMode.name,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteBill(billId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/bills/$billId"
        return try {
            val uid = requireUserId()
            require(billId.isNotBlank()) { "Bill ID is missing." }
            val docRef = billsCollection(uid).document(billId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    // ---- Shop Settings ----

    fun observeShopSettings(): Flow<ShopSettings> = flow {
        val uid = requireUserId()
        val path = "users/$uid/settings/shop"
        emitAll(
            shopDoc(uid)
                .snapshots()
                .map { snapshot ->
                    if (snapshot.exists()) {
                        snapshot.toObject(
                            ShopSettings::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        ) ?: ShopSettings(userId = uid)
                    } else {
                        ShopSettings(userId = uid)
                    }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(toLog, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    suspend fun saveShopSettings(
        shopName: String,
        shopPhone: String,
        shopAddress: String,
        licenseNumber: String = ""
    ): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/settings/shop"
        return try {
            val uid = requireUserId()
            val cleanName = shopName.trim().ifBlank { "My Medical Store" }.take(80)
            val cleanPhone = shopPhone.trim().take(25)
            val cleanAddress = shopAddress.trim().take(160)
            val cleanLicense = licenseNumber.trim().take(50)
            val docRef = shopDoc(uid)
            docPath = docRef.path
            val existingSnap = docRef.get().await()
            if (existingSnap.exists()) {
                val updates = mapOf<String, Any>(
                    "shopName" to cleanName,
                    "shopPhone" to (cleanPhone.ifEmpty { FieldValue.delete() }),
                    "shopAddress" to (cleanAddress.ifEmpty { FieldValue.delete() }),
                    "licenseNumber" to (cleanLicense.ifEmpty { FieldValue.delete() }),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.update(updates).await()
            } else {
                val payload = buildMap<String, Any> {
                    put("userId", uid)
                    put("shopName", cleanName)
                    if (cleanPhone.isNotEmpty()) put("shopPhone", cleanPhone)
                    if (cleanAddress.isNotEmpty()) put("shopAddress", cleanAddress)
                    if (cleanLicense.isNotEmpty()) put("licenseNumber", cleanLicense)
                    put("createdAt", FieldValue.serverTimestamp())
                    put("updatedAt", FieldValue.serverTimestamp())
                }
                docRef.set(payload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }
}
