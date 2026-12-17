# Historical Room schemas used by host tests

Gradle `:app:kspDebugKotlin` exports only the Room version in the checked-out source. These two immutable exports let a clean checkout verify historical migrations instead of relying on locally accumulated generated files.

| Fixture | Android source commit | Room identity hash | SHA-256 |
|---|---|---|---|
| 5.json | `89cf3b02be1fedcabf3cfe1590ded5b9f43d0782` | `e55dd6539c66c9694940e6206bbee8e1` | `e82f7660fc0739d9127d006716b23ad6eea2de9af9b29320c7978e8670eb776d` |
| 7.json | `4aa63c17af527b7884910830f5f46b75b7a2ce7a` | `90c5b80c97dd3c880f0af872cc92bdcd` | `ca12c29d3c627ddc7565697561488f3ab63f633ea0683491c9f6e0be8d897940` |

Generate in separate checkouts of the pinned commits and copy the exact output bytes into `app/schemas/com.shohlabs.langlearn.data.user.UserDatabase/`. The version 5 compiler originally exported under the old `tj.tajikdictionary` package; only the destination directory changes. Do not regenerate historic expectations from the current migration code. The current generated schema remains ignored. Verify with `./gradlew :app:testDebugUnitTest`.
