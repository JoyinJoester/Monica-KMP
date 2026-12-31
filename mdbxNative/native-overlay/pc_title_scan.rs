use super::*;

impl ObjectSummaryRepo {
    /// One ordered statement per scan window. Only matching metadata survives the scan.
    pub fn scan_titles(
        conn: &VaultConnection,
        collection: &str,
        object_type: Option<&ObjectTypeId>,
        deleted: bool,
        cursor: Option<&str>,
        text: &str,
    ) -> StorageResult<ObjectSummaryPage> {
        const WINDOW: usize = 3200;
        if text.is_empty() || text.chars().count() > 256 {
            return Err(StorageError::Validation("invalid object search bounds".into()));
        }
        let needle = text.to_lowercase();
        let scope = if deleted {
            ObjectSummaryQuery::CollectionDeleted
        } else {
            ObjectSummaryQuery::CollectionActive
        };
        let kind = object_type.map(ObjectTypeId::as_str);
        let position = cursor.map(|value| parse_cursor(value, scope, Some(collection), kind)).transpose()?;
        let mut stmt = conn.inner().prepare_cached(
            "SELECT entry_id, project_id, entry_type, length(title_ct),
                    CASE WHEN title_ct IS NULL OR length(title_ct) <= ?6 THEN title_ct END,
                    payload_schema_version, head_commit_id, deleted, updated_at
             FROM entries WHERE deleted = ?1 AND project_id = ?2
               AND (?3 IS NULL OR entry_type = ?3)
               AND (?4 IS NULL OR (updated_at, entry_id) < (?4, ?5))
             ORDER BY updated_at DESC, entry_id DESC LIMIT ?7",
        )?;
        let mut rows = stmt.query(rusqlite::params![
            deleted, collection, kind,
            position.as_ref().map(|p| p.updated_at.as_str()),
            position.as_ref().map(|p| p.object_id.as_str()),
            max_field_ciphertext_bytes(MAX_PRESENTATION_TITLE_BYTES) as i64,
            (WINDOW + 1) as i64,
        ])?;
        let mut items = Vec::new();
        let mut next_cursor = None;
        for scanned in 1..=WINDOW {
            let Some(row) = rows.next()? else { break };
            let raw = read_raw_summary(row)?;
            // Keep the existing 100-row page boundaries. Yield even on a long run
            // of misses so the caller can check cancellation and vault revision.
            let boundary = scanned % 100 == 0;
            let cursor = if boundary {
                Some(encode_cursor(&raw, scope, Some(collection), kind)?)
            } else {
                None
            };
            let item = decode_summary(conn, raw)?;
            if let Some(title) = item.title.as_deref() {
                if String::from_utf8_lossy(title).to_lowercase().contains(&needle) {
                    items.push(item);
                }
            }
            if boundary && (!items.is_empty() || scanned == WINDOW) {
                if rows.next()?.is_some() {
                    next_cursor = cursor;
                }
                break;
            }
        }
        Ok(ObjectSummaryPage { items, next_cursor })
    }
}
