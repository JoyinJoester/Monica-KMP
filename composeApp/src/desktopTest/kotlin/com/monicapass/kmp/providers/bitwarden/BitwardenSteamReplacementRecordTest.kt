package com.monicapass.kmp.providers.bitwarden

import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.*
import kotlin.test.*

class BitwardenSteamReplacementRecordTest {
    @Test fun uploadOnlyDoesNotReleaseTheReplacementAndRemovalRequiresARecordedAttempt() {
        val initial = record()
        val verifiedUpload = initial.copy(upload = initial.upload.copy(phase = BitwardenAttachmentPhase.VERIFIED, attachmentId = "new", uploadType = 0))
        BitwardenSteamReplacementPolicy.validateAdvance(initial, verifiedUpload)
        val ready = verifiedUpload.copy(phase = BitwardenSteamReplacementPhase.READY_TO_REMOVE, uploadedCipherJson = uploaded().toString())
        BitwardenSteamReplacementPolicy.validateAdvance(verifiedUpload, ready)
        val removing = ready.copy(phase = BitwardenSteamReplacementPhase.REMOVING)
        assertFailsWith<IllegalArgumentException> { BitwardenSteamReplacementPolicy.validateAdvance(ready,
            ready.copy(phase = BitwardenSteamReplacementPhase.REMOVED, removalProof = BitwardenSteamRemovalProof.ACKNOWLEDGED)) }
        BitwardenSteamReplacementPolicy.validateAdvance(ready, removing)
        val removed = removing.copy(phase = BitwardenSteamReplacementPhase.REMOVED, removalProof = BitwardenSteamRemovalProof.ACKNOWLEDGED)
        BitwardenSteamReplacementPolicy.validateAdvance(removing, removed)
        BitwardenSteamReplacementPolicy.validateAdvance(removed,
            removed.copy(phase = BitwardenSteamReplacementPhase.VERIFIED, finalCipherJson = final().toString()))
    }

    @Test fun coldSerializationRetainsBothPayloadsAndTheExactCompleteNativeDocuments() {
        val input = ready().copy(phase = BitwardenSteamReplacementPhase.REMOVING)
        val encoded = Json.encodeToString(input)
        val decoded = Json.decodeFromString<BitwardenSteamReplacementRecord>(encoded)
        assertEquals(input, decoded)
        assertNotEquals(decoded.id, decoded.originalPayloadId)
        assertEquals("keep-original-extension", Json.parseToJsonElement(decoded.originalCipherJson).jsonObject["extension"]!!.jsonPrimitive.content)
        assertFalse(decoded.toString().contains("keep-original-extension"))
        assertFalse(decoded.toString().contains(decoded.steamId))
    }

    @Test fun changingAnUnrelatedAttachmentOrExtensionIsNotAnExactUploadOrRemovalProof() {
        val input = ready()
        assertTrue(BitwardenSteamReplacementPolicy.uploadedMatches(input, uploaded()))
        assertTrue(BitwardenSteamReplacementPolicy.finalMatches(input, final()))
        for (before in listOf(uploaded(), final())) {
            val extensionChanged = JsonObject(before + ("extension" to JsonPrimitive("changed")))
            val attachments = before["attachments"]!!.jsonArray.map { a ->
                if (a.jsonObject["id"]!!.jsonPrimitive.content == "notes") JsonObject(a.jsonObject + ("key" to JsonPrimitive("2.changed"))) else a
            }
            val otherChanged = JsonObject(before + ("attachments" to JsonArray(attachments)))
            assertFalse(BitwardenSteamReplacementPolicy.uploadedMatches(input, extensionChanged))
            assertFalse(BitwardenSteamReplacementPolicy.finalMatches(input, extensionChanged))
            assertFalse(BitwardenSteamReplacementPolicy.uploadedMatches(input, otherChanged))
            assertFalse(BitwardenSteamReplacementPolicy.finalMatches(input, otherChanged))
        }
    }

    @Test fun attachmentAndObjectOrderingIsNotADataChangeButCustomFieldOrderIsPreserved() {
        val input = ready()
        val remote = uploaded()
        val reordered = JsonObject(remote.entries.reversed().associate { (k,v) -> k to
            if (k == "attachments") JsonArray(v.jsonArray.reversed()) else v })
        assertTrue(BitwardenSteamReplacementPolicy.uploadedMatches(input, reordered))
        val changedFields = JsonObject(remote + ("fields" to JsonArray(remote["fields"]!!.jsonArray.reversed())))
        assertFalse(BitwardenSteamReplacementPolicy.uploadedMatches(input, changedFields))
    }

