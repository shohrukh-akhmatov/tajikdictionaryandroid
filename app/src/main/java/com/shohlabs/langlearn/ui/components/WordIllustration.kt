package com.shohlabs.langlearn.ui.components

import android.content.Context
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.shohlabs.langlearn.data.dictionary.WordImageCatalog
import com.shohlabs.langlearn.ui.responsive.LocalResponsiveLayout
import com.shohlabs.langlearn.ui.responsive.WindowHeightClass
import com.shohlabs.langlearn.ui.responsive.WindowWidthClass
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val CreamBackdrop = Color(0xFFFCF7EA)

private object WordImageCache {
    private val cache = LruCache<String, ImageBitmap>(96)

    suspend fun load(context: Context, imageKey: String): ImageBitmap? {
        cache.get(imageKey)?.let { return it }
        val decoded = withContext(Dispatchers.IO) {
            runCatching {
                context.assets.open("${WordImageCatalog.ASSET_DIR}/$imageKey.webp").use { stream ->
                    BitmapFactory.decodeStream(stream)?.asImageBitmap()
                }
            }.getOrNull()
        }
        if (decoded != null) {
            cache.put(imageKey, decoded)
        }
        return decoded
    }
}

internal suspend fun loadWordIllustration(context: Context, imageKey: String): ImageBitmap? =
    WordImageCache.load(context, imageKey)

/** Home hero for a prepared picture. Never substitute a placeholder or crop the illustration. */
@Composable
internal fun PicturedDailyWordHero(bitmap: ImageBitmap, modifier: Modifier = Modifier) {
    val layout = LocalResponsiveLayout.current
    val maxHeroWidth = when {
        layout.heightClass == WindowHeightClass.COMPACT -> 136.dp
        layout.isNarrowPhone -> 152.dp
        layout.widthClass == WindowWidthClass.COMPACT -> 172.dp
        else -> 196.dp
    }
    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier.widthIn(max = maxHeroWidth).fillMaxWidth().aspectRatio(1f),
            shape = RoundedCornerShape(16.dp),
            color = CreamBackdrop,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
        ) {
            Image(
                bitmap = bitmap,
                // The adjacent headword already names this illustration for screen readers.
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/**
 * Renders a curated offline WebP illustration from `assets/word_images/` inside a soft
 * cream frame matching the illustration ground.
 */
@Composable
fun WordIllustration(
    imageKey: String,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    size: Dp = 88.dp,
    cornerRadius: Dp = 16.dp,
) {
    val context = LocalContext.current
    val bitmapState = produceState<ImageBitmap?>(initialValue = null, imageKey, context) {
        value = WordImageCache.load(context, imageKey)
    }
    val bitmap = bitmapState.value ?: return

    Surface(
        modifier = modifier.size(size),
        shape = RoundedCornerShape(cornerRadius),
        color = CreamBackdrop,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
    ) {
        Box(
            modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(cornerRadius)),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                bitmap = bitmap,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
