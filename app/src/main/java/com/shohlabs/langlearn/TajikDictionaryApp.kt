package com.shohlabs.langlearn

import android.app.Application
import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import com.shohlabs.langlearn.ambient.FcmRegistration
import com.shohlabs.langlearn.core.audio.SentenceAudioPlayer
import com.shohlabs.langlearn.data.cloud.FirebaseAuthSession
import com.shohlabs.langlearn.data.dictionary.DictionaryDatabase
import com.shohlabs.langlearn.data.dictionary.DictionaryRepository
import com.shohlabs.langlearn.data.dictionary.PrebundledAudioCatalog
import com.shohlabs.langlearn.data.dictionary.WordImageCatalog
import com.shohlabs.langlearn.data.grammar.GrammarRepository
import com.shohlabs.langlearn.data.media.MediaCatalogRepository
import com.shohlabs.langlearn.data.settings.SettingsRepository
import com.shohlabs.langlearn.data.user.PreOpenStorageInventory
import com.shohlabs.langlearn.data.user.UserDataRepository
import com.shohlabs.langlearn.data.user.UserDatabase
import com.shohlabs.langlearn.data.user.toSnapshot
import com.shohlabs.langlearn.domain.model.DuelWordEngine
import com.shohlabs.langlearn.domain.model.LearnerProfile
import com.shohlabs.langlearn.domain.model.LexiconStats
import com.shohlabs.langlearn.domain.model.ProfileStatsSnapshot
import com.shohlabs.langlearn.domain.model.WordGameEngine
import java.io.File

/** Manual dependency container — manages shared dictionary + multi-learner profile session. */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Read-only pre-open storage snapshot captured without invoking `Context.getDatabasePath(...)`
     * or opening any Room/SQLite database. Admission callers may inspect this safely.
     */
    val preOpenInventory: PreOpenStorageInventory by lazy {
        val dataDir = appContext.applicationInfo?.dataDir?.takeIf { it.isNotBlank() }?.let(::File)
        val databasesDir = dataDir?.let { File(it, "databases") }
        val filesDir = dataDir?.let { File(it, "files") }
        val knownBackupDirs = listOfNotNull(
            filesDir?.let { File(it, "backups") },
            filesDir?.let { File(it, "favorites_backups") },
            filesDir?.let { File(it, "profile_backups") },
        )
        PreOpenStorageInventory.scan(
            databasesDir = databasesDir,
            filesDir = filesDir,
            knownLegacyBackupDirs = knownBackupDirs,
        )
    }

    val dictionary: DictionaryRepository by lazy { DictionaryRepository(DictionaryDatabase(appContext)) }
    val wordImages: WordImageCatalog by lazy { WordImageCatalog.fromAssets(appContext) }
    val sentenceAudio: PrebundledAudioCatalog by lazy { PrebundledAudioCatalog.fromAssets(appContext) }
    val sentenceAudioPlayer: SentenceAudioPlayer by lazy { SentenceAudioPlayer(appContext, sentenceAudio) }
    val grammar: GrammarRepository by lazy { GrammarRepository.fromAssets(appContext) }
    val mediaCatalog: MediaCatalogRepository by lazy { MediaCatalogRepository.fromAssets(appContext) }
    val duelEngine: DuelWordEngine by lazy { DuelWordEngine.fromAssets(appContext) }
    val userData: UserDataRepository by lazy {
        // Capture pre-open storage inventory strictly before UserDatabase.create runs.
        preOpenInventory
        UserDataRepository(
            initialDb = UserDatabase.create(appContext, LearnerProfile.DEFAULT_PROFILE_ID),
            initialSettings = settings,
            dbFactory = { profileId -> UserDatabase.create(appContext, profileId) },
        )
    }
    val settings: SettingsRepository by lazy { SettingsRepository(appContext) }

    init {
        FirebaseAuthSession.attachContext(appContext)
        FcmRegistration.ensureChannel(appContext)
        userData.attachDictionary(dictionary)
        appScope.launch {
            settings.activeProfileId.collectLatest { profileId ->
                userData.switchProfile(profileId)
                // Preserve saved data until a dictionary upgrade can prove sense identity.
            }
        }
        appScope.launch {
            val lexicon = runCatching { dictionary.lexiconStats() }.getOrDefault(LexiconStats.FALLBACK)
            combine(
                settings.activeProfileId,
                userData.flashcards,
                userData.dailyStats,
                settings.dailyGoal,
                combine(settings.placementLevel, settings.placementBaselineWords, ::Pair),
            ) { profileId, cards, logs, goal, (placementLvl, baseline) ->
                val summary = WordGameEngine.computeSummary(
                    progress = cards.map { it.toSnapshot() },
                    logs = logs.map { it.toSnapshot() },
                    dailyGoal = goal,
                    lexiconStats = lexicon,
                    placementLevel = placementLvl,
                    placementBaselineWords = baseline,
                )
                val latestDateKey = logs.filter { it.wordsReviewed > 0 }.maxByOrNull { it.dateKey }?.dateKey
                ProfileStatsSnapshot(
                    profileId = profileId,
                    currentStreakDays = summary.currentStreakDays,
                    longestStreakDays = summary.longestStreakDays,
                    totalXp = summary.totalXp,
                    masteredCount = summary.masteredCount,
                    knownWordsCount = summary.estimatedKnownWords,
                    todayReviewed = summary.todayReviewed,
                    dailyGoal = summary.dailyGoal,
                    cefrCode = summary.cefrLevel.code,
                    lastActiveDateKey = latestDateKey,
                )
            }.collectLatest { snapshot ->
                runCatching { settings.updateProfileStats(snapshot) }
            }
        }
    }

    suspend fun deleteLearnerProfile(profileId: String): Boolean {
        val deleted = settings.deleteProfile(profileId)
        if (deleted) {
            userData.deleteProfileData(appContext, profileId)
        }
        return deleted
    }
}

class TajikDictionaryApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
