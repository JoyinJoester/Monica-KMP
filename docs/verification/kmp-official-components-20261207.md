# Official components and desktop layout — 2026-12-07

The preceding desktop design used hand-built interaction states for controls that Material 3 already supplies, and gave navigation and secondary settings too much space. This change uses the existing Material 3 Expressive dependency more directly and improves the layout of representative desktop workflows.

## Changes

- Centered filters use official `FilterChip`, `TextField` and icon buttons instead of custom hover/press/focus painting. Redundant nested group cards and the duplicate quick-filter heading are removed. Checkbox/radio semantics, arrow-key navigation, search, editing and modal blur remain available.
- The Dock uses `WideNavigationRailItem` with its official selection indicator. Destination ordering, visibility and the fixed settings anchor are retained.
- Desktop page headers use `TopAppBar`. Desktop search retains text selection reconciliation, Ctrl+F, submit, clear and close actions.
- Settings uses `NavigationDrawerItem` and a preferred 340dp directory pane. Screenshot Protection opens a detail page; navigation alone does not write preferences. Nested Back navigation remains available without a redundant Back button on the first split-view detail.
- The generator gives options more space and keeps common length/character controls visible. Advanced password rules can be collapsed without losing their values. The result uses the theme's extra-large shape and a font-scale-aware viewport.
- External database maintenance uses `HorizontalFloatingToolbar` with horizontal mouse-wheel scrolling. Its title occupies the component's `leadingContent` slot so the upstream balanced-padding calculation does not inflate the toolbar and obscure protected actions.
- Reduced-motion help text describes desktop behavior in English, Simplified Chinese and Traditional Chinese.

No dependency upgrades, provider data-model changes or new Adaptive scaffold were introduced. Existing stable pane composition is retained.

## Verification

Initial preview: 42 passing tests. Broader verify01: 118/120 passed; two protected Bitwarden confirmation tests failed while the initial toolbar consumed excessive vertical space. The only subsequent production changes are the toolbar title slot and generator result shape/height; the final rerun includes all affected provider and generator suites. Package01 compiled production code but failed test compilation because the new assertions used a nonexistent `DpRect.height` member. The assertions now compare `bottom - top`; their limits and scenarios are unchanged. Failed build and initial failed test evidence are retained.

The final package02 run passed all 38 tests in the five affected provider, MDBX and generator suites, with no failures or skips, and Windows `:composeApp:createDistributable` succeeded in 235.728 seconds. Across verify01 and package02, all **120 distinct tests** now have passing results. This is a combined result, not a single all-green 120-test invocation. SHA256 manifests confirm all other production changes are identical to the broader verify01 run; package02 exercised both subsequently changed production components.

Coverage includes keyboard and filter behavior, Dock ordering, stable window resizing, settings persistence and navigation, status-bar paths, actual encrypted synthetic KeePass/MDBX workflows, synthetic Bitwarden confirmation and cancellation, generator options, and 1.5 text scale. New bounds checks verify the database toolbar remains at most 96dp tall, its final action is reachable, and a 20-character generated value fits its large-text viewport.

Actual Compose screenshots were reviewed, including desktop filters, settings directory/detail, the Dock, generator and native database workspaces. The local gallery contains 11 verified image references. Screenshots and synthetic fixtures stay outside Git.

This is Windows desktop verification with synthetic data. It does not claim macOS/Linux/Android runtime coverage, real cloud authorization, or whole-application performance benchmarking.

## Evidence and storage

Local evidence: `D:/MonicaEvidence/20261207-kmp-official-ui/`. Build logs, test XML, input SHA256 manifests, prior failed checks and the local screenshot gallery are retained. Builds reuse the existing D: checkout, Gradle/Cargo caches and native targets without a clean build or full repository copy. No duplicate APK or R8 mapping was generated; recent build and diagnostic artifacts remain protected. The single current Windows distribution occupies approximately 295 MiB in the evidence directory. No extra user-facing application instance was launched.
