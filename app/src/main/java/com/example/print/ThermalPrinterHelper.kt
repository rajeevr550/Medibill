package com.example.print

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.print.pdf.PrintedPdfDocument
import androidx.core.content.ContextCompat
import com.example.data.Bill
import com.example.data.BillFormatters
import com.example.data.ShopSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.util.UUID

private val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
private const val PREFS_NAME = "medbill_printer_prefs"
private const val KEY_PRINTER_ADDRESS = "printer_address"
private const val KEY_PRINTER_NAME = "printer_name"
private const val KEY_PAPER_WIDTH_MM = "paper_width_mm"

enum class ThermalPaperWidth(val mm: Int, val charsPerLine: Int, val label: String) {
    MM_58(58, 32, "58mm (2 inch)"),
    MM_80(80, 48, "80mm (3 inch)");

    companion object {
        fun fromMm(mm: Int): ThermalPaperWidth = entries.firstOrNull { it.mm == mm } ?: MM_58
    }
}

data class PairedPrinter(
    val name: String,
    val address: String
)

object ThermalPrinterPrefs {
    fun getSavedPrinter(context: Context): PairedPrinter? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val addr = prefs.getString(KEY_PRINTER_ADDRESS, null)?.trim().orEmpty()
        val name = prefs.getString(KEY_PRINTER_NAME, null)?.trim().orEmpty()
        return if (addr.isNotEmpty()) PairedPrinter(name.ifEmpty { "Bluetooth Printer" }, addr) else null
    }

    fun savePrinter(context: Context, printer: PairedPrinter) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_PRINTER_ADDRESS, printer.address)
            .putString(KEY_PRINTER_NAME, printer.name)
            .apply()
    }

    fun getPaperWidth(context: Context): ThermalPaperWidth {
        val mm = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_PAPER_WIDTH_MM, ThermalPaperWidth.MM_58.mm)
        return ThermalPaperWidth.fromMm(mm)
    }

    fun savePaperWidth(context: Context, width: ThermalPaperWidth) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_PAPER_WIDTH_MM, width.mm)
            .apply()
    }
}

object ThermalPrinterHelper {

    fun hasBluetoothConnectPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    @SuppressLint("MissingPermission")
    fun getPairedPrinters(context: Context): Result<List<PairedPrinter>> {
        if (!hasBluetoothConnectPermission(context)) {
            return Result.failure(IllegalStateException("Bluetooth permission is required to view paired printers."))
        }
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
            ?: return Result.failure(IllegalStateException("Bluetooth is not supported on this device."))
        if (!adapter.isEnabled) {
            return Result.failure(IllegalStateException("Please turn on Bluetooth first."))
        }
        val savedAddr = ThermalPrinterPrefs.getSavedPrinter(context)?.address
        val devices = adapter.bondedDevices.orEmpty()
            .map { dev ->
                PairedPrinter(
                    name = dev.name?.takeIf { it.isNotBlank() } ?: "Bluetooth Device",
                    address = dev.address
                )
            }
            .sortedWith(
                compareByDescending<PairedPrinter> { it.address == savedAddr }
                    .thenByDescending {
                        val lower = it.name.lowercase()
                        "print" in lower || "pos" in lower || "mtp" in lower ||
                            "rpp" in lower || "bt" in lower || "thermal" in lower || "epson" in lower
                    }
                    .thenBy { it.name.lowercase() }
            )
        return Result.success(devices)
    }

    @SuppressLint("MissingPermission")
    suspend fun printViaBluetooth(
        context: Context,
        deviceAddress: String,
        escPosBytes: ByteArray
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (!hasBluetoothConnectPermission(context)) {
            return@withContext Result.failure(IllegalStateException("Bluetooth permission is required."))
        }
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
            ?: return@withContext Result.failure(IllegalStateException("Bluetooth is not available."))
        if (!adapter.isEnabled) {
            return@withContext Result.failure(IllegalStateException("Please turn on Bluetooth."))
        }

        var socket: BluetoothSocket? = null
        try {
            val device = adapter.getRemoteDevice(deviceAddress)
            socket = device.createRfcommSocketToServiceRecord(SPP_UUID)
            socket.connect()
            val out = socket.outputStream
            out.write(escPosBytes)
            out.flush()
            delay(300L)
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(
                IllegalStateException(
                    e.localizedMessage ?: "Could not connect to thermal printer. Make sure it is powered ON and nearby."
                )
            )
        } finally {
            try {
                socket?.close()
            } catch (_: Exception) {
            }
        }
    }

