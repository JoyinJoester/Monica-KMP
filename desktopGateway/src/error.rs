use serde::{Deserialize, Serialize};

pub type Result<T> = std::result::Result<T, GatewayError>;

/// Errors crossing either broker or MCP boundaries contain only fixed messages.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, thiserror::Error)]
#[serde(rename_all = "snake_case")]
pub enum GatewayError {
    #[error("The request is invalid or contains unsupported fields.")]
    InvalidRequest,
    #[error(
        "The public note must be plain text of at most 1024 UTF-8 bytes, without control characters."
    )]
    InvalidNote,
    #[error(
        "The database name must be plain text of at most 1024 UTF-8 bytes, without control characters."
    )]
    InvalidDatabaseName,
    #[error(
        "AI-visible fields contain a credential or vault password. Remove the secret from the name, note or other public fields."
    )]
    SensitiveMetadata,
    #[error(
        "This grant allows multiple repositories. Specify an exact repository from the connection catalog."
    )]
    RepositoryRequired,
    #[error("The configuration is invalid. Check the local configuration file.")]
    InvalidConfig,
    #[error(
        "Unsupported Monica desktop protocol. Copy a new client configuration from Monica desktop settings."
    )]
    DesktopProtocolMismatch,
    #[error(
        "This desktop grant cannot be read by this user. Reauthorize in Monica after checking system secret storage."
    )]
    DesktopGrantUnavailable,
    #[error(
        "The configuration, vault, connection, grant or output file already exists. Use a new name."
    )]
    AlreadyExists,
    #[error("The requested local configuration, connection or grant does not exist.")]
    NotFound,
    #[error(
        "This object type, payload version or schema has no compatible writer here. Inspect it in the human-only viewer; the object was not changed."
    )]
    ObjectReadOnly,
    #[error(
        "The object changed after it was read. Reload it before editing; no changes were saved."
    )]
    ObjectChanged,
    #[error("This object's payload exceeds the viewer limit. It was not truncated or changed.")]
    ObjectPayloadTooLarge,
    #[error("The new password must not be empty or whitespace-only, and both entries must match.")]
    PasswordRequirements,
    #[error("The configured loopback port is unavailable. Check for another running broker.")]
    ListenUnavailable,
    #[error(
        "The vault is busy. Lock the broker and wait for it to stop before managing or syncing the vault."
    )]
    BrokerAlreadyRunning,
    #[error("Open Client access in Monica desktop settings and start the selected grant.")]
    BrokerUnavailable,
    #[error("The gateway capability is invalid, expired or revoked.")]
    Unauthorized,
    #[error(
        "This grant expired or reached its call limit. Create a new grant in Monica desktop settings and update the client configuration."
    )]
    ReauthorizationRequired,
    #[error("This operation or repository is not permitted by the grant.")]
    PermissionDenied,
    #[error(
        "A person reviewed this call and refused it. Do not retry it or reformulate it; tell the human what you were trying to do and wait for instructions."
    )]
    ApprovalDenied,
    #[error("The approval window has closed.")]
    ApprovalTimeout,
    #[error("Unlock the proxy vault in Monica desktop settings.")]
    UnlockRequired,
    #[error("The credential is unavailable or does not match the configured service.")]
    CredentialUnavailable,
    #[error("Local state could not be read or safely written.")]
    StateUnavailable,
    #[error(
        "Connect a repository or choose a model vault in Monica desktop settings."
    )]
    SetupRequired,
    #[error("The grant has reached its request limit. Try again later.")]
    RateLimited,
    #[error(
        "The broker stayed busy with other calls for too long, so this call was not sent. Wait a moment, then retry the same call with the same arguments."
    )]
    BrokerBusy,
    #[error("The upstream service could not be reached.")]
    UpstreamUnavailable,
    #[error("The upstream service rejected the request. Check the account permissions.")]
    UpstreamRejected,
    #[error("An upstream redirect was blocked.")]
    RedirectBlocked,
    #[error("The upstream response exceeded the supported limit.")]
    ResponseTooLarge,
    #[error("The response failed the credential disclosure check.")]
    ResponseBlocked,
    #[error("The write outcome is unknown. Inspect the repository before making a new request.")]
    WriteOutcomeUnknown,
    #[error("The downloaded file is not a supported MDBX vault or its integrity check failed.")]
    InvalidVault,
    #[error(
        "This file could not be read as an MDBX vault, or its header failed the read-only integrity check. The file itself was not modified."
    )]
    VaultFileUnreadable,
    #[error(
        "This vault uses an incompatible unlock schema, such as legacy Android MDBX-1. Keep the original file and use a native MDBX3 vault."
    )]
    VaultSchemaUnsupported,
    #[error("blob_unavailable")]
    BlobUnavailable,
    #[error(
        "This vault has too many or ambiguous gateway connections. Resolve them in Monica before importing."
    )]
    VaultConnectionsInvalid,
    #[error("Client access does not support Glitter databases.")]
    GlitterUnavailable,
}

impl GatewayError {
    pub fn response(self) -> serde_json::Value {
        let mut data = serde_json::json!({"code": self, "message": self.to_string()});
        match self {
            Self::DesktopProtocolMismatch => {
                data["recovery"] = serde_json::json!({"retry":"use_desktop_client"})
            }
            Self::DesktopGrantUnavailable => {
                data["recovery"] = serde_json::json!({"retry":"renew_desktop_grant"})
            }
            _ => {}
        }
        serde_json::json!({"ok":false,"error":data})
    }
}
