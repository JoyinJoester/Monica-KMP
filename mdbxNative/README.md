# Native MDBX runtime for Monica KMP

The bundled tree is based on public `Monica-Pass/Mdbx` commit `f004673ef07a04c31702eaf1015e062f29730537`, with the preserved platform inputs and attributed KMP compatibility changes. `native/ANDROID_SOURCE_MANIFEST.json` currently verifies 210 normalized files; `BINARY_SOURCE_MANIFEST.json` independently verifies binary fixtures. This is a locally modified compatible runtime, not an unchanged upstream release. MDBX-2, schema 17, KDF and existing encrypted content formats remain unchanged.

The native overlay supplies causal revision guards, complete recovery copies and guarded snapshot operations. KMP also adds keyed private operation proofs and single-transaction snapshot receipts. Generated bindings and native libraries are built from the same verified tree. The runtime requires `mdbx-ffi-abi-v1`, schema 17 and the private-operation capabilities before use; it never falls back to an older write API silently. The LICENSE accompanies desktop libraries.

## Build and packaging

Desktop requires JDK 17, Rust/Cargo, platform linker tools, and `uniffi-bindgen 0.31.1`. Windows additionally uses PowerShell 7 and the MSVC toolchain. Run `gradlew :mdbxNative:test`, with an existing `-PmonicaMdbxTarget=<target-directory>` to reuse Cargo output. Builds use one Cargo worker. Linux/macOS use `build-native.py`; platform resources contain their own library and SHA-256. Desktop loads only the verified packaged library from a private temporary directory.

Android compiles the shared session/journal and gateway sources with its own runtime, filesystem durability implementation, and JNA Android AAR. `build-android.py` builds `arm64-v8a` and `x86_64` from the host-prepared verified source, using Android API 26 and 16 KiB maximum page alignment. Select the NDK with `-PmonicaAndroidNdk=<ndk-directory>`; Rust Android targets must already be installed. The APK includes per-ABI SHA-256 and source build metadata. It loads the installed ABI library after hash/capability checks, not a desktop DLL. UniFFI validates binding checksums. Compile/packaging support does not establish ARM64 device acceptance.

## Durable operation contract

Before dispatch, the authorized local vault encrypts a minimal operation identity journal: source/vault, random operation ID, original frontier, opaque native keyed proof, affected IDs, status and recovery location. It contains no persisted draft, password, attachment bytes or plaintext payload hash. Uncommitted drafts are not promised to survive process death. The keyed proof binds actual typed commands, attachments, limits and frontier; prepare and execution both verify it in native code.

States distinguish prepared, executing, committed, not applied and unknown. Reopening queries exact native receipts without executing another save. Missing receipts after dispatch remain unknown. New duplicate-risk actions require explicit one-use consent after review; they are never automatic replay. Confirming a terminal result checks its exact identity. A cleaned committed receipt can be reconciled again; absent NotApplied records are not treated as proof of nonexecution. Lock and background revocation reject late results, while an already entered native transaction may finish and require recovery.

Journal files are authenticated and atomically published after file sync. Linux/Android synchronize namespace ancestry and directory entries; Windows requires local NTFS and write-through renames. Existing directory names are reconfirmed after interrupted initialization. Unsupported or unreadable recovery state fails closed and retains evidence. These are OS persistence contracts and process-failure tests, not physical power-loss certification.

Every modifying operation retains an independent recovery point. Immutable encrypted blob deduplication already existed before this integration; database copies and reference scans still cost time. No-op writes skip business commits and recovery copies. Attachment writes remain bounded ByteArray operations (64 MiB per accepted batch), not end-to-end streaming.

## Complete copies and platform boundaries

A complete export contains database, manifest and referenced encrypted `.blobs`, including retained snapshot content. The shared ZIP transport limits total expanded content to 512 MiB and 10,000 files and rejects path traversal. Native restore validates the complete set before publishing a new destination. A connection-path backup alone is not an MDBX backup.

Desktop can open a native database or stage a complete ZIP into a newly selected destination, then authenticate/validate it. Android imports SAF sources into an authoritative private working copy and exports a new complete version; it does not overwrite or synchronize the source URI. Local saves and exports are separate states. MDBX cloud transport/merge UI and Android system Passkey-provider integration are not introduced here. Native Passkey records may be retained without claiming system credential-provider support.

Legacy clients can read compatible new content/history and existing incremental synchronization formats. Their old same-ID replay API rejects new private operations; genuinely new legacy actions retain their original privacy characteristics. No old history is rewritten. Platform verification and performance limits belong in the dated integration report; Windows results do not establish Android, Linux UI, macOS or iOS acceptance.
