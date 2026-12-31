package it.viaggio.giappone.net

/** In quale archivio per continente sta un paese, secondo gli estratti di Geofabrik. Chi non è in elenco (isole sparse) usa solo l'archivio mondiale. Quello europeo contiene la Russia fino agli Urali: per il resto risponde vuoto, e allora si passa al mondiale. */
internal object Regions {
    private val map = mapOf(
        "eu" to "AL AD AT BY BE BA BG HR CY CZ DK EE FO FI FR GE DE GI GR GG HU IS IE IM IT JE XK LV LI LT LU MK MT MD MC ME NL NO PL PT RO SM RS SK SI ES SE CH TR UA GB VA AX SJ RU",
        "as" to "AF AM AZ BH BD BT BN KH CN HK IN ID IR IQ IL JP JO KZ KW KG LA LB MO MY MV MN MM NP KP OM PK PS PH QA SA SG KR LK SY TW TJ TH TL TM AE UZ VN YE",
        "af" to "DZ AO BJ BW BF BI CV CM CF TD KM CG CD CI DJ EG GQ ER SZ ET GA GM GH GN GW KE LS LR LY MG MW ML MR MU MA MZ NA NE NG RW ST SN SC SL SO ZA SS SD TZ TG TN UG EH ZM ZW",
        "na" to "CA GL MX US PR", "ca" to "BS BZ CR CU DO GT HN HT JM NI PA SV", "sa" to "AR BO BR CL CO EC FK GF GY PY PE SR UY VE", "oc" to "AU NZ FJ PG NC PF WS TO VU SB CK KI NR NU PW FM MH TV TK WF",
    ).flatMap { (r, l) -> l.split(' ').map { it to r } }.toMap()
    fun of(cc: String): String? = map[cc.uppercase()]
}