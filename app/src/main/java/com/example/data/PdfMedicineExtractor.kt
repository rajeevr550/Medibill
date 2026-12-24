package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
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
import java.io.ByteArrayOutputStream
import kotlin.math.max

private const val TAG = "PdfMedicineExtractor"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L
private const val MAX_INLINE_BYTES = 15 * 1024 * 1024 // Safely under Gemini's 20 MB inline limit
private const val MAX_IMAGE_DIMENSION = 1920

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
                description = "All medicine items extracted from the document or photo."
            )
        )
    )

    private val systemPrompt = content {
        text(
            "You extract pharmacy medicine catalogs, wholesaler invoices, stock lists, and medicine strip/box photos into structured JSON. " +
                "For every medicine item visible, extract name, packUnit, MRP/selling price in INR, qty/stockQty, " +
                "hsnCode (HSN), expiryDate (EXP), and mfg (Manufacturer/Mfg/Company). " +
                "Do not invent data; leave optional strings empty if not visible."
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

    suspend fun extractFromPdf(uri: Uri): Result<List<ExtractedMedicineDraft>> =
        extractFromInlineMedia(
            readMediaBytes = { readPdfBytes(uri) to "application/pdf" },
            promptText = "Extract every medicine item from this PDF including name, pack/unit, price (prefer MRP if shown, otherwise rate), " +
                "quantity, HSN code, expiry date (EXP), and manufacturer (MFG).",
            emptyMessage = "No medicines were detected in this PDF."
        )

    suspend fun extractFromImage(uri: Uri): Result<List<ExtractedMedicineDraft>> =
        extractFromInlineMedia(
            readMediaBytes = { readCompressedJpegBytes(uri) to "image/jpeg" },
            promptText = "Extract every medicine shown in this photo (invoice/bill/stock sheet or medicine strip/box). " +
                "Read name, pack/unit, MRP/price in INR, quantity if shown, HSN code, expiry date (EXP), and manufacturer (MFG).",
            emptyMessage = "No medicines could be read from this photo. Please try a clearer, well-lit photo."
        )

    private suspend fun extractFromInlineMedia(
        readMediaBytes: suspend () -> Pair<ByteArray, String>,
        promptText: String,
        emptyMessage: String
    ): Result<List<ExtractedMedicineDraft>> {
        return try {
            val (mediaBytes, mimeType) = readMediaBytes()
            val prompt = content {
                inlineData(mediaBytes, mimeType)
                text(promptText)
            }

            val jsonText = runWithFallback { model ->
                val buffer = StringBuilder()
                model.generateContentStream(prompt).collect { chunk ->
                    buffer.append(chunk.text.orEmpty())
                }
                buffer.toString()
            }

            if (jsonText.isBlank()) {
                return Result.failure(IllegalStateException("AI returned an empty response."))
            }

            val parsed = parseExtractedMedicines(jsonText)
            if (parsed.isEmpty()) {
                Result.failure(IllegalStateException(emptyMessage))
            } else {
                Result.success(parsed)
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Extraction timed out after fallback attempt", e)
            Result.failure(IllegalStateException("Reading timed out. Please try again with a clearer or smaller file."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Extraction failed", e)
            Result.failure(IllegalStateException(e.localizedMessage ?: "Failed to read medicines."))
        }
    }

    private suspend fun readPdfBytes(uri: Uri): ByteArray = withContext(Dispatchers.IO) {
        val bytes = appContext.contentResolver.openInputStream(uri)?.use { input ->
            val buffer = ByteArray(16 * 1024)
            val output = ByteArrayOutputStream()
            var total = 0
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                total += read
                require(total <= MAX_INLINE_BYTES) {
                    "PDF is larger than 15 MB. Please upload a smaller PDF."
                }
                output.write(buffer, 0, read)
            }
            output.toByteArray()
        } ?: throw IllegalStateException("Unable to open the selected PDF file.")

        require(bytes.isNotEmpty()) { "Selected PDF file is empty." }
        bytes
    }

    private suspend fun readCompressedJpegBytes(uri: Uri): ByteArray = withContext(Dispatchers.IO) {
        val resolver = appContext.contentResolver

        val orientation = resolver.openInputStream(uri)?.use { input ->
            try {
                ExifInterface(input).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            } catch (_: Exception) {
                ExifInterface.ORIENTATION_NORMAL
            }
        } ?: ExifInterface.ORIENTATION_NORMAL

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { input ->
            BitmapFactory.decodeStream(input, null, bounds)
        } ?: throw IllegalStateException("Unable to open captured photo.")

        val rawW = bounds.outWidth
        val rawH = bounds.outHeight
        require(rawW > 0 && rawH > 0) { "Captured photo could not be decoded." }

        var sampleSize = 1
        while (max(rawW / sampleSize, rawH / sampleSize) > MAX_IMAGE_DIMENSION * 2) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val sampledBitmap = resolver.openInputStream(uri)?.use { input ->
            BitmapFactory.decodeStream(input, null, decodeOpts)
        } ?: throw IllegalStateException("Unable to decode captured photo.")

        val orientedBitmap = rotateIfNeeded(sampledBitmap, orientation)
        val finalBitmap = scaleDownIfNeeded(orientedBitmap, MAX_IMAGE_DIMENSION)

        val out = ByteArrayOutputStream()
        finalBitmap.compress(Bitmap.CompressFormat.JPEG, 88, out)
        val bytes = out.toByteArray()
        finalBitmap.recycle()

        require(bytes.isNotEmpty() && bytes.size <= MAX_INLINE_BYTES) {
            "Photo size is too large to process."
        }
        bytes
    }

    private fun rotateIfNeeded(bitmap: Bitmap, orientation: Int): Bitmap {
        val degrees = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        if (degrees == 0f) return bitmap
        val matrix = Matrix().apply { postRotate(degrees) }
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (rotated !== bitmap) {
            bitmap.recycle()
        }
        return rotated
    }

    private fun scaleDownIfNeeded(bitmap: Bitmap, maxDim: Int): Bitmap {
        val largest = max(bitmap.width, bitmap.height)
        if (largest <= maxDim) return bitmap
        val ratio = maxDim.toFloat() / largest.toFloat()
        val targetW = (bitmap.width * ratio).toInt().coerceAtLeast(1)
        val targetH = (bitmap.height * ratio).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
        if (scaled !== bitmap) {
            bitmap.recycle()
        }
        return scaled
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
                    tempId = "scan_${i}_${System.nanoTime()}",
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
