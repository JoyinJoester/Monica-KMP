package com.monicapass.kmp.exchange

import org.bouncycastle.crypto.params.Argon2Parameters
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import app.keemobile.kotpass.cryptography.EncryptedValue
import app.keemobile.kotpass.database.Credentials
import app.keemobile.kotpass.database.KeePassDatabase
import app.keemobile.kotpass.database.decode
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.exchange.TransferFormat.*
import com.monicapass.kmp.presentation.makeAndroidZip
import com.monicapass.kmp.presentation.reviewSelectedFile
import com.monicapass.kmp.vault.*
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import kotlin.test.*
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import org.bouncycastle.crypto.generators.SCrypt

class AndroidTransferFormatsTest {
    private val secret = "JBSWY3DPEHPK3PXP"
    private val uri = "otpauth://totp/Service:Demo?secret=$secret&issuer=Service"
    private val otp = VaultAuthenticatorData(secret, issuer = "Service", accountName = "Demo")
    private val password = "isolated-fixture"
    private val login = VaultEntry("entry", "Service", "a", "example")
    private fun id() = UUID.randomUUID().toString()

    @Test fun sourceSpecificCsvMapsToOriginalRecordTypes() {
        fun read(format: TransferFormat, csv: String) = readSourceCsv(format, csv.encodeToByteArray(), 42, ::id)
        val browser = "name,url,username,password,note\nSite,https://example.org,user,\"p,ass\",details"
        assertEquals("p,ass", read(CHROME_CSV, browser).entries.single().password)
        assertEquals("example.org", read(CHROME_CSV, "url,username,password\nexample.org,a,p").entries.single().title)
        assertEquals("user", read(KEEPASS_CSV, "Account,User Name,Password,Web Site,Comments\nSite,user,p,u,n").entries.single().username)
        assertEquals("p", read(BITWARDEN_CSV, "type,name,login_username,login_password\nlogin,Site,user,p").entries.single().password)
        assertEquals("e", read(PROTON_PASS_CSV, "type,name,url,email,username,password,totp,vault\nlogin,Site,u,e,,p,,Personal").entries.single().username)
        val bw = "folder,favorite,type,name,login_uri,login_totp\n,1,login,Site,,$uri,,,"
        assertEquals(secret, read(BITWARDEN_AUTHENTICATOR_CSV, bw).secureItems.single().authenticator?.secret)
        assertFails { read(BITWARDEN_CSV, bw) }
        assertFails { read(BITWARDEN_AUTHENTICATOR_CSV, browser) }
        val prefix = "SecretInputExportFile,normal,ver4\n"
        assertEquals("body", read(PASSWORD_KEYBOARD_CSV, prefix + "title,remarks,tag\nMemo,body,tag").secureItems.single().note?.content)
        assertEquals("12", read(PASSWORD_KEYBOARD_CSV, "cardNo,title,password,date,remarks,tag\n1234,Card,123,12/30,n,t").secureItems.single().bankCard?.expiryMonth)
        assertEquals("demo", read(PASSWORD_KEYBOARD_CSV, "username,password,title,remarks,url,validator\ndemo,p,Site,n,u,$secret").entries.single().username)
    }

