package app.kilya.data.ble.fake

import app.kilya.data.ble.BleConnectionState
import app.kilya.data.ble.BleError
import app.kilya.data.ble.BleResult
import app.kilya.data.ble.BleSample
import app.kilya.data.ble.CalibrationEvent
import app.kilya.data.ble.protocol.DeviceStatus
import app.kilya.data.ble.protocol.OrientPacket
import app.kilya.data.ble.protocol.RawPacket
import app.kilya.data.ble.protocol.StreamModeCode
import app.kilya.data.ble.protocol.missedPackets
import app.kilya.domain.model.AppClock
import java.time.Instant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Sahte cihazın gerçek protokol davranışını taklidi; sanal saatle (İş 5.9). */
@OptIn(ExperimentalCoroutinesApi::class)
class FakeBleDeviceTest {

    private fun TestScope.clock() = object : AppClock {
        override fun now(): Instant = Instant.ofEpochMilli(currentTime)
        override fun elapsedNanos(): Long = currentTime * 1_000_000
    }

    private fun TestScope.device(scenario: Scenario = Scenario.good(), initialSeq: Int = 0) =
        FakeBleDevice(backgroundScope, clock(), scenario, initialSeq = initialSeq)

    private fun TestScope.collectSamples(device: FakeBleDevice): MutableList<BleSample> {
        val samples = mutableListOf<BleSample>()
        backgroundScope.launch { device.samples.collect { samples += it } }
        runCurrent()
        return samples
    }

    @Test
    fun scanFindsTheFakeDeviceAndReturnsToIdle() = runTest {
        val device = device()
        val results = device.scan().toList()
        assertEquals(FakeBleDevice.ADDRESS, results.last().single().address)
        assertEquals(BleConnectionState.Idle, device.state.value)
    }

    @Test
    fun connectReportsDeviceInfo() = runTest {
        val device = device()
        val info = (device.connect(FakeBleDevice.ADDRESS) as BleResult.Ok).value!!
        assertEquals(1, info.protocolVersion)
        assertFalse(info.calibrated)
        assertEquals(BleConnectionState.Connected(FakeBleDevice.ADDRESS, info), device.state.value)
    }

    @Test
    fun commandsRequireConnection() = runTest {
        val device = device()
        assertEquals(BleResult.Err(BleError.NotConnected), device.startStream(400))
        assertEquals(BleResult.Err(BleError.NotConnected), device.startCalibration())
    }

    @Test
    fun streamEmitsAtRequestedPeriodWithIncreasingSeq() = runTest {
        val device = device()
        val samples = collectSamples(device)
        device.connect(FakeBleDevice.ADDRESS)
        device.startStream(400)
        assertTrue(device.state.value is BleConnectionState.Streaming)

        advanceTimeBy(2_000)
        runCurrent()

        assertEquals(5, samples.size)
        val packets = samples.map { it.packet as OrientPacket }
        assertEquals(listOf(1, 2, 3, 4, 5), packets.map { it.seq })
        assertTrue("iyi duruş senaryosu", packets.all { it.pitch in 3.0..7.0 })
        assertTrue("kalibrasyondan önce", packets.none { it.calibrated })
        // Örnekler arası süre telefon saatinden ölçülebilir
        assertEquals(400_000_000L, samples[1].receivedAtNanos - samples[0].receivedAtNanos)
    }

    @Test
    fun seqWrapsAround() = runTest {
        val device = device(initialSeq = 65_534)
        val samples = collectSamples(device)
        device.connect(FakeBleDevice.ADDRESS)
        device.startStream(100)
        advanceTimeBy(300)
        runCurrent()

        val seqs = samples.map { it.packet.seq }
        assertEquals(listOf(65_535, 0, 1), seqs)
        assertEquals(0, missedPackets(seqs[0], seqs[1]))
    }

    @Test
    fun rawModeEmitsRawPackets() = runTest {
        val device = device()
        val samples = collectSamples(device)
        device.connect(FakeBleDevice.ADDRESS)
        device.startStream(200, StreamModeCode.RAW)
        advanceTimeBy(200)
        runCurrent()
        assertTrue(samples.single().packet is RawPacket)
    }

    @Test
    fun invalidPeriodIsRejected() = runTest {
        val device = device()
        device.connect(FakeBleDevice.ADDRESS)
        assertEquals(BleResult.Err(BleError.Rejected(DeviceStatus.BAD_PARAMETER, 2)), device.startStream(10))
    }

