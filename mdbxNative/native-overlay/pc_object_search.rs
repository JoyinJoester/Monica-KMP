use super::*;

#[uniffi::export]
impl MdbxVault {
    pub fn search_object_summaries(
        &self,
        query: String,
        collection_id: String,
        object_type_id: Option<String>,
        deleted: bool,
        cursor: Option<String>,
    ) -> Result<MdbxObjectSummaryPage, MdbxFfiError> {
        let object_type = parse_optional_object_type_id(object_type_id)?;
        let conn = self.conn.lock().map_err(MdbxFfiError::from)?;
        let page = ObjectSummaryRepo::scan_titles(
            &conn, &collection_id, object_type.as_ref(), deleted, cursor.as_deref(), &query,
        )?;
        Ok(MdbxObjectSummaryPage {
            items: page.items.into_iter().map(object_summary_from_core).collect(),
            next_cursor: page.next_cursor,
        })
    }
}
