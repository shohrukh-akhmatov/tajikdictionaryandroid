# ZABONOMUZ — Android (Tajik / Uzbek / Russian / English)

**Repo:** `shohrukh-akhmatov/tajikdictionaryandroid` · **Local folder:** `dictionaryandroid` · **Primary language:** Kotlin · **Status:** active

> Offline-first dictionary and spaced-repetition trainer for Tajik, Uzbek, Russian and English, built with Kotlin,
> Jetpack Compose, Material 3, Room and DataStore. It ships a read-only SQLite lexicon from the shared
> `tajikdictionary-data` submodule, keeps all learner state on-device per profile, and adds optional zero-PII
> Supabase sync/referrals, Google Play billing, ads and home-screen/ambient learning surfaces.
> 60 commits; the data submodule is pinned to `8885e41`; see `git log` for the current HEAD.

## At a glance

| | |
|---|---|
| Type | Android app (offline dictionary + FSRS trainer) |
| Stack | Kotlin 2.3.0, Jetpack Compose (BOM 2025.10.01), Material 3, Room 2.8.3 (KSP), DataStore Preferences 1.1.7, Navigation Compose 2.9.5, Play Billing 7.1.1, ZXing 3.5.4, Yandex Ads 8.7.0 + Google Ads 1.3.1 + UMP 4.0.0 |
| Min platform | Android 8.0 (API 26); `compileSdk`/`targetSdk` 37 |
| Package / display name | `com.shohlabs.langlearn` / **Zabonomuz** |
| Version | `versionCode 1`, `versionName 0.1.0` — but `strings.xml` says `v0.3.0` (see §10) |
| Build system | Gradle 9.0.0 (Kotlin DSL) + version catalog `gradle/libs.versions.toml` + KSP |
| Entry point | `app/src/main/java/com/shohlabs/langlearn/MainActivity.kt:30` → `TajikDictionaryRoot` (`ui/AppNavigation.kt:129`) |
| Tests | `app/src/test/java/com/shohlabs/langlearn` — 29 JUnit files (28 suites + one fake DataStore); `BundledDictionarySearchTest` runs real SQL against the bundled asset; no `androidTest` sources |
| CI | none — no `.github/` |
| Docs here | `README.md`, `docs/` (14 files incl. `spec/WEEKLY_CHALLENGES.md`), `play/`, `PROJECT_STRUCTURE.md` |
| Size | 101 Kotlin files / ~31,103 LOC; 376 WebP word illustrations; submodule DB 20.4 MB (`8885e41`) |

## 1. What it does

**Dictionary and search**
- Five modes over four languages: `TJ ⇄ RU`, `TJ ⇄ EN`, `UZ ⇄ RU`, `UZ ⇄ EN`, `RU ⇄ EN`
  (`domain/model/Language.kt:20`). `TJ ⇄ UZ` is intentionally omitted.
- Offline exact/prefix search with deterministic ranking, 150 ms debounce, Tajik keyboard folding
  (`хурдан → хӯрдан`), an on-screen `ғ ӣ қ ӯ ҳ ҷ` bar, topics, recent lookups and a deterministic Word of the Day.
- Fallback chain: all-token phrase match via `phrase_tokens` → stem hints → bounded edit distance → Latin-to-Cyrillic
  Tajik transliteration and Cyrillic-to-Latin Uzbek transliteration → word-by-word phrase lookup.
- Entry detail: translations grouped by language with notes, quadrilingual examples, homographs, synonyms,
  related words, containing phrases, IPA, Russian stress, CEFR level and exam badge; copy/share/favorite,
  queue-for-practice, mark-as-known, TTS (Russian/English), pronunciation check, and a **curated illustration**
  for 376 everyday words.
- **Picture Cards** study deck: illustrated words ordered by curriculum rank
  (`ui/study/StudyScreen.kt:102`, `DictionaryRepository.illustratedCandidates`).

**Trainer (FSRS v4.5)**
- Today tab: illustrated Word of the Day, streak, daily goal, weekly goal/streak with automatic rest weeks, comeback
  plan after 3+ idle days, real-world milestones, Listen/Reader shortcuts and coin balance.
- Learn tab: Smart Mix (due + new + weak), Due Reviews, Weak Words, Saved, Topic, Exam Packs (IELTS / TOEFL /
  TORFL-Work), optional exam “Sprinter” deadline plan, 12-question placement test, CEFR estimate, seven-day chart,
  badges and XP levels.
- Round mechanics: recognition (multiple choice) first, typing/cloze later, two correct answers to graduate a missed
  card, progressive 3-tier hints (tier 1 free, tiers 2–3 cost coins), mistake diagnosis, offline mistake explanations,
  session summary and share card.
- FSRS scheduler (`domain/model/FsrsScheduler.kt`) is shared in design with iOS and `spec/fsrs_vectors.json`;
  skill-separated counters (recognition / production / context / listening) decide when a word becomes `KNOWN`.

**Learner state**
- Up to 3 local profiles, each with its own Room DB, goal, study language, placement level, streak and XP;
  child profiles get 6-card rounds, multiple-choice only, goal 5 and **no ads**.
- My Words: Saved / Learning / Known / Looked up filters, search, suspend/resume, CSV (Anki-friendly) export.
- Reader: paste or pick a passage, see estimated known-word coverage, tap words to look up/save, TTS.
- Listening: hands-free TTS deck with MediaSession controls (lock screen / Bluetooth), slow mode, reveal meaning.
- Ambient: scheduled 3-second micro-lesson notifications aligned to a routine anchor, with quiet hours and
  lock-screen privacy; a trial reminder 2 days before a 7-day trial converts.

**Launch plans**

| Tier | Monthly USD | Yearly USD | Monthly product | Yearly product |
|---|---:|---:|---|---|
| Remove Ads | $0.99 | $9.99 | `jahon_adfree_monthly` | `jahon_adfree_yearly` |
| Jahon Plus | $1.99 | $19.99 | `zabonomuz_plus_monthly` | `zabonomuz_plus_yearly` |
| Jahon Pro | $3.99 | $39.99 | `jahon_pro_monthly` | `jahon_pro_yearly` |

