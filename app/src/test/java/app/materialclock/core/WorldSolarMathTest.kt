package app.materialclock.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

class WorldSolarMathTest {

    @Test
    fun landMaskHasRecognizableCoverage() {
        val dots = WorldSolarData.landDots
        assertTrue("Expected ~900-1300 land dots, got ${dots.size}", dots.size in 800..1400)
        assertTrue(dots.all { it.latDeg in WorldSolarData.LAT_MIN..WorldSolarData.LAT_MAX })
        assertTrue(dots.all { it.lonDeg in -180f..180f })
    }

    @Test
    fun solarDeclinationTracksSeasonsAccurately() {
        val winter = WorldSolarData.solarPosition(Instant.parse("2026-12-21T12:00:00Z").toEpochMilli())
        val summer = WorldSolarData.solarPosition(Instant.parse("2026-06-21T12:00:00Z").toEpochMilli())
        val equinox = WorldSolarData.solarPosition(Instant.parse("2026-03-20T12:00:00Z").toEpochMilli())

        assertTrue("Winter declination should be < -22 deg, was ${winter.declinationDeg}", winter.declinationDeg < -22f)
        assertTrue("Summer declination should be > +22 deg, was ${summer.declinationDeg}", summer.declinationDeg > 22f)
        assertTrue("Equinox declination should be near 0 deg, was ${equinox.declinationDeg}", abs(equinox.declinationDeg) < 2f)
    }

    @Test
    fun noonUtcLightsLondonAndDarkensTokyo() {
        val noonUtc = Instant.parse("2026-06-21T12:00:00Z").toEpochMilli()
        val solar = WorldSolarData.solarPosition(noonUtc)
        val london = WorldSolarData.coordinatesFor(ZoneId.of("Europe/London"), noonUtc)
        val tokyo = WorldSolarData.coordinatesFor(ZoneId.of("Asia/Tokyo"), noonUtc)

        val londonAlt = WorldSolarData.sinSolarAltitude(
            sin((london.latDeg * PI / 180.0).toFloat()),
            cos((london.latDeg * PI / 180.0).toFloat()),
            (london.lonDeg * PI / 180.0).toFloat(),
            solar,
        )
        val tokyoAlt = WorldSolarData.sinSolarAltitude(
            sin((tokyo.latDeg * PI / 180.0).toFloat()),
            cos((tokyo.latDeg * PI / 180.0).toFloat()),
            (tokyo.lonDeg * PI / 180.0).toFloat(),
            solar,
        )

        assertTrue("London should be high in daylight at 12:00 UTC ($londonAlt)", londonAlt > 0.7f)
        assertTrue("Tokyo should be in night at 12:00 UTC ($tokyoAlt)", tokyoAlt < -0.1f)
        assertTrue("Tokyo (east of noon) should be on sunset/evening half", WorldSolarData.isSunsetHalf((tokyo.lonDeg * PI / 180.0).toFloat(), solar))
        val sf = WorldSolarData.coordinatesFor(ZoneId.of("America/Los_Angeles"), noonUtc)
        assertFalse("San Francisco (west of noon) should be on sunrise/morning half", WorldSolarData.isSunsetHalf((sf.lonDeg * PI / 180.0).toFloat(), solar))
    }

    @Test
    fun ianaCoordinatesResolveAccuratelyForMajorZonesAndFallbackSafely() {
        val india = WorldSolarData.coordinatesFor(ZoneId.of("Asia/Kolkata"))
        val sf = WorldSolarData.coordinatesFor(ZoneId.of("America/Los_Angeles"))
        val tokyo = WorldSolarData.coordinatesFor(ZoneId.of("Asia/Tokyo"))

        assertEquals(22.5f, india.latDeg, 2f)
        assertEquals(88.4f, india.lonDeg, 2f)
        assertTrue(sf.lonDeg < -115f)
        assertTrue(tokyo.lonDeg > 135f)

        // Fallback for non-geographic UTC offset zone never throws
        val utc = WorldSolarData.coordinatesFor(ZoneId.of("UTC"))
        assertEquals(0f, utc.lonDeg, 0.1f)
    }
}
