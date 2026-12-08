# Tajik Dictionary — Android (TJK ⇄ RUS / TJK ⇄ ENG)

**Repo:** `shohrukh-akhmatov/tajikdictionaryandroid` · **Local folder:** `dictionaryandroid` · **Primary language:** Kotlin · **Status:** active

> A fully offline Tajik⇄Russian and Tajik⇄English dictionary plus a spaced-repetition trainer, built with Kotlin,
> Jetpack Compose and Material 3. It ships a read-only, prebuilt `dictionary.sqlite` (18,487 Tajik entries,
> schema v3) in assets and keeps user state in a separate Room DB / DataStore. 22 commits: 13 data-audit commits,
> an iOS byte-parity push, and a Lingvist-style rewrite of the trainer.

## At a glance

| | |
|---|---|
| Type | Android app (offline dictionary + trainer) |
| Stack | Kotlin 2.3.0, Jetpack Compose (BOM 2025.10.01), Material 3, Room 2.8.3 (KSP), DataStore Preferences 1.1.7, Navigation Compose 2.9.5, ZXing core 3.5.4, Yandex Mobile Ads 8.7.0 + Google Mobile Ads 1.3.1 + UMP 4.0.0 |
| Min platform | Android 8.0 (API 26); `compileSdk`/`targetSdk` 37 |
| Package / bundle id | `com.shohlabs.langlearn` |
| Build system | Gradle 9.0.0 (Kotlin DSL) + version catalog `gradle/libs.versions.toml` + KSP for Room |
| Entry point | `app/src/main/java/com/shohlabs/langlearn/MainActivity.kt:17` → `TajikDictionaryRoot` (`app/src/main/java/com/shohlabs/langlearn/ui/AppNavigation.kt:106`) |
| Tests | `app/src/test/java/com/shohlabs/langlearn` — 17 JUnit 4 classes + 1 helper; `BundledDictionarySearchTest` runs the real SQL against the bundled asset over JDBC |
| CI | none — no `.github/` directory |
| Docs here | `README.md` and `docs/`: `DATA_AND_SEARCH.md`, `FEATURES_AND_UI.md`, `ROADMAP.md`, `FAMILY_PROFILES_ROADMAP.md`, `PLAY_CONSOLE.md`, `APP_ANALYSIS.md`, `DATABASE_ANALYSIS.md`, `MULTI_AGENT_CROSSCHECK_TASK.md`, `privacy-policy.html` |
| Size | 117 tracked files, ~16.4k Kotlin LOC (50 main / 18 test files), 11.56 MB tracked `dictionary.sqlite`; last code commit `e6090f0` (`2026-11-30`) |

## 1. What it does

**Search & dictionary**
- Two bidirectional modes, `TJK ⇄ RUS` (default) and `TJK ⇄ ENG`. No direction toggle: one field, every row
  tagged `TJ`/`RU`/`EN`, so `дар` returns the Tajik preposition, the Tajik noun and the Russian noun at once.
- Offline prefix/exact search with deterministic ranking (exact first, then `frequency`, then shorter word);
  debounce 150 ms. Tajik keyboard folding, so `хурдан` finds `хӯрдан` (`ғ→г, қ→к, ҳ→х, ҷ→ч, ӣ→и, ӯ→у`), plus an
  on-screen `ғ ӣ қ ӯ ҳ ҷ` letter bar.
- Fallback chain: stem hints (`ме-`, `на-`, `би-`, `-ҳо`, `-он`, `-ам/-ат/-аш`) → edit-distance typos (1 edit,
  2 for 5+ letters) → Latin→Cyrillic transliteration (`salom` → `салом`) → word-by-word phrase lookup.
- Cross-mode hint, topic browser (`greetings`, `food`, `family`, …) and deterministic offline Word of the Day.

**Entry detail**
- Translations grouped by language with usage notes, trilingual examples, homographs, synonyms, related words;
  copy, share, favorite, "queue for practice", "mark as known", Russian/English TTS (Tajik only if a `tg` voice
  exists), adjustable word font size.

**Trainer (rewritten in `7de5eaa` + `e6090f0`)**
- Learn tab: daily goal, decks (Smart Mix / due reviews / weak words / Saved / any topic), streak, XP, CEFR level,
  recognition %, frequency tiers, 7-day chart, badges, 12-question placement test.
- Deck order teaches **the most-used English/Russian words first** (`entries.rank`, 21,588 ranked words), falling
  back to the dictionary's own `frequency`.
- Lingvist-style recall: recognition (multiple choice) on first exposure and on any retry, typing only once the
  word has been seen. The letter-tile word builder was removed.
- SM-2 flashcards (`Again`/`Good`/`Easy`) over Saved words or a topic; share cards (1080×1350 PNG + QR).