- Store prices above are USD targets. Checkout uses the localized price returned by the store.
- All ad placements are disabled at launch, including duels, rematches and profile switching.
  Standalone ad removal stays unavailable for purchase until ads are enabled.
- Free and Remove Ads include one learner, three English sentences and 20 tap translations per local day.
  Reading, basic lessons, vocabulary and ordinary dictionary lookups remain free.
- Plus adds online backup and restore via sync code, unlimited Harper English checks and reader taps,
  writing, written role-play, dictation, exam packs and advanced tests. File backups remain free.
- Pro adds up to three learners per phone with separate progress. A downgrade retains all data and
  restricts access to the active learner. Restoring multiple learners requires Pro.
- Legacy family purchases restore Pro. Legacy lifetime ad removal restores ad removal only.
- Offline study help uses dictionary data, templates and Harper. No AI model or provider key is used.
- Configure a monthly or yearly auto-renewing base plan for each matching product in Google Play.
  The app refreshes subscription and legacy lifetime purchases independently on resume and restore.
- Referrals and 1-on-1 study buddies through Supabase RPCs; anonymous funnel telemetry is opt-in and off by default.

**OS integration**
- `ACTION_PROCESS_TEXT` and `ACTION_SEND` bottom-sheet lookup (`QuickLookupActivity`).
- Deep links `zabonomuz://` and legacy `tajikdictionary://` for lookup/search, practice, entry and referral codes.
- Home-screen widgets: illustrated Word of the Day and an interactive flashcard (Reveal / I Know / Next).
- Launcher shortcuts for search and 1-minute practice; Android Auto Backup rules; per-app language (en/ru/tg/uz).

## 2. Repository layout

```
.
├── app/
│   ├── src/main/
│   │   ├── java/com/shohlabs/langlearn/
│   │   │   ├── MainActivity.kt              single activity; intents/deep links → LaunchRequest
│   │   │   ├── TajikDictionaryApp.kt        Application + manual AppContainer (DI)
│   │   │   ├── ads/                         UMP consent, Yandex→Google waterfall, availability/pacing
│   │   │   ├── ambient/                     micro-lesson alarm, receiver, notification builder
│   │   │   ├── billing/                     Google Play Billing 7 coordinator + Plus product catalog
│   │   │   ├── core/                        BrandConfig, AppLinks, support diagnostics
│   │   │   ├── core/text/                   normalization, detection, stemming, Tajik/Uzbek transliteration
│   │   │   ├── data/cloud/                  zero-PII Supabase HTTP client
│   │   │   ├── data/dictionary/             read-only SQL access, preview matcher, word-image catalog
│   │   │   ├── data/settings/               DataStore: theme, language, profiles, goals, Plus, sync
│   │   │   ├── data/user/                   Room v6, per-profile DB switch, backups, re-link
│   │   │   ├── domain/model/                pure Kotlin models, FSRS, game/weekly/zero-willpower engines
│   │   │   ├── ui/                          Compose: navigation, search, detail, today, learn, my words, you,
│   │   │   │                                reader, listening, wallet, AI, share, onboarding, theme, components
│   │   │   └── widget/                      WordOfTheDayWidget, InteractiveFlashcardWidget
│   │   ├── assets/word_images/              376 WebP illustrations + `word_images.json` (mappings × 4 languages)
│   │   └── res/                             strings (en/ru/tg/uz, 515 each), layouts, widget/backup XML, icons
│   ├── src/test/java/…                      JVM tests (engines, settings, backup, search over the real DB)
│   └── schemas/                             Room schema export — GENERATED, gitignored
├── shared/                                  git submodule → `tajikdictionary-data` (pinned `8885e41`)
│   └── dist/dictionary.sqlite               the shipped read-only lexicon (schema v4)
├── Config/AdUnits.properties                committed ad-unit placeholders (all empty)
├── docs/                                    design/audit notes, weekly-challenge spec + landing page
├── gradle/{libs.versions.toml,wrapper/}     version catalog; Gradle 9.0.0 wrapper
├── play/{details.json,listings/}            Play metadata (en-US, ru-RU)
├── tools/{bump_data.sh,play_publish.py}     submodule bump; Play Developer API uploader
├── app/release/app-release.aab              stale checked-in bundle (do not ship)
├── build.gradle.kts, settings.gradle.kts, gradle.properties, gradlew(.bat)
└── .gradle/, .kotlin/, build/               GENERATED, ignore
```

**What lives where.** `data/dictionary` owns every SQL statement against the bundled lexicon; `data/user` owns
Room rows, profile switching and the post-update re-link; `data/settings` is the only DataStore writer;
`domain/model` is Android-free and the easiest layer to test; `ui/**` is Compose with constructor-injected
repositories; `ads`, `billing`, `data/cloud` are the only network-facing packages.

## 3. Architecture

**Layers.** One Gradle module, no Hilt/Koin. `AppContainer` (`TajikDictionaryApp.kt:24`) lazily builds
`DictionaryRepository`, `UserDataRepository`, `SettingsRepository` and `WordImageCatalog`, plus an `appScope`
(`SupervisorJob + Dispatchers.IO`). `TajikDictionaryApp.onCreate` (`:98`) constructs it; `MainActivity` reads
`(application as TajikDictionaryApp).container`.

**Startup sequence.** `MainActivity.onCreate` resolves the app language (AppCompat per-app locales), builds a
`LaunchRequest` from the intent, then `setContent` → `TajikDictionaryTheme` → `TajikDictionaryRoot`. The container
init attaches settings to user data, collects `settings.activeProfileId` to switch the Room DB and run
`relinkIfNeeded`, and recomputes `ProfileStatsSnapshot` from flashcards + daily stats + goal + placement into
DataStore. Root decides onboarding (unless legacy usage/data exists), the adaptive first tab, ad start timing,
ambient schedules and deep-link navigation.

