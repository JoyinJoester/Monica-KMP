# Desktop workspace recovery checkpoint

Stage A now connects the native journal to the desktop application and shared workspace. A confirmed native save closes the editor before fallible refresh. Lost acknowledgment responses and repeated refresh failures remain visibly saved with maintenance pending; successful refresh clears that association. Unknown operations retain their evidence, are never automatically replayed, and require explicit one-use duplicate-risk consent for a new action. Lock and foreground generation changes revoke late selection and plaintext publication.

The shared gateway preserves native object, attachment, snapshot and token metadata behavior. Complete ZIP export/import includes the database, encrypted blobs and retained snapshot material. Import validates the password and stages an independent destination while preserving its source archive. This is local complete-backup transport; cloud synchronization and conflict merging are not enabled.

Card-face image selection recognizes PNG/JPEG/WebP signatures, validates bounded complete containers through the existing image decoder, and preserves the draft on invalid input or cancellation. The editor shows a controlled error and clears rejected bytes. Strings use all six existing MDBX resource configurations.

## Verification

- `repair-final01`: real native/gateway lost-ACK, exact receipt and repeated-refresh checks; 10 native and 5 desktop methods passed, driver733.344s, no input drift.
- `picker-lifecycle05/06`: 20 distinct desktop methods passed. The first batch was19/20 because its new screen selector matched two nodes; the corrected method alone passed in06. These include complete-package, snapshot, token, Steam and selection-lease behavior.
- `image-lifecycle07`: 12/13 desktop methods passed, including seven durable-workspace methods and independent child-editor selection cancellation on lock. The card fixture failed before image selection and was not counted as a pass.
- `wallet-final12`: the actual card-face workflow passed after fixture repairs. It exercises invalid image error display and byte clearing, cancellation, valid PNG crop/confirmation, metadata and retained draft title, with no premature native write. Earlier empty-root, fixed-button scroll and ambiguous Confirm-selector failures remain retained. Driver160.778s, one method, unchanged frozen inputs.
- `windows-package01`: two complete-backup tests passed using the final distributable's Java runtime and production JARs, rather than IDE production classes. It verifies packaged class origins,7731 Compose classes,812 native classes and the native DLL hash. JUnit10.598s, driver11.834s; distribution206329888 bytes. This does not establish a visible Windows window acceptance test.
- `compatibility02`: final native JAR passed the old-reader/history/content/incremental-sync compatibility probe.

Desktop jar SHA256: `887e6aa3b33ca141e400ce32f9559a2092a0731135b53a2d5aee9b42233e3772`. Native-core provenance is recorded in `kmp-mdbx-native-core-20261129.md`. Current shared/desktop source hashes match the wallet-final12 freeze; only the desktop source-set wiring is included in this stage's Gradle change. Android-specific wiring remains in the following platform stage.

The evidence uses synthetic local data. Android Owner path and lifecycle validation, the formal performance matrix and Linux distributable checks remain open. The package includes existing unrelated working-tree features, whose changes are not included in this scoped stage commit; this checkpoint attributes only the listed MDBX behavior. Full raw logs and source freezes remain under `D:/MonicaEvidence/20261129-kmp-mdbx-integration/raw`.