**Family / multi-learner**
- Up to 3 local profiles per phone, each with its own Room DB, goal, study language, placement level, streak and
  XP; "Who's learning?" picker, Family & Learners board, switcher sheet, rename/delete.
- Kid mode (`kind = child`): 6-word rounds, typing degrades to multiple choice, goal 5, no "skip as known",
  **ads off** while a child profile is active.
- Backup: Android Auto Backup includes all `*.db` + DataStore but excludes the dictionary copy, plus
  `ProfileBackup v1` JSON export/import. There is **no** Google Sign-In — "Google account backup" = OS Auto Backup.

**OS integration & monetization**
- `ACTION_PROCESS_TEXT` ("Translate with Tajik Dictionary") and `ACTION_SEND` lookup; home-screen Word-of-the-Day
  widget (refresh every 6 h) that opens the entry on tap.
- Ads: Google UMP consent first, then a Yandex→Google waterfall (banner / entry banner / interstitial). Debug
  builds use test units; a release build with any missing ID ships with ads off.

## 2. Repository layout

```
.
├── app/                                  single Android module
│   ├── src/main/java/com/shohlabs/langlearn/
│   │   ├── MainActivity.kt               single activity; intent → LaunchRequest
│   │   ├── TajikDictionaryApp.kt         Application + manual AppContainer (DI)
│   │   ├── ads/                          UMP consent, Yandex→Google waterfall, pacing
│   │   ├── core/                         AppLinks, text/ normalization+stemming+translit
│   │   ├── data/dictionary/              read-only SQLite access, PreviewMatcher
│   │   ├── data/settings/                DataStore: theme, mode, profiles, placement
│   │   ├── data/user/                    Room, per-profile switching, backups, re-link
│   │   ├── domain/model/                 models, SM-2 scheduler, word-game engine
│   │   ├── ui/                           AppNavigation + search/detail/favorites/history/
│   │   │                                 settings/study/share/onboarding/theme/components
│   │   └── widget/                       WordOfTheDayWidget (AppWidgetProvider)
│   ├── src/main/assets/dictionary.sqlite read-only DB, 11.56 MB, tracked in git
│   ├── src/main/res/                     strings (en/ru/tg), widget layout, xml backup rules
│   ├── src/test/java/…                   JUnit tests, incl. real-SQL test over the asset
│   ├── schemas/                          Room schema export — GENERATED, gitignored
│   └── build/                            GENERATED, ignore
├── Config/AdUnits.properties             committed ad-unit placeholders (all empty)
├── data/source/dictionary.csv            source of truth, 18,487 rows (tracked)
├── data/source/dictionary_supplement.csv append-only merge file — header only
├── data/source/partner_ranks.csv         EN/RU usage ranks, 21,588 rows → entries.rank
├── docs/                                 8 design/audit docs + privacy-policy.html
├── gradle/{libs.versions.toml,wrapper/}   version catalog; Gradle 9.0.0 wrapper jar
├── play/details.json, play/listings/     Play default language/contact; en-US + ru-RU listings
├── tools/build_dictionary.py             CSV (+ranks) → dictionary.sqlite builder + linter (509 lines)
├── tools/play_publish.py                 Play Developer API uploader (listings, AAB)
├── build.gradle.kts, settings.gradle.kts, gradle.properties, gradlew(.bat)
└── .gradle/, .kotlin/, .idea/            GENERATED caches / IDE files, ignore (.idea absent)
```

**What lives where:** `data/dictionary` owns all SQL against the bundled DB plus the homograph matcher;
`data/user` owns user rows, the per-profile DB switch and the post-update re-link; `data/settings` is the only
DataStore writer; `domain/model` is Android-free logic and the easiest layer to unit test; `ui/**` is Compose-only
with constructor-injected ViewModels.

## 3. Architecture

**Layers.** Single module, no Hilt/Koin: `TajikDictionaryApp` builds one `AppContainer`
(`app/src/main/java/com/shohlabs/langlearn/TajikDictionaryApp.kt:23`) holding `DictionaryRepository`,
`UserDataRepository`, `SettingsRepository` and an `appScope`; screens build ViewModels through nested `Factory`
classes (e.g. `app/src/main/java/com/shohlabs/langlearn/ui/search/SearchViewModel.kt:91`).

**Two databases, on purpose.** `app/src/main/assets/dictionary.sqlite` is read-only and replaced wholesale —
`DictionaryDatabase` copies it to `databases/dictionary.sqlite` on first launch and after every app update, keyed
by `PackageInfo.lastUpdateTime`
(`app/src/main/java/com/shohlabs/langlearn/data/dictionary/DictionaryDatabase.kt:25-38`). Room (`user.db` for the
default profile, `learning_<profileId>.db` for the others, v4) holds favorites/history/flashcards/daily stats
(`app/src/main/java/com/shohlabs/langlearn/data/user/UserDatabase.kt:225-240`). DataStore holds theme, font scale,
speech rate, dictionary mode, the profile registry and per-profile goal/study-mode/placement keys.

