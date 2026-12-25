package com.monicapass.kmp.ui.secondary

import com.monicapass.kmp.domain.VaultBankCardData
import com.monicapass.kmp.domain.VaultBillingAddressData
import com.monicapass.kmp.domain.VaultCardFaceConfig
import com.monicapass.kmp.domain.VaultCardFaceLayout
import com.monicapass.kmp.domain.VaultCardType
import kotlinx.serialization.json.Json
import com.monicapass.kmp.domain.VaultDocumentData
import com.monicapass.kmp.domain.VaultDocumentType
import com.monicapass.kmp.domain.VaultPaymentAccountData
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.domain.VaultSecureItemType
import com.monicapass.kmp.domain.WalletSourceFilter
import com.monicapass.kmp.domain.deriveWalletTitle
import com.monicapass.kmp.domain.maskBankCardNumberForPreview
import com.monicapass.kmp.domain.maskDocumentNumberForPreview
import com.monicapass.kmp.domain.matchesWalletSource
import com.monicapass.kmp.domain.validateWalletDraft
import com.monicapass.kmp.domain.walletSearchMatches
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WalletPoliciesTest {
    @Test
    fun existingImagesKeepTheirCropAndShortNumbersStayMasked() {
        val legacy = Json.decodeFromString<VaultCardFaceConfig>(
            """{"imageAttachmentName":"previous.jpg","cropScale":2.0,"showBrandIcon":false}""",
        )
        assertFalse(legacy.autoMatch)
        assertFalse(legacy.showBrandIcon)
        assertEquals(2f, legacy.cropScale)
        assertEquals(VaultCardFaceLayout.CLASSIC, legacy.layout)
        assertEquals(100, legacy.brightness)
        assertEquals(0, legacy.blur)
        assertEquals("••••", walletMaskedFaceIdentifier("12 34"))
        assertEquals("••••  ••••  ••••  1234", walletMaskedFaceIdentifier("1234-5678-1234"))
    }

    @Test
    fun detectorUsesStoredBrandAndExactRules() {
        assertEquals(
            CardBrand.AMERICAN_EXPRESS,
            CardBrandDetector.detectStoredCard("4111111111111111", "amex"),
        )
        assertEquals(CardBrand.VISA, CardBrandDetector.detectStoredCard("4111 1111 1111 1111"))
        assertEquals(CardBrand.MASTERCARD, CardBrandDetector.detectStoredCard("5555555555554444"))
        assertEquals(CardBrand.AMERICAN_EXPRESS, CardBrandDetector.detectStoredCard("378282246310005"))
        assertEquals(CardBrand.DISCOVER, CardBrandDetector.detectStoredCard("6011111111111117"))
        assertEquals(CardBrand.JCB, CardBrandDetector.detectStoredCard("3530111333300000"))
        assertEquals(CardBrand.UNIONPAY, CardBrandDetector.detectStoredCard("6212345678901234"))
        assertEquals(CardBrand.MIR, CardBrandDetector.detectStoredCard("2200123456789012"))
        assertEquals(CardBrand.UNKNOWN, CardBrandDetector.detectStoredCard("4"))
        assertEquals(CardBrand.VISA, CardBrandDetector.detect("4"))
    }

    @Test
    fun passiveMasksMatchAndroidRules() {
        assertEquals("110••••••••••••", maskDocumentNumberForPreview("11010519491231002X", VaultDocumentType.ID_CARD))
        assertEquals("AB•••••456", maskDocumentNumberForPreview("AB123456", VaultDocumentType.PASSPORT))
        assertEquals("ABCD••••3456", maskDocumentNumberForPreview("ABCD123456", VaultDocumentType.DRIVER_LICENSE))
        assertEquals("12••••••89", maskDocumentNumberForPreview("123456789", VaultDocumentType.SOCIAL_SECURITY))
        assertEquals("••••5678", maskDocumentNumberForPreview("12345678", VaultDocumentType.OTHER))
        assertEquals("**** **** **** 3456", maskBankCardNumberForPreview("4111 1111-2222-3456"))
        assertEquals("****", maskBankCardNumberForPreview("12"))
    }

    @Test
    fun searchIncludesEveryWalletPayloadFamily() {
        val card = walletItem(
            VaultSecureItemType.BANK_CARD,
            bankCard = VaultBankCardData(
                cardNumber = "4111 1111 1111 1111",
                cardholderName = "Ada Lovelace",
                expiryMonth = "12",
                expiryYear = "2030",
                bankName = "Example Bank",
                nickname = "travel card",
                brand = "Visa",
            ),
        )
        val address = walletItem(
            VaultSecureItemType.BILLING_ADDRESS,
            billingAddress = VaultBillingAddressData(email = "ada@example.test", city = "London"),
        )
        val payment = walletItem(
            VaultSecureItemType.PAYMENT_ACCOUNT,
            paymentAccount = VaultPaymentAccountData(provider = "PayPal", accountId = "acct-42"),
        )

        assertTrue(walletSearchMatches(card, "11111111"))
        assertTrue(walletSearchMatches(card, "travel"))
        assertTrue(walletSearchMatches(address, "ada@example.test"))
        assertTrue(walletSearchMatches(payment, "acct-42"))
        assertFalse(walletSearchMatches(payment, "missing"))
    }

    @Test
    fun sourceFiltersAndSaveRulesStayExplicit() {
        val local = walletItem(
            VaultSecureItemType.DOCUMENT,
            document = VaultDocumentData(VaultDocumentType.ID_CARD, "A1234567", "Ada"),
        )
        val synced = local.copy(bitwardenVaultId = 7, syncStatus = "SYNCED")
        val keepass = local.copy(keepassDatabaseId = 9)
        val mdbx = local.copy(mdbxDatabaseId = 11)
        assertTrue(local.matchesWalletSource(WalletSourceFilter.MONICA))
        assertTrue(synced.matchesWalletSource(WalletSourceFilter.BITWARDEN))
        assertTrue(keepass.matchesWalletSource(WalletSourceFilter.KEEPASS))
        assertTrue(mdbx.matchesWalletSource(WalletSourceFilter.MDBX))
        assertTrue(local.copy(isFavorite = true).matchesWalletSource(WalletSourceFilter.FAVORITES))
        assertTrue(local.copy(categoryId = null).matchesWalletSource(WalletSourceFilter.UNCATEGORIZED))

        assertFalse(
            validateWalletDraft(
                VaultSecureItemType.BANK_CARD,
                VaultBankCardData("", "", "", ""),
                VaultDocumentData(VaultDocumentType.ID_CARD, "", ""),
                VaultBillingAddressData(),
                VaultPaymentAccountData(),
            ).canSave,
        )
        assertTrue(
            validateWalletDraft(
                VaultSecureItemType.BANK_CARD,
                VaultBankCardData("4111", "", "", "", cardType = VaultCardType.DEBIT),
                VaultDocumentData(VaultDocumentType.ID_CARD, "", ""),
                VaultBillingAddressData(),
                VaultPaymentAccountData(),
            ).canSave,
        )
        assertFalse(
            validateWalletDraft(
                VaultSecureItemType.DOCUMENT,
                VaultBankCardData("", "", "", ""),
                VaultDocumentData(VaultDocumentType.ID_CARD, "", ""),
                VaultBillingAddressData(),
                VaultPaymentAccountData(),
            ).canSave,
        )
        assertTrue(
            validateWalletDraft(
                VaultSecureItemType.BILLING_ADDRESS,
                VaultBankCardData("", "", "", ""),
                VaultDocumentData(VaultDocumentType.ID_CARD, "", ""),
                VaultBillingAddressData(email = "ada@example.test"),
                VaultPaymentAccountData(),
            ).canSave,
        )
    }

    @Test
    fun blankTitlesUseSourceBackedFallbacks() {
        assertEquals(
            "Example Bank",
            deriveWalletTitle(
                VaultSecureItemType.BANK_CARD,
                " ",
                VaultBankCardData("4111", "Ada", "", "", bankName = "Example Bank"),
                VaultDocumentData(VaultDocumentType.ID_CARD, "", ""),
                VaultBillingAddressData(),
                VaultPaymentAccountData(),
            ),
        )
        assertEquals(
            "护照",
            deriveWalletTitle(
                VaultSecureItemType.DOCUMENT,
                "",
                VaultBankCardData("", "", "", ""),
                VaultDocumentData(VaultDocumentType.PASSPORT, "P12345", ""),
                VaultBillingAddressData(),
                VaultPaymentAccountData(),
            ),
        )
        assertEquals(
            "Ada Lovelace",
            deriveWalletTitle(
                VaultSecureItemType.BILLING_ADDRESS,
                "",
                VaultBankCardData("", "", "", ""),
                VaultDocumentData(VaultDocumentType.ID_CARD, "", ""),
                VaultBillingAddressData(fullName = "Ada Lovelace", email = "ada@example.test"),
                VaultPaymentAccountData(),
            ),
        )
    }

    private fun walletItem(
        type: VaultSecureItemType,
        bankCard: VaultBankCardData? = null,
        document: VaultDocumentData? = null,
        billingAddress: VaultBillingAddressData? = null,
        paymentAccount: VaultPaymentAccountData? = null,
    ): VaultSecureItem = VaultSecureItem(
        id = type.name,
        itemType = type,
        title = "Wallet",
        bankCard = bankCard,
        document = document,
        billingAddress = billingAddress,
        paymentAccount = paymentAccount,
    )
}
