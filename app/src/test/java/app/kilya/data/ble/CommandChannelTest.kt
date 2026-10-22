package app.kilya.data.ble

import app.kilya.data.ble.protocol.DeviceStatus
import app.kilya.data.ble.protocol.StreamModeCode
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Komut / yanıt eşleştirme, zaman aşımı, tek sıra, kalibrasyon olayları (İş 5.5). */
@OptIn(ExperimentalCoroutinesApi::class)
class CommandChannelTest {

    private fun hex(s: String): ByteArray = s.split(" ").map { it.toInt(16).toByte() }.toByteArray()

    /**
     * Cihaz taklidi: yazılan komuta [latencyMs] sonra [reply] ile yanıt verir.
     * Yazılan komutları ve yazma zamanlarını kaydeder.
     */
    private class FakeDevice(private val scope: TestScope, private val latencyMs: Long = 50) {
        lateinit var channel: CommandChannel
        val writes = mutableListOf<Pair<Long, ByteArray>>()
        var reply: (ByteArray) -> ByteArray? = { cmd -> byteArrayOf(cmd[0], 0) }
        var writeSucceeds = true

        suspend fun write(cmd: ByteArray): Boolean {
            writes += scope.currentTime to cmd
            if (!writeSucceeds) return false
            scope.launch {
                delay(latencyMs)
                reply(cmd)?.let(channel::onResponse)
            }
            return true
        }
    }

    private fun TestScope.setup(latencyMs: Long = 50): FakeDevice {
        val device = FakeDevice(this, latencyMs)
        device.channel = CommandChannel(write = device::write)
        return device
    }

    @Test
    fun getInfoIsMatchedAndDecoded() = runTest {
        val device = setup()
        device.reply = { hex("01 00 01 01 02 03 01 90 01 01") }

        val info = (device.channel.getInfo() as BleResult.Ok).value

        assertEquals("1.2.3", info.firmwareVersion)
        assertTrue(info.calibrated)
        assertEquals(false, info.streaming)
    }

    @Test
    fun streamStartWritesExpectedBytes() = runTest {
        val device = setup()
        assertEquals(BleResult.Ok(Unit), device.channel.startStream(400, StreamModeCode.ORIENT))
        assertEquals("20 90 01 01", device.writes.single().second.joinToString(" ") { "%02X".format(it) })
    }

    @Test
    fun deviceErrorStatusBecomesRejected() = runTest {
        val device = setup()
        device.reply = { hex("10 03") }
        assertEquals(BleResult.Err(BleError.Rejected(DeviceStatus.BUSY, 3)), device.channel.startCalibration())
    }

    @Test
    fun noAnswerTimesOutAfterThreeSeconds() = runTest {
        val device = setup()
        device.reply = { null }
        val result = device.channel.getInfo()
        assertEquals(BleResult.Err(BleError.Timeout), result)
        assertEquals(3_000L, currentTime)
    }

    @Test
    fun responseForAnotherCommandIsIgnored() = runTest {
        val device = setup()
        // Geç gelen başka bir komutun yanıtı beklenen komutu tamamlamamalı
        device.reply = { hex("21 00") }
        assertEquals(BleResult.Err(BleError.Timeout), device.channel.startStream(400, StreamModeCode.ORIENT))
    }

    @Test
    fun commandsAreSerialized() = runTest {
        val device = setup(latencyMs = 200)
        val first = async { device.channel.startStream(400, StreamModeCode.ORIENT) }
        val second = async { device.channel.stopStream() }
        assertEquals(BleResult.Ok(Unit), first.await())
        assertEquals(BleResult.Ok(Unit), second.await())
        // İkinci komut ancak ilkinin yanıtından sonra yazıldı
        assertEquals(listOf(0L, 200L), device.writes.map { it.first })
    }

    @Test
    fun writeFailureIsIoError() = runTest {
        val device = setup()
        device.writeSucceeds = false
        assertTrue((device.channel.stopStream() as BleResult.Err).error is BleError.Io)
    }

    @Test
    fun disconnectReleasesWaitingCommand() = runTest {
        val device = setup()
        device.reply = { null }
        val result = async { device.channel.getInfo() }
        advanceTimeBy(500)
        device.channel.onDisconnected()
        runCurrent()
        assertEquals(BleResult.Err(BleError.NotConnected), result.await())
        assertEquals("3 sn beklemeden döndü", 500L, currentTime)
    }

    @Test
    fun calibrationEventsArePublishedSeparately() = runTest {
        val device = setup()
        val events = mutableListOf<CalibrationEvent>()
        backgroundScope.launch { device.channel.calibrationEvents.collect { events += it } }
        runCurrent()

        device.reply = { hex("10 00") }
        assertEquals(BleResult.Ok(Unit), device.channel.startCalibration(2))
        device.channel.onResponse(hex("90 32"))
        device.channel.onResponse(hex("91 00 5E 01 D6 FF 12 00 05 00"))
        runCurrent()

        assertEquals(CalibrationEvent.Progress(50), events[0])
        val done = (events[1] as CalibrationEvent.Done).result
        assertEquals(3.5, done.mountTiltDeg!!, 0.0)
    }

    @Test
    fun calibrationEventDoesNotCompleteAWaitingCommand() = runTest {
        val device = setup()
        // Komut beklerken gelen kalibrasyon olayı yanıt sayılmamalı
        device.reply = { hex("90 10") }
        assertEquals(BleResult.Err(BleError.Timeout), device.channel.stopStream())
    }
}
