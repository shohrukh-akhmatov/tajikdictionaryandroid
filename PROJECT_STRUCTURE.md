# Tajik Dictionary — Android (TJK ⇄ RUS / TJK ⇄ ENG)

**Repo:** `shohrukh-akhmatov/tajikdictionaryandroid` · **Local folder:** `dictionaryandroid` · **Primary language:** Kotlin · **Status:** active

> A fully offline Tajik⇄Russian and Tajik⇄English dictionary plus a small learning game, built with Kotlin,
> Jetpack Compose and Material 3. It ships a read-only, prebuilt `dictionary.sqlite` (18,447 Tajik entries) in
> assets and keeps all user state in a separate Room DB / DataStore. Only two commits of history exist; the app is
> feature-complete for the Play release checklist except ad IDs, CI and store assets.

## At a glance

| | |
|---|---|
| Type | Android app (offline dictionary + learning game) |
| Stack | Kotlin 2.3.0, Jetpack Compose (BOM 2025.10.01), Material 3, Room 2.8.3 (KSP), DataStore Preferences 1.1.7, Navigation Compose 2.9.5, ZXing core 3.5.4, Yandex Mobile Ads 8.7.0 + Google Mobile Ads 1.3.1 + UMP 4.0.0 |
| Min platform | Android 8.0 (API 26); `compileSdk`/`targetSdk` 37 |
| Package / bundle id | `tj.tajikdictionary` |
| Build system | Gradle 9.0.0 (Kotlin DSL) + version catalog `gradle/libs.versions.toml` + KSP for Room |
| Entry point | `app/src/main/java/tj/tajikdictionary/MainActivity.kt:17` → `TajikDictionaryRoot` (`app/src/main/java/tj/tajikdictionary/ui/AppNavigation.kt:106`) |
| Tests | `app/src/test/java/tj/tajikdictionary` — 16 Kotlin files (15 JUnit 4 test classes + an in-memory prefs helper), incl. `BundledDictionarySearchTest`, which runs the real SQL against the bundled asset over JDBC |
| CI | none — no `.github/` directory in the repo |
| Docs here | `README.md`, `docs/DATA_AND_SEARCH.md`, `docs/FEATURES_AND_UI.md`, `docs/ROADMAP.md`, `docs/FAMILY_PROFILES_ROADMAP.md`, `docs/PLAY_CONSOLE.md`, `docs/privacy-policy.html` |
| Size | 109 tracked files, ~16.2k Kotlin LOC (49 main / 16 test files), 11.4 MB tracked `dictionary.sqlite`; last commit `2026-11-23` |

## 1. What it does

**Search & dictionary**
- Two bidirectional modes, `TJK ⇄ RUS` (default) and `TJK ⇄ ENG`. No direction toggle: one field, every row
  tagged `TJ`/`RU`/`EN`, so `дар` returns the Tajik preposition, the Tajik noun and the Russian noun at once.
- Offline prefix/exact search with deterministic ranking (exact first, then `frequency`, then shorter word);
  debounce 150 ms. Tajik keyboard folding, so typing `хурдан` on a Russian keyboard finds `хӯрдан`
  (`ғ→г, қ→к, ҳ→х, ҷ→ч, ӣ→и, ӯ→у`), plus an on-screen `ғ ӣ қ ӯ ҳ ҷ` letter bar under the field.
- Fallback chain: stem hints (`ме-`, `на-`, `би-`, `-ҳо`, `-он`, `-ам/-ат/-аш`) → edit-distance typos (1 edit,
  2 for 5+ letters) → Latin→Cyrillic transliteration (`salom` → `салом`) → word-by-word phrase lookup.
- Cross-mode hint (Latin input in `TJK ⇄ RUS` offers a one-tap switch), topic browser (`greetings`, `food`,
  `family`, `travel`, …) and deterministic offline Word of the Day.

**Entry detail**
- Translations grouped by language with usage notes, trilingual examples, homographs, synonyms, related words;
  copy, share, favorite toggle, "queue for practice", "mark as known", Russian/English TTS (Tajik only if the
  device has a `tg` voice), adjustable word font size.

**Learning**
- Learn tab: daily goal, trainer decks (Smart Mix / due reviews / weak words / Saved / any topic), streak, XP.
- SM-2 flashcards (`Again`/`Good`/`Easy`) over Saved words or a topic; progress screen with CEFR level,
  recognition %, frequency-tier mastery, 7-day chart, badges; 12-question placement test; share cards
  (1080×1350 PNG with stats + QR code to the placeholder landing page).

**Family / multi-learner (shipped in `0fff3f4`)**
- Up to 3 local profiles per phone, each with its own Room DB, daily goal, study language, placement level,
  streak and XP; "Who's learning?" picker on Learn; Family & Learners board; profile switcher sheet;
  rename/avatar/color/delete.
