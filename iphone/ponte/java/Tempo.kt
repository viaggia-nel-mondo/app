// Date e ore come le conosce Android (java.time), riscritte in Kotlin puro per iPhone: solo ciò che l'app usa, con lo stesso comportamento.
package java.time

import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit
import java.time.temporal.Temporal
import java.time.temporal.TemporalAccessor
import java.util.Locale
import kotlin.concurrent.Volatile
import kotlinx.datetime.TimeZone
import kotlinx.datetime.offsetAt
import kotlinx.datetime.toInstant
import kotlin.time.Clock

open class DateTimeException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

private const val DAY = 86_400L
private const val NANOS = 1_000_000_000L
private const val DAY_NANOS = DAY * NANOS
internal fun two(n: Int) = if (n in 0..9) "0$n" else "$n"
private fun unfit(s: String, what: String): Nothing = throw DateTimeParseException("Text '$s' could not be parsed as $what", s, 0)
private fun wrong(what: String): Nothing = throw DateTimeException(what)

enum class DayOfWeek {
    MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY, SATURDAY, SUNDAY;
    val value get() = ordinal + 1
    fun plus(days: Long): DayOfWeek = entries[(ordinal + days).mod(7)]
    fun minus(days: Long): DayOfWeek = plus(-days)
    fun getDisplayName(style: java.time.format.TextStyle, l: Locale): String = java.time.format.Names.day(this, style != java.time.format.TextStyle.FULL, l)
    companion object { fun of(n: Int): DayOfWeek = entries.getOrNull(n - 1) ?: wrong("Invalid value for DayOfWeek: $n") }
}

enum class Month {
    JANUARY, FEBRUARY, MARCH, APRIL, MAY, JUNE, JULY, AUGUST, SEPTEMBER, OCTOBER, NOVEMBER, DECEMBER;
    val value get() = ordinal + 1
    fun plus(n: Long): Month = entries[(ordinal + n).mod(12)]
    fun getDisplayName(style: java.time.format.TextStyle, l: Locale): String = java.time.format.Names.month(this, style != java.time.format.TextStyle.FULL, l)
    companion object { fun of(n: Int): Month = entries.getOrNull(n - 1) ?: wrong("Invalid value for MonthOfYear: $n") }
}

class LocalDate private constructor(val year: Int, val monthValue: Int, val dayOfMonth: Int) : Temporal, Comparable<LocalDate> {
    override val asDate get() = this
    val month: Month get() = Month.of(monthValue)
    val isLeapYear: Boolean get() = leap(year.toLong())
    val dayOfWeek: DayOfWeek get() = DayOfWeek.entries[(toEpochDay() + 3).mod(7)]
    val dayOfYear: Int get() = (toEpochDay() - of(year, 1, 1).toEpochDay()).toInt() + 1
    fun lengthOfMonth(): Int = length(year.toLong(), monthValue)
    fun lengthOfYear(): Int = if (isLeapYear) 366 else 365

    fun toEpochDay(): Long {
        val y = year.toLong(); val m = monthValue.toLong(); var t = 365 * y
        t += if (y >= 0) (y + 3) / 4 - (y + 99) / 100 + (y + 399) / 400 else -(y / -4 - y / -100 + y / -400)
        t += (367 * m - 362) / 12; t += dayOfMonth - 1
        if (m > 2) { t--; if (!isLeapYear) t-- }
        return t - 719_528
    }

    fun plusDays(n: Long): LocalDate = if (n == 0L) this else ofEpochDay(toEpochDay() + n)
    fun minusDays(n: Long): LocalDate = plusDays(-n)
    fun plusWeeks(n: Long): LocalDate = plusDays(n * 7)
    fun minusWeeks(n: Long): LocalDate = plusDays(-n * 7)
    fun plusMonths(n: Long): LocalDate {
        if (n == 0L) return this
        val all = year * 12L + (monthValue - 1) + n; val y = all.floorDiv(12L); val m = all.mod(12) + 1
        return LocalDate(year(y), m, minOf(dayOfMonth, length(y, m)))
    }
    fun minusMonths(n: Long): LocalDate = plusMonths(-n)
    fun plusYears(n: Long): LocalDate = if (n == 0L) this else (year + n).let { y -> LocalDate(year(y), monthValue, minOf(dayOfMonth, length(y, monthValue))) }
    fun minusYears(n: Long): LocalDate = plusYears(-n)
    fun plus(n: Long, u: ChronoUnit): LocalDate = when (u) {
        ChronoUnit.DAYS -> plusDays(n); ChronoUnit.WEEKS -> plusWeeks(n); ChronoUnit.MONTHS -> plusMonths(n); ChronoUnit.YEARS -> plusYears(n); else -> wrong("Unsupported unit: $u")
    }
    fun minus(n: Long, u: ChronoUnit): LocalDate = plus(-n, u)
    fun withDayOfMonth(d: Int): LocalDate = of(year, monthValue, d)
    fun withMonth(m: Int): LocalDate = of(year, m, 1).let { it.withDayOfMonth(minOf(dayOfMonth, it.lengthOfMonth())) }
    fun withYear(y: Int): LocalDate = plusYears((y - year).toLong())
    fun withDayOfYear(d: Int): LocalDate = ofYearDay(year, d)