**Threading.** Repository methods are `suspend`/`Flow` on an injected dispatcher; `UserDataRepository` serializes
writes with a `Mutex` and swaps the active DB via `MutableStateFlow<UserDatabase>` + `flatMapLatest` (`:44-50`).

**Navigation.** One `NavHost` (`app/src/main/java/com/shohlabs/langlearn/ui/AppNavigation.kt:235`) with 5 bottom tabs
(`search`, `learn`, `favorites`, `history`, `settings`) plus `topic/{topic}`, `entry/{entryId}`,
`game?source=…&topic=…`, `study?topic=…`, `grammar`, `placement`, `progress`, `vocabulary`. `MainActivity` turns
widget extras / `PROCESS_TEXT` / `SEND` into a `LaunchRequest(query, entryId, seq)`; the root navigates on `seq`.

**Data flow.**

```mermaid
flowchart LR
    CSV["data/source/dictionary.csv<br/>18,487 rows"] --> PY["tools/build_dictionary.py"]
    RANKS["data/source/partner_ranks.csv<br/>21,588 EN/RU ranks"] --> PY
    PY --> ASSET["assets/dictionary.sqlite<br/>schema v3, 11.56 MB"]
    ASSET --> DREPO["DictionaryRepository<br/>raw SQL + PreviewMatcher"]
    ROOM["Room user.db / learning_id.db"] --> UREPO["UserDataRepository<br/>switch + re-link"]
    DS["DataStore settings"] --> SET["SettingsRepository"]
    DREPO --> VM["ViewModels + game state"]
    UREPO --> VM
    SET --> VM
    VM --> UI["Compose screens"]
```

**Search pipeline** (`app/src/main/java/com/shohlabs/langlearn/data/dictionary/DictionaryRepository.kt:33` → `:88`):
`LanguageDetector` picks candidate languages, `TextNormalizer.searchKey` normalizes the query, then the fallback
stages run prefix → stem → fuzzy → word-by-word, each tagged with a `SearchMatchType` the UI turns into a hint
chip. Latin-script queries also run `TajikTransliterator.fromLatin` and merge the Tajik hits as `TRANSLIT`.

**External services.** Only the ad SDKs use the network (`app/src/main/java/com/shohlabs/langlearn/ads/AdsManager.kt:58`).
Ads start after onboarding and never show for child profiles
(`app/src/main/java/com/shohlabs/langlearn/ui/AppNavigation.kt:156-173`). No analytics, backend or accounts.

## 4. Dependencies

Direct dependencies; every version comes from `gradle/libs.versions.toml`. Neither the catalog nor
`app/build.gradle.kts` changed in the 2026-11-19 → 12-01 range.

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

### 5.1 Bundled dictionary — `dictionary.sqlite` (schema v3)

Built by `tools/build_dictionary.py:153` (`SCHEMA`); never hand-edit, always rebuild from CSV (+ ranks).

| Table | Key columns | Notes |
|---|---|---|
| `metadata` | `key`, `value` | `schema_version`, `data_version`, `built_at`, `source`, `stats` (JSON) |
| `entries` | `id`, `lang` (`tg`/`ru`/`en`), `headword`, `search_key`, `pos`, `frequency` 0–100, `topic`, `rank` | `rank` is EN/RU only (1 = most used); `idx_entries_lang_key(lang, search_key)` drives prefix search |
| `translations` | `id`, `from_id`, `to_id`, `position`, `note` | **both directions written**; `note` e.g. "singular" |
| `examples` | `id`, `entry_id`, `tg`, `ru`, `en` | Tajik entries only; 136 rows today |

Current asset (`metadata`): **18,487 `tg` / 24,061 `ru` / 21,115 `en` entries (63,663 total), 207,968 translation
links, 136 examples, 21,588 ranked words; `schema_version = 3`, `data_version = sha256:2aa22392a0e797db`,
`built_at = 2026-11-30T15:47:12+00:00`**.

### 5.2 User data — Room v4, one DB per profile

Entities in `app/src/main/java/com/shohlabs/langlearn/data/user/UserDatabase.kt`:

| Table | Primary key | Columns | Notes |
|---|---|---|---|
| `favorites` | `entryId` | `lang`, `headword`, `preview`, `addedAt` | index on `(lang, headword)` |
| `history` | `entryId` | `lang`, `headword`, `preview`, `viewedAt` | trimmed to `MAX_HISTORY = 200` |
| `flashcards` | `entryId` | SM-2 fields + `masteryStage`, `stabilityDays`, `lapses`, `lastReviewedAt`, `isKnownSkipped` | index on `nextReviewAt` |
| `daily_stats` | `dateKey` (`YYYY-MM-DD`) | `wordsReviewed`, `wordsLearned`, `xpEarned`, `roundsCompleted`, `studySeconds`, `correctReviews` | feeds streak/XP/CEFR |