- Kid mode (`kind = child`): 6-word rounds, multiple choice + letter tiles only (typing is rewritten to
  `WORD_BUILDER`), lower default goal (5), no "skip as known", **ads off** while a child profile is active.
- Backup: Android Auto Backup rules include all `*.db` + DataStore but exclude the dictionary copy; plus
  explicit `ProfileBackup v1` JSON export/import (share sheet → Google Drive/iCloud/Files). There is **no**
  Google Sign-In and no Drive API — "Google account backup" means OS Auto Backup.

**OS integration & monetization**
- `ACTION_PROCESS_TEXT` ("Translate with Tajik Dictionary") and `ACTION_SEND` text lookup; home-screen
  Word-of-the-Day widget (refresh every 6 h) that opens the entry on tap.
- Ads: Google UMP consent first, then a Yandex→Google waterfall for banner / entry banner / interstitial.
  Debug builds use test units; a release build with any missing ID ships with ads disabled.

## 2. Repository layout

```
.
├── app/                                  single Android module
│   ├── src/main/java/tj/tajikdictionary/
│   │   ├── MainActivity.kt               single activity; intent → LaunchRequest
│   │   ├── TajikDictionaryApp.kt         Application + manual AppContainer (DI)
│   │   ├── ads/                          UMP consent, Yandex→Google waterfall, pacing
│   │   ├── core/                         AppLinks, text/ normalization+stemming+translit
│   │   ├── data/dictionary/              read-only SQLite access (raw SQL)
│   │   ├── data/settings/                DataStore: theme, mode, profiles, placement
│   │   ├── data/user/                    Room user.db, per-profile switching, backups
│   │   ├── domain/model/                 models, SM-2 scheduler, word-game engine
│   │   ├── ui/                           AppNavigation + search/detail/favorites/history/
│   │   │                                 settings/study/share/onboarding/theme/components
│   │   └── widget/                       WordOfTheDayWidget (AppWidgetProvider)
│   ├── src/main/assets/dictionary.sqlite read-only DB, 11.4 MB, tracked in git
│   ├── src/main/res/                     strings (en/ru/tg), widget layout, xml backup rules
│   ├── src/test/java/…                   JUnit tests, incl. real-SQL test over the asset
│   ├── schemas/                          Room schema export — GENERATED, gitignored
│   └── build/                            GENERATED, ignore (200 MB on this machine)
├── Config/AdUnits.properties             committed ad-unit placeholders (all empty)
├── data/source/dictionary.csv            source of truth, 18,447 rows (tracked)
├── data/source/dictionary_supplement.csv append-only merge file — header only today
├── docs/                                 5 design docs + privacy-policy.html
├── gradle/{libs.versions.toml,wrapper/}   version catalog; Gradle 9.0.0 wrapper jar
├── play/details.json, play/listings/     Play default language/contact; en-US + ru-RU listings
├── tools/build_dictionary.py             CSV → dictionary.sqlite builder + linter (450 lines)
├── tools/play_publish.py                 Play Developer API uploader (listings, AAB)
├── build.gradle.kts, settings.gradle.kts, gradle.properties, gradlew(.bat)
└── .gradle/, .kotlin/, .idea/            GENERATED caches / IDE files, ignore (.idea absent here)
```

**What lives where:** `data/dictionary` owns all SQL against the bundled DB; `data/user` owns everything the
user creates and hides the per-profile switch inside `UserDataRepository`; `data/settings` is the only writer of
DataStore; `domain/model` is Android-free logic (game engine, SM-2, models) and the easiest layer to unit test;
`ui/**` is Compose-only and gets repositories through constructor-injected ViewModels.

## 3. Architecture

**Layers.** Single module, no Hilt/Koin: `TajikDictionaryApp` builds one `AppContainer`
(`app/src/main/java/tj/tajikdictionary/TajikDictionaryApp.kt:23`) holding `DictionaryRepository`,
`UserDataRepository`, `SettingsRepository` and an `appScope`; screens build ViewModels through nested `Factory` classes (e.g. `app/src/main/java/tj/tajikdictionary/ui/search/SearchViewModel.kt:91`).

**Two databases, on purpose.** `app/src/main/assets/dictionary.sqlite` is read-only and replaced wholesale — `DictionaryDatabase`
copies it to `databases/dictionary.sqlite` on first launch and after every app update, keyed by
`PackageInfo.lastUpdateTime` (`app/src/main/java/tj/tajikdictionary/data/dictionary/DictionaryDatabase.kt:25-38`).
Room (`user.db` for the default profile, `learning_<profileId>.db` for the others, v4) holds
favorites/history/flashcards/daily stats (`app/src/main/java/tj/tajikdictionary/data/user/UserDatabase.kt:225-240`).
DataStore holds theme, font scale, speech rate, dictionary mode, the profile registry JSON and per-profile
goal/study-mode/placement keys.