    fun atTime(t: LocalTime): LocalDateTime = LocalDateTime.of(this, t)
    fun atTime(h: Int, m: Int): LocalDateTime = atTime(LocalTime.of(h, m))
    fun atTime(h: Int, m: Int, s: Int): LocalDateTime = atTime(LocalTime.of(h, m, s))
    fun atStartOfDay(): LocalDateTime = atTime(LocalTime.MIDNIGHT)
    fun atStartOfDay(z: ZoneId): ZonedDateTime = ZonedDateTime.of(this, LocalTime.MIDNIGHT, z)

    fun isBefore(o: LocalDate) = this < o
    fun isAfter(o: LocalDate) = this > o
    fun isEqual(o: LocalDate) = compareTo(o) == 0
    fun format(f: DateTimeFormatter): String = f.format(this)
    override fun until(end: Temporal, u: ChronoUnit): Long {
        val o = end.asDate ?: wrong("Unable to obtain LocalDate"); val days = o.toEpochDay() - toEpochDay()
        fun months() = ((o.year * 12L + o.monthValue - 1) * 32 + o.dayOfMonth - ((year * 12L + monthValue - 1) * 32 + dayOfMonth)) / 32
        return when (u) { ChronoUnit.DAYS -> days; ChronoUnit.WEEKS -> days / 7; ChronoUnit.MONTHS -> months(); ChronoUnit.YEARS -> months() / 12; else -> wrong("Unsupported unit: $u") }
    }

    override fun compareTo(other: LocalDate): Int = (year - other.year).let { if (it != 0) it else (monthValue - other.monthValue).let { m -> if (m != 0) m else dayOfMonth - other.dayOfMonth } }
    override fun equals(other: Any?) = other is LocalDate && other.year == year && other.monthValue == monthValue && other.dayOfMonth == dayOfMonth
    override fun hashCode() = (year and -0x800) xor ((year shl 11) + (monthValue shl 6) + dayOfMonth)
    override fun toString(): String {
        val y = if (year in 0..9999) year.toString().padStart(4, '0') else if (year < 0) "-" + (-year).toString().padStart(4, '0') else "+$year"
        return "$y-${two(monthValue)}-${two(dayOfMonth)}"
    }

    companion object {
        private const val TOP = 999_999_999
        val MIN = LocalDate(-TOP, 1, 1)
        val MAX = LocalDate(TOP, 12, 31)
        val EPOCH = LocalDate(1970, 1, 1)
        private fun leap(y: Long) = y and 3 == 0L && (y % 100 != 0L || y % 400 == 0L)
        private fun length(y: Long, m: Int) = when (m) { 2 -> if (leap(y)) 29 else 28; 4, 6, 9, 11 -> 30; else -> 31 }
        private fun year(y: Long): Int = if (y in -TOP..TOP) y.toInt() else wrong("Invalid value for Year: $y")
        fun of(y: Int, m: Int, d: Int): LocalDate {
            year(y.toLong()); if (m !in 1..12) wrong("Invalid value for MonthOfYear (valid values 1 - 12): $m")
            if (d !in 1..31) wrong("Invalid value for DayOfMonth (valid values 1 - 28/31): $d")
            if (d > length(y.toLong(), m)) wrong("Invalid date $y-$m-$d")
            return LocalDate(y, m, d)
        }
        fun of(y: Int, m: Month, d: Int): LocalDate = of(y, m.value, d)
        fun ofYearDay(y: Int, d: Int): LocalDate { if (d !in 1..366 || d == 366 && !leap(y.toLong())) wrong("Invalid date 'DayOfYear $d' in $y"); return of(y, 1, 1).plusDays(d - 1L) }
        fun ofEpochDay(day: Long): LocalDate {
            var z = day + 719_528 - 60; var adjust = 0L
            if (z < 0) { val c = (z + 1) / 146_097 - 1; adjust = c * 400; z += -c * 146_097 }
            var y = (400 * z + 591) / 146_097; var doy = z - (365 * y + y / 4 - y / 100 + y / 400)
            if (doy < 0) { y--; doy = z - (365 * y + y / 4 - y / 100 + y / 400) }
            y += adjust; val d = doy.toInt(); val m0 = (d * 5 + 2) / 153; val m = (m0 + 2) % 12 + 1
            return LocalDate(year(y + m0 / 10), m, d - (m0 * 306 + 5) / 10 + 1)
        }
        fun now(): LocalDate = now(ZoneId.systemDefault())
        fun now(z: ZoneId): LocalDate = Instant.now().atZone(z).toLocalDate()
        private val iso = Regex("([-+]?\\d{4,9})-(\\d\\d)-(\\d\\d)")
        fun parse(s: CharSequence): LocalDate { val g = iso.matchEntire(s)?.groupValues ?: unfit("$s", "a date"); return try { of(g[1].toInt(), g[2].toInt(), g[3].toInt()) } catch (e: DateTimeException) { throw DateTimeParseException("Text '$s' could not be parsed: ${e.message}", "$s", 0) } }
        fun parse(s: CharSequence, f: DateTimeFormatter): LocalDate = f.read("$s").date ?: unfit("$s", "a date")
        fun from(t: TemporalAccessor): LocalDate = t.asDate ?: wrong("Unable to obtain LocalDate")
    }
}

