package java.time.temporal

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/** Una data, un'ora o un momento: ciò che non c'è è nullo. */
interface TemporalAccessor {
    val asDate: LocalDate? get() = null
    val asTime: LocalTime? get() = null
    val asInstant: Instant? get() = null
}

interface Temporal : TemporalAccessor {
    /** Quante unità intere mancano a [end]. */
    fun until(end: Temporal, u: ChronoUnit): Long
}

enum class ChronoUnit(internal val nanos: Long) {
    NANOS(1), MICROS(1_000), MILLIS(1_000_000), SECONDS(1_000_000_000), MINUTES(60_000_000_000), HOURS(3_600_000_000_000), HALF_DAYS(43_200_000_000_000), DAYS(86_400_000_000_000), WEEKS(604_800_000_000_000), MONTHS(2_629_746_000_000_000), YEARS(31_556_952_000_000_000);
    fun between(a: Temporal?, b: Temporal?): Long = a!!.until(b!!, this)
}
