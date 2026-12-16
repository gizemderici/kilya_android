package app.kilya.data.ble

import app.kilya.data.ble.fake.FakeBleDevice
import app.kilya.data.ble.protocol.KilyaProtocol
import app.kilya.domain.model.AppClock
import io.mockk.mockk
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.test.TestScope
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Gerçek kart / sahte cihaz seçimi ve kart adının dilden bağımsız tanınması (İş 5.3). */
class BleRoutingTest {

    private val clock = object : AppClock {
        override fun now(): Instant = Instant.EPOCH
        override fun elapsedNanos() = 0L
    }

    @Test
    fun kilyaNameIsRecognisedWhateverTheSuffixOrCase() {
        assertTrue(AndroidBleClient.isKilya("KilyaS3-5142", emptyList()))
        assertTrue(AndroidBleClient.isKilya("KILYA", emptyList()))
        assertTrue(AndroidBleClient.isKilya("kilya-test", emptyList()))
        assertFalse(AndroidBleClient.isKilya("YONCA", emptyList()))
        assertFalse(AndroidBleClient.isKilya(null, emptyList()))
    }

    @Test
    fun serviceUuidAloneIsEnough() {
        assertTrue(AndroidBleClient.isKilya(null, listOf(KilyaProtocol.SERVICE)))
        assertFalse(AndroidBleClient.isKilya(null, listOf(UUID.fromString("4b490001-0000-0000-0000-000000000000"))))
    }

    @Test
    fun fakeAddressGoesToFakeDeviceOthersToRealCard() {
        val scope = TestScope()
        val real = mockk<BleClient>(relaxed = true)
        val fake = FakeBleDevice(scope, clock)
        val router = RoutingBleClient(real, fake, includeFake = true, scope = scope)
        assertSame(fake, router.clientFor(FakeBleDevice.ADDRESS))
        assertSame(real, router.clientFor("CC:BA:97:12:51:42"))
    }
}