    @Test
    fun calibrationReportsProgressThenValuesAndMarksSamples() = runTest {
        val device = device()
        val events = mutableListOf<CalibrationEvent>()
        backgroundScope.launch { device.calibrationEvents.collect { events += it } }
        val samples = collectSamples(device)
        device.connect(FakeBleDevice.ADDRESS)
        device.startStream(400)

        assertEquals(BleResult.Ok(Unit), device.startCalibration(2))
        advanceTimeBy(2_500)
        runCurrent()

        assertEquals(listOf(0, 25, 50, 75, 100), events.filterIsInstance<CalibrationEvent.Progress>().map { it.percent })
        val done = events.last() as CalibrationEvent.Done
        assertTrue(done.result.ok)
        assertEquals(FakeBleDevice.MOUNT_TILT, done.result.mountTiltDeg!!, 0.0)
        assertTrue((device.getInfo() as BleResult.Ok).value.calibrated)

        advanceTimeBy(400)
        runCurrent()
        assertTrue("kalibrasyondan sonraki örnekler kalibre", (samples.last().packet as OrientPacket).calibrated)
    }

    @Test
    fun calibrationWhileMovingIsRejected() = runTest {
        val device = device(Scenario.moving())
        val events = mutableListOf<CalibrationEvent>()
        backgroundScope.launch { device.calibrationEvents.collect { events += it } }
        device.connect(FakeBleDevice.ADDRESS)
        device.startStream(400)

        device.startCalibration(2)
        advanceTimeBy(2_500)
        runCurrent()

        val done = (events.last() as CalibrationEvent.Done).result
        assertEquals(DeviceStatus.MOVING, done.status)
        assertFalse((device.getInfo() as BleResult.Ok).value.calibrated)
    }

    @Test
    fun secondCalibrationWhileBusyIsRejected() = runTest {
        val device = device()
        device.connect(FakeBleDevice.ADDRESS)
        device.startCalibration(2)
        assertEquals(BleResult.Err(BleError.Rejected(DeviceStatus.BUSY, 3)), device.startCalibration(2))
    }

    @Test
    fun linkLossStopsStreamAndReconnects() = runTest {
        val device = device()
        val samples = collectSamples(device)
        device.connect(FakeBleDevice.ADDRESS)
        device.startStream(400)
        advanceTimeBy(800)
        runCurrent()

        val states = mutableListOf<BleConnectionState>()
        backgroundScope.launch { device.state.collect { states += it } }
        runCurrent()
        device.simulateLinkLoss()
        val countAfterLoss = samples.size
        advanceTimeBy(2_000)
        runCurrent()

        assertTrue(states.any { it is BleConnectionState.Reconnecting })
        assertTrue("yeniden bağlandı, akış kapalı", device.state.value is BleConnectionState.Connected)
        assertEquals("kopukken örnek gelmez", countAfterLoss, samples.size)
    }

    @Test
    fun clearCalibration() = runTest {
        val device = device()
        device.connect(FakeBleDevice.ADDRESS)
        device.startCalibration(1)
        advanceTimeBy(1_500)
        assertTrue(device.calibrated)
        device.clearCalibration()
        assertFalse(device.calibrated)
    }

    @Test
    fun csvScenarioReplaysAndLoops() {
        val csv = CsvScenario.parse(
            """
            t_ms,pitch_dev_deg,roll_dev_deg,calibrated,moving
            0,4.5,1.2,1,0
            400,26.0,-3.0,1,0
            800,12.0,5.0,1,1
            """.trimIndent(),
        )
        assertEquals(3, csv.size)
        assertEquals(FakeReading(4.5, 1.2, false), csv.reading(0, 0))
        assertEquals(FakeReading(12.0, 5.0, true), csv.reading(2, 0))
        assertEquals("başa döner", FakeReading(4.5, 1.2, false), csv.reading(3, 0))
    }

    @Test
    fun mixedScenarioCyclesGoodBadMoving() {
        val s = Scenario.mixed()
        assertTrue(s.reading(0, 10_000).pitch < 10)
        assertTrue(s.reading(0, 35_000).pitch > 20)
        assertTrue(s.reading(0, 47_000).moving)
        assertTrue("döngü başa döner", s.reading(0, 55_000).pitch < 10)
    }
}
