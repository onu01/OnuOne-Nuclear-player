package com.example.ui.theme

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.util.LruCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import coil.ImageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class DynamicColorMode(val id: String, val label: String, val description: String) {
    ALBUM_ART(
        id = "album_art",
        label = "Album Art",
        description = "Adapts accents to the playing track's cover, falling back to wallpaper"
    ),
    WALLPAPER(
        id = "wallpaper",
        label = "Wallpaper",
        description = "Follows Android Material You system wallpaper colors"
    ),
    STUDIO_DEFAULT(
        id = "studio_default",
        label = "Nuclear Mint",
        description = "Signature Obsidian & Atomic Mint console palette"
    );

    companion object {
        fun fromId(raw: String?): DynamicColorMode =
            entries.firstOrNull { it.id == raw } ?: ALBUM_ART
    }
}

data class AlbumDynamicPalette(
    val sourceUrl: String,
    val primaryArgb: Int,
    val secondaryArgb: Int,
    val tertiaryArgb: Int
)

/**
 * Pure-Kotlin HSL color quantizer and Material You tonal palette generator.
 * Extracts dominant vibrant colors from ARGB pixels and adapts them for WCAG-safe
 * Dark and Light Material 3 color schemes.
 */
object AlbumColorExtractor {

    private const val HUE_BUCKETS = 24
    private const val MIN_LUMA = 0.08f
    private const val MAX_LUMA = 0.92f

    private val memoryCache = LruCache<String, AlbumDynamicPalette>(32)

    suspend fun extractFromUrl(
        context: Context,
        artworkUrl: String
    ): AlbumDynamicPalette? {
        if (artworkUrl.isBlank()) return null
        memoryCache.get(artworkUrl)?.let { return it }

        return withContext(Dispatchers.IO) {
            runCatching {
                val loader = ImageLoader(context.applicationContext)
                val request = ImageRequest.Builder(context.applicationContext)
                    .data(artworkUrl)
                    .allowHardware(false)
                    .size(72, 72)
                    .build()
                val result = loader.execute(request) as? SuccessResult ?: return@runCatching null
                val bitmap = (result.drawable as? BitmapDrawable)?.bitmap ?: return@runCatching null
                val pixels = readScaledPixels(bitmap)
                extractFromPixels(artworkUrl, pixels)?.also { palette ->
                    memoryCache.put(artworkUrl, palette)
                }
            }.getOrNull()
        }
    }

    private fun readScaledPixels(bitmap: Bitmap): IntArray {
        val targetW = bitmap.width.coerceIn(1, 64)
        val targetH = bitmap.height.coerceIn(1, 64)
        val scaled = if (bitmap.width != targetW || bitmap.height != targetH) {
            Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
        } else {
            bitmap
        }
        val pixels = IntArray(scaled.width * scaled.height)
        scaled.getPixels(pixels, 0, scaled.width, 0, 0, scaled.width, scaled.height)
        if (scaled !== bitmap) {
            scaled.recycle()
        }
        return pixels
    }