    fun printViaAndroidSystem(
        context: Context,
        bill: Bill,
        shop: ShopSettings,
        paperWidth: ThermalPaperWidth
    ): Result<Unit> {
        return try {
            val printManager = context.getSystemService(PrintManager::class.java)
                ?: return Result.failure(IllegalStateException("Android print service is unavailable."))

            val lines = buildPlainReceiptLines(bill, shop, paperWidth.charsPerLine, useRsPrefix = false)
            val widthMils = if (paperWidth == ThermalPaperWidth.MM_58) 2283 else 3150
            val estimatedHeightMils = ((lines.size * 15) + 80).coerceAtLeast(3500) * 1000 / 72
            val mediaSize = PrintAttributes.MediaSize(
                "MEDBILL_${paperWidth.mm}MM",
                "${paperWidth.mm}mm Thermal Roll",
                widthMils,
                estimatedHeightMils.coerceAtLeast(3000)
            )
            val attrs = PrintAttributes.Builder()
                .setMediaSize(mediaSize)
                .setMinMargins(PrintAttributes.Margins.NO_MARGINS)
                .build()

            val jobName = "MedBill_${bill.billNumber}"
            printManager.print(jobName, ThermalPdfAdapter(context, lines), attrs)
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(IllegalStateException(e.localizedMessage ?: "Unable to start print dialog."))
        }
    }

    fun buildEscPosReceiptBytes(
        bill: Bill,
        shop: ShopSettings,
        paperWidth: ThermalPaperWidth
    ): ByteArray {
        val w = paperWidth.charsPerLine
        val out = ByteArrayOutputStream()

        fun writeCmd(vararg bytes: Int) {
            bytes.forEach { out.write(it) }
        }

        fun writeText(text: String) {
            val sanitized = text.replace("₹", "Rs.")
            out.write(sanitized.toByteArray(StandardCharsets.US_ASCII))
            out.write('\n'.code)
        }

        // Initialize printer
        writeCmd(0x1B, 0x40)

        // Centered bold header
        writeCmd(0x1B, 0x61, 0x01) // Center
        writeCmd(0x1B, 0x45, 0x01) // Bold on
        writeCmd(0x1D, 0x21, 0x11) // Double width + height
        writeText(shop.shopName.ifBlank { "My Medical Store" }.take(w))
        writeCmd(0x1D, 0x21, 0x00) // Normal size
        writeCmd(0x1B, 0x45, 0x00) // Bold off

        if (shop.shopAddress.isNotBlank()) {
            wrapText(shop.shopAddress, w).forEach { writeText(it) }
        }
        if (shop.shopPhone.isNotBlank()) {
            writeText("Ph: ${shop.shopPhone}")
        }
        if (shop.licenseNumber.isNotBlank()) {
            wrapText("D.L. No: ${shop.licenseNumber}", w).forEach { writeText(it) }
        }

        // Left align body
        writeCmd(0x1B, 0x61, 0x00)
        writeText("-".repeat(w))
        writeText(formatTwoColumn("Bill: ${bill.billNumber}", bill.paymentModeEnum.label, w))
        writeText("Date: ${BillFormatters.formatDateTime(bill.createdAt)}")
        if (bill.customerName.isNotBlank()) {
            wrapText("Cust: ${bill.customerName}", w).forEach { writeText(it) }
        }
        writeText("-".repeat(w))

        bill.items.forEachIndexed { idx, item ->
            wrapText("${idx + 1}. ${item.medicineName}", w).forEach { writeText(it) }
            val qtyPrice = "   ${item.quantity}x${formatRs(item.unitPrice)}"
            val lineAmt = formatRs(item.lineTotal)
            writeText(formatTwoColumn(qtyPrice, lineAmt, w))
            val meta = buildString {
                append("   ")
                append(item.packUnit)
                if (item.expiryDate.isNotBlank()) {
                    append(" | Exp: ${item.expiryDate}")
                }
            }
            wrapText(meta, w).forEach { writeText(it) }
        }

        writeText("-".repeat(w))
        writeText(formatTwoColumn("Subtotal", formatRs(bill.subtotal), w))
        if (bill.discountPercent > 0.0) {
            writeText(
                formatTwoColumn(
                    "Discount (${BillFormatters.formatPlainPrice(bill.discountPercent)}%)",
                    "-${formatRs(bill.discountAmount)}",
                    w
                )
            )
        }

        writeCmd(0x1B, 0x45, 0x01) // Bold on
        writeCmd(0x1D, 0x21, 0x01) // Double height
        writeText(formatTwoColumn("TOTAL", formatRs(bill.grandTotal), w))
        writeCmd(0x1D, 0x21, 0x00)
        writeCmd(0x1B, 0x45, 0x00)

        writeText("-".repeat(w))
        writeCmd(0x1B, 0x61, 0x01) // Center footer
        writeText("Get well soon! Thank you.")
        writeCmd(0x1B, 0x61, 0x00)

        // Feed & partial cut
        writeCmd(0x1B, 0x64, 0x04) // Feed 4 lines
        writeCmd(0x1D, 0x56, 0x42, 0x00) // GS V 66 0

        return out.toByteArray()
    }