Rows keep `(lang, headword, preview)` next to `entryId`, so data survives a rebuild: `relinkIfNeeded`
(`app/src/main/java/com/shohlabs/langlearn/data/user/UserDataRepository.kt:430`) runs when `metadata.data_version`
differs from the stored `relinked_data_version` (`:518`) and calls `relinkAllLocked` (`:448`) inside
`db.withTransaction` (`:451`). Resolution uses `resolveEntryId(lang, headword, preview)`
(`app/src/main/java/com/shohlabs/langlearn/data/dictionary/DictionaryRepository.kt:485`): for a **homograph**
(`боз`, `дар`, `яд`) `chooseByPreview` (`:507`) scores each candidate's translation headwords against the stored
preview via `PreviewMatcher.bestIndex`
(`app/src/main/java/com/shohlabs/langlearn/data/dictionary/PreviewMatcher.kt:21`), so a saved word never jumps to
another sense. Migrations: `MIGRATION_1_2` (`:175`), `2_3` (`:196`), `3_4` (`:218`). Exported schemas go to
`app/schemas/`, which is **gitignored**.

### 5.3 DataStore (`settings` preferences file)

Device-wide: `dictionary_mode`, `theme`, `speech_rate`, `font_scale`, `has_completed_onboarding`. Profile
registry: `profiles_json`, `active_profile_id`, `profile_stats_json`, `ask_who_is_learning`,
`last_profile_switch_ms`. Per profile (suffix `_<profileId>`): `study_mode`, `daily_goal`, `placement_level`,
`placement_ceiling_freq`, `placement_baseline_words`, `has_completed_placement`; the `default` profile mirrors the
legacy un-suffixed keys (`app/src/main/java/com/shohlabs/langlearn/data/settings/SettingsRepository.kt:108-183`).

### 5.4 Seed data

`data/source/dictionary.csv` (one row per Tajik entry) plus `data/source/dictionary_supplement.csv` (header only).
`data/source/partner_ranks.csv` (`lang,headword,rank`, 21,588 rows) is generated **outside this repo** from the
OpenSubtitles 2018 50k lists (`D:\My Projects\tajik-dictionary-books\scripts\build_partner_ranks.py`);
`tools/build_dictionary.py --ranks` copies it into `entries.rank`, and it only reorders training, never a
translation. `ProfileBackup v1` is written/parsed by
`app/src/main/java/com/shohlabs/langlearn/data/user/FavoritesBackup.kt` (`:142` encode, `:239` decode; the legacy
favorites-only format still imports via `:393`). Auto Backup rules:
`app/src/main/res/xml/backup_rules.xml` and `app/src/main/res/xml/data_extraction_rules.xml` include databases,
DataStore and shared prefs, excluding `dictionary.sqlite`.

## 6. Build, run, test

Prerequisites: JDK 17, Android SDK platform 37 + build-tools, Python 3.9+ for data rebuilds. `local.properties`
is **not** in the checkout (gitignored), and no `java`/`python` was on `PATH` in the read-only shell used to write
this document, so none of the commands below were executed here.

```bat
:: 0. Point Gradle at the SDK: local.properties (gitignored) or ANDROID_HOME
::    sdk.dir=C\:\\Users\\<you>\\AppData\\Local\\Android\\Sdk

:: 1. Unit tests (JVM only, no device)
.\gradlew.bat testDebugUnitTest

:: 2. Debug APK
.\gradlew.bat assembleDebug

:: 3. Release: minified, resource-shrunk, unsigned (no signingConfig is declared)
.\gradlew.bat assembleRelease

:: 4. Data pipeline, from the repo root: self-test, lint, build, custom output
python3 tools\build_dictionary.py --self-test
python3 tools\build_dictionary.py --check
python3 tools\build_dictionary.py
python3 tools\build_dictionary.py --out C:\temp\dictionary.sqlite

:: 5. Build without usage ranks (training falls back to dictionary frequency)
python3 tools\build_dictionary.py --ranks ""
```

On Windows use `python` if `python3` is missing (the README uses `python3`). `--check` prints `WARN:` lines to
stderr for bracket literals, duplicate glosses, leading dictionary abbreviations and comma-joined glosses, but
exits 0 — it is not a pass/fail gate.