    fun extractFromPixels(
        sourceUrl: String,
        pixels: IntArray
    ): AlbumDynamicPalette? {
        if (pixels.isEmpty()) return null

        val bucketWeights = FloatArray(HUE_BUCKETS)
        val bucketHueSin = FloatArray(HUE_BUCKETS)
        val bucketHueCos = FloatArray(HUE_BUCKETS)
        val bucketSatSum = FloatArray(HUE_BUCKETS)
        val bucketLumSum = FloatArray(HUE_BUCKETS)

        var fallbackSatSum = 0f
        var fallbackHueX = 0f
        var fallbackHueY = 0f
        var fallbackCount = 0

        for (argb in pixels) {
            val alpha = (argb ushr 24) and 0xFF
            if (alpha < 128) continue

            val r = ((argb ushr 16) and 0xFF) / 255f
            val g = ((argb ushr 8) and 0xFF) / 255f
            val b = (argb and 0xFF) / 255f

            val hsl = rgbToHsl(r, g, b)
            val hue = hsl[0]
            val sat = hsl[1]
            val lum = hsl[2]

            if (lum < MIN_LUMA || lum > MAX_LUMA) continue

            val rad = Math.toRadians(hue.toDouble())
            if (sat >= 0.16f) {
                val bucket = ((hue / 360f) * HUE_BUCKETS).toInt().coerceIn(0, HUE_BUCKETS - 1)
                // Favor rich chromatic pixels over near-gray tones and extreme highlights
                val lumaBalance = 1f - abs(lum - 0.5f) * 1.15f
                val weight = sat * sat * lumaBalance.coerceAtLeast(0.2f)
                bucketWeights[bucket] += weight
                bucketHueSin[bucket] += kotlin.math.sin(rad).toFloat() * weight
                bucketHueCos[bucket] += kotlin.math.cos(rad).toFloat() * weight
                bucketSatSum[bucket] += sat * weight
                bucketLumSum[bucket] += lum * weight
            } else {
                fallbackSatSum += sat
                fallbackHueX += kotlin.math.cos(rad).toFloat()
                fallbackHueY += kotlin.math.sin(rad).toFloat()
                fallbackCount++
            }
        }

        val primaryBucket = bucketWeights.indices.maxByOrNull { bucketWeights[it] } ?: -1
        if (primaryBucket < 0 || bucketWeights[primaryBucket] <= 0.001f) {
            if (fallbackCount == 0) return null
            val fallbackHue = ((Math.toDegrees(
                kotlin.math.atan2(fallbackHueY.toDouble(), fallbackHueX.toDouble())
            ).toFloat() % 360f) + 360f) % 360f
            val pArgb = hslToArgb(fallbackHue, 0.42f, 0.56f)
            val sArgb = hslToArgb((fallbackHue + 36f) % 360f, 0.38f, 0.54f)
            val tArgb = hslToArgb((fallbackHue + 180f) % 360f, 0.40f, 0.56f)
            return AlbumDynamicPalette(sourceUrl, pArgb, sArgb, tArgb)
        }

        fun bucketToHue(idx: Int): Float {
            val w = bucketWeights[idx]
            if (w <= 0f) return idx * (360f / HUE_BUCKETS)
            val angle = Math.toDegrees(
                kotlin.math.atan2(bucketHueSin[idx].toDouble(), bucketHueCos[idx].toDouble())
            ).toFloat()
            return ((angle % 360f) + 360f) % 360f
        }

        val primaryHue = bucketToHue(primaryBucket)
        val primarySat = (bucketSatSum[primaryBucket] / bucketWeights[primaryBucket]).coerceIn(0.45f, 0.92f)

        // Find a secondary hue at least 45 degrees separated
        val secondaryBucket = bucketWeights.indices
            .filter { idx ->
                bucketWeights[idx] > bucketWeights[primaryBucket] * 0.12f &&
                    hueDistance(bucketToHue(idx), primaryHue) >= 45f
            }
            .maxByOrNull { bucketWeights[it] }

        val secondaryHue = if (secondaryBucket != null) {
            bucketToHue(secondaryBucket)
        } else {
            (primaryHue + 42f) % 360f
        }
        val secondarySat = if (secondaryBucket != null) {
            (bucketSatSum[secondaryBucket] / bucketWeights[secondaryBucket]).coerceIn(0.42f, 0.88f)
        } else {
            (primarySat * 0.9f).coerceIn(0.42f, 0.85f)
        }

        // Tertiary hue: distinct third cluster >= 90 deg from primary & >= 40 deg from secondary, or triadic shift
        val tertiaryBucket = bucketWeights.indices
            .filter { idx ->
                val h = bucketToHue(idx)
                bucketWeights[idx] > bucketWeights[primaryBucket] * 0.08f &&
                    hueDistance(h, primaryHue) >= 85f &&
                    hueDistance(h, secondaryHue) >= 40f
            }
            .maxByOrNull { bucketWeights[it] }

        val tertiaryHue = if (tertiaryBucket != null) {
            bucketToHue(tertiaryBucket)
        } else {
            (primaryHue + 145f) % 360f
        }
        val tertiarySat = if (tertiaryBucket != null) {
            (bucketSatSum[tertiaryBucket] / bucketWeights[tertiaryBucket]).coerceIn(0.42f, 0.88f)
        } else {
            0.70f
        }

        return AlbumDynamicPalette(
            sourceUrl = sourceUrl,
            primaryArgb = hslToArgb(primaryHue, primarySat, 0.55f),
            secondaryArgb = hslToArgb(secondaryHue, secondarySat, 0.55f),
            tertiaryArgb = hslToArgb(tertiaryHue, tertiarySat, 0.55f)
        )
    }

