package com.example.data

import android.content.Context
import android.net.Uri
import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "PdfMedicineExtractor"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L
private const val MAX_PDF_BYTES = 15 * 1024 * 1024 // Keep comfortably under Gemini's 20 MB inline limit

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

data class ExtractedMedicineDraft(
    val tempId: String,
    val name: String,
    val packUnit: String,
    val price: Double,
    val stockQty: Long,
    val hsnCode: String,
    val expiryDate: String,
    val mfg: String,
    val selected: Boolean = true
)

class PdfMedicineExtractor(private val context: Context) {

    private val appContext = context.applicationContext

    private val medicineListSchema = Schema.obj(
        properties = mapOf(
            "medicines" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "name" to Schema.string(description = "Medicine or product name, concise, max 80 chars"),
                        "packUnit" to Schema.string(description = "Pack or unit size like 'Strip of 10', '15 Tabs', '100 ml Bottle'. Default 'Strip of 10' if unknown."),
                        "price" to Schema.double(description = "MRP or selling price per pack/unit in INR (>= 0)."),
                        "stockQty" to Schema.integer(description = "Quantity or stock count (>= 0). Use 0 if omitted."),
                        "hsnCode" to Schema.string(description = "HSN code such as '30049099'. Empty string if absent."),
                        "expiryDate" to Schema.string(description = "Expiry date such as '08/2027' or 'Aug-27'. Empty string if absent."),
                        "mfg" to Schema.string(description = "Manufacturer or company/brand name such as 'Cipla' or 'Sun Pharma'. Empty string if absent.")
                    ),
                    optionalProperties = listOf("packUnit", "stockQty", "hsnCode", "expiryDate", "mfg")
                ),
                description = "All medicine line items extracted from the PDF."
            )
        )
    )

    private val systemPrompt = content {
        text(
            "You extract pharmacy medicine catalogs, wholesaler invoices, and stock lists into structured JSON. " +
                "For every medicine row in the PDF, extract name, packUnit, MRP/selling price in INR, qty/stockQty, " +
                "hsnCode (HSN), expiryDate (EXP), and mfg (Manufacturer/Mfg/Company). " +
                "Do not invent data; leave optional strings empty if not shown in the document."
        )
    }

    private fun buildConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = medicineListSchema
        maxOutputTokens = 8192
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = buildConfig(ThinkingLevel.LOW),
            systemInstruction = systemPrompt
        )
    }

    private val fallbackModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = buildConfig(ThinkingLevel.MINIMAL),
            systemInstruction = systemPrompt
        )
    }

    suspend fun extractFromPdf(uri: Uri): Result<List<ExtractedMedicineDraft>> {
        return try {
            val pdfBytes = readPdfBytes(uri)
            val prompt = content {
                inlineData(pdfBytes, "application/pdf")
                text(
                    "Extract every medicine item from this PDF including name, pack/unit, price (prefer MRP if shown, otherwise rate), " +
                        "quantity, HSN code, expiry date (EXP), and manufacturer (MFG)."
                )
            }

            val jsonText = runWithFallback { model ->
                val buffer = StringBuilder()
                model.generateContentStream(prompt).collect { chunk ->
                    buffer.append(chunk.text.orEmpty())
                }
                buffer.toString()
            }

            if (jsonText.isBlank()) {
                return Result.failure(IllegalStateException("AI returned an empty response for this PDF."))
            }

            val parsed = parseExtractedMedicines(jsonText)
            if (parsed.isEmpty()) {
                Result.failure(IllegalStateException("No medicines were detected in this PDF."))
            } else {
                Result.success(parsed)
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "PDF extraction timed out after fallback attempt", e)
            Result.failure(IllegalStateException("PDF reading timed out. Please try a smaller or clearer PDF."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "PDF extraction failed", e)
            Result.failure(IllegalStateException(e.localizedMessage ?: "Failed to read medicines from PDF."))
        }
    }

    private suspend fun readPdfBytes(uri: Uri): ByteArray = withContext(Dispatchers.IO) {
        val bytes = appContext.contentResolver.openInputStream(uri)?.use { input ->
            val buffer = ByteArray(16 * 1024)
            val output = java.io.ByteArrayOutputStream()
            var total = 0
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                total += read
                require(total <= MAX_PDF_BYTES) {
                    "PDF is larger than 15 MB. Please upload a smaller PDF."
                }
                output.write(buffer, 0, read)
            }
            output.toByteArray()
        } ?: throw IllegalStateException("Unable to open the selected PDF file.")

        require(bytes.isNotEmpty()) { "Selected PDF file is empty." }
        bytes
    }

    private fun parseExtractedMedicines(jsonText: String): List<ExtractedMedicineDraft> {
        val root = JSONObject(jsonText)
        val arr = root.optJSONArray("medicines") ?: return emptyList()
        val list = ArrayList<ExtractedMedicineDraft>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val name = obj.optString("name", "").trim().take(80)
            if (name.isEmpty()) continue
            val packUnit = obj.optString("packUnit", "").trim().ifBlank { "Strip of 10" }.take(30)
            val rawPrice = obj.optDouble("price", 0.0)
            val safePrice = if (rawPrice.isFinite() && rawPrice >= 0.0) roundMoney(rawPrice).coerceAtMost(1_000_000.0) else 0.0
            val stockQty = obj.optLong("stockQty", 0L).coerceIn(0L, 1_000_000L)
            val hsnCode = obj.optString("hsnCode", "").trim().take(20)
            val expiryDate = obj.optString("expiryDate", "").trim().take(20)
            val mfg = obj.optString("mfg", "").trim().take(80)
            list.add(
                ExtractedMedicineDraft(
                    tempId = "pdf_${i}_${System.nanoTime()}",
                    name = name,
                    packUnit = packUnit,
                    price = safePrice,
                    stockQty = stockQty,
                    hsnCode = hsnCode,
                    expiryDate = expiryDate,
                    mfg = mfg,
                    selected = true
                )
            )
        }
        return list
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
    }
}
