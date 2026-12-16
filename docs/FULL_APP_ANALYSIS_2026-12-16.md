# Zabonomuz — full app analysis (2026-12-16)

Repos inspected:

- Android: `D:\Projects\tajikdictionaryandroid` (base `f187267`, plus commit `66afb34` and the current working tree)
- iOS: `D:\Projects\tajikdictionaryios` (base `59a1421` and the current working tree)

This report covers the fixes requested for the Contextual Reader and the overflowing text-field
hints, the verification I could run on this Windows machine, and the wider engineering/product
findings from the review.

## 1. What was fixed

### 1.1 Contextual Reader — now reads like a book

**Android** (`app/src/main/java/com/shohlabs/langlearn/ui/reader/ReaderScreen.kt`)

- The story/body text is no longer a `FlowRow` of per-word `Surface` chips. It is one flowing
  `Text` built from an `AnnotatedString` and rendered in a serif face (18sp / 30sp line height).
- Unknown-word background fills were removed, so the page is plain prose. The temporary
  highlight for "Mine Phrase" selection is kept.
- Tapping or double-tapping a word resolves the character offset with
  `TextLayoutResult.getOffsetForPosition` and opens the translation sheet. Phrase mining still
  selects a start/end word.
- The body respects the existing Word size setting (`FontScaleSetting`, 0.9/1.0/1.2).
- "My Docs & Paste" now has a real **Paste text** action that reads the clipboard and loads it
  into the reader (the tab previously had no paste/edit surface at all). Empty clipboard shows a
  translated message. New strings are present in en/ru/tg/uz.
- Lookup logic now handles English words even when the active study mode does not contain English.

**iOS** (`TajikDictionary/Features/Reader/ReaderView.swift`,
`TajikDictionary/Features/Reader/GradedReaderView.swift`)

- Added `BookProseTextView` (`UIViewRepresentable` + `UITextView`), a flowing serif prose view,
  and replaced the word-chip `FlowLayout` on both the Contextual Reader and Graded Stories pages.
- Removed the unknown-word amber background; only phrase selection is highlighted.
- `singleTap.require(toFail: doubleTap)` fixes a double-lookup bug: UIKit was delivering two
  single taps plus the double tap for one gesture.
- The font honours `settings.fontScale.multiplier`.

Verification on Android emulator (Medium_Phone, API 37 image): Graded Stories list → story →
single-tap and double-tap on "bicycle" → lookup sheet; and the My Docs tab. The story page now
renders as continuous prose with no per-word spacing. The bottom lookup sheet returned a
translation on a word tap.

### 1.2 Text-field hints/labels no longer spill out of fields

The original report pointed at a test field whose hint text ran beyond the input because it was
too long. The placement test was the worst offender: narrow fields (`widthIn(min = 136,
max = 210.dp)`) carried the full meaning cue as the Material label.

Fixed:

- Android `ui/study/PlacementTestScreen.kt`: the prompt is now one numbered paragraph
  (`(1) ____`, `(2) ____`); each blank is a full-width field, and the cue label is
  `maxLines = 1` + `TextOverflow.Ellipsis`.
- Android `ui/study/WordGameScreen.kt`: answer placeholder is single-line with ellipsis.
- Android `ui/study/WritingStudioScreen.kt`: the long instruction is now a placeholder
  (single line, ellipsis) instead of a floating label.
- Android `ui/ai/AiExplainSheet.kt`: all three dynamic labels (compare / write / reply) are
  line-limited with ellipsis.
- Android `ui/detail/EntryDetailScreen.kt`: the example-suggestion dialog label is ellipsized.
- Android `ui/duels/DuelMatchScreen.kt`: the letter prompt, used-words search and missing-word
  report fields are ellipsized. The letter prompt is the longest dynamic placeholder in the app
  ("Word starting with 'X' (N+ letters)").
- Android `ui/duels/DuelsHubScreen.kt`: "Enter 6-char code" (weighted field next to a button)
  is ellipsized.
- Android `ui/you/YouScreen.kt`: the long If-Then placeholder is ellipsized.
- iOS `Features/Study/PlacementTestView.swift`: the meaning cue moved above the `TextField` and
  is line-limited; fields are full-width.
