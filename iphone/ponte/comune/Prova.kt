package it.viaggio.giappone

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Il viaggio inventato delle prove, spostato nei giorni: il secondo giorno di viaggio diventa [today], così la pagina Oggi ha qualcosa da mostrare. */
internal fun aOggi(t: String, today: LocalDate): String {
    val first = LocalDate.parse(Regex("\"trip\":\"s(\\d{4}-\\d\\d-\\d\\d)").find(t)!!.groupValues[1]); val by = ChronoUnit.DAYS.between(first.plusDays(1), today)
    // Solo le date del viaggio: ce ne sono anche nei nomi delle foto, e quelle non vanno toccate.
    return Regex("20\\d\\d-\\d\\d-\\d\\d").replace(t) { m -> val d = LocalDate.parse(m.value); if (ChronoUnit.DAYS.between(first, d) in -60L..60L) d.plusDays(by).toString() else m.value }
}
