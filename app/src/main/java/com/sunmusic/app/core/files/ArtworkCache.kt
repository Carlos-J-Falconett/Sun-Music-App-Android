package com.sunmusic.app.core.files

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color as AndroidColor
import android.graphics.Matrix
import android.media.ExifInterface
import android.util.LruCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.get
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs

data class CoverPalette(
    val start: Color,
    val end: Color,
    val spineStart: Color,
    val spineMid: Color,
    val spineEnd: Color,
    val accentCircle: Color
)

class ArtworkCache(context: Context) {

    // Persistent storage so synced & imported album covers survive OS cache cleanup;
    // legacyCacheDir is checked on read so previously cached covers keep working seamlessly.
    private val storageDir = File(context.applicationContext.filesDir, "sun_artwork")
    private val legacyCacheDir = File(context.applicationContext.cacheDir, "sun_artwork")
    private val cacheGeneration = AtomicLong(0L)
    private val inFlightLoads = ConcurrentHashMap<String, Deferred<ImageBitmap?>>()
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // Bounded by decoded bytes (1/8 of the app heap) rather than entry count, so large covers
    // can't push the process toward OOM while small ones still get plenty of cache slots.
    private val memoryCache = object : LruCache<String, ImageBitmap>(
        (Runtime.getRuntime().maxMemory() / 8L / 1024L).toInt().coerceAtLeast(8 * 1024)
    ) {
        override fun sizeOf(key: String, value: ImageBitmap): Int =
            (value.asAndroidBitmap().allocationByteCount / 1024).coerceAtLeast(1)
    }

    private val accentCache = LruCache<String, Color>(128)
    private val duoCache = LruCache<String, CoverDuoTone>(128)

    /** Synchronous memory-cache lookup so composables can show cached artwork on their first frame. */
    fun peekArtwork(key: String?): ImageBitmap? =
        if (key.isNullOrBlank()) null else memoryCache.get(key)

    /** Synchronous memory-cache lookup for sampled artwork accent colors. */
    fun peekArtworkAccent(key: String?): Color? =
        if (key.isNullOrBlank()) null else accentCache.get(key)

    /** Synchronous memory-cache lookup for a cover's two most common colours. */
    fun peekCoverDuoTone(key: String?): CoverDuoTone? =
        if (key.isNullOrBlank()) null else duoCache.get(key)

    /** The cover's most common colour and its most common contrasting one (see [coverDuoTone]). */
    suspend fun loadCoverDuoTone(key: String): CoverDuoTone? {
        if (key.isBlank() || !isValidKey(key)) return null
        duoCache.get(key)?.let { return it }
        val gen = cacheGeneration.get()
        val bitmap = loadArtwork(key)?.asAndroidBitmap() ?: return null
        return withContext(Dispatchers.Default) {
            val stepX = (bitmap.width / 48).coerceAtLeast(1)
            val stepY = (bitmap.height / 48).coerceAtLeast(1)
            val pixels = IntArray(((bitmap.width + stepX - 1) / stepX) * ((bitmap.height + stepY - 1) / stepY))
            var n = 0
            for (y in 0 until bitmap.height step stepY) for (x in 0 until bitmap.width step stepX) {
                if (n < pixels.size) pixels[n++] = bitmap[x, y]
            }
            coverDuoTone(pixels.copyOf(n))?.also { if (cacheGeneration.get() == gen) duoCache.put(key, it) }
        }
    }

    private fun resolveExistingFile(key: String): File? {
        val persistent = File(storageDir, "$key.jpg")
        if (persistent.exists() && persistent.length() > 0L) return persistent
        val legacy = File(legacyCacheDir, "$key.jpg")
        if (legacy.exists() && legacy.length() > 0L) return legacy
        return null
    }

    fun evictFromMemory(key: String?) {
        if (key.isNullOrBlank()) return
        memoryCache.remove(key)
        accentCache.remove(key)
        duoCache.remove(key)
    }

