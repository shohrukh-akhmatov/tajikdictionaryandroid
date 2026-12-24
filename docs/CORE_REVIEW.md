# Jahon Android core review · 22 December 2026

This review uses [product vision v2.3, §§0 and 21](../shared/spec/PRODUCT_VISION_AND_FEATURE_SPEC.md) at shared commit `9656f65212dc778c9e5cb7b3a69113a3377cc7c6`. It covers the merged Android implementation and its packaged dictionary. iOS behavior and deployed referral services require separate acceptance runs.

## Branch integration

Android `main` includes `develop` and the six `zabono` packet tips through `zabono/combined-develop-candidate`. The packet branch predates the zero-currency policy. Its graph was merged while the current application remained authoritative. Compatible recall and delayed-transfer models and tests were brought forward. The old coin wallet, private Debug preview, and unapproved Today lesson wiring were excluded. This is a deliberate content resolution, not a claim that every packet feature is live.

The merged app keeps a strict saved-word snapshot and profile boundary, local study progress, free hints, and disabled live referral granting. `ReferralWireService` has no production provider. The current Play Billing switch remains disabled until there is a merchant account.

## The 25 core acceptance checks

**Two data checks verified, 19 partial, four open.** Verified refers to the artifacts checked here. Partial means an automated test or code path covers only part of the product behavior. Open means a required user flow or live service is missing. No two-platform release sign-off follows from these results.

| §21 | Check | Finding | Evidence and remaining work |
|---:|---|---|---|
| 1 | Accountless directions | Partial | `BundledDictionarySearchTest` covers pair search and local practice. Repeat all ten directions from a clean, offline installation. |
| 2 | Offline spelling | Partial | Normalization and shared golden search tests pass. Measure the 50 ms p95 target on a low-memory device. |
| 3 | Separate meanings | Partial | `SenseOrderRegressionTest` and dictionary tests cover ordered senses and homographs. Verify the rendered entry groups across pairs. |
| 4 | Inspect and save | Partial | Entry detail save boundaries and the bundled fresh-save test cover local persistence. Exercise the one-action path on a device. |
| 5 | Restart and updates | Partial | `SavedWordSnapshotTest` and qualified saved selection protect identity. Test a real dictionary content replacement with intact sense and review history. |
| 6 | Recognition and recall | Partial | `WordGameEngineTest` and the local practice tests cover both exercise types. Verify the complete saved-word UI session. |
| 7 | Accepted alternatives | Partial | Typed and cloze acceptance tests cover configured answers. Check sense-specific alternatives in the UI on both platforms. |
| 8 | Scheduling | Partial | `FsrsSchedulerTest` and shared vectors cover deterministic FSRS behavior. Replay the same sequences on iOS. |
| 9 | Skill distinction | Partial | `UnaidedRecallEvidenceTest` distinguishes typed production, assisted attempts and recognition. Word builder uses assisted grading. Check mixed-session profile totals. |
| 10 | Short session | Partial | Word Game tests cover answer feedback and summary values. Confirm that a learner understands the on-device summary. |
| 11 | No account | Partial | Local lookup, save and study paths are covered by unit tests. Repeat a cold install without connectivity or credentials. |
| 12 | Accessibility | Open | Screen semantics and labels exist. Complete the core flows with TalkBack, large text and keyboard focus. |
| 13 | Shared database | Verified | The built Android debug APK and iOS app contain the same pinned dictionary bytes. SQLite integrity and foreign keys pass. |
| 14 | Rebuild | Verified | The pinned builder recreates all 13 tables and 20 indexes. Rows match after excluding build time and normalizing source path separators. |
| 15 | Interruptions | Partial | Practice receipt replay, missed-day handling and local lesson models have tests. Exercise interrupted backup and sync across profiles. |
| 16 | Separate visits | Partial | The referral wire has no production provider, so a link cannot grant a benefit here. Verify visit tracking on a deployed service. |
| 17 | Single inviter | Partial | The strict wire parser rejects invalid statuses and repeat grants. Verify real first-install attribution and competing inviters. |
| 18 | Upfront terms | Partial | Consent tests reject missing terms and child profiles. Show both participants the exact benefit, deadline and caps before enabling live sharing. |
| 19 | Atomic grants | Open | Client parsing is strict. A deployed transactional authority must pass concurrent retry and failure-between-recipients tests. |
| 20 | Status and support | Open | Wire states are represented. Both participants still need a live status, expiry and support route. |
| 21 | Local benefit | Partial | `PracticeMilestonesTest` covers three days, 50 items, restart, replay and 24-hour expiry. Verify ad suppression in the offline UI. |
| 22 | Free assistance | Partial | Progressive-hint and Word Game tests cover three free tiers and `.hard` scheduling for assisted correct answers. Check explanations in each exercise. |
| 23 | Essential access | Partial | Study access tests cover free local practice. Repeat the complete UI flow with expired trial, no ads and no referral. |
| 24 | Household fairness | Open | Client consent and duplicate guards exist. Test separate legitimate household installations against the deployed authority. |
| 25 | Immutable dictionary | Partial | The packaged dictionary is read-only and matches the pinned SHA-256. Repeat checksum checks through live grant, reversal, export and deletion. |

## Verification

`./gradlew :app:testDebugUnitTest :app:assembleDebug --offline --no-daemon` passed on this checkout with 515 tests, zero failures and zero skips. The Android debug APK passed [the shared data verification script](../tools/verify_core_dictionary.py) against the pinned source. The dictionary SHA-256 is `5b41eb6be5eeb6c3210c2c48bbe0f2e890c1f6301b13da57f946d6086c8e4303`. The current tree also includes duel and cloud configuration edits. Their local tests pass, while a deployed Firebase duel service has not been exercised here.

The lesson models test immutable first responses and a separate seven-day transfer. They do not expose an approved Today lesson. The referral authority candidate in the data repository has seven simulated tests, but it is not deployed or connected to this app.
