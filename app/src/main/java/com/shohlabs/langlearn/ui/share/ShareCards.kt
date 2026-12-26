package com.shohlabs.langlearn.ui.share

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.widget.Toast
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.core.content.FileProvider
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.core.AppLinks
import com.shohlabs.langlearn.core.BrandConfig
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/** One number on the card ("92%" over "Accuracy"). */
data class ShareStat(val value: String, val label: String)

/** Visual theme of a share card (same three themes as iOS `ShareTheme`). */
enum class ShareTheme { EMERALD_PRIDE, PAMIR_MIDNIGHT, NAVRUZ_SUNRISE }

/** Aspect ratio of a share card. */
enum class ShareFormat(val width: Int, val height: Int) {
    FEED(1080, 1350),
    STORY(1080, 1920),
}

/** Learner shown on the card; [name] is null for anonymous and child profiles. */
data class ShareIdentity(val avatar: String, val name: String?)

/** Editorial Word Spotlight payload (headword + translations + optional example). */
data class WordSpotlight(
    val headword: String,
    val transliteration: String?,
    val translations: List<String>,
    val exampleTg: String?,
    val examplePartner: String?,
)

/** One row of the weekly podium. */
data class PodiumEntry(val rank: Int, val avatar: String, val name: String, val score: Int, val isMe: Boolean)

/**
 * Everything a share card shows. Built with [ShareCardsContent.round], [placement], [progress],
 * [badge], [weekly], [wordSpotlight] or [podium] (same cards and wording as iOS
 * `ShareCardContent`). The v2 fields are defaulted so every existing call site keeps working.
 */
data class ShareCardContent(
    val symbol: ImageVector,
    val headline: String,
    val subtitle: String?,
    val stats: List<ShareStat>,
    val date: Date = Date(),
    val theme: ShareTheme = ShareTheme.EMERALD_PRIDE,
    val format: ShareFormat = ShareFormat.FEED,
    val badge: String? = null,
    val identity: ShareIdentity? = null,
    val footerPills: List<String> = DEFAULT_FOOTER_PILLS,
    val qrLabel: String? = null,
    val shareUrl: String = AppLinks.downloadUrl(),
    val code: String? = null,
    val spotlight: WordSpotlight? = null,
    val podium: List<PodiumEntry>? = null,
    val appTitle: String = BrandConfig.APP_DISPLAY_NAME,
    val brandSubtitle: String = "Dictionary · Grammar · Duels",
    val tagline: String? = null,
    val defaultQrDownloadLabel: String = "SCAN TO DOWNLOAD",
    val defaultQrChallengeLabel: String = "SCAN TO BEAT ME",
) {
    fun withTheme(theme: ShareTheme): ShareCardContent = copy(theme = theme)

    fun withFormat(format: ShareFormat): ShareCardContent = copy(format = format)

    /** Text that goes with the image (many apps drop the image or the text, so both carry the link). */
    fun shareText(context: Context): String = buildList {
        add(headline)
        subtitle?.let(::add)
        if (stats.isNotEmpty()) add(stats.joinToString(" · ") { "${it.label}: ${it.value}" })
        code?.takeIf { it.isNotBlank() }?.let { challengeCode ->
            add(context.getString(R.string.share_cta))
            add("${context.getString(R.string.share_challenge_cta)} $challengeCode")
            add(challengeUrl(challengeCode))
            add("${AppLinks.challengeDeepLink(challengeCode)}")
        } ?: run {
            val cta = tagline?.takeIf { it.isNotBlank() } ?: context.getString(R.string.share_cta)
            add("$cta ${AppLinks.HASHTAG}")
            add(shareUrl)
        }
    }.joinToString("\n")

    companion object {
        val DEFAULT_FOOTER_PILLS = listOf("100% Offline", "Free", "iOS & Android")

        fun defaultFooterPills(context: Context): List<String> = listOf(
            context.getString(R.string.share_pill_offline),
            context.getString(R.string.share_pill_free),
            context.getString(R.string.share_pill_platforms),
        )
    }
}

private val DEFAULT_FOOTER_PILLS = ShareCardContent.DEFAULT_FOOTER_PILLS

private fun challengeUrl(code: String): String =
    "${AppLinks.SHARE_URL}?c=$code"

/**
 * One immutable file for one explicit share. FileProvider grants are not a
 * receipt that a target finished reading, so never overwrite or age-delete a
 * previously handed-off payload. Only an unexposed failed write may be removed.
 * Bound our own dedicated cache directory; at capacity the existing warned
 * text-only fallback remains available. OS cache eviction is outside our control.
 */
internal object SharePayloadCache {
    private const val MAX_FILES = 16
    private const val MAX_BYTES = 64L * 1024 * 1024
    private const val SUBDIR = "card-payload-v2"