    @Test fun replacedTargetsReceiptsCiphertextAndRecoveredOutcomeCannotBeReboundOrRegressed() {
        val input = ready()
        val next = input.copy(phase = BitwardenSteamReplacementPhase.REMOVING)
        val modified = listOf(next.copy(accountBinding = "d".repeat(64)), next.copy(cipherId = "foreign"),
            next.copy(originalPayloadId = "33333333-3333-3333-3333-333333333333"), next.copy(steamId = "76561198000000001"),
            next.copy(newPlaintextSha256 = "f".repeat(64)), next.copy(upload = next.upload.copy(encryptedSha256 = "b".repeat(64))),
            next.copy(upload = next.upload.copy(attachmentId = "different")), next.copy(deviceBinding = "d".repeat(64)))
        for ((index, candidate) in modified.withIndex()) {
            assertNotEquals(next, candidate, "Case $index must actually change the binding")
            assertFails("Case $index must reject rebinding") { BitwardenSteamReplacementPolicy.validateAdvance(input, candidate) }
        }
        val removed = next.copy(phase = BitwardenSteamReplacementPhase.REMOVED, removalProof = BitwardenSteamRemovalProof.VERIFIED_ABSENT)
        BitwardenSteamReplacementPolicy.validateAdvance(next, removed)
        assertFails { BitwardenSteamReplacementPolicy.validateAdvance(removed,
            removed.copy(removalProof = BitwardenSteamRemovalProof.ACKNOWLEDGED)) }
        assertFails { BitwardenSteamReplacementPolicy.validateAdvance(removed, input) }
    }

    @Test fun malformedOrDuplicateAttachmentsOversizedRecoveryAndPrematureFinalReceiptReject() {
        val input = ready()
        assertFails { BitwardenSteamReplacementPolicy.validate(input.copy(originalPayloadId = input.id)) }
        assertFails { BitwardenSteamReplacementPolicy.validate(input.copy(originalEncryptedSize = 1024 * 1024 + 66)) }
        assertFails { BitwardenSteamReplacementPolicy.validate(input.copy(finalCipherJson = final().toString())) }
        val duplicated = JsonObject(uploaded() + ("attachments" to JsonArray(uploaded()["attachments"]!!.jsonArray.let { it + it.first() })))
        assertFalse(BitwardenSteamReplacementPolicy.uploadedMatches(input, duplicated))
        assertFalse(BitwardenSteamReplacementPolicy.finalMatches(input, uploaded()))
        assertFalse(BitwardenSteamReplacementPolicy.finalMatches(input, JsonObject(final() - "attachments")))
    }

    @Test fun restorationBindingSurvivesColdSerializationAndCannotChangeDuringAdvance() {
        val initial = record().let { it.copy(restoredFromId = "33333333-3333-3333-3333-333333333333",
            restoration = BitwardenSteamRestorationBinding(it.steamId, "", "a".repeat(64), it.newPlaintextSha256)) }
        BitwardenSteamReplacementPolicy.validate(initial)
        assertEquals(initial, Json.decodeFromString<BitwardenSteamReplacementRecord>(Json.encodeToString(initial)))
        val next = initial.copy(upload = initial.upload.copy(phase = BitwardenAttachmentPhase.ALLOCATING))
        BitwardenSteamReplacementPolicy.validateAdvance(initial, next)
        val binding = assertNotNull(next.restoration)
        for (changed in listOf(binding.copy(currentSteamId = ""), binding.copy(targetSteamId = initial.steamId),
            binding.copy(selectedFinalCipherSha256 = "b".repeat(64)), binding.copy(selectedOriginalPlaintextSha256 = "b".repeat(64)))) {
            assertNotEquals(binding, changed)
            assertFails { BitwardenSteamReplacementPolicy.validateAdvance(initial, next.copy(restoration = changed)) }
        }
        assertFails { BitwardenSteamReplacementPolicy.validateAdvance(initial, next.copy(restoredFromId =
            "44444444-4444-4444-4444-444444444444")) }
        assertFalse(binding.toString().contains(initial.steamId))
    }

    @Test fun restorationRequiresItsOwnHistoryBindingAndNeverWeakensOrdinaryIdentity() {
        val initial = record()
        val binding = BitwardenSteamRestorationBinding(initial.steamId, "", "a".repeat(64), initial.newPlaintextSha256)
        assertFails { BitwardenSteamReplacementPolicy.validate(initial.copy(restoration = binding)) }
        assertFails { BitwardenSteamReplacementPolicy.validate(initial.copy(restoredFromId =
            "33333333-3333-3333-3333-333333333333")) }
        assertFails { BitwardenSteamReplacementPolicy.validate(initial.copy(steamId = "")) }
        val restored = initial.copy(restoredFromId = "33333333-3333-3333-3333-333333333333", restoration = binding)
        assertFails { BitwardenSteamReplacementPolicy.validate(restored.copy(restoration = binding.copy(targetSteamId = "76561198000000001"))) }
        assertFails { BitwardenSteamReplacementPolicy.validate(restored.copy(restoration = binding.copy(targetSteamId = "bad\nidentity"))) }
        val next = initial.copy(upload = initial.upload.copy(phase = BitwardenAttachmentPhase.ALLOCATED,
            attachmentId = "new", uploadType = 0), restoredFromId = restored.restoredFromId, restoration = binding)
        assertFails { BitwardenSteamReplacementPolicy.validateAdvance(initial, next) }
    }

