package com.kaustubh.budgie.backup

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Test

class RestoreFlowTest {
    @Test
    fun databaseImportFailureIsReturnedInsteadOfEscaping() = runBlocking {
        var finalized = false

        val result = restoreArchive(
            fetch = { "archive" },
            import = { error("database full") },
            finalize = { finalized = true },
        )

        assertFalse(result.isSuccess)
        assertFalse(finalized)
    }
}
