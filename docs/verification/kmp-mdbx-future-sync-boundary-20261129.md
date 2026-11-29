# Future MDBX 4 integration boundary

This task preserves MDBX-2/schema17 and the current compatible API. Full encrypted backup transport, private local commits and multi-client native merge are separate operations. WebDAV/OneDrive are potential transports; their success responses alone cannot confirm native merge or safe source replacement.

A later v4 implementation should negotiate the minimum reader/writer schema, native runtime capability IDs, supported object/extension schemas, operation-receipt behavior and streaming blob support before writes. Unknown critical extensions must remain read-only, without lossy projection or implicit upgrade.

Define a complete immutable checkpoint manifest with vault/branch/frontier identities, exact encrypted object/blob digests and retained-history references. Signed/authenticated incremental segments reference their base checkpoint and required blob set. The recovery manifest needs enough material to validate the last confirmed operation independently; pruning requires proof that no live branch, snapshot, pending operation or synchronization peer still references each segment/blob.

Remote publication should upload immutable content first, validate the complete set, then compare-and-swap only the small head/manifest pointer using the provider's ETag/version token. A failed CAS creates a conflict/fork requiring native frontier-aware reconciliation. A preflight GET followed by unconditioned overwrite is not CAS. Providers without conditional publication should expose new-version export and manual selection instead of implicit last-writer-wins.

Keep a transport journal separate from the local native operation journal: distinguish local commit, upload complete, head publication confirmed, remote result unknown and peer acknowledgment. After timeout, verify exact remote version/content before retry; do not replay native business writes to retry transport. Preserve local data on token expiration, permissions loss, deleted source and unavailable cloud accounts. Cancellation/lock revokes UI results and new transport work while preserving durable recovery records.

Validate two-client divergent edits, retained histories/blobs, missing or corrupt immutable content, late old-client writes, CAS failure, process death before/after publication, full independent recovery, and bounded streaming memory. Only then enable a product sync entry. This is future design context, not implemented v4 or cloud functionality in the current task.
