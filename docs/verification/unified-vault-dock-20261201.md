# KMP unified Vault Dock — 2026-12-01

The previously unreachable Vault destination is now a configurable Dock item. Preference version 4 adds it once to existing installations; later hiding and reordering survive reopening. Both the Dock and appearance settings use the localized Vault label without the old test-feature suffix.

## Behavior

- The aggregate uses all live, non-archived local password project rows (including special login types), authenticators/Steam codes, notes, wallet records and passkeys. Real credential projects share a row; identical titles and unrelated identities remain separate. Deleted and archived items keep their existing dedicated views.
- Search, type, favorites, uncategorized, category and source selection belong to the aggregate. Other pages' search and password filters cannot silently remove aggregate items. Search uses display metadata, not password, OTP-secret or note-body payloads.
- Native catalogs contribute one row per currently eligible native object. Bitwarden compound login capabilities do not create duplicate rows; filters use the primary native object type. MDBX includes all live schema-1 objects, including API tokens/other types, through the existing bounded folder walk. Unsupported schemas remain managed by the original provider UI.
- KeePass overview eligibility excludes recycled, expired, search-disabled and template entries, protected titles and title references. Bitwarden keeps existing account, snapshot and protected-cipher rules. Catalog results and clicks retain session/revision checks; locked or changed sources cannot publish stale rows. MDBX listing reads summaries only; reveal occurs on opening.
- Android V2 list styling is reused in the shared Compose page: folders first, letter sections, continuous rounded groups, type icons, title/subtitle, source, favorite marker and live local OTP preview. OTP preview honors the existing hide-code preference. Narrow windows use the same list and existing compact Dock/status treatment.
- Items open their existing owner/detail flow. A guarded return-to-Vault action preserves aggregate search/filters. Category/favorite location is also reflected in the desktop status breadcrumb. The obsolete duplicate V2 path bar was removed.

## Validation

Final combined Gradle invocation succeeded in **8m 57s**: `:composeApp:desktopTest`, `:composeApp:createDistributable`, `:composeApp:compileDebugKotlinAndroid`. All **49 tests passed**, with no errors or skips:

| Suite | Tests |
| --- | ---: |
| LocalNavigationPolicyTest | 9 |
| NavigationSettingsMigrationTest | 2 |
| UnifiedVaultItemsTest | 4 |
| DesktopDockInteractionTest | 14 |
| UnifiedVaultInteractionTest | 4 |
| WorkspaceStatusInteractionTest | 13 |
| NativeItemCatalogTest | 3 |

Coverage includes independent filters, real project identity, same-ID source separation, special-login activation, note/authenticator/wallet/passkey details and return, resize, category breadcrumb, hidden OTP, lock revocation, Dock drag/hide/last-entry guard/cold restore, status/editor regressions, real synthetic KDBX aggregate open/return/protected-title exclusion, and real MDBX summary-only enumeration plus revision/lock rejection. Bitwarden tests cover primary-object classification and existing protected/trashed exclusions.

Actual Compose screenshots were inspected at 1180px (English/Chinese) and 390px with 1.5 font scale. The same-letter fixture verifies joined first/last row shapes. Screenshots remain in the ignored local design directory and are not committed.

The packaged desktop JAR matches the compiled JAR byte for byte. SHA256: `c70b6199407d59e9b54136d31526febeae10a24123f6abfab544bc52b0ca2ed9` (35,155,123 bytes). The accompanying JSON contains the frozen source hashes and suite results.

## Earlier attempts and limits

Round 1 compiled production desktop code but failed test compilation on two `waitUntil` argument positions. Round 2 passed 45/49; two old Dock assertions omitted the new destination and two new assertions queried merged child semantics. Round 3 passed 48/49; a text-only click matched both search input and row. Round 4 scoped the click to the list and passed the entire set. Original logs/XML and each source manifest remain under `D:/MonicaEvidence/20261201-kmp-vault-dock`. Production sources were unchanged after round 2.

This is synthetic desktop UI/provider validation and Android shared-source compilation. It does not claim Android-device/OEM, macOS/Linux runtime, live Bitwarden server, release/R8 or packaged-launch testing. External aggregation covers the currently retained eligible sessions; it does not add simultaneous opening of every saved connection. Protected/locked sources retain their existing unlock and native-management entry points. No user vault data was read or changed.

The existing D-drive checkout and dependency caches were reused. Final pre-commit task records are small; evidence plus the Windows image is approximately 259 MiB and the shared checkout approximately 1.21 GiB. No obsolete APK/mapping was produced or found for safe reclamation. Recent build directories, prior failures and recovery materials are retained under the seven-day policy. No APK or installer is delivered.