class LocalTime private constructor(val hour: Int, val minute: Int, val second: Int, val nano: Int) : Temporal, Comparable<LocalTime> {
    override val asTime get() = this
    fun toSecondOfDay(): Int = hour * 3600 + minute * 60 + second
    fun toNanoOfDay(): Long = toSecondOfDay() * NANOS + nano
    fun plusNanos(n: Long): LocalTime = ofNanoOfDay((toNanoOfDay() + n % DAY_NANOS).mod(DAY_NANOS))
    fun plusSeconds(n: Long): LocalTime = plusNanos(n % DAY * NANOS)
    fun minusSeconds(n: Long): LocalTime = plusSeconds(-(n % DAY))
    fun plusMinutes(n: Long): LocalTime = plusSeconds(n % 1440 * 60)
    fun minusMinutes(n: Long): LocalTime = plusMinutes(-(n % 1440))
    fun plusHours(n: Long): LocalTime = plusSeconds(n % 24 * 3600)
    fun minusHours(n: Long): LocalTime = plusHours(-(n % 24))
    fun withHour(h: Int) = of(h, minute, second, nano)
    fun withMinute(m: Int) = of(hour, m, second, nano)
    fun withSecond(s: Int) = of(hour, minute, s, nano)
    fun withNano(n: Int) = of(hour, minute, second, n)
    fun truncatedTo(u: ChronoUnit): LocalTime = if (u == ChronoUnit.DAYS) MIDNIGHT else ofNanoOfDay(toNanoOfDay().let { it - it % u.nanos })
    fun atDate(d: LocalDate): LocalDateTime = LocalDateTime.of(d, this)
    fun isBefore(o: LocalTime) = this < o
    fun isAfter(o: LocalTime) = this > o
    fun format(f: DateTimeFormatter): String = f.format(this)
    override fun until(end: Temporal, u: ChronoUnit): Long { if (u.nanos <= 0 || u >= ChronoUnit.DAYS) wrong("Unsupported unit: $u"); return ((end.asTime ?: wrong("Unable to obtain LocalTime")).toNanoOfDay() - toNanoOfDay()) / u.nanos }

    override fun compareTo(other: LocalTime): Int = toNanoOfDay().compareTo(other.toNanoOfDay())
    override fun equals(other: Any?) = other is LocalTime && other.toNanoOfDay() == toNanoOfDay()
    override fun hashCode() = toNanoOfDay().hashCode()
    override fun toString(): String = "${two(hour)}:${two(minute)}" + if (second == 0 && nano == 0) "" else ":${two(second)}" + fraction(nano)

    companion object {
        val MIDNIGHT = LocalTime(0, 0, 0, 0)
        val MIN = MIDNIGHT
        val NOON = LocalTime(12, 0, 0, 0)
        val MAX = LocalTime(23, 59, 59, 999_999_999)
        internal fun fraction(n: Int) = if (n == 0) "" else "." + n.toString().padStart(9, '0').let { if (n % 1_000_000 == 0) it.take(3) else if (n % 1000 == 0) it.take(6) else it }
        fun of(h: Int, m: Int, s: Int = 0, n: Int = 0): LocalTime {
            if (h !in 0..23) wrong("Invalid value for HourOfDay (valid values 0 - 23): $h"); if (m !in 0..59) wrong("Invalid value for MinuteOfHour (valid values 0 - 59): $m")
            if (s !in 0..59) wrong("Invalid value for SecondOfMinute (valid values 0 - 59): $s"); if (n !in 0..999_999_999) wrong("Invalid value for NanoOfSecond: $n")
            return LocalTime(h, m, s, n)
        }
        fun ofNanoOfDay(n: Long): LocalTime { if (n !in 0 until DAY_NANOS) wrong("Invalid value for NanoOfDay: $n"); val s = (n / NANOS).toInt(); return LocalTime(s / 3600, s / 60 % 60, s % 60, (n % NANOS).toInt()) }
        fun ofSecondOfDay(s: Long): LocalTime { if (s !in 0 until DAY) wrong("Invalid value for SecondOfDay (valid values 0 - 86399): $s"); return ofNanoOfDay(s * NANOS) }
        fun now(): LocalTime = now(ZoneId.systemDefault())
        fun now(z: ZoneId): LocalTime = Instant.now().atZone(z).toLocalTime()
        private val iso = Regex("(\\d\\d):(\\d\\d)(?::(\\d\\d)(?:\\.(\\d{0,9}))?)?")
        fun parse(s: CharSequence): LocalTime {
            val g = iso.matchEntire(s)?.groupValues ?: unfit("$s", "a time")
            return try { of(g[1].toInt(), g[2].toInt(), g[3].ifEmpty { "0" }.toInt(), g[4].padEnd(9, '0').toInt()) } catch (e: DateTimeException) { throw DateTimeParseException("Text '$s' could not be parsed: ${e.message}", "$s", 0) }
        }
        fun parse(s: CharSequence, f: DateTimeFormatter): LocalTime = f.read("$s").time ?: unfit("$s", "a time")
    }
}

