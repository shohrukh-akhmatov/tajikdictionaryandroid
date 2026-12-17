package com.shohlabs.langlearn.ui.search

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.ui.responsive.OutlinedButton
import com.shohlabs.langlearn.ui.responsive.Text
import com.shohlabs.langlearn.ui.today.loadPrivateCandidateOpening
import com.shohlabs.langlearn.ui.today.readPrivatePreviewVerified
import java.io.IOException
import java.nio.ByteBuffer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val PHRASE_INPUT = "lu01_lookup.private.v1.json"
private const val PHRASE_INPUT_SHA = "eba9c82a971daa6e11e374e4513d60f3d21a2949253ac755e1b96b7f0b8dbd34"

private data class ApprovedPrivateLookup(val phrase: PrivateLookupPhrase, val lessonId: String, val revision: String) {
    fun matches(query: String, mode: DictionaryMode): Boolean =
        phrase.matches(query, mode == DictionaryMode.TJ_EN, lessonId, revision)
}

/** An optional Debug shortcut to the existing Today screen, never a dictionary result or Save. */
@Composable
internal fun PrivateLookupLesson(
    settings: SettingsRepository,
    query: String,
    mode: DictionaryMode,
    readLookup: () -> Pair<String, DictionaryMode>,
    showToday: (PrivateLookupFocus) -> Unit,
) {
    val context = LocalContext.current.applicationContext
    val lookup by produceState<ApprovedPrivateLookup?>(null, context) {
        value = withContext(Dispatchers.IO) {
            val phrase = try {
                val bytes = context.assets.open(PHRASE_INPUT).use {
                    it.readPrivatePreviewVerified(8_192, PHRASE_INPUT_SHA)
                } ?: return@withContext null
                PrivateLookupPhrase.decodeVerified(Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString())
            } catch (_: IOException) {
                null
            } ?: return@withContext null
            val candidate = loadPrivateCandidateOpening(context) ?: return@withContext null
            if (phrase.lessonId != candidate.lessonId || phrase.lessonSha256 != candidate.revision) return@withContext null
            ApprovedPrivateLookup(phrase, candidate.lessonId, candidate.revision)
        }
    }
    val approved = lookup?.takeIf { it.matches(query, mode) } ?: return
    val observedProfile by settings.activeProfile.collectAsStateWithLifecycle(initialValue = null)
    val adult = observedProfile?.takeUnless { it.isChild } ?: return
    val fence = settings.privatePreviewActivation
    val observedToken by fence.tokens.collectAsStateWithLifecycle()
    val token = observedToken?.takeIf(fence::isCurrent) ?: return
    val modeFence = settings.privatePreviewDictionaryModeActivation
    val observedModeToken by modeFence.tokens.collectAsStateWithLifecycle()
    val modeToken = observedModeToken?.takeIf(modeFence::isCurrent) ?: return
    val localScope = rememberCoroutineScope()
    val currentRead by rememberUpdatedState(readLookup)
    val currentShowToday by rememberUpdatedState(showToday)
    OutlinedButton(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        onClick = {
            localScope.launch {
                if (!fence.isCurrent(token) || !modeFence.isCurrent(modeToken)) return@launch
                val freshMode = try { settings.mode.first() } catch (_: IOException) { return@launch }
                if (freshMode != DictionaryMode.TJ_EN || !modeFence.isCurrent(modeToken)) return@launch
                val fresh = settings.activeProfile.first()
                val observed = observedProfile
                if (!isActive || fresh.isChild || fresh.id != adult.id ||
                    observed == null || observed.isChild || observed.id != adult.id
                ) return@launch
                fence.whileCurrent(token) {
                    modeFence.whileCurrent(modeToken) {
                        val (currentQuery, currentMode) = currentRead()
                        if (lookup === approved && approved.matches(currentQuery, currentMode)) {
                            currentShowToday(PrivateLookupFocus { focus ->
                                var focused = false
                                fence.whileCurrent(token) {
                                    modeFence.whileCurrent(modeToken) {
                                        val active = observedProfile
                                        val (_, modeAtFocus) = currentRead()
                                        if (active != null && !active.isChild && active.id == adult.id &&
                                            lookup === approved && modeAtFocus == DictionaryMode.TJ_EN
                                        ) {
                                            focus()
                                            focused = true
                                        }
                                    }
                                }
                                focused
                            })
                        }
                    }
                }
            }
        },
    ) {
        Text(stringResource(R.string.private_lookup_test_lesson))
    }
}