    fun buildEscPosTestBytes(
        shop: ShopSettings,
        paperWidth: ThermalPaperWidth
    ): ByteArray {
        val w = paperWidth.charsPerLine
        val out = ByteArrayOutputStream()
        fun cmd(vararg b: Int) = b.forEach { out.write(it) }
        fun line(t: String) {
            out.write(t.replace("₹", "Rs.").toByteArray(StandardCharsets.US_ASCII))
            out.write('\n'.code)
        }

        cmd(0x1B, 0x40)
        cmd(0x1B, 0x61, 0x01)
        cmd(0x1B, 0x45, 0x01)
        line(shop.shopName.ifBlank { "MedBill Pharmacy" }.take(w))
        cmd(0x1B, 0x45, 0x00)
        line("Thermal Printer Connected!")
        line("Paper: ${paperWidth.mm}mm ($w chars)")
        cmd(0x1B, 0x61, 0x00)
        line("-".repeat(w))
        line(formatTwoColumn("1. Sample Item", "Rs.100", w))
        line("   Strip of 10 | Exp: 08/2027")
        line("-".repeat(w))
        cmd(0x1B, 0x64, 0x04)
        cmd(0x1D, 0x56, 0x42, 0x00)
        return out.toByteArray()
    }

    fun buildPlainReceiptLines(
        bill: Bill,
        shop: ShopSettings,
        width: Int,
        useRsPrefix: Boolean = true
    ): List<String> {
        val lines = mutableListOf<String>()
        val fmt = { v: Double ->
            if (useRsPrefix) formatRs(v) else BillFormatters.formatInr(v)
        }
        lines.add(centerText(shop.shopName.ifBlank { "My Medical Store" }, width))
        if (shop.shopAddress.isNotBlank()) {
            wrapText(shop.shopAddress, width).forEach { lines.add(centerText(it, width)) }
        }
        if (shop.shopPhone.isNotBlank()) {
            lines.add(centerText("Ph: ${shop.shopPhone}", width))
        }
        if (shop.licenseNumber.isNotBlank()) {
            wrapText("D.L. No: ${shop.licenseNumber}", width).forEach { lines.add(centerText(it, width)) }
        }
        lines.add("-".repeat(width))
        lines.add(formatTwoColumn("Bill: ${bill.billNumber}", bill.paymentModeEnum.label, width))
        lines.add("Date: ${BillFormatters.formatDateTime(bill.createdAt)}")
        if (bill.customerName.isNotBlank()) {
            wrapText("Cust: ${bill.customerName}", width).forEach { lines.add(it) }
        }
        lines.add("-".repeat(width))
        bill.items.forEachIndexed { idx, item ->
            wrapText("${idx + 1}. ${item.medicineName}", width).forEach { lines.add(it) }
            lines.add(
                formatTwoColumn(
                    "   ${item.quantity}x${fmt(item.unitPrice)}",
                    fmt(item.lineTotal),
                    width
                )
            )
            val expPart = if (item.expiryDate.isNotBlank()) " | Exp: ${item.expiryDate}" else ""
            wrapText("   ${item.packUnit}$expPart", width).forEach { lines.add(it) }
        }
        lines.add("-".repeat(width))
        lines.add(formatTwoColumn("Subtotal", fmt(bill.subtotal), width))
        if (bill.discountPercent > 0.0) {
            lines.add(
                formatTwoColumn(
                    "Discount (${BillFormatters.formatPlainPrice(bill.discountPercent)}%)",
                    "-${fmt(bill.discountAmount)}",
                    width
                )
            )
        }
        lines.add(formatTwoColumn("TOTAL", fmt(bill.grandTotal), width))
        lines.add("-".repeat(width))
        lines.add(centerText("Get well soon! Thank you.", width))
        return lines
    }

