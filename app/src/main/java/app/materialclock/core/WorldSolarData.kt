package app.materialclock.core

import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/** Geographic coordinates in degrees (`lat` in -90..+90, `lon` in -180..+180). */
data class GeoPoint(val latDeg: Float, val lonDeg: Float)

/** Subsolar point (where the Sun is directly overhead) at a given UTC timestamp. */
data class SolarPosition(
    val declinationRad: Float,
    val subsolarLonDeg: Float,
    val subsolarLonRad: Float,
) {
    val declinationDeg: Float get() = (declinationRad * 180f / PI.toFloat())
}

/** Precomputed trig terms for one land dot so 120 Hz redraws do zero trig per dot. */
data class LandDot(
    val col: Int,
    val row: Int,
    val latDeg: Float,
    val lonDeg: Float,
    val sinLat: Float,
    val cosLat: Float,
    val lonRad: Float,
)

/**
 * Offline solar terminator math, Natural Earth 110m dot-matrix land mask (public domain),
 * and IANA tzdb principal coordinates (`zone1970.tab`, public domain).
 */
object WorldSolarData {
    const val GRID_COLS = 84
    const val GRID_ROWS = 38
    const val LAT_MIN = -58.0f
    const val LAT_MAX = 74.0f

    // 84x38 land bitmask split into low 64 bits and high 20 bits per latitude row.
    private val ROW_LO = longArrayOf(
        -270215840723378176L, -15832899133898760L, -34764413206533L, -79161564594184L, -79164718711760L, -14293391116272L, -2198486388736L, -2198083739648L, -9572347962990592L, -31885803659264L, -93458454814720L, -1091815029620736L, -549747458048L, -549754798080L, -216173056982908928L, 4107282585337331712L, 1763158979241312256L, 1738389181293395968L, 1170935353624756224L, 18013849273761792L, 8989608125661184L, 4486009580421120L, 2216624023142400L, 2216632613076992L, 4468423828439040L, 13475623083180032L, 15727422880088064L, 5594323718504448L, 5594317276053504L, 1055533276594176L, 492582249431040L, 503316480L, 234881024L, 117440512L, 117440512L, 50331648L, 33554432L, 0L
    )
    private val ROW_HI = intArrayOf(
        7935, 1048575, 1048575, 1048575, 34815, 50175, 4095, 4095, 3071, 1279, 1215, 831, 127, 63, 95, 15, 71, 78, 4, 34, 50, 26, 11860, 7176, 0, 2944, 528320, 8160, 16368, 16352, 16352, 269312, 526336, 266240, 131072, 0, 0, 0
    )

    /** All ~1,078 land dots with precomputed trig terms for zero-allocation 120 Hz Canvas drawing. */
    val landDots: List<LandDot> by lazy {
        buildList(1100) {
            val latSpan = LAT_MAX - LAT_MIN
            for (r in 0 until GRID_ROWS) {
                val lo = ROW_LO[r]
                val hi = ROW_HI[r]
                val latDeg = LAT_MAX - (r + 0.5f) / GRID_ROWS * latSpan
                val latRad = latDeg * PI.toFloat() / 180f
                val sLat = sin(latRad)
                val cLat = cos(latRad)
                for (c in 0 until GRID_COLS) {
                    val isLand = if (c < 64) ((lo ushr c) and 1L) != 0L else ((hi ushr (c - 64)) and 1) != 0
                    if (isLand) {
                        val lonDeg = -180f + (c + 0.5f) / GRID_COLS * 360f
                        add(
                            LandDot(
                                col = c,
                                row = r,
                                latDeg = latDeg,
                                lonDeg = lonDeg,
                                sinLat = sLat,
                                cosLat = cLat,
                                lonRad = lonDeg * PI.toFloat() / 180f,
                            )
                        )
                    }
                }
            }
        }
    }

    /**
     * Computes accurate solar declination (seasonal axial tilt) and subsolar longitude
     * (including the Equation of Time) for any UTC epoch timestamp.
     */
    fun solarPosition(utcMillis: Long): SolarPosition {
        val zdt = Instant.ofEpochMilli(utcMillis).atZone(ZoneOffset.UTC)
        val dayOfYear = zdt.dayOfYear
        val utcHours = zdt.hour + zdt.minute / 60.0 + zdt.second / 3600.0
        val fractionalDay = dayOfYear - 1.0 + (utcHours - 12.0) / 24.0
        val gamma = 2.0 * PI * fractionalDay / 365.2422

        // Spencer's Fourier series for solar declination (accurate to ~0.05 deg).
        val decl = 0.006918 -
            0.399912 * cos(gamma) + 0.070257 * sin(gamma) -
            0.006758 * cos(2.0 * gamma) + 0.000907 * sin(2.0 * gamma) -
            0.002697 * cos(3.0 * gamma) + 0.00148 * sin(3.0 * gamma)

        // Equation of time in minutes.
        val eqTimeMin = 229.18 * (
            0.000075 +
                0.001868 * cos(gamma) - 0.032077 * sin(gamma) -
                0.014615 * cos(2.0 * gamma) - 0.040849 * sin(2.0 * gamma)
            )

        // Solar noon at Greenwich is at 12:00 UTC - eqTime/60; sun moves westward 15 deg/hour.
        val rawLon = (12.0 - (utcHours + eqTimeMin / 60.0)) * 15.0
        val normLon = (((rawLon + 180.0) % 360.0) + 360.0) % 360.0 - 180.0
        val lonF = normLon.toFloat()
        return SolarPosition(
            declinationRad = decl.toFloat(),
            subsolarLonDeg = lonF,
            subsolarLonRad = lonF * PI.toFloat() / 180f,
        )
    }

