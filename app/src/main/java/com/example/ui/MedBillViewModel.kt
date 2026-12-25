package com.example.ui

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.Bill
import com.example.data.CartItem
import com.example.data.ExtractedMedicineDraft
import com.example.data.MedBillRepository
import com.example.data.Medicine
import com.example.data.PaymentMode
import com.example.data.PdfMedicineExtractor
import com.example.data.ShopSettings
import com.example.data.UiState
import com.example.data.roundMoney
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class ImportSource(val label: String) {
    PDF("PDF"),
    CAMERA("Photo")
}

sealed interface PdfImportState {
    data object Idle : PdfImportState
    data class Importing(val source: ImportSource) : PdfImportState
    data class Imported(val source: ImportSource, val items: List<ExtractedMedicineDraft>) : PdfImportState
    data class Error(val source: ImportSource, val message: String) : PdfImportState
}

data class CartState(
    val items: List<CartItem> = emptyList(),
    val customerName: String = "",
    val discountPercent: Double = 0.0,
    val paymentMode: PaymentMode = PaymentMode.CASH,
    val isSaving: Boolean = false
) {
    val totalUnits: Int get() = items.sumOf { it.quantity }
    val subtotal: Double get() = roundMoney(items.sumOf { it.lineTotal })
    val discountAmount: Double get() = roundMoney(subtotal * discountPercent.coerceIn(0.0, 100.0) / 100.0)
    val grandTotal: Double get() = roundMoney((subtotal - discountAmount).coerceAtLeast(0.0))
}