    private fun formatRs(amount: Double): String = "Rs.${BillFormatters.formatPlainPrice(amount)}"

    private fun formatTwoColumn(left: String, right: String, width: Int): String {
        val spaces = (width - left.length - right.length).coerceAtLeast(1)
        return if (left.length + right.length + 1 <= width) {
            left + " ".repeat(spaces) + right
        } else {
            val trimmedLeft = left.take((width - right.length - 1).coerceAtLeast(4))
            val gap = (width - trimmedLeft.length - right.length).coerceAtLeast(1)
            trimmedLeft + " ".repeat(gap) + right
        }
    }

    private fun centerText(text: String, width: Int): String {
        val t = text.trim()
        if (t.length >= width) return t.take(width)
        val pad = (width - t.length) / 2
        return " ".repeat(pad) + t
    }

    private fun wrapText(text: String, width: Int): List<String> {
        val clean = text.trim()
        if (clean.length <= width) return listOf(clean)
        val out = mutableListOf<String>()
        var idx = 0
        while (idx < clean.length) {
            val end = (idx + width).coerceAtMost(clean.length)
            out.add(clean.substring(idx, end))
            idx = end
        }
        return out
    }
}

private class ThermalPdfAdapter(
    private val context: Context,
    private val lines: List<String>
) : PrintDocumentAdapter() {

    private var printAttributes: PrintAttributes? = null

    override fun onLayout(
        oldAttributes: PrintAttributes?,
        newAttributes: PrintAttributes,
        cancellationSignal: CancellationSignal?,
        callback: LayoutResultCallback,
        extras: Bundle?
    ) {
        if (cancellationSignal?.isCanceled == true) {
            callback.onLayoutCancelled()
            return
        }
        printAttributes = newAttributes
        val info = PrintDocumentInfo.Builder("medbill_receipt.pdf")
            .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
            .setPageCount(1)
            .build()
        callback.onLayoutFinished(info, true)
    }

    override fun onWrite(
        pages: Array<out PageRange>?,
        destination: ParcelFileDescriptor,
        cancellationSignal: CancellationSignal?,
        callback: WriteResultCallback
    ) {
        val attrs = printAttributes ?: PrintAttributes.Builder().build()
        val pdf = PrintedPdfDocument(context, attrs)
        try {
            val page = pdf.startPage(0)
            if (cancellationSignal?.isCanceled == true) {
                callback.onWriteCancelled()
                pdf.close()
                return
            }

            val canvas = page.canvas
            val maxChars = lines.maxOfOrNull { it.length }?.coerceAtLeast(32) ?: 32
            val margin = 10f
            val usableWidth = (canvas.width - margin * 2f).coerceAtLeast(80f)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                typeface = Typeface.MONOSPACE
                textSize = (usableWidth / (maxChars * 0.62f)).coerceIn(6.5f, 11f)
            }
            val lineHeight = paint.fontSpacing * 1.15f
            var y = margin + paint.textSize
            lines.forEach { line ->
                if (y <= canvas.height - margin) {
                    canvas.drawText(line, margin, y, paint)
                }
                y += lineHeight
            }
            pdf.finishPage(page)

            FileOutputStream(destination.fileDescriptor).use { out ->
                pdf.writeTo(out)
            }
            callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
        } catch (e: Exception) {
            callback.onWriteFailed(e.localizedMessage ?: "PDF write failed")
        } finally {
            pdf.close()
        }
    }
}
