package app.kilya.ui.device

import androidx.lifecycle.SavedStateHandle
import app.kilya.data.device.DeviceManager
import app.kilya.data.fuzzy.ThetaMaxRepository
import app.kilya.data.fuzzy.ThetaMaxStore
import app.kilya.data.repository.fake.FakeUserRepository
import app.kilya.data.tracking.TrackingController
import app.kilya.data.tracking.TrackingState
import app.kilya.data.tracking.TrackingTarget
import app.kilya.domain.fuzzy.Direction
import app.kilya.domain.fuzzy.ThetaMax
import app.kilya.domain.model.AppError
import app.kilya.domain.posture.Angles
import app.kilya.domain.posture.ClassifiedSample
import app.kilya.domain.posture.IgnoreReason
import app.kilya.domain.posture.PostureState
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Hareket aralığı ekranı (Ek C #40): canlı açıdan deneme, kayıt, kurulumdan çıkış. */
@OptIn(ExperimentalCoroutinesApi::class)
class ThetaMaxViewModelTest {

    private class MemoryStore : ThetaMaxStore {
        override val thetaMax = MutableStateFlow<ThetaMax?>(null)
        override suspend fun save(value: ThetaMax?) {
            thetaMax.value = value?.takeIf { it.complete }
        }
    }

    private val dispatcher = StandardTestDispatcher()
    private val live = MutableStateFlow<ClassifiedSample?>(null)
    private val trackingState = MutableStateFlow<TrackingState>(TrackingState.Idle)
    private val tracking = mockk<TrackingController> {
        every { live } returns this@ThetaMaxViewModelTest.live
        every { state } returns trackingState
    }
    private val manager = mockk<DeviceManager>(relaxed = true)
    private val users = FakeUserRepository()
    private val store = MemoryStore()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun test(block: suspend TestScope.() -> Unit) = runTest(dispatcher) { block() }

    private fun viewModel(setup: Boolean = true) =
        ThetaMaxViewModel(SavedStateHandle(mapOf("setup" to setup)), tracking, ThetaMaxRepository(users, store), manager)

    private fun moving(pitch: Double, roll: Double = 0.0) =
        ClassifiedSample(PostureState.IGNORED, 0.1, Angles(pitch, roll), IgnoreReason.MOVING)

    private suspend fun TestScope.measure(vm: ThetaMaxViewModel, direction: Direction, vararg angles: Pair<Double, Double>) {
        vm.start(direction)
        angles.forEach { (p, r) ->
            live.value = moving(p, r)
            advanceUntilIdle()
        }
        vm.finish()
    }

    @Test
    fun startsTrackingWhenIdleAndShowsSignal() = test {
        val vm = viewModel()
        advanceUntilIdle()
        coVerify { manager.startTracking() }
        assertEquals(LiveSignal.WAITING, vm.state.value.signal)

        live.value = ClassifiedSample(PostureState.IGNORED, 0.1, Angles(1.0, 0.0), IgnoreReason.NOT_CALIBRATED)
        advanceUntilIdle()
        assertEquals(LiveSignal.NOT_CALIBRATED, vm.state.value.signal)

        live.value = moving(1.0)
        advanceUntilIdle()
        assertEquals(LiveSignal.OK, vm.state.value.signal)
    }

    @Test
    fun doesNotRestartActiveTracking() = test {
        trackingState.value = TrackingState.Active(TrackingTarget("d", "a"))
        viewModel()
        advanceUntilIdle()
        coVerify(exactly = 0) { manager.startTracking() }
    }

    @Test
    fun trialTakesPeakInThatDirection() = test {
        val vm = viewModel()
        advanceUntilIdle()
        // Öne eğilip dönerken: en büyük pitch; geriye bakınca negatif
        measure(vm, Direction.FORWARD, 10.0 to 0.0, 55.0 to 0.0, 62.4 to 1.0, 30.0 to 0.0)
        assertEquals(listOf(62.4), vm.state.value.trials.of(Direction.FORWARD))
        measure(vm, Direction.LEFT, 0.0 to -12.0, 1.0 to -28.0, 0.0 to -5.0)
        assertEquals(28.0, vm.state.value.trials.value(Direction.LEFT)!!, 0.0)
        assertNull(vm.state.value.measuring)
    }

    @Test
    fun smallTrialWarnsButCounts() = test {
        val vm = viewModel()
        advanceUntilIdle()
        measure(vm, Direction.BACKWARD, -3.0 to 0.0, -6.0 to 0.0)
        assertEquals(Direction.BACKWARD, vm.state.value.lowTrial)
        assertEquals(6.0, vm.state.value.trials.value(Direction.BACKWARD)!!, 0.0)
    }

    @Test
    fun savesAllFourAndLeaves() = test {
        val vm = viewModel()
        advanceUntilIdle()
        vm.save()
        assertFalse("eksikken kaydedilmez", vm.state.value.saving)

        measure(vm, Direction.FORWARD, 62.0 to 0.0)
        measure(vm, Direction.BACKWARD, -24.0 to 0.0)
        measure(vm, Direction.RIGHT, 0.0 to 31.0)
        measure(vm, Direction.LEFT, 0.0 to -29.5)
        assertTrue(vm.state.value.trials.complete)

        users.failNext = AppError.Network
        vm.save()
        advanceUntilIdle()
        assertEquals(AppError.Network, vm.state.value.error)
        assertNull(store.thetaMax.value)

        vm.save()
        advanceUntilIdle()
        val expected = ThetaMax(62.0, 24.0, 31.0, 29.5)
        assertEquals(expected, users.thetaMax)
        assertEquals(expected, store.thetaMax.value)
        assertEquals(Unit, vm.exits.first())
    }

    @Test
    fun storedValuesArePrefilled() = test {
        store.save(ThetaMax(60.0, 20.0, 30.0, 30.0))
        val vm = viewModel(setup = false)
        advanceUntilIdle()
        assertTrue(vm.state.value.trials.complete)
        assertFalse(vm.state.value.setup)
    }
}