    @Synchronized
    fun write(
        cacheDir: File,
        maxFiles: Int = MAX_FILES,
        maxBytes: Long = MAX_BYTES,
        encodePng: (OutputStream) -> Boolean,
    ): File? {
        if (maxFiles !in 1..MAX_FILES || maxBytes !in 1L..MAX_BYTES) return null
        var created: File? = null
        var complete = false
        try {
            // Never enumerate or remove the legacy share root or unrelated caches.
            val cache = cacheDir.canonicalFile
            val shareDir = File(cache, "share")
            val dir = File(shareDir, SUBDIR)
            if (shareDir.canonicalFile != shareDir || dir.canonicalFile != dir) return null
            if ((!dir.isDirectory && !dir.mkdirs()) || dir.canonicalFile != dir) return null
            val retained = dir.listFiles() ?: return null
            if (retained.size >= maxFiles) return null
            var remaining = maxBytes
            for (file in retained) {
                // Unexpected content is not ours to interpret or delete.
                if (!file.isFile || file.canonicalFile != file) return null
                val length = file.length()
                if (length < 0 || length > remaining) return null
                remaining -= length
            }
            if (remaining == 0L) return null

            val candidate = File(dir, "jahon-card-${UUID.randomUUID()}.png")
            // Exclusive creation: even on an improbable collision, keep the old file.
            if (!candidate.createNewFile()) return null
            created = candidate
            var written = 0L
            val encoded = candidate.outputStream().use { raw ->
                val limited = object : OutputStream() {
                    override fun write(b: Int) {
                        if (written >= remaining) throw IOException("Share cache capacity exceeded")
                        raw.write(b)
                        written++
                    }

                    override fun write(b: ByteArray, off: Int, len: Int) {
                        if (off < 0 || len < 0 || off > b.size - len) throw IndexOutOfBoundsException()
                        if (len.toLong() > remaining - written) {
                            throw IOException("Share cache capacity exceeded")
                        }
                        raw.write(b, off, len)
                        written += len.toLong()
                    }

                    override fun flush() = raw.flush()
                }
                encodePng(limited)
            }
            if (!encoded || written <= 0 || candidate.length() != written) return null
            complete = true
            return candidate
        } catch (_: IOException) {
            return null
        } catch (_: SecurityException) {
            return null
        } finally {
            // The only deletion is of the unexposed file this call just made.
            if (!complete) created?.let { runCatching { it.delete() } }
        }
    }
}

/**
 * Custody of one explicitly requested PNG. Allocate before switching to IO so
 * prompt cancellation at the dispatcher boundary cannot orphan a completed file.
 * No URI permission exists until the current synchronous chooser hand-off.
 */
internal class SharePayloadCustody {
    private var started = false
    private var retired = false
    private var exposed = false
    private var file: File? = null

    fun prepare(cacheDir: File, encodePng: (OutputStream) -> Boolean) {
        synchronized(this) {
            if (started || retired) return
            started = true
        }
        val candidate = SharePayloadCache.write(cacheDir, encodePng = encodePng) ?: return
        val keep = synchronized(this) {
            if (retired) false else {
                file = candidate
                true
            }
        }
        // Retirement can win while the blocking encode is completing.
        if (!keep) runCatching { candidate.delete() }
    }

    @Synchronized
    fun preparedFile(): File? = file?.takeIf { !retired && !exposed }

    @Synchronized
    fun markExposed(expected: File): Boolean {
        if (retired || exposed || file !== expected) return false
        exposed = true
        return true
    }

    fun discardUnexposed() {
        val discard = synchronized(this) {
            retired = true
            val own = file?.takeUnless { exposed }
            file = null
            own
        }
        discard?.let { runCatching { it.delete() } }
    }
}

/** Renders the share card (4:5 feed or 9:16 story) and hands it to the share sheet. */
object ShareCards {
    const val WIDTH = 1080
    const val HEIGHT = 1350

    /** Rendered at 360×450 pt and scaled ×3 (iOS parity). */
    private const val DESIGN_WIDTH = 1080f

    private const val WHITE = 0xFFFFFFFF.toInt()
    private const val GOLD = 0xFFF5C451.toInt()

