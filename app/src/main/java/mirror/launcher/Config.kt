package mirror.launcher

import android.content.Context
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * Everything the config panel can change. Minutes are minutes after midnight;
 * days use DayOfWeek values, Monday = 1; the holiday is an epoch day, 0 = off;
 * dim and sleep are minutes without a touch, 0 = never; volume is in tenths;
 * lamp level and warmth are percentages (warmth 0 = white strip only, 100 = warm only).
 * Panel levels are percentages of full brightness; the timers under BACK TO THE
 * MIRROR and the city return read 0 as off; hidden cities are names from [CITIES].
 */
data class ConfigValues(
    val hideFromDay: Int = DayOfWeek.FRIDAY.value,
    val hideFromMin: Int = 16 * 60,
    val hideToDay: Int = DayOfWeek.SUNDAY.value,
    val hideToMin: Int = 19 * 60,
    val nightStartMin: Int = 19 * 60 + 15,
    val nightEndMin: Int = 6 * 60 + 45,
    val awayMinutes: Int = 5,
    val holidayUntil: Long = 0L,
    val dimMinutes: Int = 20,
    val sleepMinutes: Int = 30,
    val volume: Int = 6,
    val micMuted: Boolean = false,
    val lampLevel: Int = 50,
    val lampWarmth: Int = 50,
    val lampTap: Boolean = true,
    val presenceOn: Boolean = true,
    val guestLock: Boolean = true,
    val corners: List<Corner> = DEFAULT_CORNERS,
    val secondsOn: Boolean = true,
    val hiddenCities: Set<String> = emptySet(),
    val cityReturnSec: Int = 90,
    val nightLevel: Int = 35,
    val dimDay: Int = 15,
    val dimNight: Int = 8,
    val intercomQuietSec: Int = 60,
    val settingsReturnMin: Int = 2,
    val hotSpotHoldSec: Int = 5,
)

class ConfigStore(context: Context) {
    private val prefs = context.getSharedPreferences("mirror", Context.MODE_PRIVATE)

    /** The data class carries the defaults; a missing key reads as one of them. */
    fun load(): ConfigValues {
        val d = ConfigValues()
        return ConfigValues(
            hideFromDay = prefs.getInt("hide_from_day", d.hideFromDay),
            hideFromMin = prefs.getInt("hide_from_min", d.hideFromMin),
            hideToDay = prefs.getInt("hide_to_day", d.hideToDay),
            hideToMin = prefs.getInt("hide_to_min", d.hideToMin),
            nightStartMin = prefs.getInt("night_start", d.nightStartMin),
            nightEndMin = prefs.getInt("night_end", d.nightEndMin),
            awayMinutes = prefs.getInt("away_minutes", d.awayMinutes),
            holidayUntil = prefs.getLong("holiday_until", d.holidayUntil),
            dimMinutes = prefs.getInt("dim_minutes", d.dimMinutes),
            sleepMinutes = prefs.getInt("sleep_minutes", d.sleepMinutes),
            volume = prefs.getInt("volume", d.volume),
            micMuted = prefs.getBoolean("mic_muted", d.micMuted),
            lampLevel = prefs.getInt("lamp_level", d.lampLevel),
            lampWarmth = prefs.getInt("lamp_warmth", d.lampWarmth),
            lampTap = prefs.getBoolean("lamp_tap", d.lampTap),
            presenceOn = prefs.getBoolean("presence_on", d.presenceOn),
            guestLock = prefs.getBoolean("guest_lock", d.guestLock),
            corners = prefs.getString("corners", null)?.let(::cornersOf) ?: d.corners,
            secondsOn = prefs.getBoolean("seconds", d.secondsOn),
            hiddenCities = prefs.getStringSet("hidden_cities", null)?.toSet() ?: d.hiddenCities,
            cityReturnSec = prefs.getInt("city_return", d.cityReturnSec),
            nightLevel = prefs.getInt("night_level", d.nightLevel),
            dimDay = prefs.getInt("dim_day", d.dimDay),
            dimNight = prefs.getInt("dim_night", d.dimNight),
            intercomQuietSec = prefs.getInt("intercom_quiet", d.intercomQuietSec),
            settingsReturnMin = prefs.getInt("settings_return", d.settingsReturnMin),
            hotSpotHoldSec = prefs.getInt("hot_spot_hold", d.hotSpotHoldSec),
        )
    }

    fun save(c: ConfigValues) {
        prefs.edit()
            .putInt("hide_from_day", c.hideFromDay).putInt("hide_from_min", c.hideFromMin)
            .putInt("hide_to_day", c.hideToDay).putInt("hide_to_min", c.hideToMin)
            .putInt("night_start", c.nightStartMin).putInt("night_end", c.nightEndMin)
            .putInt("away_minutes", c.awayMinutes)
            .putLong("holiday_until", c.holidayUntil)
            .putInt("dim_minutes", c.dimMinutes).putInt("sleep_minutes", c.sleepMinutes)
            .putInt("volume", c.volume).putBoolean("mic_muted", c.micMuted)
            .putInt("lamp_level", c.lampLevel).putInt("lamp_warmth", c.lampWarmth)
            .putBoolean("lamp_tap", c.lampTap).putBoolean("presence_on", c.presenceOn)
            .putBoolean("guest_lock", c.guestLock).putBoolean("seconds", c.secondsOn)
            .putString("corners", c.corners.joinToString("") { it.ordinal.toString() })
            .putStringSet("hidden_cities", HashSet(c.hiddenCities)).putInt("city_return", c.cityReturnSec)
            .putInt("night_level", c.nightLevel).putInt("dim_day", c.dimDay).putInt("dim_night", c.dimNight)
            .putInt("intercom_quiet", c.intercomQuietSec).putInt("settings_return", c.settingsReturnMin)
            .putInt("hot_spot_hold", c.hotSpotHoldSec)
            .apply()
    }