- iOS `Features/Study/WordGameView.swift`: the placeholder is an overlay `Text` with
  `lineLimit(1)` and `minimumScaleFactor(0.7)`.

I also scanned every Compose `OutlinedTextField` for labels/placeholders without `maxLines`.
The remaining ones are short/layout-safe fields or intentional multi-line hints. The same class
of issue can still appear in iOS `TextField` prompts that are dynamic (for example AI sheets);
SwiftUI truncates prompts to the field rather than spilling, so iOS did not need the same fix
everywhere, but adding `.lineLimit(1)` there would make the behaviour explicit.

### 1.3 Placement scoring contract and launcher

The working tree had added an IRT (grammar) and Bayesian (vocabulary) estimator inside
`DiagnosticPlacementEngine.evaluate` on both platforms. It inflated reported levels for spiky
profiles and broke the shared golden vectors:

- Android test failure: `spiky_c1_vocab_a2_grammar vocabLevel expected C1 but was C2`
  (`DiagnosticPlacementEngineTest`).
- The estimators are now used only by `AdaptiveStepper` to choose the next item. Reported final
  bands are again `highestPassedBand(...)`, matching `shared/spec/placement_vectors.json`.
- Both platforms had also switched the placement screen to auto-start in Quick mode, making the
  launcher (anchor selection + Full Diagnostic) unreachable. I restored the launcher on both
  platforms, so Quick/Full and anchor choice are available again.

**Remaining risk:** the adaptive *selection* changes (posterior-guided item choice, early stop)
are only covered by the "no duplicate IDs" test, not by shared golden vectors. Android and iOS
now share the same new selection logic, but there is no cross-platform parity test for it yet.

### 1.4 Build, lint, localization and repo hygiene

- Android `values-en/strings.xml` was a stale copy with only 118 of 708 strings. Since the
  default `values` is already English, it produced 590 lint `MissingTranslation` **errors** and
  was deleted. Its two brand overrides (`app_name`, `process_text_label` in uppercase) were
  moved into the default strings. All four real locales now have 710 keys each and `lintDebug`
  reports 0 errors.
- Removed accidentally committed `.kotlin/errors/*.log` build logs and added `.kotlin/` to
  `.gitignore`.
- Fixed the reuse of a pending grammar unit after switching tabs: the Grammar tab now consumes
  the target (`onInitialUnitConsumed`) instead of re-expanding the old unit on every entry.
- Removed the redundant local `@Bindable` inside TodayView's computed dashboard view.

### 1.5 iOS compile breaker found and fixed

The Today-tab removal refactor left one extra closing brace in
`TajikDictionary/Features/Today/TodayView.swift`, which would have failed the iOS build
(`anchorTitle` ended up outside the type). I removed it and added a brace-balance check across
all 94 Swift files (all now balanced, and a tree-sitter-swift syntax parse reports 0 errors).
This is a static check, not an Xcode build — see §2.

## 2. Verification

### Android (run on this machine)

| Check | Result |
|---|---|
| `.\gradlew.bat testDebugUnitTest` | 160 tests in 41 test files, **passed** |
| `.\gradlew.bat assembleDebug` | **passed** |
| `.\gradlew.bat lintDebug` | **0 errors**, 158 warnings, 1 hint |
| Emulator visual check (Medium_Phone, API 37) | Contextual Reader and Graded Story render as prose; word tap opens translation sheet; My Docs tab works |
| Release build / signing | not run (release is unsigned in this repo) |

Remaining Android lint warnings are mostly hygiene: 57 unused resources, 35 plural candidates,
14 dependency updates, 11 KTX suggestions, 3 hardcoded strings in widget layouts and 2
`StringFormatCount` warnings. No error remains.

### iOS (not runnable here)

No Xcode/Swift toolchain is available on this Windows machine. I could not run the iOS build or
its 104 unit test functions in 8 test files. What I did run/check:

- Swift brace-balance scan across all `TajikDictionary/**/*.swift` files (after the TodayView
  fix): all balanced.
- A `tree-sitter-swift` syntax parse of every Swift file in `TajikDictionary/`: **0 ERROR /
  missing nodes** across 94 files. This is syntax-level only; it does not type-check SwiftUI,
  SwiftData or UIKit usage.