Without `--out` the script writes **one** SQLite file and copies it byte-for-byte into every app checkout it finds
(this repo's `app/src/main/assets/`, plus sibling `dictionaryios/TajikDictionary/Resources/`, … — see
`DEFAULT_OUTPUTS`, `:67`). Verified: `dictionary.sqlite`, `data/source/dictionary.csv`,
`data/source/partner_ranks.csv` and `tools/build_dictionary.py` are byte-identical in the Android and iOS repos.

Publishing: fill `Config/AdUnits.properties` (7 IDs) or ads stay off; then
`python tools/play_publish.py --key SA.json --listings --details --images` and
`python tools/play_publish.py --key SA.json --aab app/build/outputs/bundle/release/app-release.aab --track internal`.
One branch (`main`), 22 commits, no tags, no CI.

## 7. Feature map — "where do I find X?"

Every `Where` path is relative to the project root; `:123` suffixes are line numbers in that file.

| Feature / responsibility | Where | Notes |
|---|---|---|
| App entry, intents, text-selection lookup | `app/src/main/java/com/shohlabs/langlearn/MainActivity.kt:42` | widget extra, `PROCESS_TEXT`, `SEND` (manifest `:35`/`:41`) |
| DI container, profile session wiring | `app/src/main/java/com/shohlabs/langlearn/TajikDictionaryApp.kt:23` | also recomputes profile stats |
| Navigation, tabs, routes, ad gating | `app/src/main/java/com/shohlabs/langlearn/ui/AppNavigation.kt:86` / `:235` | bottom bar only on the 5 tab routes |
| First-launch onboarding (4 steps) | `app/src/main/java/com/shohlabs/langlearn/ui/onboarding/OnboardingScreen.kt:79` | welcome → mode → goal → placement/beginner |
| Search screen: modes, letter bar, topics, home | `app/src/main/java/com/shohlabs/langlearn/ui/search/SearchScreen.kt:90` | `ModeSwitcher` `:128`, letter bar `:144`, topics `:197`, recents `:222` |
| Search state / 150 ms debounce | `app/src/main/java/com/shohlabs/langlearn/ui/search/SearchViewModel.kt:63` | emits `SearchOutcome` |
| Query language detection | `app/src/main/java/com/shohlabs/langlearn/core/text/LanguageDetector.kt:13` | Latin→en, `ғ ӣ қ ӯ ҳ ҷ`→tg, `ц щ ы ь`→ru, else tg+ru |
| Keyboard folding / normalization | `app/src/main/java/com/shohlabs/langlearn/core/text/TextNormalizer.kt:19`,`:38` | must match `tools/build_dictionary.py::normalize` |
| Stem hints + typo distance | `app/src/main/java/com/shohlabs/langlearn/core/text/WordStemmer.kt:40` / `:97` | affix + present→infinitive tables; Levenshtein with early exit |
| Latin→Cyrillic fallback / readings | `app/src/main/java/com/shohlabs/langlearn/core/text/TajikTransliterator.kt:85` / `:12` | `looksLatin` `:105` |
| Search SQL (prefix/exact/fuzzy/preview) | `app/src/main/java/com/shohlabs/langlearn/data/dictionary/DictionaryRepository.kt:188`,`:166`,`:210`,`:893` | `previewColumn` is the single source of every preview |
| Phrase word-by-word fallback | `app/src/main/java/com/shohlabs/langlearn/data/dictionary/DictionaryRepository.kt:153` / `:800` | keeps query word order |
| Entry detail screen + state | `app/src/main/java/com/shohlabs/langlearn/ui/detail/EntryDetailScreen.kt:86` | favorite `:120`, copy `:155`, share `:156`; VM `app/src/main/java/com/shohlabs/langlearn/ui/detail/EntryDetailViewModel.kt:31` |
| TTS (voice check, rate, locale) | `app/src/main/java/com/shohlabs/langlearn/ui/components/Components.kt:291` (`speak` `:317`) | Tajik only if a `tg` voice exists |
| Tajik letter bar widget | `app/src/main/java/com/shohlabs/langlearn/ui/components/Components.kt:207` / `:238` | used by search and the game |
| Keyboard dismiss on tap/scroll | `app/src/main/java/com/shohlabs/langlearn/ui/components/KeyboardDismiss.kt:58` | letter bar and fields are exempt |
| Topics list + topic screen | `app/src/main/java/com/shohlabs/langlearn/data/dictionary/DictionaryRepository.kt:263` / `:274` | by frequency; `app/src/main/java/com/shohlabs/langlearn/ui/search/TopicEntriesScreen.kt:42` |
| Topic/saved deck inherits dictionary mode | `app/src/main/java/com/shohlabs/langlearn/ui/AppNavigation.kt:271` / `:316` | `setStudyMode(settings.mode.first())` before `game` |
| Favorites screen (+ Study button) | `app/src/main/java/com/shohlabs/langlearn/ui/favorites/FavoritesScreen.kt:44` | `:76` starts a Saved deck |
| History screen (max 200) | `app/src/main/java/com/shohlabs/langlearn/ui/history/HistoryScreen.kt:44` | trim `app/src/main/java/com/shohlabs/langlearn/data/user/UserDatabase.kt:112-118` |
| Word of the Day (algorithm) | `app/src/main/java/com/shohlabs/langlearn/data/dictionary/DictionaryRepository.kt:438` | `floorMod(epochDay, count)` over `frequency >= 50` |
| Learn tab + learning-language switch | `app/src/main/java/com/shohlabs/langlearn/ui/study/LearnScreen.kt:99` | picker `app/src/main/java/com/shohlabs/langlearn/ui/study/StudyLanguagePicker.kt:60`, also Settings `:199` |
| Word game screen / round wiring | `app/src/main/java/com/shohlabs/langlearn/ui/study/WordGameScreen.kt:202` | kid rewrite `:285`, retry downgrade `:336`, task label `:768` |
| Trainer order + Lingvist progression | `app/src/main/java/com/shohlabs/langlearn/domain/model/WordGameEngine.kt:209` / `:412` | rank → frequency → id; MC until seen, then typing |
| Partner-rank SQL (deck source) | `app/src/main/java/com/shohlabs/langlearn/data/dictionary/DictionaryRepository.kt:556` | subquery `:570`, `ORDER BY` `:576`, limit 450 |
| Answer evaluation, XP, mastery | `app/src/main/java/com/shohlabs/langlearn/domain/model/WordGameEngine.kt:602` | `evaluateClassicFlashcard` `:665` |
| SM-2 scheduler | `app/src/main/java/com/shohlabs/langlearn/domain/model/FlashcardScheduler.kt:21` (`next` `:24`) | `Again` re-queues in 10 min |
| Flashcard review screen | `app/src/main/java/com/shohlabs/langlearn/ui/study/StudyScreen.kt:99` | writes via `app/src/main/java/com/shohlabs/langlearn/data/user/UserDataRepository.kt:109` |
| Progress screen (CEFR, tiers, badges) | `app/src/main/java/com/shohlabs/langlearn/ui/study/LearnProgressScreen.kt:96` | share buttons `:130`, `:437` |
| Placement test (12 questions) | `app/src/main/java/com/shohlabs/langlearn/ui/study/PlacementTestScreen.kt:79` | `WordGameEngine.kt:724` / `:766` |
| Vocabulary / weak-word list | `app/src/main/java/com/shohlabs/langlearn/ui/study/VocabularyListScreen.kt:79` | "drill weak" → `game?source=weak` |
| Grammar guide | `app/src/main/java/com/shohlabs/langlearn/ui/settings/GrammarGuideScreen.kt:35` | static reference sheet |
| Profile switcher sheet / editor / family board | `app/src/main/java/com/shohlabs/langlearn/ui/study/ProfileSwitcherUi.kt:447` / `:632` / `:182` | header chip `:114` |
| Profile model, 3-profile limit, kid defaults | `app/src/main/java/com/shohlabs/langlearn/domain/model/Models.kt:87`, `:98`, `:72-74` | `MAX_PROFILES = 3`, child round = 6 |
| Profile CRUD, registry, per-profile DB | `app/src/main/java/com/shohlabs/langlearn/data/settings/SettingsRepository.kt:270`,`:348`,`:376` | switch `app/src/main/java/com/shohlabs/langlearn/data/user/UserDataRepository.kt:56-60` |
| Post-update re-link (homograph-safe) | `app/src/main/java/com/shohlabs/langlearn/data/user/UserDataRepository.kt:430` / `:448` | transactional `:451`; matcher `app/src/main/java/com/shohlabs/langlearn/data/dictionary/PreviewMatcher.kt:21` |
| Backup export / import + JSON format | `app/src/main/java/com/shohlabs/langlearn/ui/settings/SettingsScreen.kt:117` / `:141` | writer `app/src/main/java/com/shohlabs/langlearn/data/user/UserDataRepository.kt:294`,`:315`; format `app/src/main/java/com/shohlabs/langlearn/data/user/FavoritesBackup.kt:14` |
| Settings (theme/font/speech/ads privacy) | `app/src/main/java/com/shohlabs/langlearn/ui/settings/SettingsScreen.kt:85` | backup `:394`, privacy `:477-489` |
| Word-of-the-Day widget | `app/src/main/java/com/shohlabs/langlearn/widget/WordOfTheDayWidget.kt:19` | layout `app/src/main/res/layout/widget_word_of_the_day.xml` |
| Share cards (PNG + QR) | `app/src/main/java/com/shohlabs/langlearn/ui/share/ShareCards.kt:78` (`qrCode` `:181`) | link `app/src/main/java/com/shohlabs/langlearn/core/AppLinks.kt:8` |
| Ads: consent + waterfall + pacing | `app/src/main/java/com/shohlabs/langlearn/ads/AdsManager.kt:58`,`:101`,`:384` | banner `app/src/main/java/com/shohlabs/langlearn/ads/WaterfallBanner.kt:50`, pacing `app/src/main/java/com/shohlabs/langlearn/ads/AdConfig.kt:8-14` |
| Theme / brand and language colors | `app/src/main/java/com/shohlabs/langlearn/ui/theme/Theme.kt:31`,`:175`,`:193` | dynamic color exists but is off by default |

