package app.kilya.ui.home

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ana ekrandaki "Kalibrasyon" kısayolu: cihaz varken, sorun kartıyla çakışmadan. */
class CalibrationShortcutTest {

    @Test
    fun shownWithDevice() {
        assertTrue(showCalibrationShortcut(true, LiveStatus.GOOD))
        assertTrue(showCalibrationShortcut(true, LiveStatus.NOT_TRACKING))
    }

    @Test
    fun hiddenWhenProblemCardAsksForCalibration() {
        assertFalse(showCalibrationShortcut(true, LiveStatus.NEEDS_CALIBRATION))
    }

    @Test
    fun hiddenWithoutDevice() {
        assertFalse(showCalibrationShortcut(false, LiveStatus.NOT_TRACKING))
        assertFalse("cihaz bilgisi henüz yüklenmedi", showCalibrationShortcut(null, LiveStatus.NOT_TRACKING))
    }
}
