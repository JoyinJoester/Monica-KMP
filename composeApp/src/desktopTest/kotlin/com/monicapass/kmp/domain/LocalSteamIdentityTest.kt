package com.monicapass.kmp.domain

import kotlin.test.*
import org.junit.Test

class LocalSteamIdentityTest {
    @Test fun individualAccountRangeEndpointsAndParityMatchSteamFormats() {
        assertEquals(LocalSteamIdentity("76561197960265728", "[U:1:0]", "STEAM_0:0:0", "0"), localSteamIdentity(" 76561197960265728 "))
        assertEquals(LocalSteamIdentity("76561202255233023", "[U:1:4294967295]", "STEAM_0:1:2147483647", "4294967295"), localSteamIdentity("76561202255233023"))
        assertEquals("STEAM_0:1:0", localSteamIdentity("76561197960265729")!!.steamId2)
        assertEquals("STEAM_0:0:1", localSteamIdentity("76561197960265730")!!.steamId2)
        assertEquals("https://steamcommunity.com/profiles/76561198000000000/", localSteamIdentity("76561198000000000")!!.communityProfileUrl)
    }

    @Test fun unknownLocalMalformedAndAdjacentOutOfRangeIdsCannotProduceAnIdentity() {
        listOf("", "monica-missing-steamid-local", "76561197960265727", "76561202255233024", "7656119800000000", "076561198000000000",
            "+7656119800000000", "76561198x00000000", "99999999999999999", "9223372036854775808").forEach {
            assertNull(localSteamIdentity(it), it)
        }
    }

    @Test fun accountFallbackNeverExposesSyntheticIdsAndAcceptsFullIndividualRange() {
        assertEquals("account", localSteamAccountLabel(item("", "account", "monica-missing-steamid-local")))
        assertEquals("Steam", localSteamAccountLabel(item("", "", "monica-missing-steamid-local")))
        assertEquals("76561202255233023", localSteamAccountLabel(item("", "", "76561202255233023")))
    }

    @Test fun remarkDisplayTrimsAndSuppressesAccountOrIdWithoutChangingStoredTitle() {
        val source = item("  Personal  ", "account", "76561198000000000")
        assertEquals("Personal", localSteamRemark(source)); assertEquals("  Personal  ", source.title)
        assertEquals("", localSteamRemark(source.copy(title = "  account  ")))
        assertEquals("", localSteamRemark(source.copy(title = "76561198000000000")))
        assertEquals("", localSteamRemark(item("monica-missing-steamid-local", "", "monica-missing-steamid-local")))
        assertEquals("ACCOUNT", localSteamRemark(source.copy(title = "ACCOUNT")))
    }

    private fun item(title: String, account: String, id: String) = VaultSecureItem("owner", VaultSecureItemType.AUTHENTICATOR, title,
        authenticator = VaultAuthenticatorData("unused", accountName = account, otpType = VaultOtpType.STEAM, steamId = id))
}
