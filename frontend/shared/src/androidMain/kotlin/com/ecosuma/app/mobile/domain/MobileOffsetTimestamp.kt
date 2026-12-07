package com.ecosuma.app.mobile.domain

import java.util.GregorianCalendar
import java.util.TimeZone

internal data class MobileOffsetTimestamp(val seconds: Long, val nanos: Int) : Comparable<MobileOffsetTimestamp> {
    override fun compareTo(other: MobileOffsetTimestamp): Int =
        seconds.compareTo(other.seconds).takeIf { it != 0 } ?: nanos.compareTo(other.nanos)

    fun isAfterMillis(epochMillis: Long): Boolean =
        seconds > Math.floorDiv(epochMillis, 1_000L) ||
            (seconds == Math.floorDiv(epochMillis, 1_000L) && nanos > Math.floorMod(epochMillis, 1_000L) * 1_000_000L)

    companion object {
        private val iso = Regex("""([0-9]{4})-([0-9]{2})-([0-9]{2})T([0-9]{2}):([0-9]{2})(?::([0-9]{2})(?:\.([0-9]{1,9}))?)?(Z|[+-][0-9]{2}:[0-9]{2}(?::[0-9]{2})?)""")
        private val utc = TimeZone.getTimeZone("UTC")

        fun parse(value: String?): MobileOffsetTimestamp? {
            val match = value?.let(iso::matchEntire) ?: return null
            val groups = match.groupValues
            val zone = groups[8]
            val offset = if (zone == "Z") 0 else {
                val hours = zone.substring(1, 3).toInt()
                val minutes = zone.substring(4, 6).toInt()
                val seconds = zone.substring(6).removePrefix(":").toIntOrNull() ?: 0
                if (hours > 18 || minutes > 59 || seconds > 59 || (hours == 18 && minutes + seconds != 0)) return null
                val magnitude = hours * 3600 + minutes * 60 + seconds
                if (zone[0] == '-') -magnitude else magnitude
            }
            val calendar = GregorianCalendar(utc).apply {
                clear()
                isLenient = false
                set(groups[1].toInt(), groups[2].toInt() - 1, groups[3].toInt(), groups[4].toInt(), groups[5].toInt(),
                    groups[6].toIntOrNull() ?: 0)
            }
            val millis = runCatching { calendar.timeInMillis }.getOrNull() ?: return null
            return MobileOffsetTimestamp(millis / 1_000 - offset, groups[7].padEnd(9, '0').toInt())
        }
    }
}