class LocalDateTime private constructor(private val date: LocalDate, private val time: LocalTime) : Temporal, Comparable<LocalDateTime> {
    override val asDate get() = date
    override val asTime get() = time
    val year get() = date.year
    val month get() = date.month
    val monthValue get() = date.monthValue
    val dayOfMonth get() = date.dayOfMonth
    val dayOfWeek get() = date.dayOfWeek
    val dayOfYear get() = date.dayOfYear
    val hour get() = time.hour
    val minute get() = time.minute
    val second get() = time.second
    val nano get() = time.nano
    fun toLocalDate() = date
    fun toLocalTime() = time
    fun with(d: LocalDate) = LocalDateTime(d, time)
    fun with(t: LocalTime) = LocalDateTime(date, t)
    fun plusDays(n: Long) = LocalDateTime(date.plusDays(n), time)
    fun minusDays(n: Long) = plusDays(-n)
    fun plusWeeks(n: Long) = plusDays(n * 7)
    fun plusMonths(n: Long) = LocalDateTime(date.plusMonths(n), time)
    fun minusMonths(n: Long) = plusMonths(-n)
    fun plusYears(n: Long) = LocalDateTime(date.plusYears(n), time)
    fun minusYears(n: Long) = plusYears(-n)
    fun plusNanos(n: Long): LocalDateTime { val all = time.toNanoOfDay() + n % DAY_NANOS; return LocalDateTime(date.plusDays(n / DAY_NANOS + all.floorDiv(DAY_NANOS)), LocalTime.ofNanoOfDay(all.mod(DAY_NANOS))) }
    fun plusSeconds(n: Long): LocalDateTime { val all = time.toSecondOfDay() + n % DAY; return LocalDateTime(date.plusDays(n / DAY + all.floorDiv(DAY)), LocalTime.ofSecondOfDay(all.mod(DAY)).withNano(time.nano)) }
    fun minusSeconds(n: Long) = plusSeconds(-n)
    fun plusMinutes(n: Long) = plusSeconds(n * 60)
    fun minusMinutes(n: Long) = plusMinutes(-n)
    fun plusHours(n: Long) = plusSeconds(n * 3600)
    fun minusHours(n: Long) = plusHours(-n)
    fun plus(n: Long, u: ChronoUnit): LocalDateTime = if (u >= ChronoUnit.DAYS) LocalDateTime(date.plus(n, u), time) else if (u.nanos >= NANOS) plusSeconds(n * (u.nanos / NANOS)) else plusNanos(n * u.nanos)
    fun minus(n: Long, u: ChronoUnit) = plus(-n, u)
    fun withHour(h: Int) = LocalDateTime(date, time.withHour(h))
    fun withMinute(m: Int) = LocalDateTime(date, time.withMinute(m))
    fun withSecond(s: Int) = LocalDateTime(date, time.withSecond(s))
    fun withNano(n: Int) = LocalDateTime(date, time.withNano(n))
    fun withDayOfMonth(d: Int) = LocalDateTime(date.withDayOfMonth(d), time)
    fun truncatedTo(u: ChronoUnit) = LocalDateTime(date, time.truncatedTo(u))
    fun atZone(z: ZoneId): ZonedDateTime = ZonedDateTime.of(this, z)
    fun atOffset(o: ZoneOffset): OffsetDateTime = OffsetDateTime(this, o)
    fun toEpochSecond(o: ZoneOffset): Long = date.toEpochDay() * DAY + time.toSecondOfDay() - o.totalSeconds
    fun toInstant(o: ZoneOffset): Instant = Instant.ofEpochSecond(toEpochSecond(o), time.nano.toLong())
    fun isBefore(o: LocalDateTime) = this < o
    fun isAfter(o: LocalDateTime) = this > o
    fun isEqual(o: LocalDateTime) = compareTo(o) == 0
    fun format(f: DateTimeFormatter): String = f.format(this)
    override fun until(end: Temporal, u: ChronoUnit): Long {
        val d = end.asDate ?: wrong("Unable to obtain LocalDateTime"); val t = end.asTime ?: wrong("Unable to obtain LocalDateTime")
        if (u >= ChronoUnit.DAYS) { val whole = if (d > date && t < time) d.plusDays(-1) else if (d < date && t > time) d.plusDays(1) else d; return date.until(whole, u) }
        val s = (d.toEpochDay() - date.toEpochDay()) * DAY + t.toSecondOfDay() - time.toSecondOfDay()
        return Duration.ofSeconds(s, (t.nano - time.nano).toLong()).count(u)
    }
    override fun compareTo(other: LocalDateTime): Int = date.compareTo(other.date).let { if (it != 0) it else time.compareTo(other.time) }
    override fun equals(other: Any?) = other is LocalDateTime && other.date == date && other.time == time
    override fun hashCode() = date.hashCode() xor time.hashCode()
    override fun toString() = "${date}T$time"

