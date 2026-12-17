package com.shohlabs.langlearn.ui.today

import androidx.compose.runtime.Composable
import com.shohlabs.langlearn.data.settings.SettingsRepository

@Composable
internal fun LearningPreview(settings: SettingsRepository, normalOfferPresent: Boolean): Boolean = false

@Composable
internal fun PrivatePreviewMemoryOwner(
    @Suppress("UNUSED_PARAMETER") settings: SettingsRepository,
    content: @Composable () -> Unit,
) = content()