    fun buildThemeTokens(
        palette: AlbumDynamicPalette,
        darkTheme: Boolean
    ): DynamicThemeTokens {
        val pHsl = argbToHsl(palette.primaryArgb)
        val sHsl = argbToHsl(palette.secondaryArgb)
        val tHsl = argbToHsl(palette.tertiaryArgb)

        return if (darkTheme) {
            val primary = Color(hslToArgb(pHsl[0], pHsl[1].coerceIn(0.58f, 0.90f), 0.70f))
            val onPrimary = Color(hslToArgb(pHsl[0], pHsl[1].coerceIn(0.40f, 0.80f), 0.14f))
            val primaryContainer = Color(hslToArgb(pHsl[0], pHsl[1].coerceIn(0.45f, 0.80f), 0.27f))
            val onPrimaryContainer = Color(hslToArgb(pHsl[0], pHsl[1].coerceIn(0.50f, 0.90f), 0.90f))

            val secondary = Color(hslToArgb(sHsl[0], sHsl[1].coerceIn(0.52f, 0.85f), 0.72f))
            val onSecondary = Color(hslToArgb(sHsl[0], sHsl[1].coerceIn(0.35f, 0.75f), 0.15f))
            val secondaryContainer = Color(hslToArgb(sHsl[0], sHsl[1].coerceIn(0.40f, 0.75f), 0.26f))
            val onSecondaryContainer = Color(hslToArgb(sHsl[0], sHsl[1].coerceIn(0.45f, 0.85f), 0.90f))

            val tertiary = Color(hslToArgb(tHsl[0], tHsl[1].coerceIn(0.55f, 0.88f), 0.72f))
            val onTertiary = Color(hslToArgb(tHsl[0], 0.50f, 0.15f))
            val tertiaryContainer = Color(hslToArgb(tHsl[0], 0.55f, 0.28f))
            val onTertiaryContainer = Color(hslToArgb(tHsl[0], 0.75f, 0.90f))

            val bg = Color(hslToArgb(pHsl[0], 0.22f, 0.06f))
            val surface = Color(hslToArgb(pHsl[0], 0.20f, 0.09f))
            val surfaceContainer = Color(hslToArgb(pHsl[0], 0.20f, 0.125f))
            val surfaceContainerHigh = Color(hslToArgb(pHsl[0], 0.22f, 0.165f))
            val surfaceVariant = Color(hslToArgb(pHsl[0], 0.20f, 0.21f))
            val outline = Color(hslToArgb(pHsl[0], 0.22f, 0.28f))

            DynamicThemeTokens(
                primary = primary,
                onPrimary = onPrimary,
                primaryContainer = primaryContainer,
                onPrimaryContainer = onPrimaryContainer,
                secondary = secondary,
                onSecondary = onSecondary,
                secondaryContainer = secondaryContainer,
                onSecondaryContainer = onSecondaryContainer,
                tertiary = tertiary,
                onTertiary = onTertiary,
                tertiaryContainer = tertiaryContainer,
                onTertiaryContainer = onTertiaryContainer,
                background = bg,
                surface = surface,
                surfaceContainer = surfaceContainer,
                surfaceContainerHigh = surfaceContainerHigh,
                surfaceVariant = surfaceVariant,
                outline = outline
            )
        } else {
            val primary = Color(hslToArgb(pHsl[0], pHsl[1].coerceIn(0.60f, 0.92f), 0.36f))
            val onPrimary = Color.White
            val primaryContainer = Color(hslToArgb(pHsl[0], pHsl[1].coerceIn(0.45f, 0.85f), 0.88f))
            val onPrimaryContainer = Color(hslToArgb(pHsl[0], pHsl[1].coerceIn(0.50f, 0.85f), 0.14f))

            val secondary = Color(hslToArgb(sHsl[0], sHsl[1].coerceIn(0.55f, 0.88f), 0.38f))
            val onSecondary = Color.White
            val secondaryContainer = Color(hslToArgb(sHsl[0], sHsl[1].coerceIn(0.40f, 0.80f), 0.89f))
            val onSecondaryContainer = Color(hslToArgb(sHsl[0], sHsl[1].coerceIn(0.45f, 0.80f), 0.15f))

            val tertiary = Color(hslToArgb(tHsl[0], tHsl[1].coerceIn(0.55f, 0.88f), 0.40f))
            val onTertiary = Color.White
            val tertiaryContainer = Color(hslToArgb(tHsl[0], 0.65f, 0.88f))
            val onTertiaryContainer = Color(hslToArgb(tHsl[0], 0.65f, 0.16f))

            val bg = Color(hslToArgb(pHsl[0], 0.25f, 0.965f))
            val surface = Color(hslToArgb(pHsl[0], 0.20f, 0.99f))
            val surfaceContainer = Color(hslToArgb(pHsl[0], 0.24f, 0.935f))
            val surfaceContainerHigh = Color(hslToArgb(pHsl[0], 0.25f, 0.90f))
            val surfaceVariant = Color(hslToArgb(pHsl[0], 0.24f, 0.86f))
            val outline = Color(hslToArgb(pHsl[0], 0.20f, 0.78f))

            DynamicThemeTokens(
                primary = primary,
                onPrimary = onPrimary,
                primaryContainer = primaryContainer,
                onPrimaryContainer = onPrimaryContainer,
                secondary = secondary,
                onSecondary = onSecondary,
                secondaryContainer = secondaryContainer,
                onSecondaryContainer = onSecondaryContainer,
                tertiary = tertiary,
                onTertiary = onTertiary,
                tertiaryContainer = tertiaryContainer,
                onTertiaryContainer = onTertiaryContainer,
                background = bg,
                surface = surface,
                surfaceContainer = surfaceContainer,
                surfaceContainerHigh = surfaceContainerHigh,
                surfaceVariant = surfaceVariant,
                outline = outline
            )
        }
    }

