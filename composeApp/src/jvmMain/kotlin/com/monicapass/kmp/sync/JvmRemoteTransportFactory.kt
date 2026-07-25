package com.monicapass.kmp.sync

class JvmRemoteTransportFactory : RemoteTransportFactory {
    override fun webDav(connection: WebDavConnection): RemoteObjectTransport =
        WebDavRemoteObjectTransport(
            baseUrl = connection.endpoint,
            authorization = basicAuthorization(connection.username, connection.password),
        )

    override fun oneDrive(connection: OneDriveConnection): RemoteObjectTransport =
        OneDriveRemoteObjectTransport(accessToken = { connection.accessToken })
}