    companion object {
        fun of(d: LocalDate, t: LocalTime) = LocalDateTime(d, t)
        fun of(y: Int, m: Int, d: Int, h: Int, min: Int, s: Int = 0, n: Int = 0) = LocalDateTime(LocalDate.of(y, m, d), LocalTime.of(h, min, s, n))
        fun ofEpochSecond(s: Long, n: Int, o: ZoneOffset): LocalDateTime { val x = s + o.totalSeconds; return LocalDateTime(LocalDate.ofEpochDay(x.floorDiv(DAY)), LocalTime.ofNanoOfDay(x.mod(DAY) * NANOS + n)) }
        fun ofInstant(i: Instant, z: ZoneId): LocalDateTime = i.atZone(z).toLocalDateTime()
        fun now(): LocalDateTime = now(ZoneId.systemDefault())
        fun now(z: ZoneId): LocalDateTime = Instant.now().atZone(z).toLocalDateTime()
        fun parse(s: CharSequence): LocalDateTime { val t = s.indexOfFirst { it == 'T' || it == 't' }; if (t < 0) unfit("$s", "a date-time"); return LocalDateTime(LocalDate.parse(s.substring(0, t)), LocalTime.parse(s.substring(t + 1))) }
        fun parse(s: CharSequence, f: DateTimeFormatter): LocalDateTime = f.read("$s").let { LocalDateTime(it.date ?: unfit("$s", "a date-time"), it.time ?: unfit("$s", "a date-time")) }
    }
}

class Instant private constructor(val epochSecond: Long, val nano: Int) : Temporal, Comparable<Instant> {
    override val asInstant get() = this
    fun toEpochMilli(): Long = epochSecond * 1000 + nano / 1_000_000
    fun plusSeconds(n: Long): Instant = if (n == 0L) this else Instant(epochSecond + n, nano)
    fun minusSeconds(n: Long): Instant = plusSeconds(-n)
    fun plusMillis(n: Long): Instant = ofEpochSecond(epochSecond + n.floorDiv(1000L), nano + n.mod(1000L) * 1_000_000)
    fun minusMillis(n: Long): Instant = plusMillis(-n)
    fun plusNanos(n: Long): Instant = ofEpochSecond(epochSecond, nano + n)
    fun plus(d: Duration): Instant = ofEpochSecond(epochSecond + d.seconds, nano.toLong() + d.nano)
    fun minus(d: Duration): Instant = ofEpochSecond(epochSecond - d.seconds, nano.toLong() - d.nano)
    fun plus(n: Long, u: ChronoUnit): Instant = if (u > ChronoUnit.DAYS) wrong("Unsupported unit: $u") else if (u.nanos >= NANOS) plusSeconds(n * (u.nanos / NANOS)) else plus(Duration.of(n, u))
    fun minus(n: Long, u: ChronoUnit): Instant = plus(-n, u)
    fun truncatedTo(u: ChronoUnit): Instant { if (u > ChronoUnit.DAYS) wrong("Unit is too large to be used for truncation"); val n = epochSecond.mod(DAY) * NANOS + nano; val cut = n - n % u.nanos; return ofEpochSecond(epochSecond.floorDiv(DAY) * DAY + cut / NANOS, cut % NANOS) }
    fun atZone(z: ZoneId): ZonedDateTime = ZonedDateTime.ofInstant(this, z)
    fun atOffset(o: ZoneOffset): OffsetDateTime = OffsetDateTime(LocalDateTime.ofEpochSecond(epochSecond, nano, o), o)
    fun isBefore(o: Instant) = this < o
    fun isAfter(o: Instant) = this > o
    override fun until(end: Temporal, u: ChronoUnit): Long = Duration.between(this, end.asInstant ?: wrong("Unable to obtain Instant")).count(u)
    override fun compareTo(other: Instant): Int = epochSecond.compareTo(other.epochSecond).let { if (it != 0) it else nano - other.nano }
    override fun equals(other: Any?) = other is Instant && other.epochSecond == epochSecond && other.nano == nano
    override fun hashCode() = epochSecond.hashCode() + 51 * nano
    override fun toString(): String = LocalDateTime.ofEpochSecond(epochSecond, nano, ZoneOffset.UTC).let { "${it.toLocalDate()}T${two(it.hour)}:${two(it.minute)}:${two(it.second)}${LocalTime.fraction(nano)}Z" }

    companion object {
        val EPOCH = Instant(0, 0)
        // Gli estremi di Java: l'app li usa solo per confrontare.
        val MIN = Instant(-31_557_014_167_219_200L, 0)
        val MAX = Instant(31_556_889_864_403_199L, 999_999_999)
        fun ofEpochMilli(m: Long): Instant = Instant(m.floorDiv(1000L), m.mod(1000) * 1_000_000)
        fun ofEpochSecond(s: Long, n: Long = 0): Instant = Instant(s + n.floorDiv(NANOS), n.mod(NANOS).toInt())
        fun now(): Instant = Clock.System.now().let { Instant(it.epochSeconds + ponte.spostato / 1000, it.nanosecondsOfSecond) }
        fun parse(s: CharSequence): Instant = OffsetDateTime.parse(s).toInstant()
    }
}