    @Test fun onlyMatchingSchemasCanReachReview() = runTest {
        val service = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(10000))
        service.create(password)
        try {
            val target = service.importTarget()
            suspend fun review(format: TransferFormat, bytes: ByteArray) = service.reviewSelectedFile(format,
                ExchangeFile("file", bytes), "", null, PortableImportMode.MERGE, target, 10)
            val portable = PortableVaultData(exportedAtEpochMillis = 1, entries = listOf(login))
            val csv = "ID,Type,Title,Data,Notes,Favorite,ImagePaths,CreatedAt,UpdatedAt,CategoryId,KeePassDatabaseId,KeePassGroupPath,BitwardenVaultId,BitwardenFolderId\n1,NOTE,Demo,\"{\"\"content\"\":\"\"example\"\"}\",,false,,1,1,,,,,".encodeToByteArray()
            assertEquals(1, review(MONICA_CSV, csv).data.secureItems.size)
            assertFailsWith<TransferBlocked> { review(MONICA_ZIP, csv) }
            assertFailsWith<TransferBlocked> { review(BITWARDEN_JSON, PortableVaultCodec.encode(portable)) }
            val zip = makeAndroidZip(portable, "", null)
            assertEquals("Service", review(MONICA_ZIP, zip).data.entries.single().title)
            assertFails { makeAndroidZip(portable.copy(androidBackupExtras = mapOf("native_api_tokens.json" to "W10=")), "", null) }
            assertEquals(target, service.importTarget())
        } finally { service.close() }
    }

    @Test fun onePasswordVersionThreeWithDocumentsUsesOriginalFields() {
        fun archive(version: Int, name: String): ByteArray {
            val stream = ByteArrayOutputStream()
            ZipOutputStream(stream).use { zip ->
                fun add(path: String, text: String) {
                    zip.putNextEntry(ZipEntry(path))
                    zip.write(text.encodeToByteArray())
                    zip.closeEntry()
                }
                add("export.attributes", """{"version":$version}""")
                val item = """{"uuid":"demo","overview":{"title":"Test"},"details":{"password":"p","documentAttributes":{"documentId":"a","fileName":"a.txt","decryptedSize":2}}}"""
                add("export.data", """{"accounts":[{"vaults":[{"items":[$item]}]}]}""")
                add(name, "ok")
            }
            return stream.toByteArray()
        }
        val data = readOnePassword(archive(3, "files/a___a.txt"), 1)
        val entry = data.entries.single()
        assertEquals("p", entry.password)
        assertEquals("b2s=", data.attachmentPayloads[entry.attachments.single().id])
        assertFails { readOnePassword(archive(2, "files/a___a.txt"), 1) }
        assertFails { readOnePassword(archive(3, "files/../a.txt"), 1) }
    }

    @Test fun googleQrRoundTripUsesTenAccountsPerPageAndPreservesHotp() {
        val items = List(10) { otp.copy(accountName = it.toString()) } + otp.copy(otpType = VaultOtpType.HOTP, counter = 18, digits = 8)
        val pages = googleMigrationPages(items).map(::parseMigrationPage)
        assertEquals(listOf(10, 1), pages.map { it.items.size })
        assertEquals(listOf(0, 1), pages.map { it.index })
        assertEquals(1, pages.map { it.id }.distinct().size)
        assertEquals(items, pages.flatMap { it.items }.map { it.data })
        assertEquals("issuer,account,secret,algorithm,digits,period\r\n\"Service\",\"Demo\",$secret,SHA1,6,30\r\n", totpCsv(listOf(otp)).decodeToString())
        assertFails { totpCsv(items) }
    }

    @Test fun steamZipContainsSeparateReadableMaFiles() {
        val key = Base64.getEncoder().encodeToString(ByteArray(20) { it.toByte() })
        val items = List(2) { VaultSecureItem(id(), VaultSecureItemType.AUTHENTICATOR, "Demo",
            authenticator = VaultAuthenticatorData(key, accountName = "acct$it", otpType = VaultOtpType.STEAM, steamSharedSecretBase64 = key)) }
        ZipInputStream(steamArchive(items).inputStream()).use { zip ->
            repeat(2) {
                val entry = zip.nextEntry
                assertTrue(entry.name.endsWith(".maFile", true))
                assertEquals(key, LocalSteamFileCodec.decode(zip.readBytes(), entry.name).sharedSecretBase64)
            }
            assertNull(zip.nextEntry)
        }
    }

    @Test fun aegisAndStratumPlainEncryptedTextAndHtml() {
        val db = """{"entries":[{"type":"totp","name":"Demo","issuer":"Service","info":{"secret":"$secret","algo":"SHA1","digits":6,"period":30}}]}"""
        val stratum = """{"Authenticators":[{"Type":2,"Issuer":"Service","Username":"Demo","Secret":"$secret"}]}"""
        fun read(bytes: ByteArray, aegis: Boolean) = readAuthenticatorFile(bytes, password, aegis, 1).single().authenticator
        assertEquals(otp, read("""{"version":1,"db":$db}""".encodeToByteArray(), true))
        assertEquals(otp, read(stratum.encodeToByteArray(), false))
        assertEquals(secret, read(uri.encodeToByteArray(), false)?.secret)
        assertEquals(secret, read(("<a href=\"" + uri.replace("&", "&amp;") + "\">link</a>").encodeToByteArray(), false)?.secret)
        val salt = ByteArray(20)
        val iv = ByteArray(16)
        val spec = PBEKeySpec(password.toCharArray(), salt, 64000, 256)
        val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).encoded
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        val legacy = "AuthenticatorPro".encodeToByteArray() + salt + iv + cipher.doFinal(stratum.encodeToByteArray())
        assertEquals(otp, read(legacy, false))
        fun seal(value: ByteArray, aes: ByteArray): Pair<ByteArray, String> {
            val gcm = Cipher.getInstance("AES/GCM/NoPadding")
            val nonce = ByteArray(12)
            gcm.init(Cipher.ENCRYPT_MODE, SecretKeySpec(aes, "AES"), GCMParameterSpec(128, nonce))
            val bytes = gcm.doFinal(value)
            return bytes.copyOf(bytes.size - 16) to """{"nonce":"${nonce.toHexString()}","tag":"${bytes.takeLast(16).toByteArray().toHexString()}"}"""
        }
        val modernSalt = ByteArray(16)
        val modernKey = ByteArray(32)
        val paramsModern = Argon2Parameters.Builder(Argon2Parameters.ARGON2_id).withSalt(modernSalt)
            .withMemoryAsKB(65536).withParallelism(4).withIterations(3).build()
        Argon2BytesGenerator().apply { init(paramsModern) }.generateBytes(password.encodeToByteArray(), modernKey)
        val gcm = Cipher.getInstance("AES/GCM/NoPadding")
        gcm.init(Cipher.ENCRYPT_MODE, SecretKeySpec(modernKey, "AES"), GCMParameterSpec(128, ByteArray(12)))
        val modern = "AUTHENTICATORPRO".encodeToByteArray() + modernSalt + ByteArray(12) + gcm.doFinal(stratum.encodeToByteArray())
        assertEquals(otp, read(modern, false))
        val master = ByteArray(32) { it.toByte() }
        val (wrapped, slot) = seal(master, SCrypt.generate(password.encodeToByteArray(), salt, 32768, 8, 1, 32))
        val (data, params) = seal(db.encodeToByteArray(), master)
        val aegis = """{"version":1,"header":{"slots":[{"type":1,"salt":"${salt.toHexString()}","key":"${wrapped.toHexString()}","key_params":$slot}],"params":$params},"db":"${Base64.getEncoder().encodeToString(data)}"}""".encodeToByteArray()
        assertEquals(otp, read(aegis, true))
        assertFails { readAuthenticatorFile(aegis, "wrong", true, 1) }
    }

    @Test fun androidKeePassFieldsAreReadableWithoutDesktopPayloads() {
        val authenticator = VaultSecureItem(id(), VaultSecureItemType.AUTHENTICATOR, "Service", authenticator = otp)
        val note = VaultSecureItem(id(), VaultSecureItemType.NOTE, "Note", note = VaultNoteData("data"))
        val card = VaultSecureItem(id(), VaultSecureItemType.BANK_CARD, "Card", bankCard = VaultBankCardData("1234", "Demo", "12", "2030"))
        val data = PortableVaultData(exportedAtEpochMillis = 1, entries = listOf(login), secureItems = listOf(authenticator, note, card))
        val credentials = KdbxCredentials(password)
        val bytes = encodeAndroidKdbx(data, credentials)
        val db = KeePassDatabase.decode(bytes.inputStream(), Credentials.from(EncryptedValue.fromString(password)))
        val entries = db.content.group.groups.flatMap { it.entries }
        assertEquals(4, entries.size)
        assertTrue(entries.none { row -> row.fields.keys.any { it.startsWith("MonicaKmp") } })
        assertNotNull(entries.single { it.fields["MonicaItemType"]?.content == "TOTP" }.fields["otp"])
        val restored = decodeKeePassKdbx(bytes, credentials, 2, 3)
        assertEquals("example", restored.entries.single().password)
        assertEquals(otp, restored.secureItems.single { it.title == "Service" }.authenticator)
        assertEquals("data", restored.secureItems.single { it.title == "Note" }.note?.content)
        assertEquals("1234", restored.secureItems.single { it.title == "Card" }.bankCard?.cardNumber)
    }

    @Test fun bitwardenEncryptedAndPlainUseTheSameFiveTypes() {
        val ssh = login.copy(id = id(), loginType = VaultEntry.LOGIN_TYPE_SSH_KEY, sshKeyData = """{"publicKeyOpenSsh":"fixture","privateKeyOpenSsh":"example"}""")
        val items = listOf(VaultSecureItem(id(), VaultSecureItemType.NOTE, "Note", note = VaultNoteData("body")),
            VaultSecureItem(id(), VaultSecureItemType.BANK_CARD, "Card", bankCard = VaultBankCardData("1234", "Demo", "12", "2030")),
            VaultSecureItem(id(), VaultSecureItemType.DOCUMENT, "Identity", document = VaultDocumentData(VaultDocumentType.OTHER, "1", "Demo")))
        val data = bitwardenLoginData(listOf(login, ssh), emptyList(), 1, false, false, items, true)
        val plain = BitwardenJsonCodec.encode(data)
        val encrypted = protectBitwardenJson(plain, password)
        assertFalse(encrypted.decodeToString().contains("example"))
        val root = readBitwardenJson(encrypted, password)
        assertEquals(readBitwardenJson(plain, ""), root)
        val restored = BitwardenJsonCodec.decode(root, 2, 3).checkedImport()
        assertEquals(3, restored.secureItems.size)
        assertTrue(restored.entries.any { it.isSshKeyEntry() })
        assertFails { readBitwardenJson(encrypted, "wrong") }
    }
}
