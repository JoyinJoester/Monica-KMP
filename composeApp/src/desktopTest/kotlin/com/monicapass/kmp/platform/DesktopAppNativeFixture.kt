package com.monicapass.kmp.platform

import com.monicapass.kmp.domain.*
import com.monicapass.kmp.exchange.PasswordCsvCodec
import com.monicapass.kmp.exchange.PasswordCsvRecord
import com.monicapass.kmp.exchange.PortableImportMode
import com.monicapass.kmp.exchange.PortableVaultData
import com.monicapass.kmp.presentation.toAppearance
import com.monicapass.kmp.vault.*
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*

/** Prepares only a dedicated synthetic directory; the normal application is launched separately. */
object DesktopAppNativeFixture {
    const val MASTER_PASSWORD = "Synthetic-Native-Desktop-Master!"
    private const val TIMESTAMP = 1_794_800_000_000L

    @JvmStatic fun main(args: Array<String>) = runBlocking {
        require(args.size == 2 && args[0] in setOf("prepare", "verify"))
        val directory = Path.of(args[1]).toAbsolutePath().normalize()
        require(directory.fileName.toString() == "native-workspace-fixture")
        if (args[0] == "prepare") {
            if (!Files.exists(directory)) Files.createDirectory(directory)
            require(Files.isDirectory(directory))
            require(!Files.exists(directory.resolve("vault.mkv"))) { "A fixture vault already exists; it will not be replaced" }
            require(!Files.exists(directory.resolve("fixture-manifest.json"))) { "An existing manifest will not be replaced" }
            prepare(directory)
        } else require(Files.isRegularFile(directory.resolve("fixture-manifest.json")))
        val facts = verify(directory)
        Files.writeString(directory.resolve(if (args[0] == "prepare") "fixture-manifest.json" else "fixture-cold-verification.json"), facts.toString(), CREATE_NEW)
        println(facts)
    }

    private suspend fun prepare(directory: Path) {
        val instance = checkNotNull(DesktopWorkspaceInstance.acquire(directory.toFile())) { "Synthetic workspace is busy" }
        try {
            val service = newService(directory)
            try {
                check(service.create(MASTER_PASSWORD) == VaultCreateResult.Success)
                val passwords = (0 until 40).map { index ->
                    VaultEntry(
                        id = "native-password-$index", title = "Synthetic Password ${index.toString().padStart(4, '0')}",
                        username = "synthetic-$index@example.invalid", password = "Synthetic-Entry-$index!",
                        website = "https://synthetic-$index.example.invalid", notes = "Independent native fixture $index",
                        createdAtEpochMillis = TIMESTAMP, updatedAtEpochMillis = TIMESTAMP, sortOrder = index,
                    )
                }
                val notes = (0 until 24).map { index ->
                    VaultSecureItem(
                        id = "native-note-$index", itemType = VaultSecureItemType.NOTE,
                        title = "Synthetic Note ${index.toString().padStart(4, '0')}",
                        note = VaultNoteData("Synthetic note body $index\n中文输入法检查文本，非用户数据。", tags = listOf("native-fixture")),
                        createdAtEpochMillis = TIMESTAMP, updatedAtEpochMillis = TIMESTAMP, sortOrder = index,
                    )
                }
                val cards = (0 until 8).map { index ->
                    VaultSecureItem(
                        id = "native-card-$index", itemType = VaultSecureItemType.BANK_CARD, title = "Synthetic Card $index",
                        bankCard = VaultBankCardData("4111111111111111", "SYNTHETIC CARDHOLDER", "12", "2030", bankName = "Synthetic Bank", nickname = "Fixture $index"),
                        createdAtEpochMillis = TIMESTAMP, updatedAtEpochMillis = TIMESTAMP, sortOrder = index,
                    )
                }
                val authenticators = (0 until 4).map { index ->
                    VaultSecureItem(
                        id = "native-otp-$index", itemType = VaultSecureItemType.AUTHENTICATOR,
                        title = "Synthetic Authenticator $index",
                        authenticator = VaultAuthenticatorData("JBSWY3DPEHPK3PXP", issuer = "Synthetic Issuer $index", accountName = "synthetic-$index@example.invalid"),
                        createdAtEpochMillis = TIMESTAMP, updatedAtEpochMillis = TIMESTAMP, sortOrder = index,
                    )
                }
                service.importPortableData(PortableVaultData(exportedAtEpochMillis = TIMESTAMP, entries = passwords,
                    secureItems = notes + cards + authenticators), PortableImportMode.MERGE, TIMESTAMP)
                val preferences = VaultUiPreferences(
                    defaultsVersion = 2, quickSetupCompleted = true, screenshotProtectionEnabled = false,
                    language = "en", themeMode = "LIGHT", autoLockSeconds = 300,
                    destinationOrder = listOf("PASSWORDS", "AUTHENTICATOR", "NOTES", "WALLET", "GENERATOR", "STEAM"),
                    navigationDestinationOrder = listOf("PASSWORDS", "AUTHENTICATOR", "NOTES", "WALLET", "GENERATOR", "STEAM", "SETTINGS"),
                )
                service.saveUiPreferences(preferences)
                DesktopWorkspacePreferences(directory.resolve("desktop-ui.properties").toFile()).use {
                    it.rememberAppearance(preferences.toAppearance())
                }
                val csv = PasswordCsvCodec.encode(listOf(PasswordCsvRecord("Synthetic Drop Import", "drop@example.invalid", "Synthetic-Drop-Only!")))
                try { Files.write(directory.resolve("synthetic-import.csv"), csv, CREATE_NEW) }
                finally { csv.fill(0) }
            } finally { service.close() }
        } finally { instance.close() }
    }