class MedBillViewModel(
    private val repository: MedBillRepository,
    private val pdfExtractor: PdfMedicineExtractor? = null
) : ViewModel() {

    val medicinesState: StateFlow<UiState<List<Medicine>>> = repository.observeMedicines()
        .map<List<Medicine>, UiState<List<Medicine>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val root = firestoreError ?: error
            emit(UiState.Error(root.message ?: "Unable to load medicines."))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = UiState.Loading
        )

    val billsState: StateFlow<UiState<List<Bill>>> = repository.observeBills()
        .map<List<Bill>, UiState<List<Bill>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val root = firestoreError ?: error
            emit(UiState.Error(root.message ?: "Unable to load bills."))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = UiState.Loading
        )

    val shopSettingsState: StateFlow<ShopSettings> = repository.observeShopSettings()
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            emit(ShopSettings())
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = ShopSettings()
        )

    private val _cart = MutableStateFlow(CartState())
    val cart: StateFlow<CartState> = _cart.asStateFlow()

    private val _lastSavedBill = MutableStateFlow<Bill?>(null)
    val lastSavedBill: StateFlow<Bill?> = _lastSavedBill.asStateFlow()

    private val _pdfImportState = MutableStateFlow<PdfImportState>(PdfImportState.Idle)
    val pdfImportState: StateFlow<PdfImportState> = _pdfImportState.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    // ---- Cart Actions ----

    fun addMedicineToCart(medicine: Medicine) {
        _cart.update { current ->
            val existing = current.items.find { it.medicineId == medicine.id }
            val nextItems = if (existing != null) {
                current.items.map {
                    if (it.key == existing.key) it.copy(quantity = (it.quantity + 1).coerceAtMost(999))
                    else it
                }
            } else {
                if (current.items.size >= 50) {
                    _messages.tryEmit("Maximum 50 items per bill.")
                    return@update current
                }
                current.items + CartItem(
                    key = "med_${medicine.id}",
                    medicineId = medicine.id,
                    medicineName = medicine.name,
                    packUnit = medicine.packUnit,
                    unitPrice = medicine.price,
                    quantity = 1,
                    maxStock = if (medicine.stockQty > 0L) medicine.stockQty else null,
                    expiryDate = medicine.expiryDate
                )
            }
            current.copy(items = nextItems)
        }
    }

    fun addQuickItemToCart(
        name: String,
        packUnit: String,
        price: Double,
        qty: Int,
        expiryDate: String = ""
    ) {
        val cleanName = name.trim()
        if (cleanName.isEmpty()) {
            _messages.tryEmit("Enter medicine name.")
            return
        }
        if (price < 0.0) {
            _messages.tryEmit("Enter a valid price.")
            return
        }
        _cart.update { current ->
            if (current.items.size >= 50) {
                _messages.tryEmit("Maximum 50 items per bill.")
                return@update current
            }
            current.copy(
                items = current.items + CartItem(
                    key = "quick_${System.nanoTime()}",
                    medicineId = null,
                    medicineName = cleanName.take(80),
                    packUnit = packUnit.trim().ifBlank { "Unit" }.take(30),
                    unitPrice = roundMoney(price),
                    quantity = qty.coerceIn(1, 999),
                    expiryDate = expiryDate.trim().take(20)
                )
            )
        }
    }

    fun updateCartItemQty(itemKey: String, delta: Int) {
        _cart.update { current ->
            val updated = current.items.mapNotNull { item ->
                if (item.key == itemKey) {
                    val nextQty = item.quantity + delta
                    if (nextQty <= 0) null else item.copy(quantity = nextQty.coerceAtMost(999))
                } else {
                    item
                }
            }
            current.copy(items = updated)
        }
    }

    fun removeCartItem(itemKey: String) {
        _cart.update { current ->
            current.copy(items = current.items.filterNot { it.key == itemKey })
        }
    }

    fun updateCustomerName(name: String) {
        _cart.update { it.copy(customerName = name.take(80)) }
    }

    fun updateDiscountPercent(percent: Double) {
        _cart.update { it.copy(discountPercent = percent.coerceIn(0.0, 100.0)) }
    }

    fun updatePaymentMode(mode: PaymentMode) {
        _cart.update { it.copy(paymentMode = mode) }
    }

    fun clearCart() {
        _cart.value = CartState()
    }

    fun dismissSavedBillSheet() {
        _lastSavedBill.value = null
    }

    // ---- Firestore Writes ----

    fun saveCurrentBill() {
        val snapshot = _cart.value
        if (snapshot.items.isEmpty() || snapshot.isSaving) return

        val catalogById = (medicinesState.value as? UiState.Success)?.data
            ?.associateBy { it.id }
            .orEmpty()

        _cart.update { it.copy(isSaving = true) }
        viewModelScope.launch {
            val result = repository.saveBill(
                cartItems = snapshot.items,
                customerName = snapshot.customerName,
                discountPercent = snapshot.discountPercent,
                paymentMode = snapshot.paymentMode,
                catalogById = catalogById
            )
            result.onSuccess { bill ->
                _cart.value = CartState()
                _lastSavedBill.value = bill
            }.onFailure { error ->
                _cart.update { it.copy(isSaving = false) }
                _messages.tryEmit(error.localizedMessage ?: "Could not save bill.")
            }
        }
    }

    fun importMedicinesFromPdf(uri: Uri) {
        val extractor = pdfExtractor
        if (extractor == null) {
            _pdfImportState.value = PdfImportState.Error(ImportSource.PDF, "PDF reader is not initialized.")
            return
        }
        runAutoImport(ImportSource.PDF) { extractor.extractFromPdf(uri) }
    }

    fun importMedicinesFromImage(uri: Uri) {
        val extractor = pdfExtractor
        if (extractor == null) {
            _pdfImportState.value = PdfImportState.Error(ImportSource.CAMERA, "Photo scanner is not initialized.")
            return
        }
        runAutoImport(ImportSource.CAMERA) { extractor.extractFromImage(uri) }
    }

    private fun runAutoImport(
        source: ImportSource,
        extractBlock: suspend () -> Result<List<ExtractedMedicineDraft>>
    ) {
        if (_pdfImportState.value is PdfImportState.Importing) return

        viewModelScope.launch {
            _pdfImportState.value = PdfImportState.Importing(source)
            val extractResult = extractBlock()
            extractResult.onSuccess { extractedItems ->
                val saveResult = repository.addMedicinesBatch(extractedItems)
                saveResult.onSuccess { savedCount ->
                    _pdfImportState.value = PdfImportState.Imported(source, extractedItems)
                    _messages.tryEmit("Added $savedCount medicine(s) from ${source.label}.")
                }.onFailure { error ->
                    _pdfImportState.value = PdfImportState.Error(
                        source = source,
                        message = error.localizedMessage ?: "Extracted medicines, but couldn't save to database."
                    )
                }
            }.onFailure { error ->
                _pdfImportState.value = PdfImportState.Error(
                    source = source,
                    message = error.localizedMessage ?: "Couldn't read medicines from this ${source.label}."
                )
            }
        }
    }

    fun dismissPdfImportState() {
        if (_pdfImportState.value !is PdfImportState.Importing) {
            _pdfImportState.value = PdfImportState.Idle
        }
    }

    fun saveMedicine(
        existingId: String?,
        name: String,
        packUnit: String,
        price: Double,
        stockQty: Long,
        hsnCode: String,
        expiryDate: String,
        mfg: String,
        onDone: () -> Unit
    ) {
        viewModelScope.launch {
            val result = if (existingId.isNullOrBlank()) {
                repository.addMedicine(name, packUnit, price, stockQty, hsnCode, expiryDate, mfg)
                    .map { Unit }
            } else {
                repository.updateMedicine(existingId, name, packUnit, price, stockQty, hsnCode, expiryDate, mfg)
            }
            result.onSuccess {
                _messages.tryEmit(if (existingId == null) "Medicine added." else "Medicine updated.")
                onDone()
            }.onFailure { error ->
                _messages.tryEmit(error.localizedMessage ?: "Failed to save medicine.")
            }
        }
    }

    fun deleteMedicine(medicineId: String) {
        viewModelScope.launch {
            val result = repository.deleteMedicine(medicineId)
            result.onSuccess {
                // Also drop from cart if present
                _cart.update { current ->
                    current.copy(items = current.items.filterNot { it.medicineId == medicineId })
                }
                _messages.tryEmit("Medicine deleted.")
            }.onFailure { error ->
                _messages.tryEmit(error.localizedMessage ?: "Failed to delete medicine.")
            }
        }
    }

    fun updateBillPaymentMode(billId: String, mode: PaymentMode) {
        viewModelScope.launch {
            val result = repository.updateBillPaymentMode(billId, mode)
            result.onSuccess {
                _messages.tryEmit("Updated to ${mode.label}.")
            }.onFailure { error ->
                _messages.tryEmit(error.localizedMessage ?: "Could not update bill.")
            }
        }
    }

    fun deleteBill(billId: String) {
        viewModelScope.launch {
            val result = repository.deleteBill(billId)
            result.onSuccess {
                _messages.tryEmit("Bill deleted.")
            }.onFailure { error ->
                _messages.tryEmit(error.localizedMessage ?: "Could not delete bill.")
            }
        }
    }

    fun saveShopSettings(
        name: String,
        phone: String,
        address: String,
        licenseNumber: String,
        onDone: () -> Unit
    ) {
        viewModelScope.launch {
            val result = repository.saveShopSettings(name, phone, address, licenseNumber)
            result.onSuccess {
                _messages.tryEmit("Shop details saved.")
                onDone()
            }.onFailure { error ->
                _messages.tryEmit(error.localizedMessage ?: "Could not save shop details.")
            }
        }
    }
}