**Threading.** Repository methods are `suspend`/`Flow` on an injected dispatcher; `UserDataRepository` serializes writes with a `Mutex` and swaps the active DB via `MutableStateFlow<UserDatabase>` + `flatMapLatest` (`:43-49`).

**Navigation.** One `NavHost` (`app/src/main/java/tj/tajikdictionary/ui/AppNavigation.kt:233`) with 5 bottom tabs
(`search`, `learn`, `favorites`, `history`, `settings`) plus `topic/{topic}`, `entry/{entryId}`,
`game?source=…&topic=…`, `study?topic=…`, `grammar`, `placement`, `progress`, `vocabulary`. `MainActivity` turns
widget extras / `PROCESS_TEXT` / `SEND` into a `LaunchRequest(query, entryId, seq)`; the root navigates on `seq`.

**Data flow.**

```mermaid
flowchart LR
    CSV["data/source/dictionary.csv<br/>18,447 rows"] --> PY["tools/build_dictionary.py"]
    PY --> ASSET["assets/dictionary.sqlite<br/>read-only, 11.4 MB"]
    ASSET --> COPY["DictionaryDatabase<br/>copy on first launch / update"]
    COPY --> DREPO["DictionaryRepository<br/>raw SQL"]
    ROOM["Room user.db / learning_id.db"] --> UREPO["UserDataRepository"]
    DS["DataStore settings<br/>profiles, theme, goal"] --> SET["SettingsRepository"]
    DREPO --> VM["SearchViewModel / EntryDetailViewModel"]
    UREPO --> VM
    SET --> VM
    VM --> UI["Compose screens"]
```

**Search pipeline** (`app/src/main/java/tj/tajikdictionary/data/dictionary/DictionaryRepository.kt:33` → `:88`):
`LanguageDetector` picks candidate languages, `TextNormalizer.searchKey` normalizes the query, then each fallback
stage returns a `SearchMatchType` that the UI turns into a hint chip. Latin-script queries also run
`TajikTransliterator.fromLatin` and merge the Tajik hits as `TRANSLIT`.

```mermaid
flowchart TD
    Q["raw query"] --> N["normalize + detect language"]
    N --> P["prefixSearch"]
    P -->|exact headword| D["DIRECT"]
    P -->|none or weak| S["WordStemmer stems"]
    S -->|hit| ST["STEM"]
    S -->|miss| F["fuzzy, 1-2 edits"]
    F -->|hit| FY["FUZZY"]
    F -->|miss| W["word by word"]
    W --> WD["WORDS"]
```

**External services.** Only the ad SDKs use the network (Google UMP, Yandex Mobile Ads, Google Mobile Ads,
`app/src/main/java/tj/tajikdictionary/ads/AdsManager.kt:58`). Ads start after onboarding (and the placement test,
if chosen) and never show for child profiles (`app/src/main/java/tj/tajikdictionary/ui/AppNavigation.kt:156-173`).
No analytics, crash reporting, backend or accounts.

## 4. Dependencies

Direct dependencies; every version comes from `gradle/libs.versions.toml`.

| Name | Version | Purpose | Notes |
|---|---|---|---|
| Kotlin (`kotlin-android`, `kotlin-compose`) | 2.3.0 | language + Compose compiler | same version used for KSP |
| AGP (`android-application`) | 8.13.2 | build | `android.suppressUnsupportedCompileSdk=37.0` |
| Compose BOM | 2025.10.01 | pins `ui`, `material3`, tooling | `material-icons-extended` pinned at 1.7.0 |
| `androidx.activity:activity-compose` | 1.11.0 | `setContent`, `LocalActivity` | |
| `androidx.navigation:navigation-compose` | 2.9.5 | navigation | string routes, not type-safe |
| `androidx.lifecycle:lifecycle-{runtime,viewmodel}-compose` | 2.9.4 | state collection, ViewModels | |
| `androidx.room:room-{runtime,ktx,compiler}` | 2.8.3 | `user.db` | KSP `room.schemaLocation = app/schemas` |
| `androidx.datastore:datastore-preferences` | 1.1.7 | settings + profile registry | |
| `com.google.zxing:core` | 3.5.4 | QR code on share cards | pure Java, offline |
| `com.yandex.android:mobileads` | 8.7.0 | ad waterfall leg 1 | **only on `https://ads.maven.yandex.net/`** |
| `com.google.android.libraries.ads.mobile.sdk:ads-mobile-sdk` | 1.3.1 | ad waterfall leg 2 | next-gen SDK |
| `com.google.android.ump:user-messaging-platform` | 4.0.0 | GDPR/TCF consent | |
| `junit:junit` + `org.xerial:sqlite-jdbc` (test) | 4.13.2 / 3.53.4.0 | unit tests; real SQL against the asset | no `androidTest` sources yet |