    /**
     * Terminator latitude (degrees) at longitude [lonDeg] where solar elevation crosses 0°.
     * Clamps smoothly near the equinox when `tan(declination)` approaches zero.
     */
    fun terminatorLatDeg(lonDeg: Float, solar: SolarPosition): Float {
        val deltaLonRad = (lonDeg - solar.subsolarLonDeg) * PI.toFloat() / 180f
        val tanDecl = tan(solar.declinationRad)
        val safeTan = when {
            tanDecl in 0f..0.002f -> 0.002f
            tanDecl in -0.002f..0f -> -0.002f
            else -> tanDecl
        }
        return (atan(-cos(deltaLonRad) / safeTan) * 180f / PI.toFloat()).coerceIn(-89.5f, 89.5f)
    }

    /**
     * Sine of the Sun's elevation angle at ([sinLat], [cosLat], [lonRad]):
     * `> 0` is daylight, `~0` (`-0.12..+0.12`) is civil sunrise/sunset twilight, `< 0` is night.
     */
    fun sinSolarAltitude(sinLat: Float, cosLat: Float, lonRad: Float, solar: SolarPosition): Float =
        sinLat * sin(solar.declinationRad) +
            cosLat * cos(solar.declinationRad) * cos(lonRad - solar.subsolarLonRad)

    /**
     * True if [lonRad] is on the sunset (evening) side of the subsolar meridian;
     * false on the sunrise (morning) side.
     */
    fun isSunsetHalf(lonRad: Float, solar: SolarPosition): Boolean =
        sin(lonRad - solar.subsolarLonRad) > 0f

    /** Looks up exact IANA coordinates for [zone], falling back cleanly to its UTC meridian if unlisted. */
    fun coordinatesFor(zone: ZoneId, nowUtcMillis: Long = System.currentTimeMillis()): GeoPoint {
        ZONE_COORDS[zone.id]?.let { return it }
        val offsetHours = zone.rules.getOffset(Instant.ofEpochMilli(nowUtcMillis)).totalSeconds / 3600f
        val approxLon = (offsetHours * 15f).coerceIn(-180f, 180f)
        return GeoPoint(latDeg = 22f, lonDeg = approxLon)
    }

