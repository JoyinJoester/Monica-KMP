# Portable Passkey engine — 2026-11-18

KMP now has a real software ES256 registration/assertion engine. Only Monica-KMP and local task evidence were changed; original Android, F-Droid and the existing browser extension were read-only. No real accounts/vaults, foreground input, native Hello prompt, commit, push, release or installer delivery was used.

SOFTWARE_ES256_V1 explicitly stores PKCS8 private material and SPKI public material inside the authenticated encrypted vault snapshot. It does not reinterpret foreign aliases or claim hardware protection. P-256 parameters/scalar bounds/canonical DER and actual signature correspondence are validated before ordinary save, credential commit and portable import. Software credentials are backup eligible, initially not backed up, and use a zero signature counter for safety across copies. Exchange backup-state tracking remains part of later interoperability work.

Pending operations retain immutable parsed requests and public candidate summaries/fingerprints, never a captured credential/private string. Each token binds the validated site, adapter-supplied caller identity/liveness, generation, monotonic deadline and selected account. Explicit confirmation and successful password unwrap matching the active session's MDK are required. The worker transaction rechecks records, serializes statistics, checks cancellation/generation/liveness before writing and returning, and publishes once after persistence. Observed external file replacement invalidates the old session. The optimistic file check does not provide atomic arbitration against arbitrary filesystem writers after the check; VaultStorage has no cross-process conditional-write contract.

Generated none attestation contains the original RP/challenge/user, P-256 COSE public coordinates and honest UP/UV/BE/BS flags. Assertions sign exactly authenticatorData plus SHA256 of the returned clientDataJSON. Required roaming authenticators are rejected instead of silently replaced; explicit residentKey takes precedence over the legacy flag. The current engine accepts its own assembled clientDataJSON contract, not Android's externally supplied clientDataHash contract.

Validation evidence is in `.codex-tasks/20261118-kmp-credential-product/tasks/key-engine/raw/`:

- target01: 35/35 passed, 1919 frozen paths unchanged; 2m41s build.
- cancel-before01: intentional 1/1 failure reproduced delivery after coroutine cancellation during signing; original source hashes/log/XML retained, 58s build.
- target02: 39/39 passed with unchanged cancellation assertion, 1919 paths unchanged; 2m34s build.
- target03: 41/41 passed, including actual temporary-file encrypted cold-service read/signing and replacement-during-signing preservation; 1919 paths unchanged, 2m45s build.
- full01: 194 suites, 1125 tests, zero failures/errors/skips; 1919 frozen source/config paths unchanged. Desktop regression, Windows distribution and KMP Android compilation succeeded in 7m25s. 218 distribution files hashed. Includes the final invalid save/import preservation and valid private-material import/sign roundtrip.

The tests use an independent BouncyCastle verifier, a test-only independent CBOR decoder and direct client-data/RP/user checks, with signature tampering, cold reads, wrong password, exclusions, selected edit/delete, concurrent requests, replay, expiry/navigation/session changes, generation/signing/coroutine cancellation, pre/post/unknown commits and late publication. A possibly committed key is retained and usable after explicit cold reopening. Managed-memory strings/provider internals are not claimed to be physically erased; owned byte buffers are cleared and model logging redacts private material.

This accepts the engine child, not the commercial product. Actual Compose confirmation, authenticated browser/native transport, Android DAL/caller verification and supplied-hash response semantics, Android Passkey archive mapping, configured native Hello and complete native/visual/release acceptance remain open. Existing unsafe provider/HTTP bridge stays disabled. Site relationship validation alone is not caller authentication.