### Common tasks

- **Add a UI string** → all three `app/src/main/res/values{,-ru,-tg}/strings.xml` (356 strings each), then
  `stringResource(R.string.…)`; a missing translation falls back to English silently.
- **Change what the trainer teaches next** → `WordGameEngine.trainerOrder` (`:209`) and the SQL `ORDER BY` in
  `DictionaryRepository.learningCandidates` (`:576`) must agree; `TrainerOrderTest` pins the contract.
- **Regenerate usage ranks** → `python scripts/build_partner_ranks.py` in the books repo, copy
  `data/source/partner_ranks.csv` over, rebuild the asset and let the script sync iOS.
- **Change search ranking or preview** → `previewColumn` (`:893`) and `prefixSearchSql` (`:844`) in
  `app/src/main/java/com/shohlabs/langlearn/data/dictionary/DictionaryRepository.kt`.
- **Add a dictionary field** → CSV columns + `REQUIRED_COLUMNS` + `SCHEMA` in `tools/build_dictionary.py` (bump
  `SCHEMA_VERSION` `:54`), rebuild, then update SQL, `Entry` in `Models.kt` and the iOS twin (byte-parity check).
- **Add a screen** → new file under `ui/<area>/`, a `composable("route")` block in `AppNavigation.kt:235`,
  repositories from `AppContainer`, a `ViewModel.Factory` if it holds state.