    @Test fun historicalFinalComparisonRetainsRevisionUnknownMetadataAndFieldOrderWithOnlyTransportNormalization() {
        val complete = ready().copy(phase = BitwardenSteamReplacementPhase.VERIFIED,
            removalProof = BitwardenSteamRemovalProof.ACKNOWLEDGED, finalCipherJson = final().toString())
        assertTrue(BitwardenSteamReplacementPolicy.historyFinalMatches(complete, final()))
        val transport = JsonObject(final().entries.reversed().associate { (key, value) -> key to
            if (key == "attachments") JsonArray(value.jsonArray.reversed().map {
                JsonObject(it.jsonObject + ("url" to JsonPrimitive("https://storage.example.test/rotated")))
            }) else value })
        assertTrue(BitwardenSteamReplacementPolicy.historyFinalMatches(complete, transport))
        for (changed in listOf(JsonObject(final() + ("revisionDate" to JsonPrimitive("r4"))),
            JsonObject(final() + ("lastKnownRevisionDate" to JsonPrimitive("r2"))),
            JsonObject(final() + ("extension" to JsonPrimitive("changed"))),
            JsonObject(final() + ("fields" to JsonArray(final()["fields"]!!.jsonArray.reversed()))),
            JsonObject(final() + ("attachments" to JsonArray(final()["attachments"]!!.jsonArray.map {
                JsonObject(it.jsonObject + ("nativeExtension" to JsonPrimitive("changed")))
            }))))) assertFalse(BitwardenSteamReplacementPolicy.historyFinalMatches(complete, changed))
        assertFalse(BitwardenSteamReplacementPolicy.historyFinalMatches(ready(), final()))
        // Ordinary replacement can tolerate changing transport URLs, but never unknown native data.
        val uploadedTransport = JsonObject(uploaded() + ("attachments" to JsonArray(uploaded()["attachments"]!!.jsonArray.map {
            JsonObject(it.jsonObject + ("url" to JsonPrimitive("https://storage.example.test/rotated")))
        })))
        assertTrue(BitwardenSteamReplacementPolicy.uploadedMatches(ready(), uploadedTransport))
    }

    private fun record(): BitwardenSteamReplacementRecord {
        val id = "11111111-1111-1111-1111-111111111111"
        return BitwardenSteamReplacementRecord(id,"c".repeat(64),"steam","r1",original().toString(),"a".repeat(64),
            "old",113,"b".repeat(64),"d".repeat(64),"22222222-2222-2222-2222-222222222222","76561198000000000","e".repeat(64),
            BitwardenAttachmentIntent(id,"c".repeat(64),"steam","r1","a".repeat(64),"2.new-key","2.new-name",97,"f".repeat(64),cipherHashVersion=1),"b".repeat(64))
    }
    private fun ready() = record().let { it.copy(upload = it.upload.copy(phase=BitwardenAttachmentPhase.VERIFIED,attachmentId="new",uploadType=0),
        phase=BitwardenSteamReplacementPhase.READY_TO_REMOVE,uploadedCipherJson=uploaded().toString()) }
    private fun attachment(id:String,key:String,name:String,size:Int)=buildJsonObject {
        put("id",id);put("key",key);put("fileName",name);put("size",size.toString());put("nativeExtension","preserved-$id")
    }
    private fun original()=buildJsonObject {
        put("id","steam");put("revisionDate","r1");put("name","2.cipher-name");put("key","2.cipher-key");put("extension","keep-original-extension")
        put("fields",buildJsonArray { add(buildJsonObject { put("name","2.marker");put("value","2.ready") });add(buildJsonObject { put("name","2.extra");put("value","2.original") }) })
        put("attachments",JsonArray(listOf(attachment("old","2.old-key","2.old-name",113),attachment("notes","2.notes-key","2.notes-name",81))))
    }
    private fun uploaded()=JsonObject(original()+mapOf("revisionDate" to JsonPrimitive("r2"),"attachments" to
        JsonArray(original()["attachments"]!!.jsonArray+attachment("new","2.new-key","2.new-name",97))))
    private fun final()=JsonObject(uploaded()+mapOf("revisionDate" to JsonPrimitive("r3"),"attachments" to
        JsonArray(uploaded()["attachments"]!!.jsonArray.filterNot { it.jsonObject["id"]!!.jsonPrimitive.content=="old" })))
}
