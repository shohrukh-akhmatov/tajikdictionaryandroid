package com.shohlabs.langlearn.ui.mywords

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import com.shohlabs.langlearn.ui.responsive.AdaptiveChipRow
import com.shohlabs.langlearn.ui.responsive.FilterChip
import com.shohlabs.langlearn.ui.responsive.LocalResponsiveLayout
import com.shohlabs.langlearn.ui.responsive.Text
import com.shohlabs.langlearn.ui.responsive.TextButton
import com.shohlabs.langlearn.ui.responsive.responsiveWidth
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.data.dictionary.DictionaryRepository
import com.shohlabs.langlearn.data.settings.DictionaryStudyOrigin
import com.shohlabs.langlearn.data.settings.PracticePresentation
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.user.LearnOwnerReceipt
import com.shohlabs.langlearn.data.user.QualifiedFavoriteBackup as Q
import com.shohlabs.langlearn.data.user.QualifiedFavoriteReadScope
import com.shohlabs.langlearn.data.user.QualifiedFavoriteReadSnapshot
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.domain.model.DictionaryMode
import com.shohlabs.langlearn.domain.model.Language
import com.shohlabs.langlearn.domain.model.SearchResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive

/** Explicit trusted future caller input. No factory, registration, default scope,
 * or actual application navigation constructs this candidate admission. */
internal class QualifiedSavedPresentationAdmission(
    val receipt: LearnOwnerReceipt,
    val origin: DictionaryStudyOrigin,
    val frame: PracticePresentation,
    val scope: QualifiedFavoriteReadScope,
    val isCurrentRenderedRoute: () -> Boolean,
) {
    fun frameCurrent(settings: SettingsRepository): Boolean =
        receipt.settingsOwner.registered && receipt.profileId == scope.profileId &&
            receipt.settingsOwner.createdAtMs == scope.profileCreatedAtMs &&
            origin.owner == receipt.settingsOwner &&
            settings.practicePresentation.value === frame && frame.allows(receipt.settingsOwner) &&
            isCurrentRenderedRoute()
}

internal enum class QualifiedSavedSnapshotPage { FAVORITES, VOCABULARY, MY_WORDS }

/** One original mounted visit; never reopens a retired callback. */
internal class QualifiedSavedMountedVisit {
    var token by mutableStateOf<Any?>(null)
        private set
    @Volatile private var retired = false

    fun begin(): Any? {
        if (retired || token != null) return null
        return Any().also { token = it }
    }

    fun allows(expected: Any): Boolean = !retired && token === expected

    fun retire() {
        retired = true
        token = null
    }
}

/** Old numeric ID is deliberately absent on legacy fresh lookup requests. */
internal sealed interface QualifiedSavedLookupSelection {
    val rawLang: String
    val spelling: String

    data class Legacy(override val rawLang: String, override val spelling: String) : QualifiedSavedLookupSelection
    data class Qualified(val operation: Q.Operation) : QualifiedSavedLookupSelection {
        override val rawLang get() = operation.snapshot.lang
        override val spelling get() = operation.snapshot.headword
    }

    val language: Language? get() = Language.entries.firstOrNull { it.code == rawLang }

    fun availableModes(): List<DictionaryMode> {
        val lang = language ?: return emptyList()
        if (spelling.isBlank() || '\u0000' in spelling) return emptyList()
        return DictionaryMode.entries.filter { mode ->
            lang in mode.languages && when (this) {
                is Legacy -> true
                is Qualified -> operation.kind == Q.Kind.SAVE &&
                    mode.translationTarget(lang).code == operation.snapshot.previewTarget
            }
        }
    }
}

/** Value comparison only; the production caller separately rechecks the exact
 * repository-issued package pin and current mounted reader admission. */
internal data class QualifiedSavedProofValue(
    val packageSha256: String,
    val entryId: Long,
    val fingerprint: String,
    val lang: String,
    val headword: String,
    val preview: String,
    val previewTarget: Language,
)

