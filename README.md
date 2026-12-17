# Tajik Dictionary — Android (TJK ⇄ RUS / TJK ⇄ ENG)

An **offline-first** Tajik–Russian–Tajik and Tajik–English–Tajik dictionary app built with **Kotlin, Jetpack Compose, Material 3, SQLite, Room, and DataStore**.

## Key Features
* **100% Offline SQLite Lexicon:** Instant prefix & exact-match search with zero internet required.
* **Two Bidirectional Modes (`TJK ⇄ RUS` & `TJK ⇄ ENG`):** No direction toggle needed — type in either language of the active mode and every result is clearly tagged `[TJ]`, `[RU]`, or `[EN]`.
* **Tajik Keyboard Folding:** Typing `хурдан` on a Russian keyboard finds `хӯрдан` (`ғ→г`, `қ→к`, `ҳ→х`, `ҷ→ч`, `ӣ→и`, `ӯ→у`).
* **On-Screen Tajik Letter Bar:** One-tap `ғ ӣ қ ӯ ҳ ҷ` buttons right under the search bar.
* **Cross-Mode Detection:** Typing English while in `TJK ⇄ RUS` shows a one-tap prompt to switch to `TJK ⇄ ENG`.
* **Entry Detail:** Tappable cross-linked translations, usage notes, trilingual examples, Copy, Share, Favorite, and offline Russian/English TTS (`0.75×` / `1.0×` speed + adjustable word font size).
* **Smart Fallback Search & Topics:** Morphological stem hints (`ме-`, `на-`, `би-`, `-ҳо`, `-он`, `-ам/-ат/-аш`), bounded edit-distance typo matching, and browsable topic categories.
* **SM-2 Flashcards & Grammar Guide:** Offline spaced-repetition study decks (Saved words or any Topic) plus a quick reference for Tajik letters (`ғ ӣ қ ӯ ҳ ҷ`) and grammar patterns.
* **Saved & History + Backup:** Stored in Room (`user.db`) separately from the read-only dictionary (`dictionary.sqlite`), with cross-platform JSON export/import.
* **Home Screen Widget & System Lookup:** Offline Word of the Day home screen widget and live `ACTION_PROCESS_TEXT` / `ACTION_SEND` lookup.

## Cloning & Shared Dictionary Database
Clone with submodules so `shared/dist/dictionary.sqlite` is present:

```bash
git clone --recurse-submodules https://github.com/shohrukh-akhmatov/tajikdictionaryandroid.git
```

The CSVs, deterministic SQLite builder, spec, and pre-built `dist/dictionary.sqlite` live in the single shared repository (`tajikdictionary-data`) mounted at `shared/`. After updating `tajikdictionary-data`, bump this repo with:

```bash
./tools/bump_data.sh
```

## Docs
* [`docs/DATA_AND_SEARCH.md`](docs/DATA_AND_SEARCH.md) — SQLite schema, normalization spec, and search queries
* [`docs/FEATURES_AND_UI.md`](docs/FEATURES_AND_UI.md) — UI wireframes, color palette, and feature matrix
* [`docs/ROADMAP.md`](docs/ROADMAP.md) — Detailed multi-phase roadmap

## Build & Test

```bash
./gradlew testDebugUnitTest assembleDebug
```

### Optional Today Debug packaging check

Default builds do not require a lesson candidate. For a private, local packaging
test, use an isolated checkout with the normal pinned `shared` submodule. Set
`TODAY_PREVIEW_FILE` to the absolute path of a separately verified, inactive
candidate. Never place it in `shared/dist` or `src/main`: those feed Release.
Only the [Debug asset source set](https://developer.android.com/build/build-variants#sourcesets)
should receive it. Run this from the repository root:

```bash
(
  set -euo pipefail
  asset=app/src/debug/assets/today_a2.v1.json
  test -f "${TODAY_PREVIEW_FILE:?Set the verified candidate path}"
  test -d shared/dist
  for common in shared/dist app/src/main/assets app/src/release/assets; do
    forbidden="$common/today_a2.v1.json"
    test ! -e "$forbidden" && test ! -L "$forbidden" || exit 1
  done
  test ! -e "$asset" && test ! -L "$asset" || exit 1
  mkdir -p app/src/debug/assets
  git check-ignore -q -- "$asset"
  umask 077
  set -C
  : > "$asset"
  trap 'rm -f -- "$asset"' EXIT
  cat -- "$TODAY_PREVIEW_FILE" >| "$asset"
  ./gradlew assembleDebug
  unzip -p app/build/outputs/apk/debug/app-debug.apk assets/today_a2.v1.json |
    cmp - "$TODAY_PREVIEW_FILE"
)
```

The Debug APK and build cache may contain private content; keep them local.
This does not enable the lesson UI. Separately check that no candidate appears
anywhere in the actual Release APK or AAB before distributing it.
