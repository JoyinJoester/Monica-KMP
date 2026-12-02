//! Local, unlocked database browsing. Never exposed by MCP or cached on disk.
use crate::config::ConfigStore;
use crate::error::{GatewayError, Result};
use crate::vault::Vault;
use mdbx_storage::repo::{CollectionSummaryRepo, ObjectSummaryRepo};
use serde::Serialize;

#[derive(Clone, Default, Serialize)]
pub struct Library {
    pub categories: Vec<Category>,
    pub entries: Vec<Entry>,
}
#[derive(Clone, Debug, Serialize)]
pub struct Category {
    pub id: String,
    pub parent: Option<String>,
    pub title: String,
}
#[derive(Clone, Serialize)]
pub struct Entry {
    pub id: String,
    pub category: String,
    pub title: String,
    pub kind: String,
}

impl Vault {
    pub fn library(&self) -> Result<Library> {
        let connection = self
            .runtime
            .read()
            .map_err(|_| GatewayError::StateUnavailable)?;
        if connection.keyring().is_none() || connection.active_session().is_none() {
            return Err(GatewayError::UnlockRequired);
        }
        let mut library = Library::default();
        let mut cursor = None;
        loop {
            let page = CollectionSummaryRepo::list_active(&connection, 100, cursor.as_deref())
                .map_err(|_| GatewayError::InvalidVault)?;
            for category in page.items {
                if library.categories.len() >= 2048 {
                    return Err(GatewayError::InvalidVault);
                }
                library.categories.push(Category {
                    id: category.collection_id.clone(),
                    parent: category.group_id,
                    title: String::from_utf8_lossy(&category.title).into_owned(),
                });
                let mut entries_cursor = None;
                loop {
                    let entries = ObjectSummaryRepo::list(
                        &connection,
                        &category.collection_id,
                        None,
                        100,
                        entries_cursor.as_deref(),
                    )
                    .map_err(|_| GatewayError::InvalidVault)?;
                    for entry in entries.items {
                        if library.entries.len() >= 20000 {
                            return Err(GatewayError::InvalidVault);
                        }
                        library.entries.push(Entry {
                            id: entry.object_id,
                            category: category.collection_id.clone(),
                            title: String::from_utf8_lossy(&entry.title.unwrap_or_default())
                                .into_owned(),
                            kind: entry.object_type_id.to_string(),
                        });
                    }
                    entries_cursor = entries.next_cursor;
                    if entries_cursor.is_none() {
                        break;
                    }
                }
            }
            cursor = page.next_cursor;
            if cursor.is_none() {
                break;
            }
        }
        library.categories.sort_by_key(|c| c.title.to_lowercase());
        library.entries.sort_by_key(|e| e.title.to_lowercase());
        Ok(library)
    }
}
pub fn read(
    store: &ConfigStore,
    password: &(impl crate::credentials::VaultPassword + ?Sized),
) -> Result<Library> {
    let _guard = store.acquire_broker_lock()?;
    let vault = Vault::open(&store.load()?.vault, password)?;
    let result = vault.library();
    vault.lock()?;
    result
}