**Two databases, on purpose.**
- `shared/dist/dictionary.sqlite` is read-only and replaced wholesale. `DictionaryDatabase` copies it from assets
  to `databases/dictionary.sqlite` on first launch and after an app update (`PackageInfo.lastUpdateTime`).
- Room (`user.db` for the default profile, `learning_<id>.db` for others, **version 6**) holds favorites, history,
  flashcards, daily stats, weekly challenges, leaderboard peers, coin ledger and weekly habit state.
- DataStore holds device settings, the profile registry and per-profile goal/placement keys.

**Threading.** Repositories expose `suspend`/`Flow` on an injected dispatcher; `UserDataRepository` serializes writes
with a `Mutex` and swaps the active DB through `MutableStateFlow<UserDatabase>` + `flatMapLatest`. ViewModels collect
with `collectAsStateWithLifecycle`; heavy SQL runs on `Dispatchers.IO`.

**Navigation.** One `NavHost` (`ui/AppNavigation.kt:329`) with 5 bottom tabs
(`today`, `search`, `learn`, `my_words`, `you`; child profiles see `learn`, `my_words`, `search`) and routes
`topic/{topic}`, `entry/{entryId}`, `game?source={source}&topic={topic}&roundSize={roundSize}&starter={starter}&cardIds={cardIds}`,
`study?topic={topic}`, `listening`, `reader`, `wallet`, `referral`, `progress`, `favorites`, `history`, `settings`,
`grammar`, `placement`, `vocabulary`. String routes, not type-safe navigation. The bottom bar renders only on tab
routes; a pinned ad banner can sit above it or alone on inner routes.

**Data flow.**

```mermaid
flowchart LR
    CSV["shared/data/source/*.csv"] --> BUILD["shared/tools/build_dictionary.py"]
    RANKS["partner_ranks.csv + IPA/stress/cloze"] --> BUILD
    BUILD --> DB["shared/dist/dictionary.sqlite<br/>schema v4"]
    DB --> DREPO["DictionaryRepository<br/>SQL + transliteration + previews"]
    ROOM["Room user.db / learning_id.db<br/>v6"] --> UREPO["UserDataRepository<br/>Mutex + profile switch"]
    DS["DataStore settings"] --> SET["SettingsRepository"]
    IMG["assets/word_images"] --> CAT["WordImageCatalog"]
    DREPO --> VM["ViewModels / screen state"]
    UREPO --> VM
    SET --> VM
    CAT --> VM
    VM --> UI["Compose screens"]
    VM --> SUP["SupabaseSyncClient<br/>referrals, coins, sync, buddy, AI"]
    VM --> BILL["BillingManager → Play"]
    VM --> ADS["AdsManager / PinnedBanner"]
```

**Search pipeline** (`DictionaryRepository.search`:70 → `searchIn`:155): normalize → detect candidate languages →
intersect with mode → prefix/exact (`prefixSearch`:323 / `exactMatches`:301) → all-token phrase (`:238`) → stem
(`WordStemmer.candidateStems`) → fuzzy edit distance (`:345`) → word-by-word (`:288`); Tajik Latin input runs
`TajikTransliterator.fromLatin`, Uzbek Cyrillic input runs `UzbekTransliterator.toLatin`. Every stage tags a
`SearchMatchType` that the UI turns into a hint chip.

**Trainer pipeline.** `WordGameScreen` loads candidates, merges due + new (+ weak/saved/topic/exam), calls
`WordGameEngine.buildRoundQueue/buildDueRoundQueue/buildWeakRoundQueue`, then `makeRoundItems` to build
multiple-choice/typing/cloze prompts. Answers go through `checkTypedAnswer`/`evaluateAnswer`, then
`UserDataRepository.recordGameReview` → `FsrsScheduler.review` → Room + daily stats. Round completion writes XP,
coins, referral prompts and the weekly habit.

**External services.** Ads (Yandex, Google), Play Billing, and Supabase (`https://ieefeasxkdnvbjdhqbzz.supabase.co`,
public anon key hard-coded in `SupabaseSyncClient.kt:58-60`). No analytics SDK, no Firebase, no login. All remote
calls fail soft; the dictionary and trainer never need the network.

## 4. Dependencies

Direct dependencies; versions from `gradle/libs.versions.toml`.

| Name | Version | Purpose | Notes |
|---|---|---|---|
| Kotlin (`kotlin-android`, `kotlin-compose`) | 2.3.0 | language + Compose compiler | KSP same version |
| AGP (`android-application`) | 8.13.2 | build | `android.suppressUnsupportedCompileSdk=37.0` |
| Compose BOM | 2025.10.01 | `ui`, `material3`, tooling | `material-icons-extended` pinned 1.7.0 |
| `androidx.core:core-ktx` | 1.17.0 | core extensions | |
| `androidx.appcompat:appcompat` | 1.7.0 | per-app locales, activity base | |
| `androidx.activity:activity-compose` | 1.11.0 | `setContent`, `LocalActivity` | |
| `androidx.lifecycle:*` | 2.9.4 | state collection, ViewModels | |
| `androidx.navigation:navigation-compose` | 2.9.5 | navigation | string routes |
| `androidx.room:*` | 2.8.3 | user DB | KSP `room.schemaLocation = app/schemas` |
| `androidx.datastore:datastore-preferences` | 1.1.7 | settings + profile registry | |
| `com.google.zxing:core` | 3.5.4 | QR on share cards | pure Java |
| `com.yandex.android:mobileads` | 8.7.0 | ad waterfall leg 1 | only on `https://ads.maven.yandex.net/` |
| `com.google.android.libraries.ads.mobile.sdk:ads-mobile-sdk` | 1.3.1 | waterfall leg 2 | next-gen SDK |
| `com.google.android.ump:user-messaging-platform` | 4.0.0 | GDPR/TCF consent | |
| `com.android.billingclient:billing-ktx` | 7.1.1 | Plus / Remove Ads | local entitlements only |
| `junit:junit` | 4.13.2 | unit tests | |
| `org.xerial:sqlite-jdbc` (test) | 3.53.4.0 | real SQL against the asset | |
| `androidx.test.ext:junit` / `espresso-core` | 1.3.0 / 3.7.0 | declared for future instrumentation | no `androidTest` sources |

