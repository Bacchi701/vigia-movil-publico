package com.vigiamovil.ui

import androidx.lifecycle.SavedStateHandle
import com.vigiamovil.core.backup.BackupProblem
import com.vigiamovil.core.backup.RecordCounts
import com.vigiamovil.data.BackupResult
import com.vigiamovil.data.VigiaRepository
import com.vigiamovil.ui.screens.BackupMode
import com.vigiamovil.ui.screens.BackupState
import com.vigiamovil.ui.screens.BackupViewModel
import com.vigiamovil.ui.screens.PendingFile
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

private const val FILE = "content://copias/1"
private val SAVED = BackupResult.Exported(RecordCounts(1, 2, 3, 4), 1_000)
private val WIPED = CharArray(8)

private class BackupRepository : VigiaRepository by SlowReportsRepository() {
    /** La respuesta de la próxima copia o restauración; mientras no llegue, sigue en marcha. */
    var answer = CompletableDeferred<BackupResult>()
    val passwords = mutableListOf<String>()
    val discarded = mutableListOf<String>()

    override suspend fun exportHistory(uri: String, password: CharArray): BackupResult {
        passwords += String(password)
        return answer.await()
    }

    override suspend fun restoreHistory(uri: String, password: CharArray): BackupResult {
        passwords += String(password)
        return answer.await()
    }

    var name: String? = null

    override suspend fun fileName(uri: String): String? = name

    override suspend fun discardEmptyFile(uri: String) {
        discarded += uri
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class BackupViewModelTest {
    private val repository = BackupRepository()
    private val saved = SavedStateHandle()

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun password() = "12345678".toCharArray()

    @Test
    fun `a chosen file waits for the password, also if the process is recreated`() {
        BackupViewModel(repository, saved).choose(BackupMode.RESTORE, FILE)

        assertEquals(PendingFile(BackupMode.RESTORE, FILE), BackupViewModel(repository, saved).state.value.pending)
    }

    @Test
    fun `only a file given by the picker is accepted`() {
        for (uri in listOf("file:///data/data/com.vigiamovil/databases/vigia.db", "/sdcard/copia", "")) {
            val viewModel = BackupViewModel(repository, saved)
            viewModel.choose(BackupMode.EXPORT, uri)
            assertNull(viewModel.state.value.pending)
            assertNull(BackupViewModel(repository, SavedStateHandle(mapOf("mode" to "EXPORT", "uri" to uri))).state.value.pending)
        }
        val unknownMode = SavedStateHandle(mapOf("mode" to "x", "uri" to FILE))
        assertNull(BackupViewModel(repository, unknownMode).state.value.pending)
    }

    @Test
    fun `the waiting file shows its name, also after the process is recreated`() {
        repository.name = "vigia.vigia"
        val viewModel = BackupViewModel(repository, saved)
        viewModel.choose(BackupMode.EXPORT, FILE)
        val expected = PendingFile(BackupMode.EXPORT, FILE, "vigia.vigia")

        assertEquals(expected, viewModel.state.value.pending)
        assertEquals(expected, BackupViewModel(repository, saved).state.value.pending)
    }

    @Test
    fun `the password is used once and wiped, and the result stays`() {
        val viewModel = BackupViewModel(repository, saved)
        viewModel.choose(BackupMode.EXPORT, FILE)
        val password = password()

        viewModel.submit(password)
        assertEquals(BackupMode.EXPORT, viewModel.state.value.working)
        repository.answer.complete(SAVED)

        assertEquals(listOf("12345678"), repository.passwords)
        assertArrayEquals(WIPED, password)
        assertEquals(BackupState(result = SAVED), viewModel.state.value)
        assertNull(BackupViewModel(repository, saved).state.value.pending)
    }

    @Test
    fun `a wrong password keeps the file to try again, other rejections do not`() {
        val viewModel = BackupViewModel(repository, saved)
        viewModel.choose(BackupMode.RESTORE, FILE)

        val wrong = BackupResult.Rejected(BackupProblem.WRONG_PASSWORD_OR_DAMAGED)
        repository.answer.complete(wrong)
        viewModel.submit(password())
        assertEquals(BackupState(pending = PendingFile(BackupMode.RESTORE, FILE), result = wrong), viewModel.state.value)

        val other = BackupResult.Rejected(BackupProblem.NOT_A_BACKUP)
        repository.answer = CompletableDeferred(other)
        viewModel.submit(password())
        assertEquals(BackupState(result = other), viewModel.state.value)
    }

    @Test
    fun `while it works nothing else starts`() {
        val viewModel = BackupViewModel(repository, saved)
        viewModel.choose(BackupMode.EXPORT, FILE)
        viewModel.submit(password())
        val second = password()

        viewModel.submit(second)
        viewModel.choose(BackupMode.RESTORE, "content://copias/2")
        viewModel.cancel()

        assertEquals(1, repository.passwords.size)
        assertArrayEquals(WIPED, second)
        assertEquals(PendingFile(BackupMode.EXPORT, FILE), viewModel.state.value.pending)
        assertEquals(emptyList<String>(), repository.discarded)
    }

    @Test
    fun `cancelling a copy removes its empty file, cancelling a restore touches nothing`() {
        val viewModel = BackupViewModel(repository, saved)
        viewModel.choose(BackupMode.RESTORE, FILE)
        viewModel.cancel()
        assertEquals(emptyList<String>(), repository.discarded)

        viewModel.choose(BackupMode.EXPORT, FILE)
        viewModel.cancel()
        assertEquals(listOf(FILE), repository.discarded)
        assertEquals(BackupState(), viewModel.state.value)
    }

    @Test
    fun `a failure is told apart and never leaves it working`() {
        val viewModel = BackupViewModel(repository, saved)
        viewModel.choose(BackupMode.RESTORE, FILE)
        repository.answer.completeExceptionally(SecurityException("sin acceso"))
        val password = password()

        viewModel.submit(password)

        assertEquals(BackupState(failed = BackupMode.RESTORE), viewModel.state.value)
        assertArrayEquals(WIPED, password)
    }
}
