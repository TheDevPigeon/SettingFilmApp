package com.settingfilm.meter

import com.settingfilm.meter.Exposure.apertureFor
import com.settingfilm.meter.Exposure.evSet
import com.settingfilm.meter.Exposure.formatAperture
import com.settingfilm.meter.Exposure.formatShutter
import com.settingfilm.meter.Exposure.formatStops
import com.settingfilm.meter.Exposure.nearest
import com.settingfilm.meter.Exposure.shutterError
import com.settingfilm.meter.Exposure.shutterFor
import org.junit.Assert.assertEquals
import org.junit.Test

class ExposureTest {
    private fun shutter(ev100: Double, iso: Int, n: Double, comp: Double = 0.0) =
        formatShutter(nearest(Exposure.SHUTTERS, shutterFor(evSet(ev100, iso, comp), n)))

    @Test fun sunny16() = assertEquals("1/125", shutter(15.0, 100, 16.0))
    @Test fun faster_film() = assertEquals("1/500", shutter(15.0, 400, 16.0))
    @Test fun one_stop_less_light() = assertEquals("1/1000", shutter(15.0, 400, 16.0, comp = -1.0))
    @Test fun one_stop_more_light() = assertEquals("1/250", shutter(15.0, 400, 16.0, comp = 1.0))

    @Test fun shutter_priority() =
        assertEquals("f/8", formatAperture(nearest(Exposure.APERTURES, apertureFor(evSet(12.0, 100, 0.0), 1 / 60.0))))

    @Test fun ev100_from_phone() {
        // f/2, 1/100 s, ISO 50 -> log2(400) + 1 = 9.64
        assertEquals(9.64, Exposure.ev100(2.0, 0.01, 50.0), 0.01)
        assertEquals(10.64, Exposure.ev100(2.0, 0.01, 50.0, calibration = 1.0), 0.01)
    }

    @Test fun error_sign_longer_shutter_is_over() {
        // exact 1/128, snapped 1/125 is slightly longer -> slightly more light
        assertEquals(0.034, shutterError(1 / 125.0, 1 / 128.0), 0.001)
    }

    @Test fun formatting() {
        assertEquals("f/1.4", formatAperture(1.4))
        assertEquals("f/2", formatAperture(2.0))
        assertEquals("f/5.6", formatAperture(5.6))
        assertEquals("f/22", formatAperture(22.0))
        assertEquals("2s", formatShutter(2.0))
        assertEquals("1/2", formatShutter(0.5))
        assertEquals("+1⅓", formatStops(4 / 3.0))
        assertEquals("−⅔", formatStops(-2 / 3.0))
        assertEquals("0", formatStops(0.0))
    }
}