Infrastructure: Gradle 9.0.0 wrapper, JDK 17, Google Maven + Maven Central + the Yandex ads repo, KSP, Android SDK 37.
No Python/Node is needed to build the app; the data pipeline (Python stdlib) lives in the submodule.

## 5. Data model and storage

### 5.1 Bundled dictionary — schema v4 (read-only)

Built by `shared/tools/build_dictionary.py`; never hand-edit. Tables: `metadata`, `entries`, `translations`,
`examples`, `phrase_tokens`, `cloze_cards`.

| Table | Key columns | Notes |
|---|---|---|
| `metadata` | `key`, `value` | `schema_version=4`, `data_version`, `built_at`, `stats` JSON |
| `entries` | `id`, `lang` (`tg/ru/en/uz`), `headword`, `search_key`, `pos`, `frequency`, `topic`, `rank`, `word_count`, `learn_rank_en/ru/uz`, `stressed_headword`, `cefr_level`, `ipa`, `exam_tag` | `rank` EN/RU only; `search_key` is the three-platform normalization contract |
| `translations` | `from_id`, `to_id`, `position`, `note` | both directions stored; position 0 = primary sense |
| `examples` | `entry_id`, `tg`, `ru`, `en`, `uz` | quadrilingual |
| `phrase_tokens` | `entry_id`, `token` | multi-word lookup; indexed by token |
| `cloze_cards` | `entry_id`, `en_cloze`, `ru_cloze`, `tg_sentence`, `hint_*`, `accepted_*`, `difficulty`, `uz_cloze`, … | 445 cards at the pinned commit |

Pinned-commit asset (`8885e41`): **72,159 entries** (18,649 tg / 24,229 ru / 21,290 en / 7,991 uz), 281,606
translation links, 2,322 examples, 34,496 phrase tokens, 445 cloze cards, 21,588 ranked words;
`data_version sha256:839c1902b79c8f59`. The app reads whatever `shared/dist/dictionary.sqlite` contains at build time.

### 5.2 User data — Room v6, one DB per profile

Entities in `data/user/UserDatabase.kt`:

| Table | PK | Columns | Notes |
|---|---|---|---|
| `favorites` | `entryId` | `lang`, `headword`, `preview`, `addedAt` | index `(lang, headword)` |
| `history` | `entryId` | `lang`, `headword`, `preview`, `viewedAt`, `lookupCount` | trimmed to 200 |
| `flashcards` | `entryId` | SM-2 legacy fields + `masteryStage`, `stabilityDays`, `lapses`, `lastReviewedAt`, `isKnownSkipped`, `difficulty`, `vocabState`, `recognitionReps`, `productionReps`, `contextReps`, `listeningReps`, `isSuspended` | FSRS state lives here; index `nextReviewAt` |
| `daily_stats` | `dateKey` | `wordsReviewed`, `wordsLearned`, `xpEarned`, `roundsCompleted`, `studySeconds`, `correctReviews` | streak/XP/CEFR |
| `weekly_challenges` | `weekKey` | best score/accuracy/streak/XP, attempts, quest claim flags | Weekly Challenges v1 |
| `leaderboard_peers` | `senderTag` | name, avatar, week, score, accuracy, platform | never exported |
| `coin_ledger` | `id` (idempotency key) | `amount`, `kind`, `reason`, `status`, `createdAtMs`, `synced` | pending→synced/rejected |
| `weekly_habit_state` | `weekKey` | `goalDays`, `completedDays`, `pausedRestUsed` | weekly goal/rest weeks |

Migrations `1→2`, `2→3`, `3→4`, `4→5` (weekly tables), `5→6` (history lookup count, FSRS fields, coins, habit).
Exported schemas go to `app/schemas/`, which is **gitignored**. Rows keep `(lang, headword, preview)` so
`relinkIfNeeded` can repair IDs after a lexicon rebuild; homographs are disambiguated by `PreviewMatcher`.

### 5.3 DataStore settings

- Device-wide: `dictionary_mode`, `study_mode`, `theme`, `app_language`, `speech_rate`, `font_scale`,
  `daily_goal`, placement keys, `has_completed_placement`, `has_completed_onboarding`.
- Profile registry: `profiles_json`, `active_profile_id`, `profile_stats_json`, `ask_who_is_learning`,
  `last_profile_switch_ms`.
- Per profile: `study_mode_<id>`, `daily_goal_<id>`, placement keys `_<id>` and `_<id>_<MODE>`.
- ZABONOMUZ v2: `install_id_v2`, `install_timestamp_ms_v2`, `weekly_goal_days_v2`, `routine_anchor_v2`,
  notification keys, `lock_screen_private_v2`, `auto_learn_all_lookups_v2`, `ai_memory_enabled_v2`,
  `learner_goal_tag_v2`, `plus_active_v2`, `ads_removed_v2`, `ad_free_until_epoch_ms_v2`, referral keys,
  `sync_code_v2`, `linked_buddy_code_v2`, sprinter keys, `analytics_opt_in_v2`, `trial_start_epoch_ms_v2`,
  `if_then_plan_v2`, `recurring_mistakes_v2`, per-profile `deleted_fav_ids_<id>`, `sender_tag_<id>`,
  `show_name_on_share_cards_<id>`, `streak_shields_<id>`.
  See `data/settings/SettingsRepository.kt:41-132` for the exact keys.

### 5.4 Seed and backup

The app has **no** `data/source` directory any more; CSVs and the builder live only in the `shared/` submodule.
`ProfileBackup v1` (multi-profile, cross-platform JSON) is produced by `UserDataRepository.exportAllProfiles`
(`:642`) and parsed by `importProfilesBackup` (`:665`); the legacy favorites-only and full v2 formats still import.
Auto Backup rules include databases/DataStore and exclude the dictionary copy. `sync_code_v2` is the key for the
optional Supabase snapshot (`sync_snapshots` keyed by SHA-256 of the code).

### 5.5 Supabase contract

