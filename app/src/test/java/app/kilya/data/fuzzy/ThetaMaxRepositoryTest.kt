package app.kilya.data.fuzzy

import app.kilya.data.repository.fake.FakeUserRepository
import app.kilya.domain.fuzzy.FuzzyModelTest
import app.kilya.domain.fuzzy.ThetaMax
import app.kilya.domain.model.AppError
import app.kilya.domain.model.AppResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ek C #40: θmax sunucuda, yerel kopyası izlemeye fuzzy modeli verir. */
class ThetaMaxRepositoryTest {

    private class MemoryStore : ThetaMaxStore {
        override val thetaMax = MutableStateFlow<ThetaMax?>(null)
        override suspend fun save(value: ThetaMax?) {
            thetaMax.value = value?.takeIf { it.complete }
        }
    }

    private val measured = ThetaMax(62.5, 24.0, 31.0, 29.5)
    private val users = FakeUserRepository()
    private val store = MemoryStore()
    private val repo = ThetaMaxRepository(users, store)

    @Test
    fun saveWritesServerThenLocal() = runTest {
        assertTrue(repo.save(measured) is AppResult.Ok)
        assertEquals(measured, users.thetaMax)
        assertEquals(measured, store.thetaMax.value)
    }

    @Test
    fun failedSaveKeepsLocalCopy() = runTest {
        store.save(measured)
        users.failNext = AppError.Network
        assertTrue(repo.save(ThetaMax(70.0, 20.0, 30.0, 30.0)) is AppResult.Err)
        assertEquals(measured, store.thetaMax.value)
    }

    @Test
    fun refreshFollowsServerIncludingEmpty() = runTest {
        users.thetaMax = measured
        repo.refresh()
        assertEquals(measured, store.thetaMax.value)

        // Başka hesap ya da sunucuda ölçüm yok: eski yerel kopya kullanılmaz
        users.thetaMax = ThetaMax()
        repo.refresh()
        assertNull(store.thetaMax.value)
    }

    @Test
    fun offlineRefreshKeepsLocalCopy() = runTest {
        store.save(measured)
        users.failNext = AppError.Network
        repo.refresh()
        assertEquals(measured, store.thetaMax.value)
    }

    @Test
    fun sourceGivesPipelineOnlyWithThetaMax() = runTest {
        val source = ThetaMaxFuzzySource(FuzzyModelTest.loadModel(), repo)
        assertNull("ölçülmediyse boru hattı yok", source.pipelines().first())

        users.thetaMax = measured
        val emitted = source.pipelines().take(2).toList()
        assertNotNull("sunucudan tazelenince gelir", emitted.last())
        assertEquals(measured, emitted.last()!!.thetaMax)
    }
}