    private fun hueDistance(a: Float, b: Float): Float {
        val diff = abs(a - b) % 360f
        return if (diff > 180f) 360f - diff else diff
    }

    fun rgbToHsl(r: Float, g: Float, b: Float): FloatArray {
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val delta = maxC - minC
        val l = (maxC + minC) / 2f

        val s = if (delta < 1e-5f) {
            0f
        } else {
            delta / (1f - abs(2f * l - 1f)).coerceAtLeast(1e-5f)
        }

        val h = when {
            delta < 1e-5f -> 0f
            maxC == r -> 60f * (((g - b) / delta) % 6f)
            maxC == g -> 60f * (((b - r) / delta) + 2f)
            else -> 60f * (((r - g) / delta) + 4f)
        }
        val normalizedH = ((h % 360f) + 360f) % 360f
        return floatArrayOf(normalizedH, s.coerceIn(0f, 1f), l.coerceIn(0f, 1f))
    }

    fun argbToHsl(argb: Int): FloatArray {
        val r = ((argb ushr 16) and 0xFF) / 255f
        val g = ((argb ushr 8) and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        return rgbToHsl(r, g, b)
    }

    fun hslToArgb(hue: Float, sat: Float, lum: Float): Int {
        val h = ((hue % 360f) + 360f) % 360f
        val s = sat.coerceIn(0f, 1f)
        val l = lum.coerceIn(0f, 1f)

        val c = (1f - abs(2f * l - 1f)) * s
        val x = c * (1f - abs(((h / 60f) % 2f) - 1f))
        val m = l - c / 2f

        val (r1, g1, b1) = when {
            h < 60f -> Triple(c, x, 0f)
            h < 120f -> Triple(x, c, 0f)
            h < 180f -> Triple(0f, c, x)
            h < 240f -> Triple(0f, x, c)
            h < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }

        val r = ((r1 + m) * 255f).roundToInt().coerceIn(0, 255)
        val g = ((g1 + m) * 255f).roundToInt().coerceIn(0, 255)
        val b = ((b1 + m) * 255f).roundToInt().coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }
}

data class DynamicThemeTokens(
    val primary: Color,
    val onPrimary: Color,
    val primaryContainer: Color,
    val onPrimaryContainer: Color,
    val secondary: Color,
    val onSecondary: Color,
    val secondaryContainer: Color,
    val onSecondaryContainer: Color,
    val tertiary: Color,
    val onTertiary: Color,
    val tertiaryContainer: Color,
    val onTertiaryContainer: Color,
    val background: Color,
    val surface: Color,
    val surfaceContainer: Color,
    val surfaceContainerHigh: Color,
    val surfaceVariant: Color,
    val outline: Color
) {
    companion object {
        fun colorToArgb(color: Color): Int = color.toArgb()
    }
}