- **Add an ad slot** → `AdPlacement` (`app/src/main/java/com/shohlabs/langlearn/ads/AdConfig.kt:18`), a key in
  `Config/AdUnits.properties`, and the `adUnitKinds`/`buildConfigField` loop in `app/build.gradle.kts:37-78`.

## 8. Conventions & gotchas

- **The bundled SQLite is a tracked binary.** `app/src/main/assets/dictionary.sqlite` (11.56 MB) is committed and
  must be regenerated by the script, never edited by hand. The same run overwrites the iOS copy.
- **Entry IDs are positional.** IDs follow CSV reading order, so inserting or deleting rows shifts every later ID.
  That is why user rows keep `(lang, headword, preview)` and the re-link repairs them — the audit waves rewrote the
  CSV heavily, and the re-link became transactional and homograph-aware for exactly that reason.
- **`data_version` is content-addressed** (`sha256:<16 hex>` of `dictionary.csv`). A rebuild with identical data
  keeps the same version and does **not** re-trigger the client re-link; any real change does. No timestamps there.
- **Normalization is a three-platform contract.** `app/src/main/java/com/shohlabs/langlearn/core/text/TextNormalizer.kt`,
  `tools/build_dictionary.py::normalize` and the iOS `TextNormalizer.swift` must stay identical; 14 vectors are
  asserted by `--self-test` and by `app/src/test/java/com/shohlabs/langlearn/core/text/TextNormalizerTest.kt`.
- **Docs are behind the code.** `docs/DATA_AND_SEARCH.md` still documents `PRAGMA user_version = 1` and an
  `entries` table without `rank` (actual v3), and only the **iOS** copy has a "Training order" section;
  `docs/ROADMAP.md` still says 8,041 Tajik / 29,893 total entries (actual 18,487 / 63,663), and
  `docs/APP_ANALYSIS.md` / `docs/DATABASE_ANALYSIS.md` predate the last batches (63,984 entries, 209,230 links,
  `data_version 2026.11.23.1138`). They also point at `D:\Projects\booksofdictionary`, which does not exist here —
  the corpus and scripts live in `D:\My Projects\tajik-dictionary-books` (roots overridable via `BOOKS_REPO`).
- **The letter-tile builder is dead code.** `ChallengeKind.WORD_BUILDER` (`WordGameEngine.kt:18`), its render
  branch (`WordGameScreen.kt:930`) and `makeTiles`/`tiles` (`WordGameEngine.kt:439`,`:509`) remain, but nothing
  produces that kind any more; the child rewrite maps `TYPING → MULTIPLE_CHOICE` (`WordGameScreen.kt:285`).
