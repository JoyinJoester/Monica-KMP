package com.monicapass.kmp.mdbx

import java.nio.file.Path
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

/** Test-only key; production must supply its own authorized local-vault cipher. */
internal fun journaledSession(path: Path, device: String, dispatcher: CoroutineDispatcher = Dispatchers.IO) =
    NativeMdbxSession(path, device, dispatcher, journalFactory = { identity ->
        NativeMdbxJournal(path.toAbsolutePath().parent.resolve(".synthetic-journal").resolve(identity), JournalFixtureCipher)
    })