Public anon key, no user accounts. Tables: `remote_config`, `coin_accounts`, `coin_transactions`,
`referral_codes`, `referral_events`, `referral_attributions`, `content_feedback`, `sync_snapshots`,
`study_buddy_profiles`, `study_buddy_links`, `anonymous_funnel_events`, `economy_rules`.
RPCs used: `get_or_create_referral_code`, `track_referral_event`, `activate_qualified_referral`,
`record_coin_transaction`, `submit_content_feedback`, `push/pull_sync_snapshot`,
`upsert_study_buddy_profile`, `link_study_buddy`, `send_buddy_nudge`.

## 6. Build, run, test

Prerequisites: JDK 17, Android SDK platform 37 + build-tools 37, `local.properties` with `sdk.dir`, and the
`shared/` submodule checked out (the lexicon is not in this repo).

```bat
:: 0. Clone with the data submodule (or initialize it later)
git clone --recurse-submodules https://github.com/shohrukh-akhmatov/tajikdictionaryandroid.git
git submodule update --init --recursive

:: 1. JVM unit tests (no device; includes real SQL over shared/dist/dictionary.sqlite)
.\gradlew.bat testDebugUnitTest

:: 2. Debug APK
.\gradlew.bat assembleDebug

:: 3. Release: minified + resource-shrunk, UNSIGNED (no signingConfig declared)
.\gradlew.bat assembleRelease

:: 4. Update the lexicon pointer after tajikdictionary-data changes
bash tools/bump_data.sh
:: or: git -C shared pull --ff-only && git add shared

:: 5. Play upload (needs google-api-python-client + google-auth, not declared in repo)
python tools\play_publish.py --key SA.json --listings --details --images
python tools\play_publish.py --key SA.json --aab app\build\outputs\bundle\release\app-release.aab --track internal

:: 6. Data rebuild (from the shared repo, not here)
python shared\tools\build_dictionary.py --self-test
python shared\tools\build_dictionary.py --check
python shared\tools\build_dictionary.py
```

`ADS_ENABLED` is false in all builds. There is no CI, no
signing config, and no release keystore in the repo.

## 7. Function dependency map — “which function depends where”

Every path is under `app/src/main/java/com/shohlabs/langlearn/`.

### 7.1 Launch and navigation

```
MainActivity.onCreate :30
├─ AppLanguage.primarySystemLanguage / defaultFromSystemLanguage  (data/settings/AppLanguage.kt)
├─ (application as TajikDictionaryApp).container                  (TajikDictionaryApp.kt:98 → AppContainer:24)
│   ├─ AppContainer.init :38
│   │   ├─ userData.attachSettings(settings)
│   │   ├─ settings.activeProfileId.collectLatest → userData.switchProfile + relinkIfNeeded
│   │   └─ combine(settings, flashcards, dailyStats, goal, placement) → settings.updateProfileStats
│   └─ lazy: DictionaryRepository, UserDataRepository, SettingsRepository, WordImageCatalog
├─ extractLaunchRequest(intent) :93   (PROCESS_TEXT/SEND, widget extra, zabonomuz://…)
└─ setContent → TajikDictionaryTheme → TajikDictionaryRoot(container, launchRequest) :129
    ├─ NavHost :329 (start = search)
    ├─ deep-link LaunchedEffect → entry/{id} | referral | game | search
    ├─ onboarding check → userData.history/favorites/flashcards
    ├─ ads start → AdsManager.start(activity) :130
    └─ tabs → SearchScreen / TodayScreen / LearnScreen / MyWordsScreen / YouScreen
```

| Class | Depends on | Why |
|---|---|---|
| `MainActivity` | `TajikDictionaryApp.container`, `AppLanguage`, `WordOfTheDayWidget` | intent → `LaunchRequest`, theme/lang |
| `AppContainer` | `DictionaryDatabase/Repository`, `UserDatabase/Repository`, `SettingsRepository`, `WordImageCatalog` | manual DI |
| `TajikDictionaryRoot` | all repositories, `AdsManager`, `AmbientLessonScheduler`, `SupabaseSyncClient` | shell, gating, navigation |
| `SearchViewModel` | `DictionaryRepository`, `UserDataRepository`, `SettingsRepository` | debounced search, history, mode |
| `EntryDetailViewModel` | `DictionaryRepository`, `UserDataRepository`, `SettingsRepository` | detail, favorite/card/known |
| `WordGameScreen` | `DictionaryRepository`, `UserDataRepository`, `SettingsRepository`, `WordGameEngine`, `FsrsScheduler`, `AdsManager`, `SupabaseSyncClient` | round lifecycle |
| `BillingManager` | `SettingsRepository`, `UserDataRepository`, `AmbientLessonScheduler` | entitlements, trial reminder |
| `AdsManager` | `BuildConfig`, UMP, Yandex, Google | consent + waterfall |
| `SupabaseSyncClient` | `HttpURLConnection`, `org.json` | all remote calls |

### 7.2 Search (query → SQL → UI)

```
SearchScreen :109
└─ SearchViewModel.outcome :68  (combine + debounce(150) + flatMapLatest)
   └─ DictionaryRepository.search :70
      ├─ TextNormalizer.searchKey / LanguageDetector.candidates
      ├─ searchIn :155
      │   ├─ prefixSearch :323  → prefixSearchSql :1255
      │   ├─ allTokensPhraseSearch :238 → allTokensPhraseSql :1199
      │   ├─ exactMatches :301 → exactMatchesSql :1159
      │   ├─ fuzzySearch :345 (Levenshtein, max 1 edit / 2 for 5+ chars)
      │   └─ wordByWordSearch :288 → wordByWord :1133
      ├─ TajikTransliterator.fromLatin → searchIn(…, TAJIK)
      ├─ UzbekTransliterator.toLatin → searchIn(…, UZBEK)
      └─ phrasesContaining :261 → phrasesContainingSql :1227
   → SearchOutcome(results, matchType, suggestedMode, phrases) → SearchScreen rows
```

### 7.3 Entry detail and saves