Infrastructure: Gradle 9.0.0 wrapper, Google Maven + Maven Central + the Yandex ads repo (scoped to
`com.yandex.android`), KSP, Python 3.9+ for the data pipeline (no third-party Python deps). Store uploads need
`google-api-python-client` + `google-auth`, installed ad hoc and not declared in the repo.

## 5. Data model & storage

### 5.1 Bundled dictionary — `dictionary.sqlite` (`PRAGMA user_version = 1`)

Built by `tools/build_dictionary.py:150` (`SCHEMA`); never hand-edit, always rebuild from CSV.

| Table | Key columns | Notes |
|---|---|---|
| `metadata` | `key`, `value` | `schema_version`, `data_version`, `built_at`, `source`, `stats` (JSON) |
| `entries` | `id`, `lang` (`tg`/`ru`/`en`), `headword`, `search_key`, `pos`, `frequency` 0–100, `topic` | `idx_entries_lang_key(lang, search_key)` drives prefix search |
| `translations` | `id`, `from_id`, `to_id`, `position`, `note` | **both directions written**; `note` e.g. "singular" |
| `examples` | `id`, `entry_id`, `tg`, `ru`, `en` | Tajik entries only; 120 rows today |

Current build (read from the asset's `metadata.stats`): **18,447 `tg` / 24,113 `ru` / 21,090 `en` entries,
207,970 translation links, 120 examples; `data_version = 2026.11.22.1638`, `built_at = 2026-11-22T16:38:09+00:00`**.

### 5.2 User data — Room v4, one DB per profile

Entities in `app/src/main/java/tj/tajikdictionary/data/user/UserDatabase.kt`:

| Table | Primary key | Columns | Notes |
|---|---|---|---|
| `favorites` | `entryId` | `lang`, `headword`, `preview`, `addedAt` | index on `(lang, headword)` |
| `history` | `entryId` | `lang`, `headword`, `preview`, `viewedAt` | trimmed to `MAX_HISTORY = 200` |
| `flashcards` | `entryId` | SM-2 fields (`repetitions`, `intervalDays`, `easeFactor`, `nextReviewAt`) + `masteryStage`, `stabilityDays`, `lapses`, `lastReviewedAt`, `isKnownSkipped` | index on `nextReviewAt` |
| `daily_stats` | `dateKey` (`YYYY-MM-DD`) | `wordsReviewed`, `wordsLearned`, `xpEarned`, `roundsCompleted`, `studySeconds`, `correctReviews` | feeds streak/XP/CEFR |

Rows store `(lang, headword)` next to `entryId`, so `relinkIfNeeded`
(`app/src/main/java/tj/tajikdictionary/data/user/UserDataRepository.kt:429`) can re-point favorites, history and
flashcards by `(lang, headword)` whenever `metadata.data_version` changes (pref `relinked_data_version`, per profile). Migrations: `MIGRATION_1_2` (`:175`), `2_3` (`:196`), `3_4` (`:218`). Exported schemas go to
`app/schemas/`, which is **gitignored** — changing an entity without a matching `Migration` breaks at runtime.

### 5.3 DataStore (`settings` preferences file)

Device-wide: `dictionary_mode`, `theme`, `speech_rate`, `font_scale`, `has_completed_onboarding`. Profile
registry: `profiles_json`, `active_profile_id`, `profile_stats_json`, `ask_who_is_learning`,
`last_profile_switch_ms`. Per profile (suffix `_<profileId>`): `study_mode`, `daily_goal`, `placement_level`,
`placement_ceiling_freq`, `placement_baseline_words`, `has_completed_placement`. The `default` profile also
mirrors the legacy un-suffixed keys so upgrades keep old progress (`app/src/main/java/tj/tajikdictionary/data/settings/SettingsRepository.kt:108-183`).

### 5.4 Seed data / backups

`data/source/dictionary.csv` (one row per Tajik entry) plus the optional merge file
`data/source/dictionary_supplement.csv` (header only today). `ProfileBackup v1`
(`format: tajikdictionary.profile-backup`, `version: 1`) is written and parsed by
`app/src/main/java/tj/tajikdictionary/data/user/FavoritesBackup.kt` (`:142` encode, `:239` decode; the legacy
favorites-only format still imports via `:393`); entries match by `(lang, headword)` first and `entryId` second.
Auto Backup: `app/src/main/res/xml/backup_rules.xml` and `app/src/main/res/xml/data_extraction_rules.xml` include all databases/DataStore/shared prefs and exclude `dictionary.sqlite`.

## 6. Build, run, test

Prerequisites: JDK 17 (source/target 17), Android SDK platform 37 + build-tools, Python 3.9+ for data rebuilds.
`local.properties` is **not** in the checkout (gitignored), and no `java`/`python` was on `PATH` in the read-only shell used to write this document, so none of the commands below were executed here.

```bat
:: 0. Point Gradle at the SDK: local.properties (gitignored) or ANDROID_HOME
::    sdk.dir=C\:\\Users\\<you>\\AppData\\Local\\Android\\Sdk

:: 1. Unit tests (JVM only, no device)
.\gradlew.bat testDebugUnitTest

:: 2. Debug APK
.\gradlew.bat assembleDebug

:: 3. Release: minified, resource-shrunk, unsigned (no signingConfig is declared)
.\gradlew.bat assembleRelease

:: 4. Data pipeline, from the repo root: self-test, lint (writes nothing), build, custom output
python3 tools\build_dictionary.py --self-test
python3 tools\build_dictionary.py --check
python3 tools\build_dictionary.py
python3 tools\build_dictionary.py --out C:\temp\dictionary.sqlite
```

On Windows use `python` if `python3` is not on `PATH` (the README uses `python3`). There is no lint task beyond
AGP defaults and no instrumentation sources.

`tools/build_dictionary.py` without `--out` writes **one** SQLite file and copies it byte-for-byte into every app
checkout it finds (this repo's `app/src/main/assets/`, plus sibling `dictionaryios/TajikDictionary/Resources/`,
`tajikdictionaryandroid`, `tajikdictionaryios`, … — see `DEFAULT_OUTPUTS`, `:64-75`). That is why both platforms
ship identical bytes (verified: same SHA-256 for the Android and iOS asset).

Publishing: fill `Config/AdUnits.properties` (7 IDs) or ads stay off; then
`python tools/play_publish.py --key SA.json --listings --details --images` and
`python tools/play_publish.py --key SA.json --aab app/build/outputs/bundle/release/app-release.aab --track internal`.
One branch (`main`), two commits, no tags, no CI.

## 7. Feature map — "where do I find X?"

Every `Where` path below is relative to the project root; `:123` suffixes are line numbers in that file.

| Feature / responsibility | Where | Notes |
|---|---|---|
| App entry / intent → screen | `app/src/main/java/tj/tajikdictionary/MainActivity.kt:42` | widget extra, `PROCESS_TEXT`, `SEND` |
| Text-selection / share lookup intents | `app/src/main/AndroidManifest.xml:35` / `:41` | `ACTION_PROCESS_TEXT` label, `ACTION_SEND` text/plain |
| DI container, profile session wiring | `app/src/main/java/tj/tajikdictionary/TajikDictionaryApp.kt:23` | also recomputes profile stats |
| Navigation, tabs, routes, ad gating | `app/src/main/java/tj/tajikdictionary/ui/AppNavigation.kt:86` / `:233` | bottom bar only on the 5 tab routes |
| First-launch onboarding (4 steps) | `app/src/main/java/tj/tajikdictionary/ui/onboarding/OnboardingScreen.kt:79` | welcome → mode → goal → placement/beginner |
| Search screen: modes, letter bar, topics, home | `app/src/main/java/tj/tajikdictionary/ui/search/SearchScreen.kt:90` | `ModeSwitcher` `:128`, letter bar `:144`, topics `:197`, recents `:222` |
| Search state / debounce | `app/src/main/java/tj/tajikdictionary/ui/search/SearchViewModel.kt:63` | 150 ms debounce, `SearchOutcome` |
| Query language detection | `app/src/main/java/tj/tajikdictionary/core/text/LanguageDetector.kt:13` | Latin→en, `ғ ӣ қ ӯ ҳ ҷ`→tg, `ц щ ы ь`→ru, else tg+ru |
| Keyboard folding / normalization | `app/src/main/java/tj/tajikdictionary/core/text/TextNormalizer.kt:19`,`:38` | must match `tools/build_dictionary.py::normalize` |
| Stem hints (Tajik/Russian/English) | `app/src/main/java/tj/tajikdictionary/core/text/WordStemmer.kt:40` | affix tables + present→infinitive map |
| Typo distance | `app/src/main/java/tj/tajikdictionary/core/text/WordStemmer.kt:97` | Levenshtein with early exit |
| Latin→Cyrillic fallback / readings | `app/src/main/java/tj/tajikdictionary/core/text/TajikTransliterator.kt:85` / `:12` | `looksLatin` `:105` |
| Search SQL (prefix/exact/fuzzy/preview) | `app/src/main/java/tj/tajikdictionary/data/dictionary/DictionaryRepository.kt:188`,`:166`,`:210`,`:840` | `previewColumn` is the single source of every translation preview |
| Phrase word-by-word fallback | `app/src/main/java/tj/tajikdictionary/data/dictionary/DictionaryRepository.kt:153` / `:747` | keeps query word order |
| Entry detail screen | `app/src/main/java/tj/tajikdictionary/ui/detail/EntryDetailScreen.kt:86` | favorite `:120`, copy `:155`, share `:156`, examples `:391` |
| Entry detail state | `app/src/main/java/tj/tajikdictionary/ui/detail/EntryDetailViewModel.kt:31` | detail + favorite + card progress + font scale |
| TTS (voice check, rate, locale) | `app/src/main/java/tj/tajikdictionary/ui/components/Components.kt:291` (`speak` `:317`) | Tajik only if a `tg` voice exists |
| Tajik letter bar widget | `app/src/main/java/tj/tajikdictionary/ui/components/Components.kt:207` / `:238` | same row reused in the word game |
| Language pill, POS badge, cards | `app/src/main/java/tj/tajikdictionary/ui/components/Components.kt:121`,`:140`,`:56` | |
| Keyboard dismiss on tap/scroll | `app/src/main/java/tj/tajikdictionary/ui/components/KeyboardDismiss.kt:58` | letter bar and fields are exempt |
| Topics list + topic screen | `app/src/main/java/tj/tajikdictionary/data/dictionary/DictionaryRepository.kt:263` / `:274` | rows sorted by frequency; screen `app/src/main/java/tj/tajikdictionary/ui/search/TopicEntriesScreen.kt:42` |
| Favorites screen (+ Study button) | `app/src/main/java/tj/tajikdictionary/ui/favorites/FavoritesScreen.kt:44` | `:76` starts a Saved deck |
| History screen (max 200) | `app/src/main/java/tj/tajikdictionary/ui/history/HistoryScreen.kt:44` | trim in `app/src/main/java/tj/tajikdictionary/data/user/UserDatabase.kt:112-118` |
| Word of the Day (algorithm) | `app/src/main/java/tj/tajikdictionary/data/dictionary/DictionaryRepository.kt:438` | `floorMod(epochDay, count)` over `frequency >= 50` |
| Learn tab (goal, decks, family card) | `app/src/main/java/tj/tajikdictionary/ui/study/LearnScreen.kt:99` | family card `:400` |
| Study language switch (learning pair) | `app/src/main/java/tj/tajikdictionary/ui/study/StudyLanguagePicker.kt:60` | per-profile `study_mode`, independent of `dictionary_mode` |
| Word game screen + round building | `app/src/main/java/tj/tajikdictionary/ui/study/WordGameScreen.kt:202` | engine `app/src/main/java/tj/tajikdictionary/domain/model/WordGameEngine.kt:203`; kid rewrite `:283` |
| Answer evaluation, XP, mastery | `app/src/main/java/tj/tajikdictionary/domain/model/WordGameEngine.kt:602` | `evaluateClassicFlashcard` `:665` |
| SM-2 scheduler | `app/src/main/java/tj/tajikdictionary/domain/model/FlashcardScheduler.kt:21` (`next` `:24`) | `Again` re-queues in 10 min |
| Flashcard review screen | `app/src/main/java/tj/tajikdictionary/ui/study/StudyScreen.kt:99` | swipe ratings, written by `app/src/main/java/tj/tajikdictionary/data/user/UserDataRepository.kt:108` |
| Progress screen (CEFR, tiers, badges) | `app/src/main/java/tj/tajikdictionary/ui/study/LearnProgressScreen.kt:96` | share buttons `:130`, `:437` |
| Placement test (12 questions) | `app/src/main/java/tj/tajikdictionary/ui/study/PlacementTestScreen.kt:79` | questions `app/src/main/java/tj/tajikdictionary/domain/model/WordGameEngine.kt:724`, scoring `:766` |
| Vocabulary / weak-word list | `app/src/main/java/tj/tajikdictionary/ui/study/VocabularyListScreen.kt:79` | "drill weak" → `game?source=weak` |
| Grammar guide | `app/src/main/java/tj/tajikdictionary/ui/settings/GrammarGuideScreen.kt:35` | static reference sheet |
| Profile switcher sheet / editor / family board | `app/src/main/java/tj/tajikdictionary/ui/study/ProfileSwitcherUi.kt:447` / `:632` / `:182` | header chip `:114` |
| Profile model, 3-profile limit, kid defaults | `app/src/main/java/tj/tajikdictionary/domain/model/Models.kt:87`, `:98`, `:72-74` | `MAX_PROFILES = 3`, child round = 6 |
| Profile CRUD / registry / scoped settings | `app/src/main/java/tj/tajikdictionary/data/settings/SettingsRepository.kt:270`,`:348`,`:376` | JSON registry in DataStore |
| Per-profile Room DB switching | `app/src/main/java/tj/tajikdictionary/data/user/UserDataRepository.kt:55-66` | `learning_<id>.db` |
| Backup export / import (all profiles) | `app/src/main/java/tj/tajikdictionary/ui/settings/SettingsScreen.kt:115` / `:139` | writer `app/src/main/java/tj/tajikdictionary/data/user/UserDataRepository.kt:293`,`:314` |
| Backup JSON format | `app/src/main/java/tj/tajikdictionary/data/user/FavoritesBackup.kt:14`,`:142`,`:239` | `ProfileBackup v1` |
| Auto Backup rules | `app/src/main/res/xml/backup_rules.xml`, `app/src/main/res/xml/data_extraction_rules.xml` | excludes the dictionary copy |
| Settings (theme/font/speech/ads privacy) | `app/src/main/java/tj/tajikdictionary/ui/settings/SettingsScreen.kt:85` | privacy row `:465-478` |
| Word-of-the-Day widget | `app/src/main/java/tj/tajikdictionary/widget/WordOfTheDayWidget.kt:19` | layout `app/src/main/res/layout/widget_word_of_the_day.xml` |
| Share cards (PNG + QR) | `app/src/main/java/tj/tajikdictionary/ui/share/ShareCards.kt:78` (`qrCode` `:181`) | link constant `app/src/main/java/tj/tajikdictionary/core/AppLinks.kt:8` |
| Ads: consent + waterfall + pacing | `app/src/main/java/tj/tajikdictionary/ads/AdsManager.kt:58`,`:101`,`:384` | banner `app/src/main/java/tj/tajikdictionary/ads/WaterfallBanner.kt:50`, pacing `app/src/main/java/tj/tajikdictionary/ads/AdConfig.kt:8-14` |
| Theme / brand and language colors | `app/src/main/java/tj/tajikdictionary/ui/theme/Theme.kt:31`,`:175`,`:193` | dynamic color exists but is off by default |

### Common tasks

- **Add a UI string** → add it to all three `app/src/main/res/values{,-ru,-tg}/strings.xml` (356 strings each today), then use `stringResource(R.string.…)`; a missing translation falls back to English silently.
- **Add a screen** → new file under `ui/<area>/`, a `composable("route")` block in
  `app/src/main/java/tj/tajikdictionary/ui/AppNavigation.kt:233`, repositories passed from `AppContainer`, a
  `ViewModel.Factory` if it holds state; add a `TopTab` entry (`:86`) only if it belongs in the bottom bar.
- **Change search ranking or preview** → `previewColumn` (`:840`) and `prefixSearchSql` (`:791`) in
  `app/src/main/java/tj/tajikdictionary/data/dictionary/DictionaryRepository.kt`; that preview subquery feeds
  search, topics, WOTD and vocabulary lists.
- **Add a dictionary field** → CSV columns + `REQUIRED_COLUMNS` + `SCHEMA` in `tools/build_dictionary.py` (bump `SCHEMA_VERSION` `:53`), rebuild, then update the SQL in `DictionaryRepository` and `Entry` in
  `app/src/main/java/tj/tajikdictionary/domain/model/Models.kt`.
- **Add an ad slot** → `AdPlacement` (`app/src/main/java/tj/tajikdictionary/ads/AdConfig.kt:18`), a key in
  `Config/AdUnits.properties`, and the `adUnitKinds`/`buildConfigField` loop in `app/build.gradle.kts:37-78`.
- **Change the profile limit or kid defaults** → `LearnerProfile.MAX_PROFILES` / `ProfileKind` in
  `app/src/main/java/tj/tajikdictionary/domain/model/Models.kt:72-98`, plus the `profile_limit_badge` string.
- **Rebuild the lexicon** → edit `data/source/dictionary.csv`, run the Python commands from §6, commit the
  regenerated asset (and the copy the script writes into the iOS repo).

## 8. Conventions & gotchas

- **The bundled SQLite is a tracked binary.** `app/src/main/assets/dictionary.sqlite` (11.4 MB) is committed and
  must be regenerated by the script, never edited by hand. The same run also overwrites the iOS copy.
- **Entry IDs are positional.** IDs follow CSV reading order, so inserting or deleting rows shifts every later
  ID. That is why favorites/history/flashcards store `(lang, headword)` and `relinkIfNeeded` repairs them when
  `data_version` changes; the last commit rewrote the CSV (7,060 changed lines) and emptied the supplement.
- **Normalization is a three-platform contract.** `app/src/main/java/tj/tajikdictionary/core/text/TextNormalizer.kt`,
  `tools/build_dictionary.py::normalize` and the iOS `TextNormalizer.swift` must stay identical; 14 vectors are
  asserted by `--self-test` and by `app/src/test/java/tj/tajikdictionary/core/text/TextNormalizerTest.kt`.
- **`docs/DATA_AND_SEARCH.md` claims to be identical in both repos but has drifted** — the Android copy has two
  extra lines about `previewColumn` (171 vs 169 lines); `docs/FAMILY_PROFILES_ROADMAP.md` also differs.
- **The docs' entry counts are stale.** `docs/ROADMAP.md` says 8,041 Tajik / 29,893 total,
  `docs/FAMILY_PROFILES_ROADMAP.md` and `docs/PLAY_CONSOLE.md` say ~16,300; the shipped DB has 18,447 Tajik /
  63,650 total entries.
- **Latin→Cyrillic search is undocumented.** `SearchMatchType.TRANSLIT` and `TajikTransliterator.fromLatin`
  (`:85`) are wired into `search()` (`:43-78`) but absent from `docs/DATA_AND_SEARCH.md` §4.
- **No CI, no signing config, no Play graphics.** `assembleRelease` is unsigned; `tools/play_publish.py` expects
  `play/graphics/<lang>/…`, which does not exist yet; all 7 IDs in `Config/AdUnits.properties` are empty, so
  release builds ship with `ADS_ENABLED = false`.
- **Ads are context-sensitive:** hidden while the IME is visible, absent on Settings, during onboarding and the
  placement test, and disabled entirely for `kind = child` profiles.
- **`docs/PLAY_CONSOLE.md` mixes eras:** its top sections describe the ad-enabled app, while its "What the code
  actually does" table still says "no INTERNET permission / no ad SDKs". Trust the manifest and `build.gradle.kts`.
- **Windows vs README:** the README shows `./gradlew` and `python3`; on Windows use `.\gradlew.bat` and `python` if `python3` is missing.
- **Kotlin style** is stock (`kotlin.code.style=official`), no ktlint/detekt. Compose screens are top-level
  `@Composable` functions with helpers below, and ViewModels live in the same package as their screen.
- **No localization gate:** the three `app/src/main/res/values*/strings.xml` files are synced by hand (356 strings
  each), and `app/src/main/res/xml/locales_config.xml` lists `en`, `ru`, `tg`.

## 9. Known issues / TODO / roadmap

From `docs/ROADMAP.md` and `docs/FAMILY_PROFILES_ROADMAP.md` (`[x]`/`[ ]` markers) plus what is visibly missing:

**Shipped but imperfect**
- Family profiles F0–F4 are really implemented (3 profiles, per-profile DB, kid mode, family board,
  `ProfileBackup v1`, Auto Backup) — verified in code, not just in the commit message; the **parent PIN** (F2) exists nowhere (`EncryptedSharedPreferences` is not a dependency).
- Only **120 examples** for 18,447 Tajik entries, so cloze exercises and the Examples section stay thin.
- Tajik TTS is silent on most devices (no `tg` voice); the recorded audio pack is still Phase 2 work.
- Dead strings remain from the favorites-only backup UI (`backup_export_title`, `backup_import_title`, …) after the move to `ProfileBackup v1`.

**Open items** (all `[ ]` in the roadmap files)
- Parent PIN, daily reminder / child time limit, parent overview, family streak, picture topics for children.
- OTA dictionary delta updates, community word submission, OCR lookup, audio pack.
- Release blockers: real AdMob/Yandex IDs, GitHub Pages landing page
  (`https://shohrukh-akhmatov.github.io/tajikdictionary/`) with `privacy-policy.html` and `app-ads.txt`, store
  graphics, age rating, CI for both repos (`.github/workflows` does not exist).

## 10. Related projects

| Project | Where | Why it matters |
|---|---|---|
| iOS twin `tajikdictionaryios` | `D:\My Projects\dictionaryios` | Same product in SwiftUI/SwiftData. Ships a **byte-identical** `dictionary.sqlite` (same SHA-256), identical `data/source/*.csv` and `tools/build_dictionary.py`; shared docs must be edited in both repos. |
| Source books | `D:\My Projects\books` (PDFs) and `D:\My Projects\tajik-dictionary-books` | The Russian–Tajik and English–Russian dictionaries the CSV content is distilled from. |
| Landing page / legal | `D:\My Projects\shohrukh-akhmatov.github.io` | Hosts the `tajikdictionary/` landing page, `privacy-policy.html` and `app-ads.txt` that share cards, the Play listing (`play/details.json`) and ad networks point at (`app/src/main/java/tj/tajikdictionary/core/AppLinks.kt:8`). |