    /** Draws the card. [symbol] and [brandIcon] are pre-rasterised icons (see [ShareCardDialog]). */
    fun render(
        content: ShareCardContent,
        ctaLine: String,
        symbol: Bitmap?,
        brandIcon: Bitmap?,
        locale: Locale = Locale.getDefault(),
    ): Bitmap {
        val format = content.format
        val w = format.width.toFloat()
        val h = format.height.toFloat()
        val bmp = Bitmap.createBitmap(format.width, format.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val s = w / DESIGN_WIDTH
        val pad = 62f * s
        val inner = w - 2f * pad

        drawBackdrop(c, content.theme, w, h, s)
        drawLattice(c, w, h, s)

        val isStory = format == ShareFormat.STORY
        val dockH = (if (isStory) 270f else 224f) * s
        val dockTop = h - pad - dockH

        var y = pad + drawHeader(c, content, brandIcon, locale, w, pad, inner, s)
        if (content.identity != null) {
            y += 22f * s
            drawIdentity(c, content.identity, pad, y, s)
            y += 66f * s
        }
        y += 16f * s

        val bodyTop = y
        val bodyBottom = dockTop - 20f * s
        when {
            content.spotlight != null -> drawSpotlightBody(c, content.spotlight, pad, inner, bodyTop, bodyBottom, s)
            content.podium != null -> drawPodiumBody(c, content, pad, inner, bodyTop, bodyBottom, s)
            else -> drawDefaultBody(c, content, symbol, pad, inner, bodyTop, bodyBottom, s)
        }

        drawDock(c, content, ctaLine, pad, inner, dockTop, dockH, s)
        return bmp
    }

    /** QR code (error correction M, like iOS) as a crisp black-on-white bitmap of [size]×[size]. */
    fun qrCode(text: String, size: Int): Bitmap? = runCatching {
        val hints = mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to 0)
        val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, hints)
        val pixels = IntArray(size * size) { i -> if (matrix[i % size, i / size]) 0xFF000000.toInt() else WHITE }
        Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
    }.getOrNull()

    /** Blocking PNG compression and bounded cache IO; call on Dispatchers.IO. */
    internal fun prepareShare(context: Context, card: Bitmap, custody: SharePayloadCustody) {
        custody.prepare(context.cacheDir) { output ->
            card.compress(Bitmap.CompressFormat.PNG, 100, output)
        }
    }

    /** Final synchronous, owner-admitted hand-off. No file compression or cache IO here. */
    internal fun dispatchPrepared(
        context: Context,
        content: ShareCardContent,
        custody: SharePayloadCustody,
        current: () -> Boolean,
    ) {
        if (!current()) return
        val text = content.shareText(context)
        val prepared = custody.preparedFile()
        val uri = prepared?.let { file ->
            runCatching {
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            }.getOrNull()
        }
        if (!current()) return
        val send = Intent(Intent.ACTION_SEND).apply {
            putExtra(Intent.EXTRA_SUBJECT, content.headline)
            putExtra(Intent.EXTRA_TEXT, text)
            if (uri != null) {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = ClipData.newRawUri(null, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } else {
                type = "text/plain"
                Toast.makeText(context, R.string.share_failed, Toast.LENGTH_SHORT).show()
            }
        }
        val chooser = Intent.createChooser(send, context.getString(R.string.share_chooser_title))
        if (context !is android.app.Activity) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (!current()) return
        if (uri != null && custody.preparedFile() !== prepared) return
        try {
            context.startActivity(chooser)
            // No suspension or UI event can interleave this synchronous hand-off.
            // Preserve the exact immutable file after a read-granting launch.
            if (uri != null && prepared != null) custody.markExposed(prepared)
        } catch (_: android.content.ActivityNotFoundException) {
            Toast.makeText(context, R.string.share_failed, Toast.LENGTH_SHORT).show()
        } catch (_: SecurityException) {
            Toast.makeText(context, R.string.share_failed, Toast.LENGTH_SHORT).show()
        } catch (_: RuntimeException) {
            // For an unclassified launch failure the OS may have received the
            // URI before the exception. Do not delete a potentially exposed file.
            if (uri != null && prepared != null) custody.markExposed(prepared)
            Toast.makeText(context, R.string.share_failed, Toast.LENGTH_SHORT).show()
        }
    }

    // ---- backdrop -------------------------------------------------------------------------

    private data class Palette(val stops: IntArray, val accent: Int, val glowA: Int, val glowB: Int)

    private fun palette(theme: ShareTheme): Palette = when (theme) {
        ShareTheme.EMERALD_PRIDE -> Palette(
            stops = intArrayOf(0xFF0A8A61.toInt(), 0xFF076B4C.toInt(), 0xFF032B1F.toInt()),
            accent = GOLD,
            glowA = 0xFF2FBF8E.toInt(),
            glowB = 0xFFF5C451.toInt(),
        )

        ShareTheme.PAMIR_MIDNIGHT -> Palette(
            stops = intArrayOf(0xFF232A4D.toInt(), 0xFF151B33.toInt(), 0xFF090C18.toInt()),
            accent = 0xFF6FD8AC.toInt(),
            glowA = 0xFF6FD8AC.toInt(),
            glowB = 0xFFF5C451.toInt(),
        )

        ShareTheme.NAVRUZ_SUNRISE -> Palette(
            stops = intArrayOf(0xFFC05427.toInt(), 0xFF9E3B1F.toInt(), 0xFF2D1128.toInt()),
            accent = GOLD,
            glowA = 0xFFFF8A50.toInt(),
            glowB = 0xFFF5C451.toInt(),
        )
    }

    private fun drawBackdrop(c: Canvas, theme: ShareTheme, w: Float, h: Float, s: Float) {
        val p = palette(theme)
        c.drawRect(0f, 0f, w, h, Paint().apply {
            shader = LinearGradient(0f, 0f, w, h, p.stops, floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        })
        glow(c, w * 0.92f, h * 0.06f, w * 0.62f, p.glowA, alpha = 70)
        glow(c, w * 0.06f, h * 0.94f, w * 0.55f, p.glowB, alpha = 46)
    }

    private fun glow(c: Canvas, cx: Float, cy: Float, radius: Float, color: Int, alpha: Int) {
        val solid = (color and 0x00FFFFFF) or ((alpha.coerceIn(0, 255)) shl 24)
        c.drawCircle(cx, cy, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(cx, cy, radius, solid, 0x00000000, Shader.TileMode.CLAMP)
        })
    }

    /** Faint Tajik geometric diamond lattice (5-6% white). */
    private fun drawLattice(c: Canvas, w: Float, h: Float, s: Float) {
        c.save()
        c.clipRect(0f, 0f, w, h)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.4f * s
            color = WHITE
            alpha = 14
        }
        val cell = 78f * s
        val half = cell / 2f
        var row = 0
        var top = -cell
        while (top < h + cell) {
            val offset = if (row % 2 == 0) 0f else half
            var left = -cell + offset
            while (left < w + cell) {
                val path = Path().apply {
                    moveTo(left + half, top)
                    lineTo(left + cell, top + half)
                    lineTo(left + half, top + cell)
                    lineTo(left, top + half)
                    close()
                }
                c.drawPath(path, paint)
                left += cell
            }
            top += half
            row++
        }
        // Faint large central diamond outline.
        val big = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.2f * s
            color = WHITE
            alpha = 12
        }
        c.drawPath(
            Path().apply {
                moveTo(w / 2f, h * 0.10f)
                lineTo(w * 0.94f, h * 0.5f)
                lineTo(w / 2f, h * 0.90f)
                lineTo(w * 0.06f, h * 0.5f)
                close()
            },
            big,
        )
        c.restore()
    }

    // ---- header / identity ----------------------------------------------------------------

    private fun drawHeader(
        c: Canvas,
        content: ShareCardContent,
        brandIcon: Bitmap?,
        locale: Locale,
        w: Float,
        pad: Float,
        inner: Float,
        s: Float,
    ): Float {
        val mark = 88f * s
        val markRect = RectF(pad, pad, pad + mark, pad + mark)
        if (brandIcon != null) {
            c.save()
            val clipPath = Path().apply { addRoundRect(markRect, 22f * s, 22f * s, Path.Direction.CW) }
            c.clipPath(clipPath)
            c.drawBitmap(brandIcon, null, markRect, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            c.restore()
            c.drawRoundRect(markRect, 22f * s, 22f * s, stroke(WHITE, 1.8f * s, alpha = 70))
        } else {
            c.drawRoundRect(markRect, 22f * s, 22f * s, fill(0xFF6FD8AC.toInt()))
        }
        val nameX = pad + mark + 22f * s
        val namePaint = paint(42f * s, WHITE, Typeface.create(Typeface.DEFAULT, Typeface.BOLD))
        c.drawText(content.appTitle, nameX, pad + 38f * s, namePaint)
        c.drawText(content.brandSubtitle, nameX, pad + 76f * s, paint(28f * s, WHITE, Typeface.DEFAULT, alpha = 0.78f))

        val datePaint = paint(28f * s, WHITE, Typeface.DEFAULT, alpha = 0.75f).apply { textAlign = Paint.Align.RIGHT }
        val right = pad + inner
        val dateText = DateFormat.getDateInstance(DateFormat.MEDIUM, locale).format(content.date)
        c.drawText(dateText, right, pad + 30f * s, datePaint)

        var height = mark
        val badge = content.badge?.trim().orEmpty()
        if (badge.isNotEmpty()) {
            val accent = palette(content.theme).accent
            val badgePaint = paint(22f * s, accent, Typeface.create(Typeface.DEFAULT, Typeface.BOLD)).apply {
                letterSpacing = 0.06f
            }
            val text = badge.uppercase(locale)
            val textW = badgePaint.measureText(text)
            val pillW = textW + 30f * s
            val pillH = 40f * s
            val pillRect = RectF(right - pillW, pad + 48f * s, right, pad + 48f * s + pillH)
            c.drawRoundRect(pillRect, pillH / 2f, pillH / 2f, fill(accent).apply { alpha = 36 })
            c.drawRoundRect(pillRect, pillH / 2f, pillH / 2f, stroke(accent, 1.4f * s, alpha = 120))
            val fm = badgePaint.fontMetrics
            val baseline = pillRect.centerY() - (fm.ascent + fm.descent) / 2f
            c.drawText(text, pillRect.left + 15f * s, baseline, badgePaint)
            height = max(height, pillH + 48f * s)
        }
        return height
    }

    private fun drawIdentity(c: Canvas, identity: ShareIdentity, x: Float, y: Float, s: Float) {
        val h = 58f * s
        val avatarPaint = paint(34f * s, WHITE, Typeface.DEFAULT)
        val nameText = identity.name?.trim().orEmpty()
        val namePaint = paint(30f * s, WHITE, Typeface.create(Typeface.DEFAULT, Typeface.BOLD))
        val nameW = if (nameText.isEmpty()) 0f else namePaint.measureText(nameText)
        val pillW = h + if (nameText.isEmpty()) 0f else (nameW + 20f * s)
        val pill = RectF(x, y, x + pillW, y + h)
        c.drawRoundRect(pill, h / 2f, h / 2f, fill(WHITE).apply { alpha = 26 })
        c.drawRoundRect(pill, h / 2f, h / 2f, stroke(WHITE, 1.2f * s, alpha = 40))
        c.drawText(identity.avatar, x + 16f * s, y + h / 2f + 12f * s, avatarPaint)
        if (nameText.isNotEmpty()) {
            c.drawText(
                TextUtils.ellipsize(nameText, namePaint, nameW, TextUtils.TruncateAt.END).toString(),
                x + h + 2f * s,
                y + h / 2f + 10f * s,
                namePaint,
            )
        }
    }

    // ---- default card --------------------------------------------------------------------

    private fun drawDefaultBody(
        c: Canvas,
        content: ShareCardContent,
        symbol: Bitmap?,
        pad: Float,
        inner: Float,
        top: Float,
        bottom: Float,
        s: Float,
    ) {
        val accent = palette(content.theme).accent
        val medallionSize = 112f * s
        val symbolH = if (symbol != null) medallionSize + 18f * s else 0f
        val headlinePaint = paint(84f * s, WHITE, Typeface.create(Typeface.DEFAULT, Typeface.BOLD))
        val headline = fittedLayout(content.headline, headlinePaint, inner.toInt(), maxLines = 2, minScale = 0.55f)
        val subtitle = content.subtitle?.takeIf { it.isNotBlank() }?.let {
            fittedLayout(it, paint(36f * s, WHITE, Typeface.DEFAULT_BOLD, alpha = 0.84f), inner.toInt(), 2, 0.7f)
        }
        val tagline = content.tagline?.takeIf { it.isNotBlank() }?.let {
            fittedLayout(it, paint(31f * s, accent, Typeface.create(Typeface.DEFAULT, Typeface.BOLD)), inner.toInt(), 2, 0.72f)
        }
        val stats = content.stats.take(4)
        val rows = ceil(stats.size / 2f).toInt()
        val gap = 20f * s
        val tileH = if (content.format == ShareFormat.STORY) 158f * s else 142f * s
        val gridH = if (rows == 0) 0f else rows * tileH + (rows - 1) * gap
        val codeH = if (!content.code.isNullOrBlank()) 58f * s else 0f

        val total = symbolH +
            headline.height +
            (subtitle?.let { 10f * s + it.height } ?: 0f) +
            gridH +
            (tagline?.let { 22f * s + it.height } ?: 0f) +
            codeH
        val available = bottom - top
        val spacer = ((available - total) / 3.5f).coerceIn(10f * s, 38f * s)
        var y = top + (spacer * 0.6f)

        symbol?.let {
            val medRect = RectF(pad, y, pad + medallionSize, y + medallionSize)
            c.drawRoundRect(medRect, 30f * s, 30f * s, fill(accent).apply { alpha = 42 })
            c.drawRoundRect(medRect, 30f * s, 30f * s, fill(WHITE).apply { alpha = 20 })
            c.drawRoundRect(medRect, 30f * s, 30f * s, stroke(accent, 2.0f * s, alpha = 140))
            val iconPad = 24f * s
            c.drawBitmap(it, null, RectF(medRect.left + iconPad, medRect.top + iconPad, medRect.right - iconPad, medRect.bottom - iconPad), Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            y += medallionSize + 20f * s
        }
        c.save(); c.translate(pad, y); headline.draw(c); c.restore()
        y += headline.height
        subtitle?.let {
            y += 10f * s
            c.save(); c.translate(pad, y); it.draw(c); c.restore()
            y += it.height
        }
        y += spacer

        val tileW = (inner - gap) / 2f
        stats.forEachIndexed { index, stat ->
            val lastOdd = stats.size % 2 == 1 && index == stats.lastIndex
            val left = pad + (index % 2) * (tileW + gap)
            val tileWidth = if (lastOdd) inner else tileW
            val rowIndex = index / 2
            val tileTop = y + rowIndex * (tileH + gap)
            glassTile(c, left, tileTop, tileWidth, tileH, s)
            val valuePaint = shrinkToFit(
                stat.value,
                paint(if (content.format == ShareFormat.STORY) 76f * s else 68f * s, WHITE, Typeface.create(Typeface.DEFAULT, Typeface.BOLD)),
                tileWidth - 52f * s,
                0.42f,
            )
            c.drawText(stat.value, left + 26f * s, tileTop + 28f * s + valuePaint.textSize * 0.86f, valuePaint)
            val labelPaint = shrinkToFit(
                stat.label,
                paint(26f * s, WHITE, Typeface.DEFAULT_BOLD, alpha = 0.78f),
                tileWidth - 52f * s,
                0.6f,
            )
            c.drawText(
                TextUtils.ellipsize(stat.label, labelPaint, tileWidth - 52f * s, TextUtils.TruncateAt.END).toString(),
                left + 26f * s,
                tileTop + tileH - 24f * s,
                labelPaint,
            )
        }
        y += gridH
        tagline?.let {
            y += 22f * s
            c.save(); c.translate(pad, y); it.draw(c); c.restore()
            y += it.height
        }
        content.code?.takeIf { it.isNotBlank() }?.let { code ->
            y += 16f * s
            glassTile(c, pad, y, inner, 52f * s, s)
            val codePaint = paint(28f * s, WHITE, Typeface.MONOSPACE, alpha = 0.9f)
            val label = shrinkToFit(code, codePaint, inner - 40f * s, 0.6f)
            c.drawText(code, pad + 20f * s, y + 33f * s, label)
        }
    }

    // ---- spotlight card ------------------------------------------------------------------

    private fun drawSpotlightBody(
        c: Canvas,
        spot: WordSpotlight,
        pad: Float,
        inner: Float,
        top: Float,
        bottom: Float,
        s: Float,
    ) {
        var y = top
        val headwordPaint = paint(118f * s, WHITE, Typeface.create(Typeface.DEFAULT, Typeface.BOLD))
        val headword = fittedLayout(spot.headword, headwordPaint, inner.toInt(), 2, 0.5f)
        c.save(); c.translate(pad, y); headword.draw(c); c.restore()
        y += headword.height + 10f * s

        spot.transliteration?.takeIf { it.isNotBlank() }?.let {
            c.drawText("/$it/", pad, y + 34f * s, paint(42f * s, GOLD, Typeface.create(Typeface.DEFAULT, Typeface.ITALIC)))
            y += 52f * s
        }

        y += 12f * s
        val rule = stroke(WHITE, 1.2f * s, alpha = 46)
        c.drawLine(pad, y, pad + inner * 0.24f, y, rule)
        y += 34f * s

        spot.translations.take(3).forEachIndexed { index, translation ->
            val dot = paint(44f * s, GOLD, Typeface.DEFAULT_BOLD)
            c.drawText("${index + 1}.", pad, y + 34f * s, dot)
            val linePaint = paint(44f * s, WHITE, Typeface.create(Typeface.DEFAULT, Typeface.BOLD))
            val fitted = shrinkToFit(translation, linePaint, inner - 56f * s, 0.55f)
            c.drawText(translation, pad + 48f * s, y + 34f * s, fitted)
            y += 54f * s
        }

        val exampleTg = spot.exampleTg?.trim().orEmpty()
        val examplePartner = spot.examplePartner?.trim().orEmpty()
        if (exampleTg.isNotEmpty() || examplePartner.isNotEmpty()) {
            val blockTop = min(y + 14f * s, bottom - 120f * s)
            val examplePaint = paint(34f * s, WHITE, Typeface.DEFAULT, alpha = 0.92f)
            val partnerPaint = paint(30f * s, WHITE, Typeface.DEFAULT, alpha = 0.62f)
            var ey = blockTop
            if (exampleTg.isNotEmpty()) {
                val layout = fittedLayout(exampleTg, examplePaint, inner.toInt(), 2, 0.7f)
                c.save(); c.translate(pad, ey); layout.draw(c); c.restore()
                ey += layout.height + 6f * s
            }
            if (examplePartner.isNotEmpty() && ey < bottom) {
                val layout = fittedLayout(examplePartner, partnerPaint, inner.toInt(), 2, 0.7f)
                c.save(); c.translate(pad, ey); layout.draw(c); c.restore()
            }
        }
    }

    // ---- podium card ---------------------------------------------------------------------

    private fun drawPodiumBody(
        c: Canvas,
        content: ShareCardContent,
        pad: Float,
        inner: Float,
        top: Float,
        bottom: Float,
        s: Float,
    ) {
        var y = top + 6f * s
        val headlinePaint = paint(66f * s, WHITE, Typeface.create(Typeface.DEFAULT, Typeface.BOLD))
        val headline = fittedLayout(content.headline, headlinePaint, inner.toInt(), 2, 0.55f)
        c.save(); c.translate(pad, y); headline.draw(c); c.restore()
        y += headline.height
        content.subtitle?.takeIf { it.isNotBlank() }?.let {
            y += 8f * s
            val layout = fittedLayout(it, paint(32f * s, WHITE, Typeface.DEFAULT, alpha = 0.72f), inner.toInt(), 2, 0.7f)
            c.save(); c.translate(pad, y); layout.draw(c); c.restore()
            y += layout.height
        }

        val entries = content.podium.orEmpty().take(3)
        if (entries.isEmpty()) return
        val available = bottom - y - 16f * s
        val pillarMax = min(available * 0.52f, 400f * s)
        val podiumTop = y + available * 0.42f
        val colGap = 18f * s
        val colW = (inner - 2 * colGap) / 3f
        val ordered = listOfNotNull(
            entries.firstOrNull { it.rank == 2 },
            entries.firstOrNull { it.rank == 1 } ?: entries.firstOrNull(),
            entries.firstOrNull { it.rank == 3 },
        ).distinctBy { it.rank }

        ordered.forEachIndexed { index, entry ->
            val left = pad + index * (colW + colGap)
            val centerX = left + colW / 2f
            val heights = floatArrayOf(0.66f, 1f, 0.5f)
            val pillarH = pillarMax * heights.getOrElse(index) { 0.5f }
            val pillarTop = podiumTop + (pillarMax - pillarH)
            val metal = when (entry.rank) {
                1 -> 0xFFF5C451.toInt()
                2 -> 0xFFD7DEE8.toInt()
                else -> 0xFFE0A07A.toInt()
            }
            val avatarR = 34f * s
            val avatarY = pillarTop - avatarR - 12f * s
            c.drawCircle(centerX, avatarY, avatarR, fill(WHITE).apply { alpha = 26 })
            c.drawCircle(centerX, avatarY, avatarR, stroke(metal, 2.5f * s))
            c.drawText(entry.avatar, centerX - 22f * s, avatarY + 14f * s, paint(32f * s, WHITE, Typeface.DEFAULT))
            if (entry.isMe) {
                c.drawCircle(centerX, avatarY, avatarR + 2f * s, stroke(GOLD, 2f * s, alpha = 180))
            }
            c.drawRoundRect(
                RectF(left, pillarTop, left + colW, podiumTop + pillarMax),
                24f * s,
                24f * s,
                fill(metal).apply { alpha = if (entry.rank == 1) 66 else 40 },
            )
            c.drawRoundRect(
                RectF(left, pillarTop, left + colW, podiumTop + pillarMax),
                24f * s,
                24f * s,
                stroke(metal, 1.6f * s, alpha = 150),
            )
            val name = TextUtils.ellipsize(
                entry.name,
                paint(28f * s, WHITE, Typeface.DEFAULT_BOLD),
                colW - 20f * s,
                TextUtils.TruncateAt.END,
            ).toString()
            c.drawText(name, left + 12f * s, pillarTop + 34f * s, paint(28f * s, WHITE, Typeface.DEFAULT_BOLD))
            c.drawText(
                "${entry.score}",
                centerX - paint(52f * s, WHITE, Typeface.create(Typeface.DEFAULT, Typeface.BOLD)).measureText("${entry.score}") / 2f,
                podiumTop + pillarMax - 18f * s,
                paint(52f * s, WHITE, Typeface.create(Typeface.DEFAULT, Typeface.BOLD)),
            )
        }
    }

    // ---- footer dock ---------------------------------------------------------------------

    private fun drawDock(
        c: Canvas,
        content: ShareCardContent,
        ctaLine: String,
        pad: Float,
        inner: Float,
        top: Float,
        height: Float,
        s: Float,
    ) {
        val rect = RectF(pad, top, pad + inner, top + height)
        c.drawRoundRect(rect, 34f * s, 34f * s, fill(0xFF000000.toInt()).apply { alpha = 64 })
        c.drawRoundRect(rect, 34f * s, 34f * s, fill(WHITE).apply { alpha = 16 })
        c.drawRoundRect(rect, 34f * s, 34f * s, stroke(WHITE, 1.4f * s, alpha = 48))
        c.drawLine(pad + 34f * s, top + 1.5f * s, pad + inner - 34f * s, top + 1.5f * s, stroke(WHITE, 1.5f * s, alpha = 85))

        // Clean white QR card with dedicated space for the label BELOW the QR matrix (zero overlap).
        val labelStripH = 26f * s
        val qrPad = 12f * s
        val qrSize = min(height - 34f * s - labelStripH - qrPad * 2f, 148f * s)
        val cardW = qrSize + qrPad * 2f
        val cardH = qrSize + qrPad * 2f + labelStripH
        val cardLeft = rect.right - cardW - 22f * s
        val cardTop = rect.centerY() - cardH / 2f
        val whiteCard = RectF(cardLeft, cardTop, cardLeft + cardW, cardTop + cardH)
        c.drawRoundRect(whiteCard, 18f * s, 18f * s, fill(WHITE))

        val qrLeft = cardLeft + qrPad
        val qrTop = cardTop + qrPad
        qrCode(content.shareUrl, qrSize.toInt().coerceAtLeast(64))?.let {
            c.drawBitmap(it, null, RectF(qrLeft, qrTop, qrLeft + qrSize, qrTop + qrSize), null)
        }
        val labelText = content.qrLabel?.trim()?.takeIf { it.isNotEmpty() }
            ?: if (content.code != null) content.defaultQrChallengeLabel else content.defaultQrDownloadLabel
        val labelPaint = shrinkToFit(
            labelText,
            paint(15f * s, 0xFF101820.toInt(), Typeface.create(Typeface.DEFAULT, Typeface.BOLD)).apply {
                letterSpacing = 0.03f
                textAlign = Paint.Align.CENTER
            },
            cardW - 14f * s,
            0.7f,
        )
        c.drawText(labelText, whiteCard.centerX(), whiteCard.bottom - 11f * s, labelPaint)

        val left = rect.left + 26f * s
        val leftMax = cardLeft - 24f * s - left
        var y = rect.top + 30f * s

        // Value-prop pills on one or two rows.
        val pillPaint = paint(22f * s, WHITE, Typeface.DEFAULT_BOLD, alpha = 0.94f)
        var pillX = left
        content.footerPills.take(3).forEach { label ->
            val textW = pillPaint.measureText(label)
            val pillW = textW + 24f * s
            if (pillX + pillW > left + leftMax && pillX > left) {
                pillX = left
                y += 40f * s
            }
            val pill = RectF(pillX, y, pillX + pillW, y + 32f * s)
            c.drawRoundRect(pill, 16f * s, 16f * s, fill(WHITE).apply { alpha = 28 })
            c.drawRoundRect(pill, 16f * s, 16f * s, stroke(WHITE, 1f * s, alpha = 36))
            c.drawText(label, pillX + 12f * s, y + 22f * s, pillPaint)
            pillX += pillW + 8f * s
        }
        y += 50f * s

        val ctaPaint = shrinkToFit(ctaLine, paint(34f * s, WHITE, Typeface.create(Typeface.DEFAULT, Typeface.BOLD)), leftMax, 0.6f)
        c.drawText(ctaLine, left, y + 26f * s, ctaPaint)
        y += 38f * s
        val urlPaint = shrinkToFit(AppLinks.displayUrl, paint(25f * s, WHITE, Typeface.MONOSPACE, alpha = 0.78f), leftMax, 0.55f)
        c.drawText(AppLinks.displayUrl, left, y + 20f * s, urlPaint)
    }

    // ---- small helpers -------------------------------------------------------------------

    private fun glassTile(c: Canvas, left: Float, top: Float, width: Float, height: Float, s: Float) {
        val rect = RectF(left, top, left + width, top + height)
        c.drawRoundRect(rect, 28f * s, 28f * s, fill(0xFF000000.toInt()).apply { alpha = 34 })
        c.drawRoundRect(rect, 28f * s, 28f * s, fill(WHITE).apply { alpha = 24 })
        c.drawRoundRect(rect, 28f * s, 28f * s, stroke(WHITE, 1.4f * s, alpha = 52))
        c.drawLine(left + 24f * s, top + 1.5f * s, left + width - 24f * s, top + 1.5f * s, stroke(WHITE, 1.2f * s, alpha = 68))
    }

    private fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.FILL
    }

    private fun stroke(color: Int, width: Float, alpha: Int = 255) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        this.alpha = alpha
        style = Paint.Style.STROKE
        strokeWidth = width
    }

    private fun paint(size: Float, color: Int, typeface: Typeface, alpha: Float = 1f) =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            this.color = color
            this.alpha = (alpha * 255).toInt()
            this.typeface = typeface
        }

    /** Shrinks [p] (down to [minScale]) until [text] fits on one line of [maxWidth]. */
    private fun shrinkToFit(text: String, p: TextPaint, maxWidth: Float, minScale: Float): TextPaint {
        val min = p.textSize * minScale
        while (p.textSize > min && p.measureText(text) > maxWidth) p.textSize -= 1.5f
        return p
    }

    /** Wraps [text] into at most [maxLines], shrinking the font (down to [minScale]) before ellipsizing. */
    private fun fittedLayout(text: String, p: TextPaint, width: Int, maxLines: Int, minScale: Float): StaticLayout {
        val min = p.textSize * minScale
        while (true) {
            val probe = layout(text, p, width, Int.MAX_VALUE)
            if (probe.lineCount <= maxLines || p.textSize <= min) break
            p.textSize -= 3f
        }
        return layout(text, p, width, maxLines)
    }

    private fun layout(text: String, p: TextPaint, width: Int, maxLines: Int) =
        StaticLayout.Builder.obtain(text, 0, text.length, p, width)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setMaxLines(maxLines)
            .setEllipsize(TextUtils.TruncateAt.END)
            .build()
}
