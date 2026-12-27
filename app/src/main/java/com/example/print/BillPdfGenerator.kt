package com.example.print

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.core.content.FileProvider
import com.example.data.Bill
import com.example.data.BillFormatters
import com.example.data.ShopSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

object BillPdfGenerator {

    private const val PAGE_WIDTH = 595
    private const val PAGE_HEIGHT = 842
    private const val MARGIN = 36f
    private const val CONTENT_WIDTH = PAGE_WIDTH - (MARGIN * 2f)

    suspend fun generateBillPdfUri(
        context: Context,
        bill: Bill,
        shop: ShopSettings
    ): Result<Uri> = withContext(Dispatchers.IO) {
        val pdfDocument = PdfDocument()
        try {
            val sharedDir = File(context.cacheDir, "shared_bills").apply { mkdirs() }
            cleanupOldPdfs(sharedDir)

            val safeBillNo = bill.billNumber.replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank { "Receipt" }
            val pdfFile = File(sharedDir, "MedBill_${safeBillNo}.pdf")

            val brandColor = Color.rgb(12, 104, 91)
            val brandTint = Color.rgb(236, 246, 244)
            val altRowColor = Color.rgb(248, 250, 249)
            val borderColor = Color.rgb(212, 224, 221)
            val inkColor = Color.rgb(20, 32, 29)
            val mutedColor = Color.rgb(92, 109, 105)

            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = brandColor
                textSize = 20f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            val headerSubPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = mutedColor
                textSize = 10.5f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            }
            val headerMetaBoldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = inkColor
                textSize = 10.5f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            val sectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = brandColor
                textSize = 10f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = inkColor
                textSize = 10.5f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            }
            val bodyBoldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = inkColor
                textSize = 10.5f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            val smallMutedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = mutedColor
                textSize = 9.5f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            }
            val totalPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = brandColor
                textSize = 14f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
            }
            val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                color = borderColor
                strokeWidth = 1f
            }

            var pageNumber = 1
            var page = pdfDocument.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create())
            var canvas = page.canvas
            var y = MARGIN

            fun startNextPage() {
                pdfDocument.finishPage(page)
                pageNumber += 1
                page = pdfDocument.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create())
                canvas = page.canvas
                y = MARGIN
            }

            // Top accent bar
            fillPaint.color = brandColor
            canvas.drawRect(0f, 0f, PAGE_WIDTH.toFloat(), 10f, fillPaint)
            y = 34f

            // Store header
            val storeName = shop.shopName.ifBlank { "My Medical Store" }
            canvas.drawText(storeName, MARGIN, y, titlePaint)

            val invoiceBadge = "TAX / CASH INVOICE"
            val badgeWidth = sectionPaint.measureText(invoiceBadge) + 18f
            val badgeRect = RectF(PAGE_WIDTH - MARGIN - badgeWidth, y - 16f, PAGE_WIDTH - MARGIN, y + 4f)
            fillPaint.color = brandTint
            canvas.drawRoundRect(badgeRect, 6f, 6f, fillPaint)
            canvas.drawText(invoiceBadge, badgeRect.left + 9f, y - 2.5f, sectionPaint)

            y += 16f
            if (shop.shopAddress.isNotBlank()) {
                wrapLine(shop.shopAddress, headerSubPaint, CONTENT_WIDTH).forEach { line ->
                    canvas.drawText(line, MARGIN, y, headerSubPaint)
                    y += 14f
                }
            }
            val contactParts = buildList {
                if (shop.shopPhone.isNotBlank()) add("Ph: ${shop.shopPhone}")
                if (shop.licenseNumber.isNotBlank()) add("D.L. No: ${shop.licenseNumber}")
            }
            if (contactParts.isNotEmpty()) {
                wrapLine(contactParts.joinToString("   |   "), headerMetaBoldPaint, CONTENT_WIDTH).forEach { line ->
                    canvas.drawText(line, MARGIN, y, headerMetaBoldPaint)
                    y += 14f
                }
            }

            y += 6f

            // Bill metadata card
            val customerLabel = bill.customerName.ifBlank { "Walk-in Customer" }
            val metaBoxHeight = 52f
            val metaRect = RectF(MARGIN, y, PAGE_WIDTH - MARGIN, y + metaBoxHeight)
            fillPaint.color = brandTint
            canvas.drawRoundRect(metaRect, 8f, 8f, fillPaint)
            canvas.drawRoundRect(metaRect, 8f, 8f, strokePaint)

            val colMid = MARGIN + CONTENT_WIDTH * 0.54f
            canvas.drawText("Bill No: ${bill.billNumber}", MARGIN + 12f, y + 20f, bodyBoldPaint)
            canvas.drawText("Date: ${BillFormatters.formatDateTime(bill.createdAt)}", colMid, y + 20f, bodyPaint)
            canvas.drawText("Customer: ${truncateText(customerLabel, bodyPaint, CONTENT_WIDTH * 0.50f - 16f)}", MARGIN + 12f, y + 39f, bodyPaint)
            canvas.drawText("Payment: ${bill.paymentModeEnum.label}", colMid, y + 39f, bodyBoldPaint)

            y += metaBoxHeight + 16f

            // Table column coordinates
            val colNoX = MARGIN + 8f
            val colItemX = MARGIN + 32f
            val colQtyRight = PAGE_WIDTH - MARGIN - 165f
            val colRateRight = PAGE_WIDTH - MARGIN - 88f
            val colAmtRight = PAGE_WIDTH - MARGIN - 8f
            val itemMaxWidth = colQtyRight - colItemX - 24f

            fun drawTableHeader() {
                val headerRect = RectF(MARGIN, y, PAGE_WIDTH - MARGIN, y + 26f)
                fillPaint.color = brandColor
                canvas.drawRoundRect(headerRect, 6f, 6f, fillPaint)
                val whiteBold = Paint(bodyBoldPaint).apply { color = Color.WHITE; textSize = 10f }
                canvas.drawText("#", colNoX, y + 17f, whiteBold)
                canvas.drawText("MEDICINE / PACK / EXP", colItemX, y + 17f, whiteBold)
                drawRightAligned(canvas, "QTY", colQtyRight, y + 17f, whiteBold)
                drawRightAligned(canvas, "RATE", colRateRight, y + 17f, whiteBold)
                drawRightAligned(canvas, "AMOUNT", colAmtRight, y + 17f, whiteBold)
                y += 30f
            }

            drawTableHeader()

            // Line items
            bill.items.forEachIndexed { idx, item ->
                val nameLines = wrapLine(item.medicineName, bodyBoldPaint, itemMaxWidth).ifEmpty { listOf(item.medicineName) }
                val metaText = buildString {
                    append(item.packUnit.ifBlank { "Unit" })
                    if (item.expiryDate.isNotBlank()) append("  |  Exp: ${item.expiryDate}")
                }
                val metaLines = wrapLine(metaText, smallMutedPaint, itemMaxWidth)
                val rowHeight = (nameLines.size * 14f) + (metaLines.size * 12.5f) + 12f

                if (y + rowHeight > PAGE_HEIGHT - 120f) {
                    startNextPage()
                    drawTableHeader()
                }

                if (idx % 2 == 1) {
                    fillPaint.color = altRowColor
                    canvas.drawRect(MARGIN, y - 4f, PAGE_WIDTH - MARGIN, y + rowHeight - 4f, fillPaint)
                }

                var textY = y + 10f
                canvas.drawText("${idx + 1}", colNoX, textY, bodyPaint)
                drawRightAligned(canvas, item.quantity.toString(), colQtyRight, textY, bodyPaint)
                drawRightAligned(canvas, BillFormatters.formatInr(item.unitPrice), colRateRight, textY, bodyPaint)
                drawRightAligned(canvas, BillFormatters.formatInr(item.lineTotal), colAmtRight, textY, bodyBoldPaint)

                nameLines.forEach { line ->
                    canvas.drawText(line, colItemX, textY, bodyBoldPaint)
                    textY += 14f
                }
                metaLines.forEach { line ->
                    canvas.drawText(line, colItemX, textY, smallMutedPaint)
                    textY += 12.5f
                }

                y += rowHeight
                canvas.drawLine(MARGIN, y - 4f, PAGE_WIDTH - MARGIN, y - 4f, strokePaint)
            }

            // Ensure totals fit on current page
            if (y + 115f > PAGE_HEIGHT - MARGIN) {
                startNextPage()
            }

            y += 14f
            val summaryLeft = PAGE_WIDTH - MARGIN - 230f
            canvas.drawText("Subtotal", summaryLeft, y, bodyPaint)
            drawRightAligned(canvas, BillFormatters.formatInr(bill.subtotal), colAmtRight, y, bodyBoldPaint)
            y += 18f

            if (bill.discountPercent > 0.0) {
                val discPaint = Paint(bodyPaint).apply { color = brandColor }
                canvas.drawText(
                    "Discount (${BillFormatters.formatPlainPrice(bill.discountPercent)}%)",
                    summaryLeft,
                    y,
                    discPaint
                )
                drawRightAligned(
                    canvas,
                    "-${BillFormatters.formatInr(bill.discountAmount)}",
                    colAmtRight,
                    y,
                    discPaint
                )
                y += 18f
            }

            y += 2f
            val totalBox = RectF(summaryLeft - 10f, y - 18f, PAGE_WIDTH - MARGIN, y + 14f)
            fillPaint.color = brandTint
            canvas.drawRoundRect(totalBox, 8f, 8f, fillPaint)
            canvas.drawRoundRect(totalBox, 8f, 8f, strokePaint)

            canvas.drawText("TOTAL PAYABLE", summaryLeft, y + 2f, bodyBoldPaint)
            drawRightAligned(canvas, BillFormatters.formatInr(bill.grandTotal), colAmtRight, y + 3f, totalPaint)

            // Footer
            val footerY = (PAGE_HEIGHT - MARGIN).coerceAtLeast(y + 40f)
            canvas.drawLine(MARGIN, footerY - 18f, PAGE_WIDTH - MARGIN, footerY - 18f, strokePaint)
            canvas.drawText("Get well soon! Thank you for visiting $storeName.", MARGIN, footerY, smallMutedPaint)

            pdfDocument.finishPage(page)
            FileOutputStream(pdfFile).use { fos ->
                pdfDocument.writeTo(fos)
            }

            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                pdfFile
            )
            Result.success(uri)
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            pdfDocument.close()
        }
    }

    private fun cleanupOldPdfs(dir: File) {
        val files = dir.listFiles()?.sortedByDescending { it.lastModified() } ?: return
        files.drop(15).forEach { runCatching { it.delete() } }
    }

    private fun drawRightAligned(canvas: Canvas, text: String, rightX: Float, y: Float, paint: Paint) {
        val w = paint.measureText(text)
        canvas.drawText(text, rightX - w, y, paint)
    }

    private fun wrapLine(text: String, paint: Paint, maxWidth: Float): List<String> {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return emptyList()
        val words = trimmed.split(Regex("\\s+"))
        val lines = mutableListOf<String>()
        var current = StringBuilder()
        words.forEach { word ->
            val candidate = if (current.isEmpty()) word else "$current $word"
            if (paint.measureText(candidate) <= maxWidth) {
                current = StringBuilder(candidate)
            } else {
                if (current.isNotEmpty()) lines.add(current.toString())
                current = StringBuilder(truncateText(word, paint, maxWidth))
            }
        }
        if (current.isNotEmpty()) lines.add(current.toString())
        return lines
    }

    private fun truncateText(text: String, paint: Paint, maxWidth: Float): String {
        if (paint.measureText(text) <= maxWidth) return text
        var end = text.length
        while (end > 1 && paint.measureText(text.substring(0, end) + "…") > maxWidth) {
            end--
        }
        return text.substring(0, end.coerceAtLeast(1)) + "…"
    }
}
