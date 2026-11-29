# Native operation recovery checkpoint

This checkpoint completes the native core portion of stage A. The application integration, Android acceptance, formal performance matrix and final platform packaging remain separate stages. MDBX-2/schema17, KDF, version1.0.0/code1 and existing legacy APIs remain compatible.

Writes and snapshots use stable random operation IDs, native keyed intent proofs and encrypted identity journals. The journal contains recovery identity and receipt state, not credential drafts or attachment contents. Recovery inspects exact receipts and never automatically replays a business operation. Exact acknowledgment survives a lost response and interrupted cleanup; unknown results retain recovery material. No-op edits avoid new commits and recovery backups. Existing complete recovery copies, history and immutable encrypted blob reuse remain available.

Snapshot content, metadata, attachment relationships and receipt commit share the native transaction. Windows publication checks local NTFS identity and write-through durability; Linux checks directory synchronization, including retries after partially successful directory creation. Separate real processes exercise interruption and recovery. These checks do not establish physical power-loss tolerance.

## Validation

- `acceptance-a01`: 41 native methods passed before the final journal/receipt repairs; the affected portions were revalidated below. It also ran 19 desktop Steam methods, which are application evidence rather than native-module test credit.
- `repair-final01`: 10 native methods passed, including 18 real subprocess interruption/recovery scenarios covering create, edit with attachment and snapshot at six boundaries. Exact proof/commit acknowledgment, repeated acknowledgment, other pending preservation, source aliases and checked directory publication are covered by the remaining methods. All current native-module source hashes still match this frozen run.
- `linux-native01`: actual Linux x86_64 library built from 217 frozen inputs; 13 methods passed on ext4, including 18 subprocess scenarios. Generated bindings match the Windows generation after line-ending normalization. Current native inputs remain identical.
- `snapshot-private05`: one Rust test passed with cold reread, retained attachment content, exact receipt and no replay; the numeric payload value 9007199254740993 survives unchanged. Other scoped Rust regression and private request-proof evidence remains in the local checkpoint records.
- `compatibility02`: new private writes opened with the frozen previous JAR/native library; old history/content reads, incremental sync and a genuine new-ID write passed. The old API rejects same-ID replay of the new private operation. Legacy new-ID writes retain their earlier privacy limitations.

Latest Windows native JAR SHA256: `5a2815bfa630f76d2dcaea9b3060bf6437b71c8434241f92682443e67350a4ea`; DLL SHA256: `49a1867817382a9ea5103d6e0dbde425833aba6f3a9e46f7d568c2ea178fb480`.

Initial compile, heap, test-fixture and receipt-frontier failures are retained. The successful checkpoint is not described as an uninterrupted first-pass success. Synthetic Windows/Linux tests do not establish ARM64 hardware, OEM, macOS, iOS, release/R8, real user-vault or cloud-service acceptance.

This commit includes the previously uncommitted native gap-closure and complete-backup prerequisites on which the verified recovery implementation depends. Unrelated desktop tray/provider work is outside this checkpoint. Local raw evidence: `D:/MonicaEvidence/20261129-kmp-mdbx-integration/raw`; source freezes and test XML are retained there, with task metadata under `.codex-tasks/20261129-kmp-mdbx-integration`.