class Duration private constructor(val seconds: Long, val nano: Int) : Comparable<Duration> {
    fun toMillis(): Long = seconds * 1000 + nano / 1_000_000
    fun toSeconds(): Long = seconds
    fun toMinutes(): Long = seconds / 60
    fun toHours(): Long = seconds / 3600
    fun toDays(): Long = seconds / DAY
    fun toNanos(): Long = seconds * NANOS + nano
    val isNegative get() = seconds < 0
    val isZero get() = seconds == 0L && nano == 0
    fun plus(o: Duration) = ofSeconds(seconds + o.seconds, nano.toLong() + o.nano)
    fun minus(o: Duration) = ofSeconds(seconds - o.seconds, nano.toLong() - o.nano)
    fun plusMinutes(n: Long) = ofSeconds(seconds + n * 60, nano.toLong())
    fun negated() = ofSeconds(-seconds, -nano.toLong())
    fun abs() = if (isNegative) negated() else this
    /** Quante unità intere, tagliando verso lo zero come fa Java. */
    internal fun count(u: ChronoUnit): Long {
        // Si conta dal lato dei secondi con lo stesso segno, così il resto non sposta il risultato.
        var s = seconds; var n = nano.toLong(); if (s < 0 && n > 0) { s++; n -= NANOS }
        if (u.nanos < NANOS) return s * (NANOS / u.nanos) + n / u.nanos
        return s / (u.nanos / NANOS)
    }
    override fun compareTo(other: Duration): Int = seconds.compareTo(other.seconds).let { if (it != 0) it else nano - other.nano }
    override fun equals(other: Any?) = other is Duration && other.seconds == seconds && other.nano == nano
    override fun hashCode() = seconds.hashCode() + 51 * nano
    override fun toString() = "PT${seconds}S"

    companion object {
        val ZERO = Duration(0, 0)
        fun ofSeconds(s: Long, n: Long = 0) = Duration(s + n.floorDiv(NANOS), n.mod(NANOS).toInt())
        fun ofMillis(m: Long) = ofSeconds(m.floorDiv(1000L), m.mod(1000L) * 1_000_000)
        fun ofMinutes(m: Long) = ofSeconds(m * 60)
        fun ofHours(h: Long) = ofSeconds(h * 3600)
        fun ofDays(d: Long) = ofSeconds(d * DAY)
        fun of(n: Long, u: ChronoUnit) = if (u.nanos >= NANOS) ofSeconds(n * (u.nanos / NANOS)) else ofSeconds(n / (NANOS / u.nanos), n % (NANOS / u.nanos) * u.nanos)
        fun between(a: Temporal, b: Temporal): Duration {
            val x = a.asInstant; val y = b.asInstant
            if (x != null && y != null) return ofSeconds(y.epochSecond - x.epochSecond, (y.nano - x.nano).toLong())
            val s = a.asTime ?: wrong("Unsupported unit: Seconds"); val t = b.asTime ?: wrong("Unsupported unit: Seconds")
            val days = if (a.asDate != null) (b.asDate ?: wrong("Unable to obtain LocalDateTime")).toEpochDay() - a.asDate!!.toEpochDay() else 0
            return ofSeconds(days * DAY + t.toSecondOfDay() - s.toSecondOfDay(), (t.nano - s.nano).toLong())
        }
    }
}

open class ZoneId internal constructor(val id: String, private val zone: TimeZone?) {
    /** Lo scarto da Greenwich in un certo momento. */
    internal open fun at(second: Long): ZoneOffset = ZoneOffset.ofTotalSeconds(zone!!.offsetAt(kotlin.time.Instant.fromEpochSeconds(second)).totalSeconds)
    /** Il momento di un'ora scritta sull'orologio: se in quel giorno l'ora salta si va avanti, se si ripete vale la prima. */
    internal open fun moment(l: LocalDateTime): Long =
        kotlinx.datetime.LocalDateTime(l.year, l.monthValue, l.dayOfMonth, l.hour, l.minute, l.second).toInstant(zone!!).epochSeconds
    val rules: Rules get() = Rules(this)
    fun normalized(): ZoneId = this
    override fun equals(other: Any?) = other is ZoneId && other.id == id
    override fun hashCode() = id.hashCode()
    override fun toString() = id

    class Rules internal constructor(private val z: ZoneId) {
        fun getOffset(i: Instant): ZoneOffset = z.at(i.epochSecond)
        fun getOffset(l: LocalDateTime): ZoneOffset = l.atZone(z).offset
    }

    companion object {
        @Volatile private var known: Map<String, ZoneId> = emptyMap()
        private val shape = Regex("[A-Za-z][A-Za-z0-9~/._+-]+")
        fun of(id: String): ZoneId {
            known[id]?.let { return it }
            if (id == "Z" || id.startsWith('+') || id.startsWith('-')) return ZoneOffset.of(id)
            if (!shape.matches(id)) wrong("Invalid ID for region-based ZoneId, invalid format: $id")
            val z = try { ponte.timeZone(id) } catch (e: Exception) { throw java.time.zone.ZoneRulesException("Unknown time-zone ID: $id") }
            return ZoneId(id, z).also { known = known + (id to it) }
        }
        /** Il fuso del telefono: si rilegge ogni volta, perché in viaggio cambia. */
        fun systemDefault(): ZoneId = TimeZone.currentSystemDefault().let { z -> try { of(z.id) } catch (_: DateTimeException) { ZoneId(z.id, z) } }
    }
}