- **Single shared data repo & build-time trainer order.** Both apps mount `tajikdictionary-data` at `shared/`
  and ship the single deterministic `shared/dist/dictionary.sqlite` (schema v5: `phrase_tokens` index +
  pre-computed `learn_rank_en` / `learn_rank_ru` from unified Zipf `usage_freq.csv`). `shared/tools/verify.py`
  gates CI with `--fail-on-warnings`, deterministic rebuild parity, search golden cases (`shared/spec/search_golden.json`),
  and top-500 curriculum golden orders (`shared/spec/learn_order_{en,ru}.txt`). Usage ranks order training only —
  never search ranking or translations.
- **No CI, no signing config, no Play graphics.** `assembleRelease` is unsigned; `tools/play_publish.py` expects
  `play/graphics/<lang>/…`, which does not exist; all 7 IDs in `Config/AdUnits.properties` are empty, so release
  builds ship with `ADS_ENABLED = false`.
- **Ads are context-sensitive:** hidden while the IME is visible, absent on Settings, during onboarding and the
  placement test, and disabled entirely for `kind = child` profiles.
- **`docs/PLAY_CONSOLE.md` mixes eras:** its top sections describe the ad-enabled app, while its "What the code
  actually does" table still says "no INTERNET permission / no ad SDKs". Trust the manifest and `build.gradle.kts`.
- **No localization gate:** the three `app/src/main/res/values*/strings.xml` are synced by hand (356 strings each);
  `app/src/main/res/xml/locales_config.xml` lists `en`, `ru`, `tg`.

## 9. Known issues / TODO / roadmap

From `docs/ROADMAP.md`, `docs/FAMILY_PROFILES_ROADMAP.md`, the analysis docs, and what the code shows:

**Done in this cycle**
- 13 data commits: audit batches (49→142 corrections each, 983 by the closing cross-check), schema v2 then v3,
  a 140-row regression fix, and a final byte-identical sync with iOS.
- Schema v3 (`entries.rank`), content-addressed `data_version`, transactional + preview-disambiguated re-link.
- Trainer teaches the most-used EN/RU words first; Lingvist-style recall replaced the letter-tile builder.

**Shipped but imperfect**
- Family profiles F0–F4 work (3 profiles, per-profile DB, kid mode, family board, `ProfileBackup v1`, Auto
  Backup) — but the **parent PIN** (F2) exists nowhere (`EncryptedSharedPreferences` is not a dependency).
- Only **136 examples** for 18,487 Tajik entries; cloze exercises and the Examples section stay thin.
- Tajik TTS is silent on most devices (no `tg` voice); the recorded audio pack is still Phase 2 work.
- Dead strings from the favorites-only backup UI and the dead `WORD_BUILDER` path remain.

**Open items** (all `[ ]` in the roadmap files)
- Parent PIN, daily reminder / child time limit, parent overview, family streak, picture topics for children.
- OTA dictionary delta updates, community word submission, OCR lookup, audio pack.
- Release blockers: real AdMob/Yandex IDs, GitHub Pages landing page
  (`https://shohrukh-akhmatov.github.io/tajikdictionary/`) with `privacy-policy.html` and `app-ads.txt`, store
  graphics, age rating, CI for both repos (`.github/workflows` does not exist).

## 10. Related projects

| Project | Where | Why it matters |
|---|---|---|
| iOS twin `tajikdictionaryios` | `D:\My Projects\dictionaryios` | SwiftUI/SwiftData, same algorithms. Ships a **byte-identical** `dictionary.sqlite` (SHA-256), `dictionary.csv`, `partner_ranks.csv` and `build_dictionary.py`; it also carries audit docs the Android repo lacks (`D:\My Projects\dictionaryios\docs\AUDIT_REPORT_2026-11.md`, `D:\My Projects\dictionaryios\docs\ENTRY_ID_MIGRATION_2026-11.md`). |
| Book corpus + audit tooling | `D:\My Projects\tajik-dictionary-books` | Farhangi 2006 / Muller 2007 sources, `datasets/` (incl. `frequency/{en,ru}_50k.txt`), `extracted/` audit artefacts, and the scripts behind the corrections and ranks: `scripts/build_partner_ranks.py`, `scripts/build_trilingual_shards.py`, `scripts/apply_verified_patches.py`, `scripts/audit_dict.py`. |
| Source PDFs | `D:\My Projects\books` | The raw dictionaries the CSV content is distilled from. |
| Landing page / legal | `D:\My Projects\shohrukh-akhmatov.github.io` | Hosts the `tajikdictionary/` landing page, `privacy-policy.html` and `app-ads.txt` used by share cards, the Play listing (`play/details.json`) and ad networks (`app/src/main/java/com/shohlabs/langlearn/core/AppLinks.kt:8`). |
