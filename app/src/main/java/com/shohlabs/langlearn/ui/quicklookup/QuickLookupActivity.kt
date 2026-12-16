package com.shohlabs.langlearn.ui.quicklookup

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.OpenInNew
import com.shohlabs.langlearn.ui.responsive.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import com.shohlabs.langlearn.ui.responsive.OutlinedButton
import androidx.compose.material3.Surface
import com.shohlabs.langlearn.ui.responsive.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import com.shohlabs.langlearn.MainActivity
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.TajikDictionaryApp
import com.shohlabs.langlearn.data.settings.ThemeSetting
import com.shohlabs.langlearn.domain.model.EntryDetail
import com.shohlabs.langlearn.ui.components.LanguageTag
import com.shohlabs.langlearn.ui.components.rememberTtsSpeaker
import com.shohlabs.langlearn.ui.theme.TajikDictionaryTheme
import com.shohlabs.langlearn.widget.WordOfTheDayWidget

/**
 * Translucent bottom-sheet activity for Lookup From Anywhere (PROCESS_TEXT & plain-text SEND).
 * Lets users translate, listen, Save & Learn in 1 tap without leaving their reading app.
 */
class QuickLookupActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val rawQuery = when (intent?.action) {
            Intent.ACTION_PROCESS_TEXT ->
                intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()?.trim().orEmpty()
            Intent.ACTION_SEND ->
                intent.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
            else -> ""
        }.take(80)

        if (rawQuery.isBlank()) {
            finish()
            return
        }

        val container = (application as TajikDictionaryApp).container

        setContent {
            val theme by container.settings.theme.collectAsStateWithLifecycle(initialValue = ThemeSetting.SYSTEM)
            TajikDictionaryTheme(themeSetting = theme) {
                QuickLookupSheet(
                    query = rawQuery,
                    onDismiss = { finish() },
                    onOpenFull = { entryId ->
                        val mainIntent = Intent(this, MainActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                            if (entryId != null) {
                                putExtra(WordOfTheDayWidget.EXTRA_ENTRY_ID, entryId)
                            } else {
                                action = Intent.ACTION_SEND
                                putExtra(Intent.EXTRA_TEXT, rawQuery)
                            }
                        }
                        startActivity(mainIntent)
                        finish()
                    },
                )
            }
        }
    }

    @Composable
    private fun QuickLookupSheet(
        query: String,
        onDismiss: () -> Unit,
        onOpenFull: (Long?) -> Unit,
    ) {
        val container = (application as TajikDictionaryApp).container
        val speaker = rememberTtsSpeaker()
        val scope = rememberCoroutineScope()
        val context = LocalContext.current

        var isLoading by remember { mutableStateOf(true) }
        var detail by remember { mutableStateOf<EntryDetail?>(null) }
        var savedToast by remember { mutableStateOf(false) }

        LaunchedEffect(query) {
            isLoading = true
            val mode = container.settings.mode.first()
            val outcome = container.dictionary.search(query, mode, limit = 5)
            val first = outcome.results.firstOrNull()
            detail = first?.let { container.dictionary.detail(it.id, mode) }
            isLoading = false
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.35f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                ),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .clickable(enabled = false, onClick = {}),
                shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 6.dp,
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = query,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                        )
                        IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.cancel))
                        }
                    }

                    if (isLoading) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            Text(stringResource(R.string.search_hint_generic))
                        }
                    } else if (detail == null) {
                        Text(stringResource(R.string.entry_not_found), style = MaterialTheme.typography.titleMedium)
                        OutlinedButton(onClick = { onOpenFull(null) }, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.size(6.dp))
                            Text(stringResource(R.string.tab_dictionary))
                        }
                    } else {
                        val d = detail!!
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            LanguageTag(d.entry.language)
                            Text(
                                d.entry.stressedHeadword ?: d.entry.headword,
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f),
                            )
                            if (speaker.canSpeak(d.entry.language)) {
                                IconButton(onClick = {
                                    speaker.speak(d.entry.headword, d.entry.language, 1.0f, "ql_${d.entry.id}")
                                }) {
                                    Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = stringResource(R.string.listen), tint = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }

                        val translationSummary = d.translations.values.flatten()
                            .distinctBy { it.headword }
                            .take(4)
                            .joinToString(", ") { it.headword }
                        Text(
                            text = translationSummary,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )

                        d.examples.firstOrNull()?.let { ex ->
                            Text(
                                text = listOfNotNull(ex.tg.takeIf { it.isNotBlank() }, ex.en ?: ex.ru ?: ex.uz).joinToString(" — "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        Spacer(Modifier.height(4.dp))

                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                enabled = !savedToast,
                                onClick = {
                                    savedToast = true
                                    scope.launch {
                                        val studyMode = container.settings.studyMode.first()
                                        val preview = d.translations[studyMode.translationTarget(d.entry.language)]
                                            ?.take(3)?.joinToString(", ") { it.headword }
                                            ?.ifBlank { translationSummary }
                                            ?: translationSummary
                                        container.userData.setFavorite(d.entry.id, d.entry.language, d.entry.headword, preview, true)
                                        // 2x lookup triggers auto-capture readiness & queues for Smart Mix.
                                        container.userData.recordView(d.entry.id, d.entry.language, d.entry.headword, preview)
                                        container.userData.recordView(d.entry.id, d.entry.language, d.entry.headword, preview)
                                        container.userData.queueWordForPractice(d.entry.id, d.entry.language, d.entry.headword, preview)
                                        Toast.makeText(context, context.getString(R.string.detail_queued_toast), Toast.LENGTH_SHORT).show()
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Icon(Icons.Filled.BookmarkAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.size(6.dp))
                                Text(if (savedToast) stringResource(R.string.save) + " ✓" else stringResource(R.string.quick_lookup_save_learn), maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = { onOpenFull(d.entry.id) },
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Icon(Icons.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.size(6.dp))
                                Text(stringResource(R.string.quick_lookup_open_full), maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }
}
