package com.monicapass.kmp.providers.bitwarden

import com.monicapass.kmp.send.*
import com.monicapass.kmp.providers.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import java.util.Base64
import kotlin.test.*

class BitwardenSharedSendTest {
    private val now=1_800_000_000_000L
    private fun account()=BitwardenVaultAccount("synthetic-account","https://synthetic.example","https://synthetic.example/identity",
        "https://synthetic.example/api","synthetic@example.test","device","old-access","old-refresh",now-1,
        Base64.getEncoder().encodeToString(ByteArray(64) { it.toByte() }))
    private fun root(account:BitwardenVaultAccount)=buildJsonObject {
        put("profile",buildJsonObject { put("id",account.accountId);put("email",account.email);put("premium",true);put("organizations",JsonArray(emptyList())) })
        put("ciphers",JsonArray(emptyList()));put("folders",JsonArray(emptyList()));put("sends",JsonArray(emptyList()))
    }
    private fun snapshot(account:BitwardenVaultAccount)=BitwardenVaultSnapshot(account.accountId,account.vaultUrl,account.email,root(account).toString(),now)

    @Test fun oldIndependentSendBindingFindsFrozenAccountAndNeverFallsBackAfterRemoval() {
        val account = account().copy(securityOperationId = "pending")
        val connection = BitwardenSendConnection(account.vaultUrl.uppercase(), account.identityUrl, account.apiUrl,
            account.email.uppercase(), "old-device", "old-access", vaultKeyBase64 = account.vaultKeyBase64)
        val saved = ProviderConnections(bitwarden = listOf(SavedBitwardenConnection(account, snapshot(account))))
        val preferences = BitwardenSendPreferences(connection = connection)
        assertEquals(account.providerIdentity(), resolveSendAccount(preferences, saved))
        assertFails { resolveSendAccount(preferences.copy(providerAccountIdentity = account.providerIdentity()), ProviderConnections()) }
        assertFails { resolveSendAccount(preferences.copy(connection = connection.copy(vaultKeyBase64 = "different")), saved) }
        assertFails { resolveSendAccount(preferences.copy(connection = connection.copy(apiUrl = "https://other.example/api")), saved) }
        assertNull(resolveSendAccount(preferences.copy(connection = connection.copy(vaultUrl = "https://different.example")), saved))
    }

    @Test fun sendAndVaultReuseOneRotatedTokenAndOriginalAccountKey()=runBlocking {
        val account=account();var refreshes=0;var writes=0
        val service=JvmBitwardenVaultService(BitwardenHttpTransport { request ->
            if(request.url.endsWith("/connect/token")) {
                refreshes++;BitwardenHttpResponse(200,body="""{"access_token":"new-access","refresh_token":"new-refresh","expires_in":3600}""".encodeToByteArray())
            } else {
                assertEquals("Bearer new-access",request.headers["Authorization"])
                when {
                    request.url.endsWith("/sends") -> {
                        writes++
                        val body=Json.parseToJsonElement(request.body!!.decodeToString()).jsonObject
                        BitwardenHttpResponse(200,body=JsonObject(body+mapOf("id" to JsonPrimitive("send-id"),"accessId" to JsonPrimitive("access-id"))).toString().encodeToByteArray())
                    }
                    else -> BitwardenHttpResponse(200,body=root(account).toString().encodeToByteArray())
                }
            }
        },{now})
        val sync=service.send(account,snapshot(account),BitwardenAccountSendCommand.Sync)
        assertEquals("new-refresh",sync.account.refreshToken)
        val created=service.send(account,snapshot(account),BitwardenAccountSendCommand.CreateText(BitwardenTextSendDraft("Shared","  preserved body\n"),now))
        assertEquals("  preserved body\n",created.items.single().textContent)
        assertEquals(account.vaultKeyBase64,created.account.vaultKeyBase64)
        assertEquals("new-refresh",service.sync(account).account.refreshToken)
        assertEquals(1,refreshes);assertEquals(1,writes)
        service.lock()
    }

    @Test fun securityFreezeDeletedAccountAndReauthenticationBlockEverySendRequest()=runBlocking {
        for(account in listOf(account().copy(securityOperationId="uncertain"),account().copy(serverDeleted=true),account().copy(requiresReauthentication=true),account().copy(requiresReconciliation=true))) {
            var requests=0
            val service=JvmBitwardenVaultService(BitwardenHttpTransport { requests++;error("No network allowed") },{now})
            assertFailsWith<BitwardenVaultException> { service.send(account,snapshot(account),BitwardenAccountSendCommand.Sync) }
            assertFailsWith<BitwardenVaultException> { service.send(account,snapshot(account),BitwardenAccountSendCommand.CreateText(BitwardenTextSendDraft("Blocked","body"),now)) }
            assertEquals(0,requests);service.lock()
        }
    }
}