```
EntryDetailScreen :105
└─ EntryDetailViewModel :36 (Factory :149)
   ├─ dictionary.detail(id, mode) :447 → translations/examples/homographs/synonyms/related/phrases
   ├─ userData.recordView :152 → history (trim 200)
   ├─ toggleFavorite :84 → userData.setFavorite :130
   ├─ queueForPractice :98 → userData.queueWordForPractice :449
   ├─ markAsKnown :112 → userData.markEntryKnown :440
   └─ recordPronunciationPractice :126 → userData.recordAmbientReview :312
```

### 7.4 Trainer round (deck → FSRS → XP/coins)

```
LearnScreen :104 / TodayScreen :84
└─ navigate game?source=… → WordGameScreen :142
   ├─ LaunchedEffect :247
   │   ├─ dictionary.learningCandidates :804/:932 | examPackCandidates :980 | illustratedCandidates :652
   │   ├─ WordGameEngine.buildRoundQueue :284 | buildDueRoundQueue :422 | buildWeakRoundQueue :463
   │   └─ WordGameEngine.makeRoundItems :683 → MC / typing / cloze prompts
   ├─ submitText :579 → checkTypedAnswer :842
   ├─ completeImmediate :526 → recordGameReview :240
   │   └─ UserDataRepository.recordGameReview
   │       ├─ WordGameEngine.evaluateAnswer :945 (mastery/XP)
   │       ├─ FsrsScheduler.review :135 (FSRS v4.5)
   │       ├─ db.flashcards().upsert
   │       └─ recordDailyActivityLocked → daily_stats
   ├─ finishRoundIfQueueEmpty :411
   │   ├─ userData.recordRoundCompleted :476
   │   ├─ userData.grantLearningCoins :361
   │   ├─ settings.incrementReferralPromptCount → SupabaseSyncClient.activateQualifiedReferral :133
   │   └─ userData.syncPendingCoinTransactions :389 → Supabase record_coin_transaction
   └─ summary → ShareCardButton (ui/share/ShareCards.kt)
```

### 7.5 Picture Cards / Word of the Day

```
TodayScreen :84
└─ produceState :140 → dictionary.illustratedWordOfTheDay(catalog) :624
   ├─ WordImageCatalog.dailyPool (assets/word_images/word_images.json)
   └─ SQL lookup by headword → TodayWordOfTheDay(entry, preview, imageKey)
      └─ WordIllustration :56 → WordImageCache.load (assets/word_images/<key>.webp)

StudyScreen :109
└─ LaunchedEffect(selectedDeck) :136
   ├─ selectedDeck == StudyDeck.Illustrated :102/:158
   ├─ dictionary.illustratedCandidates(mode, catalog, limit=200) :652
   └─ map to StudyCard(imageKey) → WordIllustration in the card :475
```

### 7.6 Cloud, billing, ads, widgets

| Flow | Call chain |
|---|---|
| Sync backup | `YouScreen` Backup → `userData.exportAllProfiles` :642 → `SupabaseSyncClient.pushSyncSnapshot` :202 → `push_sync_snapshot` RPC |
| Sync restore | `YouScreen` Restore → `pullSyncSnapshot` :211 → `userData.importProfilesBackup` :665 (tombstones + per-profile merge) |
| Subscription purchase | `PlansButton` → `BillingManager.launchPurchase` → Play → `restorePurchases` → `settings.updatePurchases` |
| Coin sync | `grantLearningCoins` :361 → `coin_ledger` (`synced=0`) → `syncPendingCoinTransactions` :389 → `recordCoinTransactionDetailed` :151 → mark `synced` |
| Ads | `AdsManager.start` :130 → UMP consent → SDK init → `PinnedBanner` :60 → `reduceBannerWaterfall` :282 (Yandex first, Google fallback) |
| WOTD widget | `WordOfTheDayWidget.onUpdate` :21 → `dictionary.illustratedWordOfTheDay` → `RemoteViews` |
| Flash widget | `InteractiveFlashcardWidget.onReceive` :34 → `renderWidgets` :72 → `learningCandidates` → `recordAmbientReview` on “I Know” |
| Ambient | `AmbientLessonScheduler.schedule` :52 → `NotificationLessonReceiver` → `postLessonNotification` :88 |
| Quick lookup | `QuickLookupActivity.onCreate` :68 → `dictionary.search` + `detail` → Save & Learn |
| Profile switch | `SettingsRepository.switchProfile` :642 → `UserDataRepository.switchProfile` :102 → `MutableStateFlow<UserDatabase>`; `AppNavigation` re-keys screens by `activeProfile.id` |

## 8. Feature map — “where do I find X?”

