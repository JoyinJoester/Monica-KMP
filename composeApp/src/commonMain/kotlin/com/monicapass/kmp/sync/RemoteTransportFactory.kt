package com.monicapass.kmp.sync

data class WebDavConnection(
    val endpoint: String,
    val username: String,
    val password: String,
)

data class OneDriveConnection(val accessToken: String)

interface RemoteTransportFactory {
    fun webDav(connection: WebDavConnection): RemoteObjectTransport
    fun oneDrive(connection: OneDriveConnection): RemoteObjectTransport
}

object UnavailableRemoteTransportFactory : RemoteTransportFactory {
    override fun webDav(connection: WebDavConnection): RemoteObjectTransport = error("WebDAV is unavailable")
    override fun oneDrive(connection: OneDriveConnection): RemoteObjectTransport = error("OneDrive is unavailable")
}
