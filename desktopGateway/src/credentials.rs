//! Explicit per-operation vault factors. No global state, persisted key bytes or hardware claims.
use std::path::Path;

use zeroize::Zeroizing;

/// Existing password-only callers remain valid for legacy modes. A second factor is never
/// silently discarded: the native engine must authenticate the supplied combination.
pub trait VaultPassword: AsRef<str> + Sync {
    fn security_key(&self) -> Option<&[u8]> {
        None
    }
    /// A human management session may pin authorization to one native vault.
    /// Recheck inside open, including when another process switches the config.
    fn expected_vault_id(&self) -> Option<&str> {
        None
    }
    fn expected_vault_path(&self) -> Option<&Path> {
        None
    }
}

impl VaultPassword for str {}
impl VaultPassword for String {}
impl VaultPassword for Zeroizing<String> {}

/// Secret-bearing input deliberately has no Debug or Serialize implementation.
#[derive(Clone)]
pub struct VaultCredentials {
    password: Zeroizing<String>,
    security_key: Option<Zeroizing<Vec<u8>>>,
}

impl From<Zeroizing<String>> for VaultCredentials {
    fn from(password: Zeroizing<String>) -> Self {
        Self {
            password,
            security_key: None,
        }
    }
}

impl AsRef<str> for VaultCredentials {
    fn as_ref(&self) -> &str {
        &self.password
    }
}

impl std::ops::Deref for VaultCredentials {
    type Target = str;
    fn deref(&self) -> &str {
        &self.password
    }
}

impl VaultPassword for VaultCredentials {
    fn security_key(&self) -> Option<&[u8]> {
        self.security_key.as_deref().map(Vec::as_slice)
    }
}