| Feature / responsibility | Where | Notes |
|---|---|---|
| App entry, intents, deep links | `MainActivity.kt:30`, `extractLaunchRequest` `:93` | `zabonomuz://lookup?q=`, `//practice`, `//entry/<id>`, `//c/<code>` |
| DI container, profile session, stats | `TajikDictionaryApp.kt:24` / `:38` | attaches settings, switches DB, recomputes stats |
| Navigation, tabs, routes, ad gating | `ui/AppNavigation.kt:129` / `:329` / `:684` | 5 tabs; child = 3; `bannerPlacementForRoute` |
| First-launch onboarding (4 steps) | `ui/onboarding/OnboardingScreen.kt:73` | intro → mode/anchor → practice → start |
| Search screen, mode picker, letter bar, topics | `ui/search/SearchScreen.kt:109` | mode capsule, Tajik letters, recent, WOTD |
| Search debounce / state | `ui/search/SearchViewModel.kt:68` | 150 ms, `SearchOutcome` |
| Language detection | `core/text/LanguageDetector.kt:9` | Latin→en, Tajik letters→tg, `ц щ ы ь`→ru |
| Normalization contract | `core/text/TextNormalizer.kt:11` | must match `build_dictionary.py` + iOS |
| Stem hints / edit distance | `core/text/WordStemmer.kt:10` | affix + present→infinitive tables |
| Tajik Latin fallback / readings | `core/text/TajikTransliterator.kt:7` | `looksLatin` |
| Uzbek Cyrillic fallback | `core/text/UzbekTransliterator.kt:7` | `китоб → kitob` |
| Search SQL (prefix/exact/fuzzy/preview) | `data/dictionary/DictionaryRepository.kt:70`,`:301`,`:323`,`:345`,`:1492` | `previewColumn` is the single preview source |
| Phrase search / word-by-word | `DictionaryRepository.kt:238`,`:288` | `phrase_tokens`, query word order |
| Entry detail screen + VM | `ui/detail/EntryDetailScreen.kt:105`, `EntryDetailViewModel.kt:36` | translations, examples, homographs, AI |
| TTS / pronunciation check | `ui/components/Components.kt:448` (`TtsSpeaker`) | `tg` only if a voice exists |
| Tajik letter bar widget | `ui/components/Components.kt:275` | search + game |
| Keyboard dismiss | `ui/components/KeyboardDismiss.kt:61` | letter bar/fields exempt |
| Topics / topic screen | `DictionaryRepository.kt:398`, `ui/search/TopicEntriesScreen.kt:43` | by frequency |
| Word of the Day (text) | `DictionaryRepository.kt:605` | `floorMod(epochDay, count)`, freq ≥ 50 |
| Illustrated WOTD / Picture Cards | `DictionaryRepository.kt:624`,`:652`, `data/dictionary/WordImageCatalog.kt`, `ui/components/WordIllustration.kt:56` | 376 WebP, 4-language manifest |
| Today dashboard | `ui/today/TodayScreen.kt:84` | goal, streak, comeback, milestones, WOTD |
| Learn tab + language switch | `ui/study/LearnScreen.kt:104`, `StudyLanguagePicker.kt:68` | modes, exam packs, sprinter |
| Word game / round wiring | `ui/study/WordGameScreen.kt:142` | deck load :250, finish :411, submit :579 |
| Trainer order / FSRS | `domain/model/WordGameEngine.kt:245`,`:284`,`:945`; `FsrsScheduler.kt:59`,`:135` | rank → frequency → id; v4.5 |
| Classic flashcards | `ui/study/StudyScreen.kt:109` | Saved/Topic/Most common/Picture Cards |
| Placement test (12 q) | `ui/study/PlacementTestScreen.kt:102`, `WordGameEngine.kt:1067` | CEFR + baseline |
| Progress (CEFR, tiers, badges) | `ui/study/LearnProgressScreen.kt:98` | share buttons |
| Vocabulary / weak words | `ui/study/VocabularyListScreen.kt:80` | drill weak → `game?source=weak` |
| My Words + CSV export | `ui/mywords/MyWordsScreen.kt:73` | Saved/Learning/Known/Looked up |
| Reader | `ui/reader/ReaderScreen.kt:72` | sample/pasted text, known %, tap-to-save |
| Listening / lock screen | `ui/study/ListeningSessionScreen.kt:70` | MediaSession, slow mode |
| Ambient micro-lessons | `ambient/AmbientLessonScheduler.kt:52`, `NotificationLessonReceiver.kt:20` | quiet hours, privacy |
| Grammar guide | `ui/settings/GrammarGuideScreen.kt:35` | static reference |
| Profile switcher / family board / editor | `ui/study/ProfileSwitcherUi.kt:116`,`:184`,`:449`,`:634` | 3-profile limit in `Models.kt:106` |
| Profile CRUD / registry | `data/settings/SettingsRepository.kt:578`,`:642`,`:656` | per-profile DB switch |
| Post-update re-link | `data/user/UserDataRepository.kt:801`, `PreviewMatcher.kt` | transactional, homograph-safe |
| Backup export/import | `UserDataRepository.kt:642`,`:665`, `FavoritesBackup.kt:12` | `ProfileBackup v1` |
| Settings (theme/lang/font/TTS/backup/privacy) | `ui/settings/SettingsScreen.kt:103` | 4 languages, UMP privacy row |
| Plans | `ui/components/JahonPlans.kt` | Localized Google Play offers |
| You tab (sync/buddy/If-Then) | `ui/you/YouScreen.kt:89` | sync code, buddy, analytics opt-in |
| Offline study help | `ui/ai/AiExplainSheet.kt:54`, `ui/detail/EntryDetailScreen.kt`, `WordGameScreen.kt:1347` | grounded prompt + offline fallback |
| Billing / entitlements | `billing/BillingManager.kt:46`,`:121`,`:177` | Remove Ads, Plus and Pro |
| Ads consent/waterfall/pacing | `ads/AdsManager.kt:130`, `WaterfallBanner.kt:60`,`:282`, `AdConfig.kt` | child/Plus suppression |
| Share cards (PNG + QR + challenge) | `ui/share/ShareCards.kt:126`, `ShareCardUi.kt:391` | 1080×1350, challenge code |
| WOTD widget | `widget/WordOfTheDayWidget.kt:21` | illustrated on tap |
| Interactive flashcard widget | `widget/InteractiveFlashcardWidget.kt:21` | Reveal/Know/Next |
| Support diagnostics / feedback | `core/SupportDiagnostics.kt:34` | email + content feedback |
| Theme / brand tokens | `ui/theme/Theme.kt:259`, `core/BrandConfig.kt:7` | `Zabonomuz`, `zabonomuz://` |

### Common tasks

- **Add a UI string** → `res/values{,-ru,-tg,-uz}/strings.xml` (515 each); a missing translation falls back to English.
- **Add a screen** → new file under `ui/<area>/`, a `composable("route")` in `AppNavigation.kt`, repositories from
  `AppContainer`, a `ViewModel.Factory` if it holds state.
- **Change search ranking** → `previewColumn` and the SQL builders in `DictionaryRepository.kt:1159+`, then mirror iOS
  and update `shared/spec/search_golden.json`.
- **Change training order** → `WordGameEngine.trainerOrder` + `buildRoundQueue`, the SQL `ORDER BY` in
  `DictionaryRepository.learningCandidates`, and the shared `learn_order_*.txt`; keep `TrainerOrderTest` green.
