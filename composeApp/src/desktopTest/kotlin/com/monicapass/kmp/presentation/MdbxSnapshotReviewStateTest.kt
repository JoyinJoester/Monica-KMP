package com.monicapass.kmp.presentation

import com.monicapass.kmp.providers.mdbx.*
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import kotlin.test.*

class MdbxSnapshotReviewStateTest {
    @Test fun refreshRevokesPreviewAndRestoreRequiresANewReview() = runBlocking {
        withFixture {
            state.inspectSnapshot(snapshot); yield()
            assertNotNull(state.snapshotPreview)
            session.current = object : MdbxRevision {}
            state.refresh(); yield()
            assertNull(state.snapshotPreview)
            state.changeSnapshot(MdbxSnapshotAction.RESTORE, snapshot.id) { fail("stale restore") }; yield()
            assertEquals(0, session.restores)
            state.inspectSnapshot(snapshot); yield()
            state.changeSnapshot(MdbxSnapshotAction.RESTORE, snapshot.id) {}; yield()
            assertEquals(1, session.restores)
            assertSame(session.current, session.restoredRevision)
        }
    }

    @Test fun aFailedRefreshAlsoRevokesThePreviouslyReviewedVersion() = runBlocking {
        withFixture {
            state.inspectSnapshot(snapshot); yield()
            session.failRefresh = true
            state.refresh(); yield()
            assertEquals(MdbxProblem.CHANGED, state.problem)
            assertNull(state.snapshotPreview)
            state.changeSnapshot(MdbxSnapshotAction.RESTORE, snapshot.id) { fail("stale restore") }; yield()
            assertEquals(0, session.restores)
        }
    }

    @Test fun anExternalWriteAfterReviewCannotBeRestoredOver() = runBlocking {
        withFixture {
            state.inspectSnapshot(snapshot); yield()
            session.current = object : MdbxRevision {}
            state.changeSnapshot(MdbxSnapshotAction.RESTORE, snapshot.id) { fail("external change overwritten") }; yield()
            assertEquals(MdbxProblem.CHANGED, state.problem)
            assertEquals(0, session.restores)
            assertNull(state.snapshotPreview)
        }
    }

    @Test fun latePreviewAfterBackgroundCannotRepopulateTheScreen() = runBlocking {
        withFixture {
            val started = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
            session.previewStarted = started; session.previewRelease = release
            state.inspectSnapshot(snapshot); started.await()
            state.updateForeground(false); release.complete(Unit); yield(); delay(30)
            assertNull(state.snapshotPreview); assertNull(state.snapshots); assertFalse(state.unlocked)
        }
    }

    private class Fixture(scope: CoroutineScope) {
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
        val snapshot = MdbxSnapshot("snapshot", "before", "2026-11-20T12:00:00Z", false, true)
        val session = Session(snapshot)
        val gateway = object : MdbxWorkspaceGateway by UnavailableMdbxWorkspaceGateway {
            override val available = true
            override fun session(location: String) = session
        }
        val state = MdbxWorkspaceState(vault, scope, gateway)
    }
    private suspend fun CoroutineScope.withFixture(test: suspend Fixture.() -> Unit) {
        val fixture = Fixture(this)
        try {
            fixture.vault.create("local-master")
            fixture.state.connect(SavedMdbxConnection("synthetic", "synthetic"), "native-master", null, false, false) {}; yield()
            fixture.state.showSnapshots(); yield()
            fixture.test()
        } finally { fixture.state.lock(true); fixture.vault.close() }
    }
    private class Session(private val snapshot: MdbxSnapshot) : MdbxWorkspaceSession {
        var current: MdbxRevision = object : MdbxRevision {}
        var failRefresh = false
        var restores = 0
        var restoredRevision: MdbxRevision? = null
        var previewStarted: CompletableDeferred<Unit>? = null
        var previewRelease: CompletableDeferred<Unit>? = null
        override suspend fun open(password: String, key: ByteArray?, create: Boolean, glitter: Boolean): MdbxRevision = current
        override suspend fun folders(cursor: String?, expected: MdbxRevision?, deleted: Boolean): MdbxPage<MdbxFolder> {
            if (failRefresh) throw MdbxWorkspaceException(MdbxProblem.CHANGED)
            return MdbxPage(emptyList(), null, current)
        }
        override suspend fun items(folder: String, expected: MdbxRevision, cursor: String?, deleted: Boolean) = MdbxPage<MdbxItem>(emptyList(), null, current)
        override suspend fun reveal(id: String, expected: MdbxRevision): MdbxDetail = error("unused")
        override suspend fun write(expected: MdbxRevision, change: MdbxChange): MdbxWriteResult = error("unused")
        override suspend fun snapshots(expected: MdbxRevision, cursor: String?) = MdbxPage(listOf(snapshot), null, current)
        override suspend fun snapshotPreview(expected: MdbxRevision, id: String): MdbxSnapshotPreview {
            previewStarted?.let { start -> withContext(NonCancellable) { start.complete(Unit); previewRelease!!.await() } }
            return MdbxSnapshotPreview(id, emptyList(), emptyList())
        }
        override suspend fun changeSnapshot(expected: MdbxRevision, action: MdbxSnapshotAction, value: String): MdbxWriteResult {
            if (expected !== current) throw MdbxWorkspaceException(MdbxProblem.CHANGED)
            restores++; restoredRevision = expected
            return MdbxWriteResult(current, "encrypted-recovery")
        }
        override fun lock() {}
    }
}