    private suspend fun verify(directory: Path): JsonObject {
        val instance = checkNotNull(DesktopWorkspaceInstance.acquire(directory.toFile())) { "Close the synthetic application before cold verification" }
        try {
            val service = newService(directory)
            try {
                check(service.unlock(MASTER_PASSWORD) == VaultOpenResult.Success)
                val passwords = service.getAll()
                val items = service.getSecureItems()
                val preferences = service.getUiPreferences()
                check(passwords.size >= 40 && items.count { it.itemType == VaultSecureItemType.NOTE } >= 24)
                check(preferences.quickSetupCompleted && !preferences.screenshotProtectionEnabled)
                val bytes = Files.readAllBytes(directory.resolve("vault.mkv"))
                val hash = try {
                    val encoded = bytes.decodeToString()
                    check(!encoded.contains(MASTER_PASSWORD) && !encoded.contains("Synthetic-Entry-0!") && !encoded.contains("Synthetic Password"))
                    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
                } finally { bytes.fill(0) }
                return buildJsonObject {
                    put("scope", "Independent synthetic native application fixture; production MainKt is launched separately")
                    put("masterPassword", MASTER_PASSWORD)
                    put("kdfIterations", 100_000)
                    put("passwordCount", passwords.size)
                    put("noteCount", items.count { it.itemType == VaultSecureItemType.NOTE })
                    put("cardCount", items.count { it.itemType == VaultSecureItemType.BANK_CARD })
                    put("authenticatorCount", items.count { it.itemType == VaultSecureItemType.AUTHENTICATOR })
                    put("quickSetupCompleted", preferences.quickSetupCompleted)
                    put("screenshotProtectionEnabled", preferences.screenshotProtectionEnabled)
                    put("vaultSha256", hash)
                    put("nativeInteractionVerified", false)
                    putJsonObject("syntheticFirstPassword") {
                        val first = passwords.single { it.id == "native-password-0" }
                        put("title", first.title); put("username", first.username); put("notes", first.notes)
                    }
                    putJsonObject("syntheticFirstNote") {
                        val first = items.single { it.id == "native-note-0" }
                        put("title", first.title); put("content", first.note?.content.orEmpty())
                    }
                }
            } finally { service.close() }
        } finally { instance.close() }
    }

    private fun newService(directory: Path) = SecureVaultService(
        JvmFileVaultStorage(directory.resolve("vault.mkv").toFile()), JvmVaultCrypto(),
        attachmentStorage = JvmFileAttachmentBlobStorage(File(directory.toFile(), "attachments")),
        workerContext = Dispatchers.IO.limitedParallelism(1),
    )
}
