package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToLong

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

enum class PaymentMode(val label: String) {
    CASH("Cash"),
    UPI("UPI"),
    CARD("Card");

    companion object {
        fun fromRaw(raw: String?): PaymentMode =
            entries.firstOrNull { it.name == raw } ?: CASH
    }
}

@Keep
@IgnoreExtraProperties
data class Medicine(
    @DocumentId val id: String = "",
    val userId: String = "",
    val name: String = "",
    val packUnit: String = "Strip of 10",
    val price: Double = 0.0,
    val stockQty: Long = 0L,
    val hsnCode: String = "",
    val expiryDate: String = "",
    val mfg: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class BillLineItem(
    val medicineName: String = "",
    val packUnit: String = "Unit",
    val unitPrice: Double = 0.0,
    val quantity: Long = 1L,
    val lineTotal: Double = 0.0,
    val expiryDate: String = ""
)

@Keep
@IgnoreExtraProperties
data class Bill(
    @DocumentId val id: String = "",
    val userId: String = "",
    val billNumber: String = "",
    val customerName: String = "",
    val items: List<BillLineItem> = emptyList(),
    val itemCount: Long = 0L,
    val subtotal: Double = 0.0,
    val discountPercent: Double = 0.0,
    val discountAmount: Double = 0.0,
    val grandTotal: Double = 0.0,
    val paymentMode: String = PaymentMode.CASH.name,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val paymentModeEnum: PaymentMode get() = PaymentMode.fromRaw(paymentMode)
}

@Keep
@IgnoreExtraProperties
data class ShopSettings(
    @DocumentId val id: String = "",
    val userId: String = "",
    val shopName: String = "My Medical Store",
    val shopPhone: String = "",
    val shopAddress: String = "",
    val licenseNumber: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

/**
 * In-memory line item inside the active New Bill cart.
 * If medicineId is non-null, saving the bill can decrement its catalog stock atomically.
 */
data class CartItem(
    val key: String,
    val medicineId: String?,
    val medicineName: String,
    val packUnit: String,
    val unitPrice: Double,
    val quantity: Int,
    val maxStock: Long? = null,
    val expiryDate: String = ""
) {
    val lineTotal: Double get() = roundMoney(unitPrice * quantity)
}

fun roundMoney(value: Double): Double = (value * 100.0).roundToLong() / 100.0

object BillFormatters {
    private val inrLocale = Locale.Builder().setLanguage("en").setRegion("IN").build()

    fun formatInr(amount: Double): String {
        val formatter = NumberFormat.getCurrencyInstance(inrLocale)
        formatter.maximumFractionDigits = if (amount % 1.0 == 0.0) 0 else 2
        formatter.minimumFractionDigits = if (amount % 1.0 == 0.0) 0 else 2
        return formatter.format(amount)
    }

    fun formatPlainPrice(amount: Double): String =
        if (amount % 1.0 == 0.0) amount.toLong().toString()
        else String.format(Locale.US, "%.2f", amount)

    fun formatDateTime(timestamp: Timestamp?): String {
        val date = timestamp?.toDate() ?: Date()
        return SimpleDateFormat("dd MMM yyyy, hh:mm a", inrLocale).format(date)
    }

    fun formatShortTime(timestamp: Timestamp?): String {
        val date = timestamp?.toDate() ?: Date()
        return if (isToday(timestamp)) {
            "Today, " + SimpleDateFormat("hh:mm a", inrLocale).format(date)
        } else {
            SimpleDateFormat("dd MMM, hh:mm a", inrLocale).format(date)
        }
    }

    fun isToday(timestamp: Timestamp?): Boolean {
        val date = timestamp?.toDate() ?: return false
        val today = Calendar.getInstance()
        val target = Calendar.getInstance().apply { time = date }
        return today.get(Calendar.YEAR) == target.get(Calendar.YEAR) &&
            today.get(Calendar.DAY_OF_YEAR) == target.get(Calendar.DAY_OF_YEAR)
    }

    fun generateBillNumber(): String {
        val datePart = SimpleDateFormat("ddMM", Locale.US).format(Date())
        val suffix = ((System.currentTimeMillis() / 100) % 900 + 100).toInt()
        return "MB-$datePart-$suffix"
    }

    fun buildShareReceiptText(bill: Bill, shop: ShopSettings): String {
        val sb = StringBuilder()
        val storeName = shop.shopName.ifBlank { "My Medical Store" }
        sb.appendLine("*$storeName*")
        if (shop.shopAddress.isNotBlank()) sb.appendLine(shop.shopAddress)
        if (shop.shopPhone.isNotBlank()) sb.appendLine("Ph: ${shop.shopPhone}")
        if (shop.licenseNumber.isNotBlank()) sb.appendLine("D.L. No: ${shop.licenseNumber}")
        sb.appendLine("------------------------")
        sb.appendLine("Bill #: ${bill.billNumber}")
        sb.appendLine("Date: ${formatDateTime(bill.createdAt)}")
        if (bill.customerName.isNotBlank()) {
            sb.appendLine("Customer: ${bill.customerName}")
        }
        sb.appendLine("Payment: ${bill.paymentModeEnum.label}")
        sb.appendLine("------------------------")
        bill.items.forEachIndexed { idx, item ->
            val expSuffix = if (item.expiryDate.isNotBlank()) " | Exp: ${item.expiryDate}" else ""
            sb.appendLine("${idx + 1}. ${item.medicineName} (${item.packUnit}$expSuffix)")
            sb.appendLine("   ${item.quantity} x ${formatInr(item.unitPrice)} = ${formatInr(item.lineTotal)}")
        }
        sb.appendLine("------------------------")
        sb.appendLine("Subtotal: ${formatInr(bill.subtotal)}")
        if (bill.discountPercent > 0.0) {
            sb.appendLine("Discount (${formatPlainPrice(bill.discountPercent)}%): -${formatInr(bill.discountAmount)}")
        }
        sb.appendLine("*TOTAL: ${formatInr(bill.grandTotal)}*")
        sb.appendLine("------------------------")
        sb.appendLine("Get well soon! Thank you.")
        return sb.toString().trim()
    }
}

val CommonPackUnits = listOf(
    "Strip of 10",
    "Strip of 15",
    "Bottle",
    "Syrup",
    "Tablet",
    "Capsule",
    "Injection",
    "Ointment",
    "Drops",
    "Sachet"
)