    private val ZONE_COORDS: Map<String, GeoPoint> = mapOf(
        "Africa/Abidjan" to GeoPoint(5.32f, -4.03f),
        "Africa/Accra" to GeoPoint(5.55f, -0.22f),
        "Africa/Addis_Ababa" to GeoPoint(9.03f, 38.7f),
        "Africa/Algiers" to GeoPoint(36.78f, 3.05f),
        "Africa/Asmara" to GeoPoint(15.33f, 38.88f),
        "Africa/Bamako" to GeoPoint(12.65f, -8.0f),
        "Africa/Bangui" to GeoPoint(4.37f, 18.58f),
        "Africa/Banjul" to GeoPoint(13.47f, -16.65f),
        "Africa/Bissau" to GeoPoint(11.85f, -15.58f),
        "Africa/Blantyre" to GeoPoint(-15.78f, 35.0f),
        "Africa/Brazzaville" to GeoPoint(-4.27f, 15.28f),
        "Africa/Bujumbura" to GeoPoint(-3.38f, 29.37f),
        "Africa/Cairo" to GeoPoint(30.05f, 31.25f),
        "Africa/Casablanca" to GeoPoint(33.65f, -7.58f),
        "Africa/Ceuta" to GeoPoint(35.88f, -5.32f),
        "Africa/Conakry" to GeoPoint(9.52f, -13.72f),
        "Africa/Dakar" to GeoPoint(14.67f, -17.43f),
        "Africa/Dar_es_Salaam" to GeoPoint(-6.8f, 39.28f),
        "Africa/Djibouti" to GeoPoint(11.6f, 43.15f),
        "Africa/Douala" to GeoPoint(4.05f, 9.7f),
        "Africa/El_Aaiun" to GeoPoint(27.15f, -13.2f),
        "Africa/Freetown" to GeoPoint(8.5f, -13.25f),
        "Africa/Gaborone" to GeoPoint(-24.65f, 25.92f),
        "Africa/Harare" to GeoPoint(-17.83f, 31.05f),
        "Africa/Johannesburg" to GeoPoint(-26.25f, 28.0f),
        "Africa/Juba" to GeoPoint(4.85f, 31.62f),
        "Africa/Kampala" to GeoPoint(0.32f, 32.42f),
        "Africa/Khartoum" to GeoPoint(15.6f, 32.53f),
        "Africa/Kigali" to GeoPoint(-1.95f, 30.07f),
        "Africa/Kinshasa" to GeoPoint(-4.3f, 15.3f),
        "Africa/Lagos" to GeoPoint(6.45f, 3.4f),
        "Africa/Libreville" to GeoPoint(0.38f, 9.45f),
        "Africa/Lome" to GeoPoint(6.13f, 1.22f),
        "Africa/Luanda" to GeoPoint(-8.8f, 13.23f),
        "Africa/Lubumbashi" to GeoPoint(-11.67f, 27.47f),
        "Africa/Lusaka" to GeoPoint(-15.42f, 28.28f),
        "Africa/Malabo" to GeoPoint(3.75f, 8.78f),
        "Africa/Maputo" to GeoPoint(-25.97f, 32.58f),
        "Africa/Maseru" to GeoPoint(-29.47f, 27.5f),
        "Africa/Mbabane" to GeoPoint(-26.3f, 31.1f),
        "Africa/Mogadishu" to GeoPoint(2.07f, 45.37f),
        "Africa/Monrovia" to GeoPoint(6.3f, -10.78f),
        "Africa/Nairobi" to GeoPoint(-1.28f, 36.82f),
        "Africa/Ndjamena" to GeoPoint(12.12f, 15.05f),
        "Africa/Niamey" to GeoPoint(13.52f, 2.12f),
        "Africa/Nouakchott" to GeoPoint(18.1f, -15.95f),
        "Africa/Ouagadougou" to GeoPoint(12.37f, -1.52f),
        "Africa/Porto-Novo" to GeoPoint(6.48f, 2.62f),
        "Africa/Sao_Tome" to GeoPoint(0.33f, 6.73f),
        "Africa/Tripoli" to GeoPoint(32.9f, 13.18f),
        "Africa/Tunis" to GeoPoint(36.8f, 10.18f),
        "Africa/Windhoek" to GeoPoint(-22.57f, 17.1f),
        "America/Adak" to GeoPoint(51.88f, -176.66f),
        "America/Anchorage" to GeoPoint(61.22f, -149.9f),
        "America/Anguilla" to GeoPoint(18.2f, -63.07f),
        "America/Antigua" to GeoPoint(17.05f, -61.8f),
        "America/Araguaina" to GeoPoint(-7.2f, -48.2f),
        "America/Argentina/Buenos_Aires" to GeoPoint(-34.6f, -58.45f),
        "America/Argentina/Catamarca" to GeoPoint(-28.47f, -65.78f),
        "America/Argentina/Cordoba" to GeoPoint(-31.4f, -64.18f),
        "America/Argentina/Jujuy" to GeoPoint(-24.18f, -65.3f),
        "America/Argentina/La_Rioja" to GeoPoint(-29.43f, -66.85f),
        "America/Argentina/Mendoza" to GeoPoint(-32.88f, -68.82f),
        "America/Argentina/Rio_Gallegos" to GeoPoint(-51.63f, -69.22f),
        "America/Argentina/Salta" to GeoPoint(-24.78f, -65.42f),
        "America/Argentina/San_Juan" to GeoPoint(-31.53f, -68.52f),
        "America/Argentina/San_Luis" to GeoPoint(-33.32f, -66.35f),
        "America/Argentina/Tucuman" to GeoPoint(-26.82f, -65.22f),
        "America/Argentina/Ushuaia" to GeoPoint(-54.8f, -68.3f),
        "America/Aruba" to GeoPoint(12.5f, -69.97f),
        "America/Asuncion" to GeoPoint(-25.27f, -57.67f),
        "America/Atikokan" to GeoPoint(48.76f, -91.62f),
        "America/Bahia" to GeoPoint(-12.98f, -38.52f),
        "America/Bahia_Banderas" to GeoPoint(20.8f, -105.25f),
        "America/Barbados" to GeoPoint(13.1f, -59.62f),
        "America/Belem" to GeoPoint(-1.45f, -48.48f),
        "America/Belize" to GeoPoint(17.5f, -88.2f),
        "America/Blanc-Sablon" to GeoPoint(51.42f, -57.12f),
        "America/Boa_Vista" to GeoPoint(2.82f, -60.67f),
        "America/Bogota" to GeoPoint(4.6f, -74.08f),
        "America/Boise" to GeoPoint(43.61f, -116.2f),
        "America/Cambridge_Bay" to GeoPoint(69.11f, -105.05f),
        "America/Campo_Grande" to GeoPoint(-20.45f, -54.62f),
        "America/Cancun" to GeoPoint(21.08f, -86.77f),
        "America/Caracas" to GeoPoint(10.5f, -66.93f),
        "America/Cayenne" to GeoPoint(4.93f, -52.33f),
        "America/Cayman" to GeoPoint(19.3f, -81.38f),
        "America/Chicago" to GeoPoint(41.85f, -87.65f),
        "America/Chihuahua" to GeoPoint(28.63f, -106.08f),
        "America/Ciudad_Juarez" to GeoPoint(31.73f, -106.48f),
        "America/Costa_Rica" to GeoPoint(9.93f, -84.08f),
        "America/Coyhaique" to GeoPoint(-45.57f, -72.07f),
        "America/Creston" to GeoPoint(49.1f, -116.52f),
        "America/Cuiaba" to GeoPoint(-15.58f, -56.08f),
        "America/Curacao" to GeoPoint(12.18f, -69.0f),
        "America/Danmarkshavn" to GeoPoint(76.77f, -18.67f),
        "America/Dawson" to GeoPoint(64.07f, -139.42f),
        "America/Dawson_Creek" to GeoPoint(55.77f, -120.23f),
        "America/Denver" to GeoPoint(39.74f, -104.98f),
        "America/Detroit" to GeoPoint(42.33f, -83.05f),
        "America/Dominica" to GeoPoint(15.3f, -61.4f),
        "America/Edmonton" to GeoPoint(53.55f, -113.47f),
        "America/Eirunepe" to GeoPoint(-6.67f, -69.87f),
        "America/El_Salvador" to GeoPoint(13.7f, -89.2f),
        "America/Fort_Nelson" to GeoPoint(58.8f, -122.7f),
        "America/Fortaleza" to GeoPoint(-3.72f, -38.5f),
        "America/Glace_Bay" to GeoPoint(46.2f, -59.95f),
        "America/Goose_Bay" to GeoPoint(53.33f, -60.42f),
        "America/Grand_Turk" to GeoPoint(21.47f, -71.13f),
        "America/Grenada" to GeoPoint(12.05f, -61.75f),
        "America/Guadeloupe" to GeoPoint(16.23f, -61.53f),
        "America/Guatemala" to GeoPoint(14.63f, -90.52f),
        "America/Guayaquil" to GeoPoint(-2.17f, -79.83f),
        "America/Guyana" to GeoPoint(6.8f, -58.17f),
        "America/Halifax" to GeoPoint(44.65f, -63.6f),
        "America/Havana" to GeoPoint(23.13f, -82.37f),
        "America/Hermosillo" to GeoPoint(29.07f, -110.97f),
        "America/Indiana/Indianapolis" to GeoPoint(39.77f, -86.16f),
        "America/Indiana/Knox" to GeoPoint(41.3f, -86.62f),
        "America/Indiana/Marengo" to GeoPoint(38.38f, -86.34f),
        "America/Indiana/Petersburg" to GeoPoint(38.49f, -87.28f),
        "America/Indiana/Tell_City" to GeoPoint(37.95f, -86.76f),
        "America/Indiana/Vevay" to GeoPoint(38.75f, -85.07f),
        "America/Indiana/Vincennes" to GeoPoint(38.68f, -87.53f),
        "America/Indiana/Winamac" to GeoPoint(41.05f, -86.6f),
        "America/Inuvik" to GeoPoint(68.35f, -133.72f),
        "America/Iqaluit" to GeoPoint(63.73f, -68.47f),
        "America/Jamaica" to GeoPoint(17.97f, -76.79f),
        "America/Juneau" to GeoPoint(58.3f, -134.42f),
        "America/Kentucky/Louisville" to GeoPoint(38.25f, -85.76f),
        "America/Kentucky/Monticello" to GeoPoint(36.83f, -84.85f),
        "America/Kralendijk" to GeoPoint(12.15f, -68.28f),
        "America/La_Paz" to GeoPoint(-16.5f, -68.15f),
        "America/Lima" to GeoPoint(-12.05f, -77.05f),
        "America/Los_Angeles" to GeoPoint(34.05f, -118.24f),
        "America/Lower_Princes" to GeoPoint(18.05f, -63.05f),
        "America/Maceio" to GeoPoint(-9.67f, -35.72f),
        "America/Managua" to GeoPoint(12.15f, -86.28f),
        "America/Manaus" to GeoPoint(-3.13f, -60.02f),
        "America/Marigot" to GeoPoint(18.07f, -63.08f),
        "America/Martinique" to GeoPoint(14.6f, -61.08f),
        "America/Matamoros" to GeoPoint(25.83f, -97.5f),
        "America/Mazatlan" to GeoPoint(23.22f, -106.42f),
        "America/Menominee" to GeoPoint(45.11f, -87.61f),
        "America/Merida" to GeoPoint(20.97f, -89.62f),
        "America/Metlakatla" to GeoPoint(55.13f, -131.58f),
        "America/Mexico_City" to GeoPoint(19.4f, -99.15f),
        "America/Miquelon" to GeoPoint(47.05f, -56.33f),
        "America/Moncton" to GeoPoint(46.1f, -64.78f),
        "America/Monterrey" to GeoPoint(25.67f, -100.32f),
        "America/Montevideo" to GeoPoint(-34.91f, -56.21f),
        "America/Montserrat" to GeoPoint(16.72f, -62.22f),
        "America/Nassau" to GeoPoint(25.08f, -77.35f),
        "America/New_York" to GeoPoint(40.71f, -74.01f),
        "America/Nome" to GeoPoint(64.5f, -165.41f),
        "America/Noronha" to GeoPoint(-3.85f, -32.42f),
        "America/North_Dakota/Beulah" to GeoPoint(47.26f, -101.78f),
        "America/North_Dakota/Center" to GeoPoint(47.12f, -101.3f),
        "America/North_Dakota/New_Salem" to GeoPoint(46.84f, -101.41f),
        "America/Nuuk" to GeoPoint(64.18f, -51.73f),
        "America/Ojinaga" to GeoPoint(29.57f, -104.42f),
        "America/Panama" to GeoPoint(8.97f, -79.53f),
        "America/Paramaribo" to GeoPoint(5.83f, -55.17f),
        "America/Phoenix" to GeoPoint(33.45f, -112.07f),
        "America/Port-au-Prince" to GeoPoint(18.53f, -72.33f),
        "America/Port_of_Spain" to GeoPoint(10.65f, -61.52f),
        "America/Porto_Velho" to GeoPoint(-8.77f, -63.9f),
        "America/Puerto_Rico" to GeoPoint(18.47f, -66.11f),
        "America/Punta_Arenas" to GeoPoint(-53.15f, -70.92f),
        "America/Rankin_Inlet" to GeoPoint(62.82f, -92.08f),
        "America/Recife" to GeoPoint(-8.05f, -34.9f),
        "America/Regina" to GeoPoint(50.4f, -104.65f),
        "America/Resolute" to GeoPoint(74.7f, -94.83f),
        "America/Rio_Branco" to GeoPoint(-9.97f, -67.8f),
        "America/San_Francisco" to GeoPoint(37.77f, -122.42f),
        "America/Santarem" to GeoPoint(-2.43f, -54.87f),
        "America/Santiago" to GeoPoint(-33.45f, -70.67f),
        "America/Santo_Domingo" to GeoPoint(18.47f, -69.9f),
        "America/Sao_Paulo" to GeoPoint(-23.53f, -46.62f),
        "America/Scoresbysund" to GeoPoint(70.48f, -21.97f),
        "America/Sitka" to GeoPoint(57.18f, -135.3f),
        "America/St_Barthelemy" to GeoPoint(17.88f, -62.85f),
        "America/St_Johns" to GeoPoint(47.57f, -52.72f),
        "America/St_Kitts" to GeoPoint(17.3f, -62.72f),
        "America/St_Lucia" to GeoPoint(14.02f, -61.0f),
        "America/St_Thomas" to GeoPoint(18.35f, -64.93f),
        "America/St_Vincent" to GeoPoint(13.15f, -61.23f),
        "America/Swift_Current" to GeoPoint(50.28f, -107.83f),
        "America/Tegucigalpa" to GeoPoint(14.1f, -87.22f),
        "America/Thule" to GeoPoint(76.57f, -68.78f),
        "America/Tijuana" to GeoPoint(32.53f, -117.02f),
        "America/Toronto" to GeoPoint(43.65f, -79.38f),
        "America/Tortola" to GeoPoint(18.45f, -64.62f),
        "America/Vancouver" to GeoPoint(49.27f, -123.12f),
        "America/Whitehorse" to GeoPoint(60.72f, -135.05f),
        "America/Winnipeg" to GeoPoint(49.88f, -97.15f),
        "America/Yakutat" to GeoPoint(59.55f, -139.73f),
        "Antarctica/Casey" to GeoPoint(-66.28f, 110.52f),
        "Antarctica/Davis" to GeoPoint(-68.58f, 77.97f),
        "Antarctica/DumontDUrville" to GeoPoint(-66.67f, 140.02f),
        "Antarctica/Macquarie" to GeoPoint(-54.5f, 158.95f),
        "Antarctica/Mawson" to GeoPoint(-67.6f, 62.88f),
        "Antarctica/McMurdo" to GeoPoint(-77.83f, 166.6f),
        "Antarctica/Palmer" to GeoPoint(-64.8f, -64.1f),
        "Antarctica/Rothera" to GeoPoint(-67.57f, -68.13f),
        "Antarctica/Syowa" to GeoPoint(-69.01f, 39.59f),
        "Antarctica/Troll" to GeoPoint(-72.01f, 2.53f),
        "Antarctica/Vostok" to GeoPoint(-78.4f, 106.9f),
        "Arctic/Longyearbyen" to GeoPoint(78.0f, 16.0f),
        "Asia/Aden" to GeoPoint(12.75f, 45.2f),
        "Asia/Almaty" to GeoPoint(43.25f, 76.95f),
        "Asia/Amman" to GeoPoint(31.95f, 35.93f),
        "Asia/Anadyr" to GeoPoint(64.75f, 177.48f),
        "Asia/Aqtau" to GeoPoint(44.52f, 50.27f),
        "Asia/Aqtobe" to GeoPoint(50.28f, 57.17f),
        "Asia/Ashgabat" to GeoPoint(37.95f, 58.38f),
        "Asia/Atyrau" to GeoPoint(47.12f, 51.93f),
        "Asia/Baghdad" to GeoPoint(33.35f, 44.42f),
        "Asia/Bahrain" to GeoPoint(26.38f, 50.58f),
        "Asia/Baku" to GeoPoint(40.38f, 49.85f),
        "Asia/Bangkok" to GeoPoint(13.75f, 100.52f),
        "Asia/Barnaul" to GeoPoint(53.37f, 83.75f),
        "Asia/Beirut" to GeoPoint(33.88f, 35.5f),
        "Asia/Bishkek" to GeoPoint(42.9f, 74.6f),
        "Asia/Brunei" to GeoPoint(4.93f, 114.92f),
        "Asia/Calcutta" to GeoPoint(22.53f, 88.37f),
        "Asia/Chita" to GeoPoint(52.05f, 113.47f),
        "Asia/Colombo" to GeoPoint(6.93f, 79.85f),
        "Asia/Damascus" to GeoPoint(33.5f, 36.3f),
        "Asia/Dhaka" to GeoPoint(23.72f, 90.42f),
        "Asia/Dili" to GeoPoint(-8.55f, 125.58f),
        "Asia/Dubai" to GeoPoint(25.3f, 55.3f),
        "Asia/Dushanbe" to GeoPoint(38.58f, 68.8f),
        "Asia/Famagusta" to GeoPoint(35.12f, 33.95f),
        "Asia/Gaza" to GeoPoint(31.5f, 34.47f),
        "Asia/Hebron" to GeoPoint(31.53f, 35.09f),
        "Asia/Ho_Chi_Minh" to GeoPoint(10.75f, 106.67f),
        "Asia/Hong_Kong" to GeoPoint(22.28f, 114.15f),
        "Asia/Hovd" to GeoPoint(48.02f, 91.65f),
        "Asia/Irkutsk" to GeoPoint(52.27f, 104.33f),
        "Asia/Jakarta" to GeoPoint(-6.17f, 106.8f),
        "Asia/Jayapura" to GeoPoint(-2.53f, 140.7f),
        "Asia/Jerusalem" to GeoPoint(31.78f, 35.22f),
        "Asia/Kabul" to GeoPoint(34.52f, 69.2f),
        "Asia/Kamchatka" to GeoPoint(53.02f, 158.65f),
        "Asia/Karachi" to GeoPoint(24.87f, 67.05f),
        "Asia/Kathmandu" to GeoPoint(27.72f, 85.32f),
        "Asia/Katmandu" to GeoPoint(27.72f, 85.32f),
        "Asia/Khandyga" to GeoPoint(62.66f, 135.55f),
        "Asia/Kolkata" to GeoPoint(22.53f, 88.37f),
        "Asia/Krasnoyarsk" to GeoPoint(56.02f, 92.83f),
        "Asia/Kuala_Lumpur" to GeoPoint(3.17f, 101.7f),
        "Asia/Kuching" to GeoPoint(1.55f, 110.33f),
        "Asia/Kuwait" to GeoPoint(29.33f, 47.98f),
        "Asia/Macau" to GeoPoint(22.2f, 113.54f),
        "Asia/Magadan" to GeoPoint(59.57f, 150.8f),
        "Asia/Makassar" to GeoPoint(-5.12f, 119.4f),
        "Asia/Manila" to GeoPoint(14.59f, 120.97f),
        "Asia/Muscat" to GeoPoint(23.6f, 58.58f),
        "Asia/Nicosia" to GeoPoint(35.17f, 33.37f),
        "Asia/Novokuznetsk" to GeoPoint(53.75f, 87.12f),
        "Asia/Novosibirsk" to GeoPoint(55.03f, 82.92f),
        "Asia/Omsk" to GeoPoint(55.0f, 73.4f),
        "Asia/Oral" to GeoPoint(51.22f, 51.35f),
        "Asia/Phnom_Penh" to GeoPoint(11.55f, 104.92f),
        "Asia/Pontianak" to GeoPoint(-0.03f, 109.33f),
        "Asia/Pyongyang" to GeoPoint(39.02f, 125.75f),
        "Asia/Qatar" to GeoPoint(25.28f, 51.53f),
        "Asia/Qostanay" to GeoPoint(53.2f, 63.62f),
        "Asia/Qyzylorda" to GeoPoint(44.8f, 65.47f),
        "Asia/Riyadh" to GeoPoint(24.63f, 46.72f),
        "Asia/Saigon" to GeoPoint(10.75f, 106.67f),
        "Asia/Sakhalin" to GeoPoint(46.97f, 142.7f),
        "Asia/Samarkand" to GeoPoint(39.67f, 66.8f),
        "Asia/Seoul" to GeoPoint(37.55f, 126.97f),
        "Asia/Shanghai" to GeoPoint(31.23f, 121.47f),
        "Asia/Singapore" to GeoPoint(1.28f, 103.85f),
        "Asia/Srednekolymsk" to GeoPoint(67.47f, 153.72f),
        "Asia/Taipei" to GeoPoint(25.05f, 121.5f),
        "Asia/Tashkent" to GeoPoint(41.33f, 69.3f),
        "Asia/Tbilisi" to GeoPoint(41.72f, 44.82f),
        "Asia/Tehran" to GeoPoint(35.67f, 51.43f),
        "Asia/Thimphu" to GeoPoint(27.47f, 89.65f),
        "Asia/Tokyo" to GeoPoint(35.65f, 139.74f),
        "Asia/Tomsk" to GeoPoint(56.5f, 84.97f),
        "Asia/Ulaanbaatar" to GeoPoint(47.92f, 106.88f),
        "Asia/Urumqi" to GeoPoint(43.8f, 87.58f),
        "Asia/Ust-Nera" to GeoPoint(64.56f, 143.23f),
        "Asia/Vientiane" to GeoPoint(17.97f, 102.6f),
        "Asia/Vladivostok" to GeoPoint(43.17f, 131.93f),
        "Asia/Yakutsk" to GeoPoint(62.0f, 129.67f),
        "Asia/Yangon" to GeoPoint(16.78f, 96.17f),
        "Asia/Yekaterinburg" to GeoPoint(56.85f, 60.6f),
        "Asia/Yerevan" to GeoPoint(40.18f, 44.5f),
        "Atlantic/Azores" to GeoPoint(37.73f, -25.67f),
        "Atlantic/Bermuda" to GeoPoint(32.28f, -64.77f),
        "Atlantic/Canary" to GeoPoint(28.1f, -15.4f),
        "Atlantic/Cape_Verde" to GeoPoint(14.92f, -23.52f),
        "Atlantic/Faroe" to GeoPoint(62.02f, -6.77f),
        "Atlantic/Madeira" to GeoPoint(32.63f, -16.9f),
        "Atlantic/Reykjavik" to GeoPoint(64.15f, -21.85f),
        "Atlantic/South_Georgia" to GeoPoint(-54.27f, -36.53f),
        "Atlantic/St_Helena" to GeoPoint(-15.92f, -5.7f),
        "Atlantic/Stanley" to GeoPoint(-51.7f, -57.85f),
        "Australia/Adelaide" to GeoPoint(-34.92f, 138.58f),
        "Australia/Brisbane" to GeoPoint(-27.47f, 153.03f),
        "Australia/Broken_Hill" to GeoPoint(-31.95f, 141.45f),
        "Australia/Darwin" to GeoPoint(-12.47f, 130.83f),
        "Australia/Eucla" to GeoPoint(-31.72f, 128.87f),
        "Australia/Hobart" to GeoPoint(-42.88f, 147.32f),
        "Australia/Lindeman" to GeoPoint(-20.27f, 149.0f),
        "Australia/Lord_Howe" to GeoPoint(-31.55f, 159.08f),
        "Australia/Melbourne" to GeoPoint(-37.82f, 144.97f),
        "Australia/Perth" to GeoPoint(-31.95f, 115.85f),
        "Australia/Sydney" to GeoPoint(-33.87f, 151.22f),
        "Europe/Amsterdam" to GeoPoint(52.37f, 4.9f),
        "Europe/Andorra" to GeoPoint(42.5f, 1.52f),
        "Europe/Astrakhan" to GeoPoint(46.35f, 48.05f),
        "Europe/Athens" to GeoPoint(37.97f, 23.72f),
        "Europe/Belgrade" to GeoPoint(44.83f, 20.5f),
        "Europe/Berlin" to GeoPoint(52.5f, 13.37f),
        "Europe/Bratislava" to GeoPoint(48.15f, 17.12f),
        "Europe/Brussels" to GeoPoint(50.83f, 4.33f),
        "Europe/Bucharest" to GeoPoint(44.43f, 26.1f),
        "Europe/Budapest" to GeoPoint(47.5f, 19.08f),
        "Europe/Busingen" to GeoPoint(47.7f, 8.68f),
        "Europe/Chisinau" to GeoPoint(47.0f, 28.83f),
        "Europe/Copenhagen" to GeoPoint(55.67f, 12.58f),
        "Europe/Dublin" to GeoPoint(53.33f, -6.25f),
        "Europe/Gibraltar" to GeoPoint(36.13f, -5.35f),
        "Europe/Guernsey" to GeoPoint(49.45f, -2.54f),
        "Europe/Helsinki" to GeoPoint(60.17f, 24.97f),
        "Europe/Isle_of_Man" to GeoPoint(54.15f, -4.47f),
        "Europe/Istanbul" to GeoPoint(41.02f, 28.97f),
        "Europe/Jersey" to GeoPoint(49.18f, -2.11f),
        "Europe/Kaliningrad" to GeoPoint(54.72f, 20.5f),
        "Europe/Kiev" to GeoPoint(50.43f, 30.52f),
        "Europe/Kirov" to GeoPoint(58.6f, 49.65f),
        "Europe/Kyiv" to GeoPoint(50.43f, 30.52f),
        "Europe/Lisbon" to GeoPoint(38.72f, -9.13f),
        "Europe/Ljubljana" to GeoPoint(46.05f, 14.52f),
        "Europe/London" to GeoPoint(51.51f, -0.13f),
        "Europe/Luxembourg" to GeoPoint(49.6f, 6.15f),
        "Europe/Madrid" to GeoPoint(40.4f, -3.68f),
        "Europe/Malta" to GeoPoint(35.9f, 14.52f),
        "Europe/Mariehamn" to GeoPoint(60.1f, 19.95f),
        "Europe/Minsk" to GeoPoint(53.9f, 27.57f),
        "Europe/Monaco" to GeoPoint(43.7f, 7.38f),
        "Europe/Moscow" to GeoPoint(55.76f, 37.62f),
        "Europe/Oslo" to GeoPoint(59.92f, 10.75f),
        "Europe/Paris" to GeoPoint(48.87f, 2.33f),
        "Europe/Podgorica" to GeoPoint(42.43f, 19.27f),
        "Europe/Prague" to GeoPoint(50.08f, 14.43f),
        "Europe/Riga" to GeoPoint(56.95f, 24.1f),
        "Europe/Rome" to GeoPoint(41.9f, 12.48f),
        "Europe/Samara" to GeoPoint(53.2f, 50.15f),
        "Europe/San_Marino" to GeoPoint(43.92f, 12.47f),
        "Europe/Sarajevo" to GeoPoint(43.87f, 18.42f),
        "Europe/Saratov" to GeoPoint(51.57f, 46.03f),
        "Europe/Simferopol" to GeoPoint(44.95f, 34.1f),
        "Europe/Skopje" to GeoPoint(41.98f, 21.43f),
        "Europe/Sofia" to GeoPoint(42.68f, 23.32f),
        "Europe/Stockholm" to GeoPoint(59.33f, 18.05f),
        "Europe/Tallinn" to GeoPoint(59.42f, 24.75f),
        "Europe/Tirane" to GeoPoint(41.33f, 19.83f),
        "Europe/Ulyanovsk" to GeoPoint(54.33f, 48.4f),
        "Europe/Vaduz" to GeoPoint(47.15f, 9.52f),
        "Europe/Vatican" to GeoPoint(41.9f, 12.45f),
        "Europe/Vienna" to GeoPoint(48.22f, 16.33f),
        "Europe/Vilnius" to GeoPoint(54.68f, 25.32f),
        "Europe/Volgograd" to GeoPoint(48.73f, 44.42f),
        "Europe/Warsaw" to GeoPoint(52.25f, 21.0f),
        "Europe/Zagreb" to GeoPoint(45.8f, 15.97f),
        "Europe/Zurich" to GeoPoint(47.38f, 8.53f),
        "Indian/Antananarivo" to GeoPoint(-18.92f, 47.52f),
        "Indian/Chagos" to GeoPoint(-7.33f, 72.42f),
        "Indian/Christmas" to GeoPoint(-10.42f, 105.72f),
        "Indian/Cocos" to GeoPoint(-12.17f, 96.92f),
        "Indian/Comoro" to GeoPoint(-11.68f, 43.27f),
        "Indian/Kerguelen" to GeoPoint(-49.35f, 70.22f),
        "Indian/Mahe" to GeoPoint(-4.67f, 55.47f),
        "Indian/Maldives" to GeoPoint(4.17f, 73.5f),
        "Indian/Mauritius" to GeoPoint(-20.17f, 57.5f),
        "Indian/Mayotte" to GeoPoint(-12.78f, 45.23f),
        "Indian/Reunion" to GeoPoint(-20.87f, 55.47f),
        "Pacific/Apia" to GeoPoint(-13.83f, -171.73f),
        "Pacific/Auckland" to GeoPoint(-36.87f, 174.77f),
        "Pacific/Bougainville" to GeoPoint(-6.22f, 155.57f),
        "Pacific/Chatham" to GeoPoint(-43.95f, -176.55f),
        "Pacific/Chuuk" to GeoPoint(7.42f, 151.78f),
        "Pacific/Easter" to GeoPoint(-27.15f, -109.43f),
        "Pacific/Efate" to GeoPoint(-17.67f, 168.42f),
        "Pacific/Fakaofo" to GeoPoint(-9.37f, -171.23f),
        "Pacific/Fiji" to GeoPoint(-18.13f, 178.42f),
        "Pacific/Funafuti" to GeoPoint(-8.52f, 179.22f),
        "Pacific/Galapagos" to GeoPoint(-0.9f, -89.6f),
        "Pacific/Gambier" to GeoPoint(-23.13f, -134.95f),
        "Pacific/Guadalcanal" to GeoPoint(-9.53f, 160.2f),
        "Pacific/Guam" to GeoPoint(13.47f, 144.75f),
        "Pacific/Honolulu" to GeoPoint(21.31f, -157.86f),
        "Pacific/Kanton" to GeoPoint(-2.78f, -171.72f),
        "Pacific/Kiritimati" to GeoPoint(1.87f, -157.33f),
        "Pacific/Kosrae" to GeoPoint(5.32f, 162.98f),
        "Pacific/Kwajalein" to GeoPoint(9.08f, 167.33f),
        "Pacific/Majuro" to GeoPoint(7.15f, 171.2f),
        "Pacific/Marquesas" to GeoPoint(-9.0f, -139.5f),
        "Pacific/Midway" to GeoPoint(28.22f, -177.37f),
        "Pacific/Nauru" to GeoPoint(-0.52f, 166.92f),
        "Pacific/Niue" to GeoPoint(-19.02f, -169.92f),
        "Pacific/Norfolk" to GeoPoint(-29.05f, 167.97f),
        "Pacific/Noumea" to GeoPoint(-22.27f, 166.45f),
        "Pacific/Pago_Pago" to GeoPoint(-14.27f, -170.7f),
        "Pacific/Palau" to GeoPoint(7.33f, 134.48f),
        "Pacific/Pitcairn" to GeoPoint(-25.07f, -130.08f),
        "Pacific/Pohnpei" to GeoPoint(6.97f, 158.22f),
        "Pacific/Port_Moresby" to GeoPoint(-9.5f, 147.17f),
        "Pacific/Rarotonga" to GeoPoint(-21.23f, -159.77f),
        "Pacific/Saipan" to GeoPoint(15.2f, 145.75f),
        "Pacific/Tahiti" to GeoPoint(-17.53f, -149.57f),
        "Pacific/Tarawa" to GeoPoint(1.42f, 173.0f),
        "Pacific/Tongatapu" to GeoPoint(-21.13f, -175.2f),
        "Pacific/Wake" to GeoPoint(19.28f, 166.62f),
        "Pacific/Wallis" to GeoPoint(-13.3f, -176.17f),
        "US/Central" to GeoPoint(41.85f, -87.65f),
        "US/Eastern" to GeoPoint(40.71f, -74.01f),
        "US/Mountain" to GeoPoint(39.74f, -104.98f),
        "US/Pacific" to GeoPoint(34.05f, -118.24f),
    )
}
