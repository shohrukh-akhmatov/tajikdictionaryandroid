package com.shohlabs.langlearn.ui.search

import androidx.compose.runtime.Composable
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.domain.model.DictionaryMode

/** No private input or behavior in Release. */
@Suppress("UNUSED_PARAMETER")
@Composable
internal fun PrivateLookupLesson(
    settings: SettingsRepository,
    query: String,
    mode: DictionaryMode,
    readLookup: () -> Pair<String, DictionaryMode>,
    showToday: (PrivateLookupFocus) -> Unit,
) = Unit