    suspend fun saveArtworkBytes(bytes: ByteArray): String? = withContext(Dispatchers.IO) {
        if (bytes.isEmpty() || bytes.size > MAX_ARTWORK_BYTES) return@withContext null
        val key = sha256Short(bytes)
        if (!isValidKey(key)) return@withContext null

        val gen = cacheGeneration.get()
        storageDir.mkdirs()
        val outFile = File(storageDir, "$key.jpg")
        if (outFile.exists() && outFile.length() > 0L) return@withContext key

        val decoded = decodeBoundedBitmap(bytes, maxDimension = 512) ?: return@withContext null
        val bitmap = applyExifOrientation(decoded, bytes)
        val tmpFile = File(storageDir, "$key.${UUID.randomUUID()}.tmp")
        try {
            val compressed = FileOutputStream(tmpFile).use { stream ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 86, stream)
            }
            if (!compressed || tmpFile.length() <= 0L) {
                tmpFile.delete()
                return@withContext null
            }
            if (!tmpFile.renameTo(outFile)) {
                if (outFile.exists() && outFile.length() > 0L) {
                    tmpFile.delete()
                } else {
                    tmpFile.copyTo(outFile, overwrite = true)
                    tmpFile.delete()
                }
            }
            if (cacheGeneration.get() == gen) {
                memoryCache.put(key, bitmap.asImageBitmap())
            }
            key
        } catch (ce: CancellationException) {
            tmpFile.delete()
            throw ce
        } catch (_: Exception) {
            tmpFile.delete()
            null
        }
    }

    suspend fun loadArtwork(key: String?): ImageBitmap? {
        if (key.isNullOrBlank() || !isValidKey(key)) return null
        memoryCache.get(key)?.let { return it }
        val gen = cacheGeneration.get()

        val holder = arrayOfNulls<Deferred<ImageBitmap?>>(1)
        val deferred = inFlightLoads.computeIfAbsent(key) { k ->
            val created = ioScope.async(start = CoroutineStart.LAZY) {
                try {
                    val file = resolveExistingFile(k) ?: return@async null
                    val bmp = decodeBoundedBitmapFromFile(file.absolutePath, maxDimension = 512)
                        ?: return@async null
                    val imageBitmap = bmp.asImageBitmap()
                    if (cacheGeneration.get() == gen) {
                        memoryCache.put(k, imageBitmap)
                    }
                    imageBitmap
                } finally {
                    holder[0]?.let { inFlightLoads.remove(k, it) }
                }
            }
            holder[0] = created
            created
        }
        deferred.start()
        return deferred.await()
    }

    fun hasArtwork(key: String?): Boolean {
        if (key.isNullOrBlank() || !isValidKey(key)) return false
        return resolveExistingFile(key) != null
    }

    fun loadArtworkBytesBlocking(key: String?): ByteArray? {
        if (key.isNullOrBlank() || !isValidKey(key)) return null
        val file = resolveExistingFile(key) ?: return null
        return runCatching { file.readBytes() }.getOrNull()
    }

    suspend fun loadArtworkBytes(key: String?): ByteArray? {
        if (key.isNullOrBlank() || !isValidKey(key)) return null
        return withContext(Dispatchers.IO) {
            loadArtworkBytesBlocking(key)
        }
    }

    fun importArtworkBytesWithKeyBlocking(key: String, bytes: ByteArray): Boolean {
        if (!isValidKey(key) || bytes.isEmpty() || bytes.size > MAX_ARTWORK_BYTES) return false
        storageDir.mkdirs()
        val outFile = File(storageDir, "$key.jpg")
        if (outFile.exists() && outFile.length() > 0L) return true

        val decoded = decodeBoundedBitmap(bytes, maxDimension = 512) ?: return false
        val bitmap = applyExifOrientation(decoded, bytes)
        val tmpFile = File(storageDir, "$key.${UUID.randomUUID()}.tmp")
        return try {
            val compressed = FileOutputStream(tmpFile).use { stream ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 86, stream)
            }
            if (!compressed || tmpFile.length() <= 0L) {
                tmpFile.delete()
                return false
            }
            if (!tmpFile.renameTo(outFile)) {
                if (outFile.exists() && outFile.length() > 0L) {
                    tmpFile.delete()
                } else {
                    tmpFile.copyTo(outFile, overwrite = true)
                    tmpFile.delete()
                }
            }
            evictFromMemory(key)
            true
        } catch (ce: CancellationException) {
            tmpFile.delete()
            throw ce
        } catch (_: Exception) {
            tmpFile.delete()
            false
        }
    }

    /**
     * Imports artwork bytes from a backup archive while preserving its exact content key so all
     * restored Track and ArtistImage references resolve immediately without rewriting keys.
     * Validates key format and image decodability before writing atomically to persistent storage.
     */
    suspend fun importArtworkBytesWithKey(key: String, bytes: ByteArray): Boolean = withContext(Dispatchers.IO) {
        importArtworkBytesWithKeyBlocking(key, bytes)
    }

    suspend fun loadArtworkAccent(key: String): Color? {
        if (key.isBlank() || !isValidKey(key)) return null
        accentCache.get(key)?.let { return it }
        val gen = cacheGeneration.get()
        val bitmap = loadArtwork(key)?.asAndroidBitmap() ?: return null
        return withContext(Dispatchers.Default) {
            sampleArtworkAccent(bitmap).also { color ->
                if (cacheGeneration.get() == gen) {
                    accentCache.put(key, color)
                }
            }
        }
    }

    /** Gives decoded covers back when Android asks (the files on disk are untouched). */
    fun trimMemory(level: Int) {
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
            memoryCache.evictAll()
        } else if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            memoryCache.trimToSize(memoryCache.maxSize() / 2)
        }
    }

    fun clearAll() {
        cacheGeneration.incrementAndGet()
        inFlightLoads.clear()
        accentCache.evictAll()
        duoCache.evictAll()
        memoryCache.evictAll()
        if (storageDir.exists()) {
            storageDir.listFiles()?.forEach { it.delete() }
        }
        if (legacyCacheDir.exists()) {
            legacyCacheDir.listFiles()?.forEach { it.delete() }
        }
    }

    private fun sampleArtworkAccent(bitmap: Bitmap): Color {
        val hueWeights = FloatArray(24)
        val saturations = FloatArray(hueWeights.size)
        val brightness = FloatArray(hueWeights.size)
        val hsv = FloatArray(3)
        var totalBrightness = 0f
        var samples = 0
        for (y in 0 until bitmap.height step (bitmap.height / 32).coerceAtLeast(1)) {
            for (x in 0 until bitmap.width step (bitmap.width / 32).coerceAtLeast(1)) {
                AndroidColor.colorToHSV(bitmap[x, y], hsv)
                totalBrightness += hsv[2]
                samples++
                if (hsv[1] < 0.18f || hsv[2] < 0.12f) continue
                val bucket = ((hsv[0] + 7.5f) / 15f).toInt() % hueWeights.size
                val weight = hsv[1] * hsv[2]
                hueWeights[bucket] += weight
                saturations[bucket] += hsv[1] * weight
                brightness[bucket] += hsv[2] * weight
            }
        }
        val bucket = hueWeights.indices.maxBy { hueWeights[it] }
        val weight = hueWeights[bucket]
        return if (weight > 0f) {
            Color.hsv(
                hue = bucket * 15f,
                saturation = (saturations[bucket] / weight).coerceIn(0f, 1f),
                value = (brightness[bucket] / weight).coerceIn(0.62f, 1f)
            )
        } else {
            val gray = (totalBrightness / samples.coerceAtLeast(1)).coerceIn(0.62f, 0.86f)
            Color(gray, gray, gray)
        }
    }

    private fun computeSampleSize(outWidth: Int, outHeight: Int, maxDimension: Int): Int {
        var sampleSize = 1
        while (outWidth / sampleSize > maxDimension || outHeight / sampleSize > maxDimension) {
            sampleSize *= 2
        }
        return sampleSize
    }

    private fun scaleDownIfNeeded(bitmap: Bitmap, maxDimension: Int): Bitmap {
        val maxSide = maxOf(bitmap.width, bitmap.height)
        if (maxSide <= maxDimension) return bitmap
        val scale = maxDimension.toFloat() / maxSide.toFloat()
        val targetW = (bitmap.width * scale).toInt().coerceAtLeast(1)
        val targetH = (bitmap.height * scale).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
        if (scaled !== bitmap) {
            bitmap.recycle()
        }
        return scaled
    }

    private fun applyExifOrientation(bitmap: Bitmap, bytes: ByteArray): Bitmap {
        val orientation = runCatching {
            ExifInterface(ByteArrayInputStream(bytes)).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> return bitmap
        }
        val transformed = runCatching {
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        }.getOrNull() ?: return bitmap
        if (transformed !== bitmap) {
            bitmap.recycle()
        }
        return transformed
    }

    private fun decodeBoundedBitmap(bytes: ByteArray, maxDimension: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = computeSampleSize(bounds.outWidth, bounds.outHeight, maxDimension)
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts) ?: return null
        return scaleDownIfNeeded(decoded, maxDimension)
    }

    private fun decodeBoundedBitmapFromFile(filePath: String, maxDimension: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(filePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = computeSampleSize(bounds.outWidth, bounds.outHeight, maxDimension)
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        val decoded = BitmapFactory.decodeFile(filePath, decodeOpts) ?: return null
        return scaleDownIfNeeded(decoded, maxDimension)
    }

    private fun isValidKey(key: String): Boolean = VALID_KEY_REGEX.matches(key)

    private fun sha256Short(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.take(12).joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val MAX_ARTWORK_BYTES = 15 * 1024 * 1024
        private val VALID_KEY_REGEX = Regex("^[0-9a-f]{16,64}$")
        private val PALETTES = listOf(
            // Tidewaters Lime-Green
            CoverPalette(
                start = Color(0xFFDDE654),
                end = Color(0xFF3E6F1E),
                spineStart = Color(0xFF9AC938),
                spineMid = Color(0xFF4F8722),
                spineEnd = Color(0xFF284B14),
                accentCircle = Color(0x38FFFFFF)
            ),
            // Aurora Vale Warm Sunset Coral-Olive
            CoverPalette(
                start = Color(0xFFDF5242),
                end = Color(0xFF6B6524),
                spineStart = Color(0xFFD6513C),
                spineMid = Color(0xFFE95C3A),
                spineEnd = Color(0xFF5A5D62),
                accentCircle = Color(0x30FFFFFF)
            ),
            // Prism Magenta-Wine
            CoverPalette(
                start = Color(0xFFBD2E8A),
                end = Color(0xFF4A172D),
                spineStart = Color(0xFFB52B85),
                spineMid = Color(0xFF8C1E5C),
                spineEnd = Color(0xFF4A1228),
                accentCircle = Color(0x30FFFFFF)
            ),
            // Mira Santos Ocean Blue
            CoverPalette(
                start = Color(0xFF49A9CC),
                end = Color(0xFF1D3270),
                spineStart = Color(0xFF419CC2),
                spineMid = Color(0xFF2E6AA8),
                spineEnd = Color(0xFF1B2B63),
                accentCircle = Color(0x30FFFFFF)
            ),
            // Kenji Sato Emerald-Teal
            CoverPalette(
                start = Color(0xFF3CE84D),
                end = Color(0xFF116D4A),
                spineStart = Color(0xFF38D44E),
                spineMid = Color(0xFF1F9A58),
                spineEnd = Color(0xFF0E543D),
                accentCircle = Color(0x32FFFFFF)
            ),
            // Bassline Theory Electric Violet
            CoverPalette(
                start = Color(0xFF6C5AE0),
                end = Color(0xFF4C1466),
                spineStart = Color(0xFF6955DB),
                spineMid = Color(0xFF5D2DA8),
                spineEnd = Color(0xFF45125E),
                accentCircle = Color(0x30FFFFFF)
            ),
            // Glass Rooms Golden Olive
            CoverPalette(
                start = Color(0xFFDE9B46),
                end = Color(0xFF566B2B),
                spineStart = Color(0xFFD9953D),
                spineMid = Color(0xFF9C8432),
                spineEnd = Color(0xFF4B5E24),
                accentCircle = Color(0x32FFFFFF)
            ),
            // Hollow Pines Crimson-Plum
            CoverPalette(
                start = Color(0xFFC73688),
                end = Color(0xFF5E172E),
                spineStart = Color(0xFFBA3480),
                spineMid = Color(0xFF8C214A),
                spineEnd = Color(0xFF4A1222),
                accentCircle = Color(0x30FFFFFF)
            )
        )

        fun paletteForSeed(seed: String): CoverPalette {
            val lower = seed.lowercase()
            return when {
                "tidewater" in lower -> PALETTES[0]
                "aurora" in lower && "glass" in lower -> PALETTES[6]
                "aurora" in lower -> PALETTES[1]
                "prism" in lower -> PALETTES[2]
                "mira" in lower || "calor" in lower -> PALETTES[3]
                "kenji" in lower || "night train" in lower -> PALETTES[4]
                "bassline" in lower -> PALETTES[5]
                "hollow" in lower || "mice" in lower -> PALETTES[7]
                else -> PALETTES[(abs(seed.hashCode().toLong()) % PALETTES.size.toLong()).toInt()]
            }
        }
    }
}