- Manual review of every changed call site and new signature (`BookProseTextView`,
  `TodayView(embeddedInDictionary:)`, `SearchView(todayDashboard:)`,
  `GrammarRoadmapView`, `ModeSwitcher`, `PlacementTestView`), including memberwise-initializer
  argument order.
- Checked deployment target (iOS 17) for `UIViewRepresentable.sizeThatFits`.

A macOS/Xcode build and `xcodebuild test` are still required before shipping. This is the
single largest remaining risk. Recommended commands:

```sh
xcodebuild -project TajikDictionary.xcodeproj -scheme TajikDictionary \
  -destination 'platform=iOS Simulator,name=iPhone 16' build
xcodebuild -project TajikDictionary.xcodeproj -scheme TajikDictionary \
  -destination 'platform=iOS Simulator,name=iPhone 16' test
```

## 3. Current app assessment

| Area | State | Notes / risks |
|---|---|---|
| Dictionary + search | Mature | Offline lexicon, deterministic ranking, transliteration fallbacks, tests against the bundled DB. |
| Entry detail | Mature | Now has Schema v5 learner senses/warnings/collocations/word family; new learner UI is largely hardcoded English. |
| FSRS learning | Mature | Word trainer, hints, sessions, XP, coins; covered by JVM tests. |
| Grammar | New v2 feature | 58 units / 233 topics is a large surface; now promoted to a standalone tab. Needs more test coverage and translation audit. |
| Contextual Reader | Improved here | Book-style prose, tap/double-tap lookup, paste on Android. Performance on full books is unproven (§4). |
| Listening / Watch / Pronunciation | Newer feature set | Bundled audio plus EdgeTTS assets; no UI/instrumentation tests; asset indexes were recently changed. |
| Duels / study buddy / referrals | Network-backed | Supabase/RPC dependent; offline and error paths exist but are not covered by integration tests here. |
| Sync / backup | Functional | Bearer-code model with no auth; documented in the data-layer. Need to keep the code-secret warning visible. |
| Billing / ads | Functional | Release ads are off until IDs are supplied; no server receipt validation; release has no signing config. |
| Localization | Good core coverage | Android has 4 locales × 710 strings and lint is clean. New v2 screens still contain hardcoded English; iOS `Localizable.xcstrings` coverage for new strings was not audited. |
| Tests / CI | Thin | Android 160 JVM tests, iOS 104 test functions, no CI, no `androidTest`, no UI tests. The shared golden vectors are the key cross-platform contract. |

## 4. Remaining findings and recommendations

### P0 — release blockers

1. **iOS has not been compiled or tested.** The current working tree has a large amount of
   uncommitted iOS work (including responsive/adaptive-control changes; `AdaptiveControls.swift`
   is untracked). Build it on a Mac, run all tests, and add CI for both platforms. The Android
   `.kotlin` log commit shows what happens when builds/tests are not gated.
2. **The working tree combines several in-progress workstreams.** Besides the reader/hint fixes
   there are edge-to-edge/inset and responsive-layout changes. Android tests pass with them, but
   the iOS side needs the same verification. Commit/PR should include the untracked
   `ui/responsive/` and `AdaptiveControls.swift` files.

### P1 — visible/behavioural risks

3. **Reader performance on long documents.** Both `BookProseReader` and `BookProseTextView`
   render the entire text in one `Text`/`UITextView`. Imports are capped at 300k characters but
   still build one very large text layout, and the iOS view rebuilds the whole attributed string
   on every `updateUIView`. Recommend paragraph/chapter paging or lazy rendering, plus a
   benchmark with a full book.
4. **Hardcoded English in new screens.** The Today dashboard, Grammar tab, reader labels and
   several placement strings are hardcoded. The product claims four locales (en/ru/tg/uz). Move
   these to `strings.xml`/`strings.xml`-equivalents and the iOS String Catalog. This includes
   buttons in `TodayDashboardSection`, Grammar tab titles, reader mode labels and many learner
   notes.
5. **Adaptive placement selection is untested cross-platform.** Add shared vectors for the
   stepper (sequence of selected item IDs) and run them in both apps.
