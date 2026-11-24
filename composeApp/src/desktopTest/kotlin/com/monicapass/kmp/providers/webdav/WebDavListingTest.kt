package com.monicapass.kmp.providers.webdav

import kotlinx.coroutines.runBlocking
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WebDavListingTest {
    private val endpoint = WebDavEndpoint(WebDavAccount("https://vault.example/dav/", "", ""))

    @Test fun namespaceAwareListKeepsSuccessfulPropertiesAndDirectChildrenOnly() {
        val xml = listing(
            response("/dav/folder/", "self", directory = true),
            response("/dav/folder/child.kdbx", "Shown name", size = "42", etag = "&quot;strong&quot;", modified = "Wed, 21 Oct 2015 07:28:00 GMT"),
            response("nested/", "Nested", directory = true),
            response("/dav/folder/deep/hidden.kdbx", "not a child"),
            response("https://other.example/dav/folder/foreign.kdbx", "foreign"),
            response("/outside/hidden.kdbx", "outside base"),
            response("/dav/folder/denied.kdbx", "failed propstat", status = "HTTP/1.1 403 Forbidden"),
        )
        val entries = parseWebDavListing(xml, endpoint, WebDavPath("folder"))
        assertEquals(listOf("folder/nested", "folder/child.kdbx"), entries.map { it.path.value })
        assertTrue(entries[0].directory)
        assertFalse(entries[1].directory)
        assertEquals("Shown name", entries[1].name)
        assertEquals(42L, entries[1].sizeBytes)
        assertEquals("\"strong\"", entries[1].etag)
        assertEquals(1_445_412_480_000L, entries[1].modifiedAtEpochMillis)
    }

    @Test fun encodedNamesPreserveUnicodeAndLiteralPercentWithoutAllowingEncodedSlashes() {
        val entries = parseWebDavListing(listing(
            response("/dav/%E6%96%87%E4%BB%B6%20%25%23%3F.kdbx", ""),
            response("/dav/%252e%252e", ""),
            response("/dav/%2Fescape", "encoded slash"),
            response("/dav/%5Cescape", "encoded backslash"),
            response("/dav/%00escape", "control"),
            response("/dav/file.kdbx?download=1", "query"),
            response("/dav/file.kdbx#fragment", "fragment"),
            response("https://user:password@vault.example/dav/file.kdbx", "embedded credentials"),
            response("http://vault.example/dav/file.kdbx", "wrong scheme"),
            response("https://vault.example:444/dav/file.kdbx", "wrong port"),
        ), endpoint, WebDavPath.Root)
        assertEquals(setOf("文件 %#?.kdbx", "%2e%2e"), entries.map { it.path.value }.toSet())
        assertEquals(entries.map { it.path.name }, entries.map { it.name })
    }

    @Test fun conflictingDuplicateEntriesRejectAmbiguousServerListing() {
        val identical = response("/dav/file.kdbx", "File", size = "1")
        assertEquals(1, parseWebDavListing(listing(identical, identical), endpoint, WebDavPath.Root).size)
        val failure = assertFailsWith<WebDavException> {
            parseWebDavListing(listing(identical, response("/dav/file.kdbx", "File", size = "2")), endpoint, WebDavPath.Root)
        }
        assertEquals(WebDavErrorKind.INVALID_RESPONSE, failure.kind)
    }

    @Test fun doctypeExternalEntitiesAndMalformedRootFailClosed() {
        val dangerous = """<?xml version="1.0"?><!DOCTYPE d:multistatus [<!ENTITY xxe SYSTEM "file:///nonexistent-monicasynthetic">]><d:multistatus xmlns:d="DAV:"><d:response><d:href>&xxe;</d:href></d:response></d:multistatus>"""
        listOf(dangerous, "<multistatus/>", "<d:other xmlns:d=\"DAV:\"/>", "<broken>").forEach { xml ->
            assertEquals(WebDavErrorKind.INVALID_RESPONSE, assertFailsWith<WebDavException> {
                parseWebDavListing(xml.encodeToByteArray(), endpoint, WebDavPath.Root)
            }.kind)
        }
    }

    @Test fun excessiveListingEntriesAreBounded() {
        val entry = response("/dav/file.kdbx", "File")
        assertEquals(WebDavErrorKind.TOO_LARGE, assertFailsWith<WebDavException> {
            parseWebDavListing(listing(*Array(10_001) { entry }), endpoint, WebDavPath.Root)
        }.kind)
    }

    @Test fun propfindUsesDepthOneEncodedDirectoryAndBoundedBody() = runBlocking {
        LoopbackDav().use { dav ->
            dav.responder = { request ->
                if (request.method == "PROPFIND") DavReply(207, listing(response("/dav/folder/file.kdbx", "File"))) else null
            }
            assertEquals(listOf(WebDavPath("folder/file.kdbx")), dav.client().list(WebDavPath("folder")).map { it.path })
            val request = dav.requests.single()
            assertEquals("PROPFIND", request.method)
            assertEquals("/dav/folder/", request.rawPath)
            assertEquals("1", request.header("Depth"))
            assertTrue(request.body.decodeToString().contains("<d:propfind"))
            dav.responder = { DavReply(207, ByteArray(4 * 1024 * 1024 + 1)) }
            assertEquals(WebDavErrorKind.TOO_LARGE, assertFailsWith<WebDavException> { dav.client().list() }.kind)
        }
    }

    private fun listing(vararg responses: String): ByteArray =
        ("<d:multistatus xmlns:d=\"DAV:\">" + responses.joinToString("") + "</d:multistatus>").encodeToByteArray()

    private fun response(href: String, name: String, directory: Boolean = false, size: String = "0", etag: String = "",
        modified: String = "", status: String = "HTTP/1.1 200 OK"): String =
        """<d:response><d:href>$href</d:href><d:propstat><d:prop><d:displayname>$name</d:displayname><d:resourcetype>${if (directory) "<d:collection/>" else ""}</d:resourcetype><d:getcontentlength>$size</d:getcontentlength><d:getetag>$etag</d:getetag><d:getlastmodified>$modified</d:getlastmodified></d:prop><d:status>$status</d:status></d:propstat></d:response>"""
}