    /** Feed addresses are secrets: stored here, never logged, never shown in full. */
    fun feedUrl(cal: Cal): String? = prefs.getString("feed_" + cal.name, null)
    fun setFeedUrl(cal: Cal, url: String?) {
        prefs.edit().putString("feed_" + cal.name, url).apply()
    }

    /** The phone's reserved LAN address, a device identifier kept off the repo. */
    fun phoneIp(): String? = prefs.getString("phone_ip", null)
    fun setPhoneIp(ip: String?) {
        prefs.edit().putString("phone_ip", ip).apply()
    }

    // What has to outlive the process is written with commit(): the next line may end it.

    /** The guest lock, from the hold that sets it to the corner pattern that ends it. */
    fun locked(): Boolean = prefs.getBoolean("locked", false)
    fun setLocked(on: Boolean) {
        prefs.edit().putBoolean("locked", on).commit()
    }

    /** Whether the phone was away when the probes last could tell. */
    fun away(): Boolean = prefs.getBoolean("away", false)
    fun setAway(on: Boolean) {
        prefs.edit().putBoolean("away", on).commit()
    }

    /** When the phone last answered, to the hour, in epoch milliseconds; null = never. */
    fun lastSeen(): Long? = prefs.getLong("last_seen", 0L).takeIf { it > 0L }
    fun setLastSeen(at: Long) {
        prefs.edit().putLong("last_seen", at).commit()
    }

    /** Failed tries at the corner pattern, and the time of the last one. */
    fun failedUnlocks(): Int = prefs.getInt("failed_unlocks", 0)
    fun failedUnlockAt(): Long = prefs.getLong("failed_unlock_at", 0L)
    fun setFailedUnlocks(count: Int, at: Long) {
        prefs.edit().putInt("failed_unlocks", count).putLong("failed_unlock_at", at).commit()
    }

    /** When the app last relaunched itself, in epoch milliseconds; 0 = never. */
    fun lastRelaunch(): Long = prefs.getLong("last_relaunch", 0L)
    fun setLastRelaunch(at: Long) {
        prefs.edit().putLong("last_relaunch", at).commit()
    }
}

/** Minutes since Monday 00:00, the unit the weekly window is measured in. */
private fun weekMinutes(day: Int, min: Int): Int = (day - 1) * 1440 + min
private fun weekMinutes(t: ZonedDateTime): Int = weekMinutes(t.dayOfWeek.value, t.hour * 60 + t.minute)

/** A holiday hides the work calendar through the day before [ConfigValues.holidayUntil]. */
fun holidayActive(t: ZonedDateTime, c: ConfigValues): Boolean =
    c.holidayUntil > 0L && t.toLocalDate().toEpochDay() < c.holidayUntil

/** True while the work calendar is inside its hidden window or a holiday. */
fun workHidden(t: ZonedDateTime, c: ConfigValues): Boolean {
    if (holidayActive(t, c)) return true
    val from = weekMinutes(c.hideFromDay, c.hideFromMin)
    val to = weekMinutes(c.hideToDay, c.hideToMin)
    val now = weekMinutes(t)
    return if (from <= to) now in from until to else now >= from || now < to
}

/** The next moment the window opens or closes, when a manual choice hands back to the schedule. */
fun nextScheduleBoundary(t: ZonedDateTime, c: ConfigValues): ZonedDateTime {
    val now = weekMinutes(t)
    val marks = listOf(weekMinutes(c.hideFromDay, c.hideFromMin), weekMinutes(c.hideToDay, c.hideToMin))
    val ahead = marks.map { m -> if (m > now) m - now else m - now + 7 * 1440 }.min()
    val weekly = t.withSecond(0).withNano(0).plusMinutes(ahead.toLong())
    if (!holidayActive(t, c)) return weekly
    val holidayEnd = LocalDate.ofEpochDay(c.holidayUntil).atStartOfDay(t.zone)
    return if (holidayEnd.isBefore(weekly)) holidayEnd else weekly
}

fun isNight(t: ZonedDateTime, c: ConfigValues): Boolean {
    val m = t.hour * 60 + t.minute
    return if (c.nightStartMin <= c.nightEndMin) m in c.nightStartMin until c.nightEndMin
    else m >= c.nightStartMin || m < c.nightEndMin
}

fun formatMinutes(min: Int): String = "%02d:%02d".format(min / 60, min % 60)

/** The date and time formats every view shares. */
val HHMM: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
val MMDD: DateTimeFormatter = DateTimeFormatter.ofPattern("MM.dd")
val YMD: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy.MM.dd")

val DAY_SHORT = listOf("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN")
val DAY_KANJI = listOf("月", "火", "水", "木", "金", "土", "日")