class ZoneOffset private constructor(val totalSeconds: Int) : ZoneId(name(totalSeconds), null), Comparable<ZoneOffset> {
    override fun at(second: Long) = this
    override fun moment(l: LocalDateTime) = l.toEpochSecond(this)
    override fun compareTo(other: ZoneOffset) = other.totalSeconds - totalSeconds
    companion object {
        val UTC = ZoneOffset(0)
        private fun name(s: Int): String { if (s == 0) return "Z"; val a = if (s < 0) -s else s; return (if (s < 0) "-" else "+") + two(a / 3600) + ":" + two(a / 60 % 60) + if (a % 60 != 0) ":" + two(a % 60) else "" }
        fun ofTotalSeconds(s: Int): ZoneOffset { if (s !in -64_800..64_800) wrong("Zone offset not in valid range: -18:00 to +18:00"); return if (s == 0) UTC else ZoneOffset(s) }
        fun ofHours(h: Int) = ofTotalSeconds(h * 3600)
        fun ofHoursMinutes(h: Int, m: Int) = ofTotalSeconds(h * 3600 + m * 60)
        private val shape = Regex("([+-])(\\d\\d?)(?::?(\\d\\d)(?::?(\\d\\d))?)?")
        fun of(id: String): ZoneOffset {
            if (id == "Z") return UTC
            val g = shape.matchEntire(id)?.groupValues ?: wrong("Invalid ID for ZoneOffset, invalid format: $id")
            val s = g[2].toInt() * 3600 + g[3].ifEmpty { "0" }.toInt() * 60 + g[4].ifEmpty { "0" }.toInt(); return ofTotalSeconds(if (g[1] == "-") -s else s)
        }
    }
}

class ZonedDateTime private constructor(private val local: LocalDateTime, val offset: ZoneOffset, val zone: ZoneId) : Temporal, Comparable<ZonedDateTime> {
    override val asDate get() = local.toLocalDate()
    override val asTime get() = local.toLocalTime()
    override val asInstant get() = toInstant()
    val year get() = local.year
    val month get() = local.month
    val monthValue get() = local.monthValue
    val dayOfMonth get() = local.dayOfMonth
    val dayOfWeek get() = local.dayOfWeek
    val dayOfYear get() = local.dayOfYear
    val hour get() = local.hour
    val minute get() = local.minute
    val second get() = local.second
    val nano get() = local.nano
    fun toLocalDate() = local.toLocalDate()
    fun toLocalTime() = local.toLocalTime()
    fun toLocalDateTime() = local
    fun toEpochSecond(): Long = local.toEpochSecond(offset)
    fun toInstant(): Instant = local.toInstant(offset)
    fun toOffsetDateTime() = OffsetDateTime(local, offset)
    fun withZoneSameInstant(z: ZoneId) = ofInstant(toInstant(), z)
    fun withZoneSameLocal(z: ZoneId) = of(local, z)
    private fun moved(l: LocalDateTime) = keep(l, zone, offset)
    private fun later(l: LocalDateTime) = ofInstant(l.toInstant(offset), zone)
    fun with(d: LocalDate) = moved(local.with(d))
    fun with(t: LocalTime) = moved(local.with(t))
    fun plusDays(n: Long) = moved(local.plusDays(n))
    fun minusDays(n: Long) = plusDays(-n)
    fun plusWeeks(n: Long) = plusDays(n * 7)
    fun plusMonths(n: Long) = moved(local.plusMonths(n))
    fun minusMonths(n: Long) = plusMonths(-n)
    fun plusYears(n: Long) = moved(local.plusYears(n))
    fun plusSeconds(n: Long) = later(local.plusSeconds(n))
    fun minusSeconds(n: Long) = plusSeconds(-n)
    fun plusMinutes(n: Long) = later(local.plusMinutes(n))
    fun minusMinutes(n: Long) = plusMinutes(-n)
    fun plusHours(n: Long) = later(local.plusHours(n))
    fun minusHours(n: Long) = plusHours(-n)
    fun plus(n: Long, u: ChronoUnit) = if (u >= ChronoUnit.DAYS) moved(local.plus(n, u)) else later(local.plus(n, u))
    fun minus(n: Long, u: ChronoUnit) = plus(-n, u)
    fun withHour(h: Int) = moved(local.withHour(h))
    fun withMinute(m: Int) = moved(local.withMinute(m))
    fun withSecond(s: Int) = moved(local.withSecond(s))
    fun withNano(n: Int) = moved(local.withNano(n))
    fun withDayOfMonth(d: Int) = moved(local.withDayOfMonth(d))
    fun truncatedTo(u: ChronoUnit) = moved(local.truncatedTo(u))
    fun isBefore(o: ZonedDateTime) = toInstant() < o.toInstant()
    fun isAfter(o: ZonedDateTime) = toInstant() > o.toInstant()
    fun isEqual(o: ZonedDateTime) = toInstant() == o.toInstant()
    fun format(f: DateTimeFormatter): String = f.format(this)
    override fun until(end: Temporal, u: ChronoUnit): Long {
        val e = (end.asInstant ?: wrong("Unable to obtain ZonedDateTime")).atZone(zone)
        return if (u >= ChronoUnit.DAYS) local.until(e.local, u) else toInstant().until(e.toInstant(), u)
    }
    override fun compareTo(other: ZonedDateTime): Int = toInstant().compareTo(other.toInstant()).let { if (it != 0) it else local.compareTo(other.local).let { l -> if (l != 0) l else zone.id.compareTo(other.zone.id) } }
    override fun equals(other: Any?) = other is ZonedDateTime && other.local == local && other.offset == offset && other.zone == zone
    override fun hashCode() = local.hashCode() xor offset.hashCode() xor zone.hashCode()
    override fun toString() = "$local$offset" + if (zone == offset) "" else "[$zone]"