internal fun QualifiedSavedLookupSelection.confirms(proof: QualifiedSavedProofValue?, mode: DictionaryMode): Boolean {
    val op = (this as? QualifiedSavedLookupSelection.Qualified)?.operation ?: return false
    if (proof == null || mode !in availableModes()) return false
    return op.kind == Q.Kind.SAVE && proof.packageSha256 == op.identity.packageSha256 &&
        proof.entryId == op.identity.entryId && proof.fingerprint == op.identity.rowFingerprint &&
        proof.lang == op.snapshot.lang && proof.headword == op.snapshot.headword &&
        proof.preview == op.snapshot.preview && proof.previewTarget.code == op.snapshot.previewTarget
}

private class LookupRequest(
    val selection: QualifiedSavedLookupSelection,
    val parentVisit: QualifiedSavedMountedVisit,
    val parentToken: Any,
    val snapshotGeneration: Any,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun QualifiedSavedSnapshotsScreen(
    page: QualifiedSavedSnapshotPage,
    userData: UserDataRepository,
    dictionary: DictionaryRepository,
    settings: SettingsRepository,
    admission: QualifiedSavedPresentationAdmission,
    title: Int,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
) {
    // This view instance may only adopt its original explicitly supplied scope.
    val original = remember { admission }
    val originalUser = remember { userData }
    val originalDictionary = remember { dictionary }
    val originalSettings = remember { settings }
    val visit = remember { QualifiedSavedMountedVisit() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val latestAdmission by rememberUpdatedState(admission)
    val latestUser by rememberUpdatedState(userData)
    val latestDictionary by rememberUpdatedState(dictionary)
    val latestSettings by rememberUpdatedState(settings)
    val latestLifecycle by rememberUpdatedState(lifecycle)
    var resumed by remember { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    val observedOrigin by settings.dictionaryStudyOrigin.collectAsStateWithLifecycle(initialValue = null)
    val observedFrame by settings.practicePresentation.collectAsStateWithLifecycle()
    var loaded by remember { mutableStateOf<QualifiedFavoriteReadSnapshot?>(null) }
    var snapshotGeneration by remember { mutableStateOf<Any>(Any()) }
    var retryRevision by remember { mutableStateOf<Any>(Any()) }
    var attempted by remember { mutableStateOf(false) }
    var adopted by remember { mutableStateOf(false) }
    var searchText by remember { mutableStateOf("") }
    var lookup by remember { mutableStateOf<LookupRequest?>(null) }

    fun isCurrentVisit(token: Any): Boolean = visit.allows(token) &&
        latestAdmission === original && latestUser === originalUser && latestDictionary === originalDictionary &&
        latestSettings === originalSettings && resumed && latestLifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
        observedOrigin == original.origin && observedFrame === original.frame && original.frameCurrent(originalSettings)

    val token = visit.token
    val canDisplay = token != null && isCurrentVisit(token)
    DisposableEffect(lifecycle, visit) {
        val observer = LifecycleEventObserver { _, event ->
            resumed = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP ||
                event == Lifecycle.Event.ON_DESTROY) visit.retire()
            else if (resumed) visit.begin()
        }
        lifecycle.addObserver(observer)
        if (resumed) visit.begin()
        onDispose {
            lifecycle.removeObserver(observer)
            visit.retire()
        }
    }
    LaunchedEffect(token, retryRevision, canDisplay) {
        val captured = token ?: return@LaunchedEffect
        if (!canDisplay) {
            // Do not manufacture a new receipt after a profile/route/frame transition.
            if (adopted) visit.retire()
            loaded = null
            lookup = null
            attempted = true
            return@LaunchedEffect
        }
        adopted = true
        val revision = retryRevision
        loaded = null
        snapshotGeneration = Any()
        attempted = false
        val coroutine = currentCoroutineContext()
        fun eligible() = coroutine.isActive && isCurrentVisit(captured) && retryRevision === revision
        if (eligible()) {
            userData.readQualifiedLearningSnapshots(admission.receipt, admission.origin, admission.frame,
                admission.scope, ::eligible) { snapshot ->
                if (eligible()) {
                    loaded = snapshot
                    snapshotGeneration = Any()
                }
            }
        }
        if (eligible()) attempted = true
    }

    val capturedGeneration = snapshotGeneration
    fun open(selection: QualifiedSavedLookupSelection) {
        if (token == null || !isCurrentVisit(token) || snapshotGeneration !== capturedGeneration ||
            loaded == null || lookup != null || selection.availableModes().isEmpty()) return
        lookup = LookupRequest(selection, visit, token, capturedGeneration)
    }

    val renderedLookup = lookup
    if (canDisplay && renderedLookup != null && renderedLookup.parentVisit === visit &&
        visit.allows(renderedLookup.parentToken) && renderedLookup.snapshotGeneration === snapshotGeneration
    ) {
        QualifiedSavedLookupDialog(renderedLookup, userData, dictionary, admission,
            routeCurrent = {
                lookup === renderedLookup && snapshotGeneration === renderedLookup.snapshotGeneration &&
                    isCurrentVisit(renderedLookup.parentToken)
            },
            onDismiss = { if (lookup === renderedLookup) lookup = null })
    }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = {
                    Text(
                        stringResource(title),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                if (onBack != null) IconButton(onClick = {
                    if (token != null && visit.allows(token) && admission.isCurrentRenderedRoute()) {
                        visit.retire(); onBack()
                    }
                }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back)) }
            })
        },
    ) { padding ->
        val snapshot = loaded
        if (canDisplay && snapshot != null) {
            val query = searchText.trim()
            fun matches(headword: String, preview: String) =
                query.isEmpty() || headword.contains(query, ignoreCase = true) || preview.contains(query, ignoreCase = true)
            val favorites = snapshot.legacyFavorites.filter { matches(it.headword, it.preview) }
            val qualified = snapshot.qualifiedSavedTips.filter { matches(it.snapshot.headword, it.snapshot.preview) }
            val cards = snapshot.legacyCards.filter { matches(it.headword, it.preview) }
            val layout = LocalResponsiveLayout.current
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding).imePadding().responsiveWidth(),
                contentPadding = PaddingValues(layout.screenHorizontalPadding),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item {
                    OutlinedTextField(searchText, { searchText = it }, Modifier.fillMaxWidth(),
                        singleLine = true, label = { Text(stringResource(R.string.vocab_search_hint)) })
                }
                if (snapshot.hasUnresolvedInbox) item {
                    Text(stringResource(R.string.qualified_saved_inbox), style = MaterialTheme.typography.bodySmall)
                }
                if (page != QualifiedSavedSnapshotPage.VOCABULARY) {
                    if (favorites.isNotEmpty()) item { SectionTitle(R.string.qualified_saved_unresolved) }
                    items(favorites) { row ->
                        StoredSnapshotRow(row.lang, row.headword, row.preview,
                            QualifiedSavedLookupSelection.Legacy(row.lang, row.headword), ::open)
                    }
                    if (qualified.isNotEmpty()) item { SectionTitle(R.string.qualified_saved_identity) }
                    items(qualified) { op ->
                        StoredSnapshotRow(op.snapshot.lang, op.snapshot.headword, op.snapshot.preview,
                            QualifiedSavedLookupSelection.Qualified(op), ::open)
                    }
                }
                if (page != QualifiedSavedSnapshotPage.FAVORITES) {
                    if (cards.isNotEmpty()) item { SectionTitle(R.string.qualified_saved_vocabulary) }
                    items(cards) { card ->
                        Column {
                            StoredSnapshotRow(card.lang, card.headword, card.preview,
                                QualifiedSavedLookupSelection.Legacy(card.lang, card.headword), ::open)
                            Text(stringResource(R.string.qualified_saved_progress), fontWeight = FontWeight.Medium)
                            Text(stringResource(R.string.qualified_saved_progress_values, card.masteryStage, card.repetitions),
                                style = MaterialTheme.typography.bodySmall)
                            Text(card.vocabState, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                val empty = when (page) {
                    QualifiedSavedSnapshotPage.FAVORITES -> favorites.isEmpty() && qualified.isEmpty()
                    QualifiedSavedSnapshotPage.VOCABULARY -> cards.isEmpty()
                    QualifiedSavedSnapshotPage.MY_WORDS -> favorites.isEmpty() && qualified.isEmpty() && cards.isEmpty()
                }
                if (empty && !snapshot.hasUnresolvedInbox) item {
                    Text(stringResource(R.string.qualified_saved_empty))
                }
            }
        } else {
            Column(
                Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (canDisplay && !attempted) CircularProgressIndicator() else {
                    Text(stringResource(R.string.qualified_saved_unavailable))
                    if (canDisplay && token != null) TextButton(onClick = {
                        if (isCurrentVisit(token)) retryRevision = Any()
                    }) { Text(stringResource(R.string.qualified_saved_retry)) }
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(resource: Int) {
    Text(stringResource(resource), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun StoredSnapshotRow(
    lang: String, headword: String, preview: String,
    selection: QualifiedSavedLookupSelection, open: (QualifiedSavedLookupSelection) -> Unit,
) {
    val canLookup = selection.availableModes().isNotEmpty()
    val lookupTarget = if (canLookup) Modifier.heightIn(min = 48.dp)
        .clickable(role = Role.Button, onClick = { open(selection) }) else Modifier
    Column(
        Modifier.fillMaxWidth().then(lookupTarget).padding(vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(lang, style = MaterialTheme.typography.labelSmall)
        Text(headword, style = MaterialTheme.typography.titleMedium)
        Text(preview, style = MaterialTheme.typography.bodyMedium)
        if (canLookup) {
            Text(
                stringResource(if (selection is QualifiedSavedLookupSelection.Qualified)
                    R.string.qualified_saved_check else R.string.qualified_saved_search),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

private data class LookupProjection(val matches: List<SearchResult>, val verified: Boolean)

/** Production read-only sequencing helper. A package proof is retained across the
 * last scoped Room read; only the subsequent pin recheck can grant a positive
 * match. The final owner callback is synchronous and performs no dictionary I/O. */
internal suspend fun <Proof> publishQualifiedLookupAfterRead(
    proof: Proof?,
    eligible: () -> Boolean,
    finalRead: suspend () -> Boolean,
    currentProof: suspend (Proof) -> Boolean,
    finalAdmission: suspend (() -> Unit) -> Boolean,
    publish: (Boolean) -> Unit,
): Boolean {
    if (!eligible() || !finalRead() || !eligible()) return false
    val verified = proof != null && currentProof(proof)
    if (!eligible()) return false
    var published = false
    val admitted = finalAdmission {
        if (eligible()) {
            publish(verified)
            published = true
        }
    }
    return admitted && published
}

@Composable
private fun QualifiedSavedLookupDialog(
    request: LookupRequest,
    userData: UserDataRepository,
    dictionary: DictionaryRepository,
    admission: QualifiedSavedPresentationAdmission,
    routeCurrent: () -> Boolean,
    onDismiss: () -> Unit,
) {
    val visit = remember(request) { QualifiedSavedMountedVisit() }
    val latestRoute by rememberUpdatedState(routeCurrent)
    val choices = request.selection.availableModes()
    var mode by remember(request) { mutableStateOf(choices.firstOrNull { it == admission.origin.dictionaryMode } ?: choices.first()) }
    var revision by remember(request) { mutableStateOf<Any>(Any()) }
    var result by remember(request) { mutableStateOf<LookupProjection?>(null) }
    var loading by remember(request) { mutableStateOf(false) }
    val token = visit.token
    val renderedMode = mode
    val renderedRevision = revision

    fun current(token: Any): Boolean = visit.allows(token) &&
        request.parentVisit.allows(request.parentToken) && latestRoute()
    DisposableEffect(request, visit) {
        visit.begin()
        onDispose { visit.retire() }
    }

    LaunchedEffect(token, renderedMode, renderedRevision) {
        val captured = token ?: return@LaunchedEffect
        val coroutine = currentCoroutineContext()
        fun eligible() = coroutine.isActive && current(captured) && revision === renderedRevision && mode == renderedMode
        if (!eligible()) return@LaunchedEffect
        loading = true
        result = null
        try {
            // Explicit scoped re-admission before and after fresh dictionary I/O.
            // The reader finishes its Room access before synchronous publication.
            if (!userData.readQualifiedLearningSnapshots(admission.receipt, admission.origin, admission.frame,
                    admission.scope, ::eligible) {} || !eligible()) return@LaunchedEffect
            val selection = request.selection
            when (selection) {
                is QualifiedSavedLookupSelection.Legacy -> {
                    val fresh = dictionary.search(selection.spelling, renderedMode)
                    val projection = LookupProjection(fresh.results.filter { it.language == selection.language }, false)
                    if (!eligible()) return@LaunchedEffect
                    userData.readQualifiedLearningSnapshots(admission.receipt, admission.origin, admission.frame,
                        admission.scope, ::eligible) {
                        if (eligible()) result = projection
                    }
                }
                is QualifiedSavedLookupSelection.Qualified -> {
                    val target = Language.entries.firstOrNull { it.code == selection.operation.snapshot.previewTarget }
                        ?: return@LaunchedEffect
                    val proof = dictionary.qualifyCurrentEntry(selection.operation.identity.entryId, target)
                        ?.takeIf {
                            selection.confirms(QualifiedSavedProofValue(it.packageSha256, it.entry.id, it.fingerprint,
                                it.entry.lang, it.entry.headword, it.preview, it.previewTarget), renderedMode)
                        }
                    // This status concerns the exact captured immutable row only,
                    // not the latest local journal tip or a new mutation permission.
                    publishQualifiedLookupAfterRead(
                        proof = proof,
                        eligible = ::eligible,
                        finalRead = {
                            userData.readQualifiedLearningSnapshots(admission.receipt, admission.origin, admission.frame,
                                admission.scope, ::eligible) {}
                        },
                        currentProof = { dictionary.isCurrentQualifiedEntry(it) },
                        finalAdmission = { action ->
                            userData.withCurrentQualifiedLookupRead(admission.receipt, admission.origin,
                                admission.frame, admission.scope, ::eligible, action)
                        },
                        publish = { verified -> result = LookupProjection(emptyList(), verified) },
                    )
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            if (eligible()) result = null
        } finally {
            if (eligible()) loading = false
        }
    }

    fun close() {
        visit.retire()
        revision = Any()
        result = null
        onDismiss()
    }
    AlertDialog(
        onDismissRequest = ::close,
        title = { Text(stringResource(if (request.selection is QualifiedSavedLookupSelection.Qualified)
            R.string.qualified_saved_check else R.string.qualified_saved_search)) },
        text = {
            if (token != null && current(token)) Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(request.selection.spelling, fontWeight = FontWeight.Medium)
                if (choices.size > 1) {
                    AdaptiveChipRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        choices.forEach { candidate ->
                            FilterChip(
                                selected = candidate == mode,
                                onClick = {
                                    if (current(token) && revision === renderedRevision && candidate != mode) {
                                        revision = Any()
                                        result = null
                                        loading = false
                                        mode = candidate
                                    }
                                },
                                label = { Text(candidate.compactTitle) },
                            )
                        }
                    }
                }
                val projection = result
                if (loading) CircularProgressIndicator() else if (projection == null) {
                    Text(stringResource(R.string.qualified_saved_match_unavailable))
                } else if (request.selection is QualifiedSavedLookupSelection.Qualified) {
                    Text(stringResource(if (projection.verified) R.string.qualified_saved_match_verified
                        else R.string.qualified_saved_match_unavailable))
                } else if (projection.matches.isEmpty()) {
                    Text(stringResource(R.string.qualified_saved_empty))
                } else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    projection.matches.forEach { row ->
                        Column {
                            Text(row.language.code, style = MaterialTheme.typography.labelSmall)
                            Text(row.headword, fontWeight = FontWeight.Medium)
                            Text(row.preview)
                        }
                    }
                }
            } else Text(stringResource(R.string.qualified_saved_unavailable))
        },
        confirmButton = { TextButton(onClick = ::close) { Text(stringResource(R.string.sentence_sheet_close)) } },
    )
}