- **Add a dictionary field** → CSV + `SCHEMA` in `shared/tools/build_dictionary.py`, bump schema, rebuild, then update
  `Entry`, SQL and the iOS twin.
- **Add an exam pack** → `ipa_and_exams.csv` tags + `examPackCandidates` + `GameDeckSource.ExamPack` labels.
- **Add an ad slot** → `AdPlacement` (`ads/AdConfig.kt:25`), key in `Config/AdUnits.properties`, `adUnitKinds` loop in
  `app/build.gradle.kts:37-80`.
- **Add a deep link** → `AndroidManifest.xml` VIEW filter + `MainActivity.extractLaunchRequest`.
- **Add a word illustration** → add WebP under `assets/word_images/` and an entry in `word_images.json`; no code change.

## 9. Conventions and gotchas

- **The lexicon is a submodule, not source.** `shared/` points at `tajikdictionary-data`; the DB is copied at runtime.
  A stale/absent submodule breaks tests and ships a missing dictionary.
- **Entry IDs are positional.** User rows store `(lang, headword, preview)` and are re-linked when `data_version`
  changes; never reorder or delete CSV rows. The re-link is transactional and homograph-aware.
- **`data_version` hashes entries only.** Translation/example-only edits keep the version, so the client re-link does
  not run — safe, because IDs are unchanged.
- **Normalization is a three-platform contract.** Kotlin, Swift and Python must agree on folding, apostrophes and the
  English `to ` prefix; 18 vectors are asserted in `shared/spec/normalization_vectors.json`.
- **Two DBs are deliberate.** Never put user rows in the bundled DB; the app replaces it wholesale on update.
- **Version mismatch (current).** Gradle says `0.1.0`/`1`, while `settings_app_subtitle` says `v0.3.0`; the Play listing
  still describes two modes and SM-2. Treat the code as source of truth.
- **Weekly Challenges are only half-surfaced.** The engine, Room table, backup round-trip and tests exist, and share
  cards encode/decode challenge codes, but there is no dedicated weekly-challenge route/screen in `AppNavigation`.
- **Ads are off by default in release.** All seven `Config/AdUnits.properties` values are empty → `ADS_ENABLED=false`.
  Fill them (or `local.properties`) before shipping; debug uses test units.
- **Release is unsigned.** No `signingConfig`; `assembleRelease` produces an unsigned AAB. The checked-in
  `app/release/app-release.aab` is stale and should not be uploaded.
- **No CI.** `.github/` does not exist; tests are run manually. `tools/play_publish.py` expects `play/graphics/<lang>/`
  which is absent.
- **Room schemas are gitignored.** `app/schemas/` exists locally for migration verification, but a fresh clone has no
  exported schema until a build runs.
- **Sync code is a bearer secret.** Anyone with the 12-character code can pull that profile backup; there is no auth.
  The Supabase anon key is public by design; never add a service-role key to the app.
- **Child profiles:** 3 tabs only, 6-card rounds, multiple-choice only, goal 5, no “skip as known”, ads off.
- **TTS:** Russian/English are reliable; Tajik only speaks if a `tg` voice is installed.
- **Word images:** 376 curated WebP files + a JSON manifest; `WordImageCatalog.fromJson` is a tiny hand-written JSON
  parser so JVM tests do not need Android stubs. Missing keys degrade to no image.
- **Localization:** four locales (en/ru/tg/uz), 515 strings each, synced by hand; `locales_config.xml` lists them.
- **Docs are behind the code:** `README.md`, `docs/ROADMAP.md`, `docs/DATA_AND_SEARCH.md`,
  `docs/PLAY_CONSOLE.md` and the Play listings describe the pre-ZABONOMUZ 2-mode/SM-2 app. Trust this doc + code.

## 10. Known issues / TODO / roadmap

**Current working-tree/next-release items**
- The data pointer is now `8885e41` (Uzbek/examples/cloze expansion). Keep app parity tests green when the next data
  bump lands; the lexicon is replaced wholesale at build time.
- Version/name/branding cleanup: `versionName 0.1.0`, `settings_app_subtitle v0.3.0`, README, Play listing, screenshots
  and feature graphic still use “Tajik Dictionary”, two modes and SM-2.
- No release signing, no CI, no Play graphics; `play_publish.py --images` cannot work yet.
- Real Yandex/AdMob IDs are empty; Play Billing products must exist in the console before purchases work.
- Supabase migration `20261211150000_harden_rls_and_coin_rules.sql` must be applied to the live project for
  server-authoritative coin caps (the client still has local fallbacks).

**Product gaps**
- Weekly Challenges has no standalone UI (engine/table/share-code only).
- Parent PIN / parent overview / child time limits are not implemented (`EncryptedSharedPreferences` is not a dependency).
- Only 376 illustrated words; Picture Cards is a small curated deck.
- 2,322 examples for 18,649 Tajik entries at the pinned commit; cloze content is 445 cards.
- Tajik TTS depends on an installed voice; no bundled audio pack.
- No server receipt validation for billing; entitlements are reconciled on the device with Google Play.

## 11. Related projects

| Project | Where | Why it matters |
|---|---|---|
| Shared data/backend `tajikdictionary-data` | `D:\My Projects\tajikdictionary-data` | `shared/` submodule: CSV source, deterministic schema-v4 SQLite, specs/vectors, Supabase migrations + `ai-assistant` |
| iOS twin `tajikdictionaryios` | `D:\My Projects\dictionaryios` | SwiftUI/SwiftData/FSRS counterpart; same lexicon bytes, same Supabase contract, parity tests against `shared/spec` |
| Book corpus / extractors | `D:\My Projects\tajik-dictionary-books` | Farhangi 2006 / Muller 2007 sources, frequency lists, `build_partner_ranks.py`, audit scripts |
| Source PDFs | `D:\My Projects\books` | raw dictionaries behind the CSV |
| Landing/legal | `D:\My Projects\shohrukh-akhmatov.github.io` | `tajikdictionary/` page, privacy policy, `app-ads.txt` used by share cards and the Play listing |