    companion object {
        fun of(d: LocalDate, t: LocalTime, z: ZoneId) = of(LocalDateTime.of(d, t), z)
        fun of(year: Int, month: Int, day: Int, hour: Int, minute: Int, second: Int, nano: Int, z: ZoneId) = of(LocalDate.of(year, month, day), LocalTime.of(hour, minute, second, nano), z)
        fun of(l: LocalDateTime, z: ZoneId): ZonedDateTime = ofInstant(Instant.ofEpochSecond(z.moment(l), l.nano.toLong()), z)
        fun ofInstant(i: Instant, z: ZoneId): ZonedDateTime { val o = z.at(i.epochSecond); return ZonedDateTime(LocalDateTime.ofEpochSecond(i.epochSecond, i.nano, o), o, z) }
        /** Nell'ora che si ripete si resta, se si può, con lo scarto che c'era prima. */
        private fun keep(l: LocalDateTime, z: ZoneId, was: ZoneOffset): ZonedDateTime = if (z.at(l.toEpochSecond(was)) == was) ZonedDateTime(l, was, z) else of(l, z)
        fun now(): ZonedDateTime = now(ZoneId.systemDefault())
        fun now(z: ZoneId): ZonedDateTime = ofInstant(Instant.now(), z)
        fun parse(s: CharSequence): ZonedDateTime {
            val t = "$s"; val b = t.indexOf('['); val o = OffsetDateTime.parse(if (b < 0) t else t.substring(0, b))
            return if (b < 0) ZonedDateTime(o.toLocalDateTime(), o.offset, o.offset) else keep(o.toLocalDateTime(), ZoneId.of(t.substring(b + 1).removeSuffix("]")), o.offset)
        }
    }
}

class OffsetDateTime internal constructor(private val local: LocalDateTime, val offset: ZoneOffset) : Temporal, Comparable<OffsetDateTime> {
    override val asDate get() = local.toLocalDate()
    override val asTime get() = local.toLocalTime()
    override val asInstant get() = toInstant()
    fun toLocalDateTime() = local
    fun toLocalDate() = local.toLocalDate()
    fun toLocalTime() = local.toLocalTime()
    fun toInstant(): Instant = local.toInstant(offset)
    fun toEpochSecond(): Long = local.toEpochSecond(offset)
    fun toZonedDateTime(): ZonedDateTime = toInstant().atZone(offset)
    fun atZoneSameInstant(z: ZoneId): ZonedDateTime = toInstant().atZone(z)
    fun format(f: DateTimeFormatter): String = f.format(this)
    override fun until(end: Temporal, u: ChronoUnit) = toZonedDateTime().until(end, u)
    override fun compareTo(other: OffsetDateTime): Int = toInstant().compareTo(other.toInstant())
    override fun equals(other: Any?) = other is OffsetDateTime && other.local == local && other.offset == offset
    override fun hashCode() = local.hashCode() xor offset.hashCode()
    override fun toString() = "$local$offset"
    companion object {
        fun of(d: LocalDate, t: LocalTime, o: ZoneOffset) = OffsetDateTime(LocalDateTime.of(d, t), o)
        fun now(z: ZoneId = ZoneId.systemDefault()) = ZonedDateTime.now(z).toOffsetDateTime()
        fun parse(s: CharSequence): OffsetDateTime {
            val t = "$s"; val from = t.indexOfFirst { it == 'T' || it == 't' }; if (from < 0) unfit(t, "a date-time"); val at = t.indexOfFirst(from) { it == 'Z' || it == 'z' || it == '+' || it == '-' }; if (at < 0) unfit(t, "a date-time")
            return OffsetDateTime(LocalDateTime.parse(t.substring(0, at)), try { ZoneOffset.of(t.substring(at).uppercase()) } catch (_: DateTimeException) { unfit(t, "an offset") })
        }
        private inline fun String.indexOfFirst(from: Int, ok: (Char) -> Boolean): Int { for (i in from until length) if (ok(this[i])) return i; return -1 }
    }
}

class YearMonth private constructor(val year: Int, val monthValue: Int) : Comparable<YearMonth> {
    val month get() = Month.of(monthValue)
    fun lengthOfMonth() = atDay(1).lengthOfMonth()
    fun atDay(d: Int): LocalDate = LocalDate.of(year, monthValue, d)
    fun atEndOfMonth(): LocalDate = atDay(lengthOfMonth())
    fun plusMonths(n: Long): YearMonth = from(atDay(1).plusMonths(n))
    fun minusMonths(n: Long): YearMonth = plusMonths(-n)
    override fun compareTo(other: YearMonth) = (year * 12 + monthValue).compareTo(other.year * 12 + other.monthValue)
    override fun equals(other: Any?) = other is YearMonth && compareTo(other) == 0
    override fun hashCode() = year * 12 + monthValue
    override fun toString() = atDay(1).toString().dropLast(3)
    companion object {
        fun of(y: Int, m: Int) = LocalDate.of(y, m, 1).let { YearMonth(y, m) }
        fun from(d: LocalDate) = YearMonth(d.year, d.monthValue)
        fun now(z: ZoneId = ZoneId.systemDefault()) = from(LocalDate.now(z))
    }
}
