package com.monicapass.kmp.providers.mdbx

import kotlin.test.*

class MdbxFolderIndexTest {
    private fun folder(id: String, parent: String? = null) = MdbxFolder(id, id, parent, false)
    @Test fun nestedPathsAndOrphansStayReachableWithoutChangingNativeLinks() {
        val source = listOf(folder("parent"), folder("child", "parent"), folder("grandchild", "child"), folder("orphan", "missing"))
        val index = MdbxFolderIndex(source)
        assertEquals(setOf("parent", "orphan"), index.children(null).map { it.id }.toSet())
        assertEquals(listOf("child"), index.children("parent").map { it.id })
        assertEquals(listOf("parent", "child", "grandchild"), index.ancestors("grandchild").map { it.id })
        assertEquals("child", index.parent("grandchild")?.id)
        assertEquals("missing", source.last().parentId)
    }
    @Test fun cyclesAndSelfLinksRemainVisibleAndPathsTerminate() {
        val index = MdbxFolderIndex(listOf(folder("a", "b"), folder("b", "a"), folder("self", "self")))
        assertEquals(3, index.children(null).size)
        assertEquals(listOf("a"), index.ancestors("a").map { it.id })
        assertNull(index.parent("self"))
    }
}
