package com.shohlabs.langlearn

import android.app.Application
import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import com.shohlabs.langlearn.ambient.FcmRegistration
import com.shohlabs.langlearn.core.audio.ObservableSentenceAudioCatalog
import com.shohlabs.langlearn.core.audio.SentenceAudioPlayer
import com.shohlabs.langlearn.ui.components.TtsSpeaker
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
import com.shohlabs.langlearn.domain.model.DuelWordEngine
import com.shohlabs.langlearn.domain.model.LearnerProfile
import com.shohlabs.langlearn.domain.model.LexiconStats
import java.io.File
import java.io.IOException

/** Manual dependency container — manages shared dictionary + multi-learner profile session. */
class AppContainer(
    context: Context,
    sharedSettings: SettingsRepository? = null,
    sharedDictionary: (() -> DictionaryRepository)? = null,
    sharedWordImages: (() -> WordImageCatalog)? = null,
) {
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

    val dictionary: DictionaryRepository by lazy { sharedDictionary?.invoke() ?: DictionaryRepository(DictionaryDatabase(appContext)) }
    val wordImages: WordImageCatalog by lazy { sharedWordImages?.invoke() ?: WordImageCatalog.fromAssets(appContext) }
    private val loadedSentenceAudio = ObservableSentenceAudioCatalog()
    val sentenceAudio: PrebundledAudioCatalog by lazy {
        PrebundledAudioCatalog.fromAssets(appContext).also(loadedSentenceAudio::publish)
    }
    val sentenceAudioPlayer: SentenceAudioPlayer by lazy {
        SentenceAudioPlayer(appContext, loadedSentenceAudio::current)
    }
    val sharedTtsSpeaker: TtsSpeaker by lazy { TtsSpeaker(appContext, sentenceAudioPlayer) }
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
    val settings: SettingsRepository by lazy { sharedSettings ?: SettingsRepository(appContext) }

    init {
        FirebaseAuthSession.attachContext(appContext)
        runCatching {
            val fbApp = com.google.firebase.FirebaseApp.initializeApp(appContext)
                ?: com.google.firebase.FirebaseApp.getInstance()
            val appCheck = com.google.firebase.appcheck.FirebaseAppCheck.getInstance(fbApp)
            // Apply persisted-upgrade restriction before either factory can fail.
            appCheck.setTokenAutoRefreshEnabled(false)
            if (BuildConfig.DEBUG) {
                val debugClass = Class.forName("com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory")
                val factory = debugClass.getMethod("getInstance").invoke(null)
                    as com.google.firebase.appcheck.AppCheckProviderFactory
                appCheck.installAppCheckProviderFactory(factory, false)
            } else {
                appCheck.installAppCheckProviderFactory(
                    com.google.firebase.appcheck.playintegrity.PlayIntegrityAppCheckProviderFactory.getInstance(),
                    false,
                )
            }
            // No periodic App Check refresh while remote features are held. The
            // explicit setter also covers a previously persisted SDK setting;
            // on-demand token acquisition below remains required for admission.
            appCheck.setTokenAutoRefreshEnabled(false)
            var cachedToken: String? = null
            var cachedExpiresAtMs = 0L
            val tokenLock = Any()
            FirebaseAuthSession.appCheckTokenProvider = {
                synchronized(tokenLock) {
                    com.shohlabs.langlearn.data.cloud.usableAppCheckToken(
                        cachedToken, cachedExpiresAtMs, System.currentTimeMillis(), 120_000L,
                    )?.let { return@synchronized it }
                    runCatching {
                        val res = com.google.android.gms.tasks.Tasks.await(
                            appCheck.getAppCheckToken(false),
                            6L,
                            java.util.concurrent.TimeUnit.SECONDS,
                        )
                        val fresh = com.shohlabs.langlearn.data.cloud.usableAppCheckToken(
                            res.token, res.expireTimeMillis, System.currentTimeMillis(), 60_000L,
                        ) ?: return@runCatching null
                        cachedToken = fresh
                        cachedExpiresAtMs = res.expireTimeMillis
                        fresh
                    }.getOrNull() ?: com.shohlabs.langlearn.data.cloud.usableAppCheckToken(
                        cachedToken, cachedExpiresAtMs, System.currentTimeMillis(), 60_000L,
                    )
                }
            }
        }
        FcmRegistration.ensureChannel(appContext)
        val attachDictionaryJob = appScope.launch {
            userData.attachDictionary(dictionary)
        }
        appScope.launch(Dispatchers.IO) {
            runCatching { sentenceAudio }
            delay(1_500L)
            runCatching { wordImages }
            runCatching { duelEngine }
        }
        appScope.launch {
            attachDictionaryJob.join()
            settings.activeProfileId.collectLatest { profileId ->
                userData.switchProfile(profileId)
                // Preserve saved data until a dictionary upgrade can prove sense identity.
            }
        }
        appScope.launch {
            attachDictionaryJob.join()
            val lexicon = runCatching { dictionary.lexiconStats() }.getOrDefault(LexiconStats.FALLBACK)
            // Observe exact mounted table invalidations, not duplicate ambient
            // row values. The refresh reads its own admitted summary inputs.
            combine(
                settings.profileStatsInputs,
                userData.observeProfileStatsInvalidations(),
            ) { inputs, signal -> inputs to signal?.storeWitness }
                .collectLatest { (inputs, witness) ->
                    if (inputs == null || witness == null) return@collectLatest
                    try {
                        userData.refreshMountedProfileStats(inputs, witness, lexicon)
                    } catch (_: IOException) {
                        // Keep the previous confirmed summary; never persist a mixed one.
                    }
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

/**
 * Neutral alarms can wake a cold process without creating the interactive
 * learner/lexicon container. Both paths must share the very same Settings
 * instance (not merely its DataStore file), including its transition fence.
 * Synchronized lazy initialization also handles concurrent broadcast/activity
 * starts without constructing two repositories or two interactive containers.
 */
internal class LocalAppServices<S : Any, C : Any>(
    settingsFactory: () -> S,
    interactiveFactory: (S) -> C,
) {
    val settings: S by lazy(LazyThreadSafetyMode.SYNCHRONIZED, settingsFactory)
    val interactive: C by lazy(LazyThreadSafetyMode.SYNCHRONIZED) { interactiveFactory(settings) }
}

/** Public widget and interactive routes reuse one lazily opened read-only dictionary and image catalog. */
internal class LocalPublicDictionaryServices<D : Any, I : Any>(
    dictionaryFactory: () -> D,
    imageFactory: () -> I,
) {
    val dictionary: D by lazy(LazyThreadSafetyMode.SYNCHRONIZED, dictionaryFactory)
    val images: I by lazy(LazyThreadSafetyMode.SYNCHRONIZED, imageFactory)
}

class TajikDictionaryApp : Application() {
    // Factories are not invoked during Application construction. Android has
    // attached the application context before any actual receiver/activity use.
    private val publicDictionaryServices = LocalPublicDictionaryServices(
        dictionaryFactory = { DictionaryRepository(DictionaryDatabase(applicationContext)) },
        imageFactory = { WordImageCatalog.fromAssets(applicationContext) },
    )
    private val services = LocalAppServices(
        settingsFactory = { SettingsRepository(applicationContext) },
        interactiveFactory = { settings -> AppContainer(applicationContext, settings,
            sharedDictionary = { publicDictionaryServices.dictionary },
            sharedWordImages = { publicDictionaryServices.images }) },
    )
    internal val publicDictionary: DictionaryRepository get() = publicDictionaryServices.dictionary
    internal val publicWordImages: WordImageCatalog get() = publicDictionaryServices.images
    internal val reminderSettings: SettingsRepository get() = services.settings
    val container: AppContainer get() = services.interactive
}
