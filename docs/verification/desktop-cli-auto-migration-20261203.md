# Automatic legacy CLI discovery and migration — 2026-12-03

Base: `d2e833b510d51b3ceefe7fedf970b833f8e7d685`.

## Problem and change

A Windows installation in a custom directory was present on PATH but the desktop
reported that no old CLI existed. On this JDK, `System.getenv()` returns a
case-sensitive map containing `Path`, while `System.getenv("PATH")` is
case-insensitive. The former discovery code read the map using the literal `PATH`.
A local Java probe reproduced the mismatch without executing the legacy CLI.

Discovery now treats Windows environment keys case-insensitively and also reads
the current user/machine PATH from the registry. Refresh therefore finds an
installation added after the desktop started. It reads the old installer's
existing Start menu shortcut targets, supporting custom paths even without PATH.
Search entries are normalized, expanded, deduplicated and bounded; relative
entries are ignored. Unix environment names retain their normal case sensitivity.

Discovery does not run candidate executables or parse database contents. The
existing portable marker and path checks still apply, and KMP installations are
excluded. Shortcut reads do not save the shortcut. Each explicit refresh reads
fresh OS hints. No whole-drive traversal is introduced.

The native settings page promotes the discovered installation's migration action.
The user supplies the original database credentials, then one action performs the
existing verified import, KMP CLI installation and desktop vault registration.
Retiring the old commands remains an explicit choice in the dialog. Manual file
selection and installation without migration remain available. Empty discovery
results no longer display an irrelevant skip-migration action.
Once migration and desktop registration succeed, the page hides the extra
registration action and the empty legacy-search notice. Registration failure
retains its retry action independently of whether CLI installation succeeded.

## Validation

| Check | Result |
| --- | --- |
| Final focused suite | 11 tests passed, zero failures/errors/skips: discovery 4, installation 3, activation 1, client access 1, UI flows 2 |
| Windows package | Created successfully; final combined invocation 88.069 seconds |
| Package integrity | 5,451 application classes match the build; 41,544 unique classes and zero duplicates; automatic discovery implementation present |
| Packaged smoke | Runtime, three CLI aliases, manifest hashes, DPAPI round trip and browser invalid-origin/locked-session rejection passed |
| Actual installed CLI | Packaged code found the custom installation, its portable configuration and three command aliases without launching them |
| Original user files | Executable/configuration metadata and the configuration checksum remain unchanged |
| Resources | English and both Chinese resource variants have the same 27 keys |

All 4,400 captured inputs other than this evolving verification report retain
their build-time hashes. Source/resource hashes and test totals are in the adjacent
JSON. Actual rendered discovery, credential/retry and completed-state screenshots
were inspected locally; images remain outside the committed repository.

The tests use synthetic vaults, an isolated owner session and private registry
keys. They exercise mixed-case environment names, quoted and expanded paths,
deduplication, updated registry PATH, read-only shortcut discovery, KMP exclusion,
wrong credentials, verified migration, optional retirement, registration and
existing activation rollback. A separate package probe checks the user's actual
installation path through read-only discovery; it does not migrate user data.

The first source-mode probe could not start because the trimmed runtime omits
`jdk.compiler`. The probe was compiled using the existing shared JDK and then
passed under the packaged runtime. This was a diagnostic-launch limitation, not
an application failure. Its original log is retained. All three test invocations
passed their 11 tests; the later runs verified the success-state refinements.

Windows is the tested platform. No Android build/device run, macOS/Linux native installation test or full
CLI command-compatibility rerun is claimed. The Rust migration engine and command
grammar are unchanged. This task does not restart the currently running user app.

## Storage

The existing D-drive checkout, build directories and shared Gradle/Cargo/JDK
caches are reused. Package and evidence output go directly to D. No duplicate
APK/mapping was identified for safe removal. Recent source, build, failure and
recovery artifacts remain protected; local storage records retain their locations
and the prior global budget audit.
