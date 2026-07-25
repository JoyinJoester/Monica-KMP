package com.monicapass.kmp.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class QrImportTest {
    @Test
    fun authenticatorUriExportRoundTripsCoreFields() {
        val original = VaultAuthenticatorData(
            secret = "JBSWY3DPEHPK3PXP",
            issuer = "Example Service",
            accountName = "user@example.com",
            period = 45,
            digits = 8,
            algorithm = "SHA256",
        )

        val preview = parseQrImport(buildOtpAuthUri(original), { "roundtrip" }, 100)
            as QrImportPreview.Authenticator
        val decoded = checkNotNull(preview.item.authenticator)

        assertEquals(original.secret, decoded.secret)
        assertEquals(original.issuer, decoded.issuer)
        assertEquals(original.accountName, decoded.accountName)
        assertEquals(original.period, decoded.period)
        assertEquals(original.digits, decoded.digits)
        assertEquals(original.algorithm, decoded.algorithm)
    }
    @Test
    fun otpauthPayloadCreatesTypedAuthenticatorWithoutSecretInPreview() {
        val preview = assertIs<QrImportPreview.Authenticator>(
            parseQrImport(
                "otpauth://totp/Example%20Corp:alice%40example.com?secret=JBSW-Y3DP-EHPK3PXP&issuer=Example%20Corp&algorithm=SHA256&digits=8&period=45",
                createId = { "id" },
                nowEpochMillis = 100,
            ),
        )

        val data = preview.item.authenticator!!
        assertEquals("JBSWY3DPEHPK3PXP", data.secret)
        assertEquals("Example Corp", data.issuer)
        assertEquals("alice@example.com", data.accountName)
        assertEquals("SHA256", data.algorithm)
        assertEquals(8, data.digits)
        assertEquals(45, data.period)
        assertEquals("", data.link)
        assertTrue(!preview.summary.contains(data.secret))
    }

    @Test
    fun wifiAndGenericBarcodeBecomeDistinctPasswordTypes() {
        val wifi = assertIs<QrImportPreview.Password>(
            parseQrImport("WIFI:T:WPA;S:Office;P:s3cret;H:false;;", { "wifi" }, 100),
        )
        assertEquals(VaultEntry.LOGIN_TYPE_WIFI, wifi.entry.loginType)
        assertEquals("Office", wifi.entry.title)
        assertEquals("s3cret", wifi.entry.password)
        assertTrue(!wifi.summary.contains("s3cret"))

        val barcode = assertIs<QrImportPreview.Password>(
            parseQrImport("https://example.com/item/42", { "barcode" }, 100),
        )
        assertEquals(VaultEntry.LOGIN_TYPE_BARCODE, barcode.entry.loginType)
        assertEquals("https://example.com/item/42", barcode.entry.barcodePayload)
    }
}