6. **Dead code after the tab restructure.** Android still has the old `TodayScreen` composable,
   the legacy `grammar` route and unused `LearnScreen` callbacks; iOS still has the standalone
   TodayView path. Remove or redirect these so future changes do not resurrect a dead tab.
7. **Reader lookup direction.** With a mode that lacks English (for example `TJ_RU`), English
   words fall back to a `TJ_EN` lookup and show Tajik translations. The top bar lets the user
   switch modes, but the default could be smarter (auto-select the English pairing for graded
   stories / use the app's base language for translation).

### P2 — polish/quality

8. **Android lint warnings**: 57 unused resources, 35 plural candidates, 3 hardcoded strings and
   2 `StringFormatCount` warnings. Treat these as backlog; the unused resources overlap the
   dead-code cleanup above.
9. **iOS dynamic type**: the reader honours the app Word size setting but uses a fixed 18pt
   font. Consider `UIFontMetrics`/`adjustsFontForContentSizeCategory` so system text-size settings
   also work.
10. **Reader editing parity**: Android can paste/import/view but cannot edit a document; iOS has
    a `TextEditor`. Consider a small edit/paste sheet if inline editing is important.
11. **Unused/duplicate strings and per-screen hardcoded copy**: consolidate as part of the
    localization sweep.
12. **Release hygiene (pre-existing)**: no signing config, no CI, ads disabled until IDs are set,
    Play Billing has no receipt validation. See the repo `PROJECT_STRUCTURE.md` for the full list.

## 5. Files changed in this pass

Android:

- `app/src/main/java/com/shohlabs/langlearn/ui/reader/ReaderScreen.kt`
- `app/src/main/java/com/shohlabs/langlearn/ui/study/PlacementTestScreen.kt`
- `app/src/main/java/com/shohlabs/langlearn/ui/grammar/GrammarRoadmapScreen.kt`
- `app/src/main/java/com/shohlabs/langlearn/ui/AppNavigation.kt`
- `app/src/main/java/com/shohlabs/langlearn/ui/ai/AiExplainSheet.kt`
- `app/src/main/java/com/shohlabs/langlearn/ui/detail/EntryDetailScreen.kt`
- `app/src/main/java/com/shohlabs/langlearn/ui/duels/DuelMatchScreen.kt`
- `app/src/main/java/com/shohlabs/langlearn/ui/duels/DuelsHubScreen.kt`
- `app/src/main/java/com/shohlabs/langlearn/ui/you/YouScreen.kt`
- `app/src/main/res/values*/strings.xml`, removed `app/src/main/res/values-en/strings.xml`
- `.gitignore`, removed `.kotlin/errors/*.log`
- `app/src/main/java/com/shohlabs/langlearn/domain/model/DiagnosticPlacementEngine.kt` (reported
  band fix; this one was already in commit `66afb34`)

iOS:

- `TajikDictionary/Features/Reader/ReaderView.swift`
- `TajikDictionary/Features/Reader/GradedReaderView.swift`
- `TajikDictionary/Domain/DiagnosticPlacementEngine.swift`
- `TajikDictionary/Features/Study/PlacementTestView.swift`
- `TajikDictionary/Features/Today/TodayView.swift`
- plus the earlier in-progress changes in `TajikDictionaryApp.swift`, `SearchView.swift`,
  `LearnView.swift`, `WordGameView.swift` and the concurrent responsive work.

## 6. Notes for the next maintainer

- The reader body's tap/double-tap resolution is annotation-based. If you change tokenization
  (for example to include apostrophes or hyphenated words), update the regex in both
  `BookProseReader`/`BookProseTextView` and re-check the tap mapping tests manually or add a
  small unit test for token ranges.
- `BookProseTextView` is a `UIViewRepresentable` in `ReaderView.swift` and is shared with
  `GradedReaderView.swift`. Keep the `fontScale` argument and the
  `singleTap.require(toFail: doubleTap)` line if you refactor it.
- The right fix for hint overflow is **line-limiting** the label/placeholder
  (`maxLines = 1`, `TextOverflow.Ellipsis`) or moving a long cue out of the floating label.
  Do not rely on auto-shrinking alone; translated strings (ru/tg/uz) are longer than English.
