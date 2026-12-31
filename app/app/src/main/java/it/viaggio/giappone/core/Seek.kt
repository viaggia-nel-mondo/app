package it.viaggio.giappone.core

import java.time.LocalDate
import java.time.LocalTime

/**
 * "Cercami ramen qui vicino": da una frase detta o scritta capisce che cosa si cerca, dove e con quali condizioni.
 * Solo parole e regole, senza rete e senza Android: vale così com'è anche per un'altra app.
 */
object Seek {
    /**
     * Una cosa che si può cercare. [words]: come la chiama la gente. [tags]: come la chiamano le mappe. [sign]: cosa c'è scritto sull'insegna, anche in altri alfabeti.
     * [signs]: ciò che si riconosce solo dall'insegna si cerca con queste parole. [reach]: fin dove allargare la ricerca, in metri. [broad]: una parola generica, che lascia il posto a una più precisa ("ristorante di ramen").
     */
    class Thing(val label: String, val emoji: String, val cat: Cat, words: String, val tags: List<String>, val sign: String = "", val reach: List<Int> = USUAL, val broad: Boolean = false, val no: Regex? = null, val signs: List<String> = emptyList()) {
        val words = words.split('|').map { it.trim() }.filter { it.isNotEmpty() }
        internal val rx = if (sign.isEmpty()) null else Regex(sign, RegexOption.IGNORE_CASE)
        /** Una sola di queste cose: è il nome di quelle che sulla mappa non ne hanno. */
        val one: String get() = single[label] ?: label
        private val tests by lazy { tags.map { Filter(it) to it.removePrefix(EAT).count { c -> c == '|' } } }
        internal val kinds: List<String> by lazy { tests.flatMap { it.first.kinds }.distinct() }
        /** Vero se le etichette di un luogo sono quelle di questa cosa. */
        fun has(t: Map<String, String>) = tests.any { it.first.ok(t) }
        /** Quanto è larga: "Telefoni e SIM" è più precisa di "Elettronica", che comprende anche i telefoni. */
        internal fun width(t: Map<String, String>) = tests.filter { it.first.ok(t) }.minOf { it.second }
    }
    /** Un filtro delle mappe, per esempio [shop~"^(books|newsagent)$"][name]. */
    internal class Filter(text: String) {
        private class Test(val key: String, val keyRx: Regex?, val op: String, val value: String, val rx: Regex?)
        private val tests = part.findAll(text).map { m ->
            val (kq, op, v, i) = m.destructured; val key = kq.removePrefix("~").trim('"'); val low = if (i.isEmpty()) emptySet() else setOf(RegexOption.IGNORE_CASE)
            Test(key, if (kq.startsWith("~")) Regex(key) else null, op, v.trim('"'), if (op.endsWith("~")) Regex(v.trim('"'), low) else null)
        }.toList()
        init { require(tests.isNotEmpty() && part.replace(text, "").isEmpty()) { text } }
        /** I tipi di luogo di questo filtro ("shop:books"), se non chiede altro: una cucina o un nome qui andrebbero persi. */
        val kinds: List<String> get() = tests[0].let { q -> if (q.keyRx != null || tests.drop(1).any { it.key != "name" || it.op != "" }) emptyList() else if (q.op == "=") listOf("${q.key}:${q.value}") else if (q.op == "~") Regex("^\\^\\(([\\w|]+)\\)\\$$").find(q.value)?.groupValues?.get(1)?.split('|')?.map { "${q.key}:$it" }.orEmpty() else emptyList() }
        fun ok(t: Map<String, String>) = tests.all { q ->
            if (q.keyRx != null) t.any { (k, v) -> q.keyRx.containsMatchIn(k) && q.rx!!.containsMatchIn(v) } else { val v = t[q.key]; when (q.op) { "" -> v != null; "=" -> v == q.value; "~" -> v != null && q.rx!!.containsMatchIn(v); "!=" -> v != q.value; else -> v == null || !q.rx!!.containsMatchIn(v) } }
        }
        internal companion object { val part = Regex("\\[(~?\"[^\"]+\"|[A-Za-z_:-]+)(?:(!=|!~|=|~)(\"[^\"]*\"|[^\\]\",]+)(,i)?)?\\]") }
    }
    /** Il primo filtro, quello che dice che tipo di luogo è: gli altri scelgono tra quelli. */
    internal fun head(tags: String) = Filter.part.find(tags)!!.value
    enum class Diet(val label: String, val tag: String, internal val rx: Regex) {
        VEGANO("vegano", "diet:vegan", Regex("\\bvegan[oaie]?\\b")), VEGETARIANO("vegetariano", "diet:vegetarian", Regex("\\bvegetarian[oaie]?\\b|\\bvegetariani\\b|\\bsenza carne\\b")),
        GLUTINE("senza glutine", "diet:gluten_free", Regex("\\bsenza glutine\\b|\\bgluten free\\b|\\bceliac[oaie]?\\b|\\bcelia(ci|che)\\b")), HALAL("halal", "diet:halal", Regex("\\bhalal\\b")), KOSHER("kosher", "diet:kosher", Regex("\\bkosher\\b"))
    }
    /** Dove cercare: il punto che si sta guardando, dove si è davvero, dove si dorme, oppure un posto detto a parole. */
    enum class Where { MAPPA, QUI, ALLOGGIO, LUOGO }
    /**
     * [name]: le parole da cercare come nome proprio ("uniqlo", "museo ghibli"), vuoto se non serve; [rest] sono quelle che il dizionario non conosce.
     * [place]: il posto detto a parole, solo con [Where.LUOGO]; [near] se è una cosa e non un nome ("vicino alla stazione"). [within]: al massimo a tanti metri.
     */
    data class Ask(val text: String, val things: List<Thing>, val name: String = "", val rest: String = "", val where: Where = Where.MAPPA, val place: String = "", val near: Thing? = null, val open: Boolean = false, val diet: List<Diet> = emptyList(), val within: Int? = null) {
        val title: String get() = (if (name.isNotEmpty()) "\u201C$name\u201D" else things.joinToString(" e ") { it.label }) + diet.joinToString("") { " · ${it.label}" }
        val emoji: String get() = if (name.isNotEmpty()) "🔎" else things.firstOrNull()?.emoji ?: "🔎"
        /** Fin dove allargare la ricerca, un passo per volta. */
        val reach: List<Int> get() { val l = things.maxByOrNull { it.reach.last() }?.reach ?: FAR; return within?.let { w -> l.filter { it < w } + w } ?: l }
        val food: Boolean get() = things.isNotEmpty() && things.all { it.cat.food }
    }
    private val CLOSE = listOf(600, 2000, 6000)
    private val USUAL = listOf(1200, 4000, 12000)
    private val FAR = listOf(3000, 12000, 40000)
    private val WIDE = listOf(12000, 40000)
    const val PARKS = "Parchi divertimento"
    internal const val EAT = "[amenity~\"^(restaurant|fast_food|food_court|cafe|bar|pub|biergarten)$\"]"

    private const val ARCADE = "ゲームセンター|タイトー|ゲーセン|GiGO|namco|game ?center"
    private const val ANIMALS = "猫カフェ|ねこカフェ|ネコカフェ|猫喫茶|保護猫|フクロウ|ふくろう|ハリネズミ|柴犬|cats? ?caf|neko ?caf|gatt(i|eria).*caf|caf.*gatt|고양이|animals? ?caf|owl ?caf|dog ?caf|katzencaf|caf.*chats"
    private const val PETS = "[name~\"$ANIMALS\",i]"

    private val single = mapOf("Bagni pubblici" to "Bagno pubblico", "Acqua da bere" to "Fontanella", "Distributori automatici" to "Distributore automatico", "Cestini" to "Cestino", "Panchine e posti per riposare" to "Panchina", "Aree fumatori" to "Area fumatori", "Defibrillatori" to "Defibrillatore", "Fermate del bus" to "Fermata del bus",
        "Fermate del tram" to "Fermata del tram", "Internet e Wi-Fi" to "Wi-Fi", "Farmacie" to "Farmacia", "Ospedali e pronto soccorso" to "Ospedale", "Medici" to "Medico", "Dentisti" to "Dentista", "Veterinari" to "Veterinario", "Banche" to "Banca", "Lavanderie" to "Lavanderia", "Uffici postali" to "Ufficio postale", "Cassette postali" to "Cassetta postale",
        "Ambasciate e consolati" to "Ambasciata o consolato", "Parcheggi" to "Parcheggio", "Benzinai" to "Benzinaio", "Ricarica auto elettriche" to "Colonnina di ricarica", "Taxi" to "Posteggio taxi", "Metropolitana" to "Stazione della metro", "Stazioni" to "Stazione", "Traghetti e battelli" to "Imbarco", "Aeroporti" to "Aeroporto", "Dove dormire" to "Hotel", "Campeggi" to "Campeggio",
        "Parrucchieri e barbieri" to "Parrucchiere", "Tabacchi" to "Tabaccheria", "Biblioteche" to "Biblioteca", "Uffici condivisi" to "Ufficio condiviso", "Palestre" to "Palestra", "Piscine" to "Piscina", "Supermercati" to "Supermercato", "Centri commerciali" to "Centro commerciale", "Ottici" to "Ottico", "Cartolerie" to "Cartoleria", "Mercati" to "Mercato",
        "Musei e gallerie" to "Museo", "Templi e santuari" to "Tempio o santuario", "Chiese" to "Chiesa", "Moschee" to "Moschea", "Sinagoghe" to "Sinagoga", "Parchi e giardini" to "Parco", "Parchi giochi" to "Parco giochi", "Acquari" to "Acquario", PARKS to "Parco divertimenti", "Panorami" to "Punto panoramico", "Spiagge" to "Spiaggia",
        "Castelli e fortezze" to "Castello o fortezza", "Teatri" to "Teatro", "Sale giochi" to "Sala giochi", "Stadi e palazzetti" to "Stadio", "Campi da golf" to "Campo da golf", "Pane e forni" to "Forno", "Discoteche e locali notturni" to "Locale notturno", "Da vedere" to "Attrazione", "Bowling e giochi" to "Bowling o giochi", Niche.LABEL to "Negozio particolare")

    /** Un piatto o una cucina: vale il tipo di cucina segnato sulla mappa oppure il nome sull'insegna. */
    private fun dish(label: String, emoji: String, words: String, cuisine: String, sign: String = "", no: String = "", more: List<String> = emptyList()) =
        Thing(label, emoji, Cat.CIBO, words, listOf("$EAT[cuisine~\"$cuisine\",i]") + (if (sign.isEmpty()) emptyList() else listOf("$EAT[name~\"$sign\",i]")) + more, sign, no = if (no.isEmpty()) null else Regex(no, RegexOption.IGNORE_CASE))
    private fun shop(label: String, emoji: String, words: String, value: String, sign: String = "", more: List<String> = emptyList()) =
        Thing(label, emoji, Cat.SHOPPING, words, listOf("[shop~\"^($value)$\"]") + (if (sign.isEmpty()) emptyList() else listOf("[shop][name~\"$sign\",i]")) + more, sign)
    private fun near(label: String, emoji: String, words: String, vararg tags: String) = Thing(label, emoji, Cat.SERVIZI, words, tags.toList(), reach = CLOSE)
    private fun use(label: String, emoji: String, words: String, vararg tags: String) = Thing(label, emoji, Cat.SERVIZI, words, tags.toList())
    private fun see(label: String, emoji: String, cat: Cat, words: String, reach: List<Int>, vararg tags: String) = Thing(label, emoji, cat, words, tags.toList(), reach = reach)

    val things: List<Thing> = listOf(
        // ---- piatti e cucine del Giappone
        dish("Ramen", "🍜", "ramen|raamen|tsukemen|tan tan men|tantanmen", "ramen|tsukemen", "ラーメン|らーめん|らあめん|拉麺|拉面|つけ麺|中華そば|担々麺|ramen|라멘"),
        dish("Sushi", "🍣", "sushi|sashimi|sushi bar|kaiten|kaitenzushi|sushi a nastro|sushi sul nastro|sushi al nastro|nigiri", "sushi|sashimi", "寿司|すし|鮨|鮓|壽司|sushi|초밥|스시"),
        dish("Udon", "🍜", "udon", "udon", "うどん|饂飩|udon"),
        dish("Soba", "🍜", "soba", "soba", "そば|蕎麦|soba", no = "中華そば|焼きそば|焼そば|やきそば|まぜそば|油そば"),
        dish("Noodle", "🍜", "noodle|noodles|spaghetti giapponesi|spaghettini cinesi|tagliolini", "noodle|ramen|udon|soba|pho", "麺|noodle|うどん|そば"),
        dish("Tempura", "🍤", "tempura|frittura giapponese", "tempura", "天ぷら|天麩羅|天婦羅|てんぷら|天丼|tempura"),
        dish("Yakitori", "🍢", "yakitori|spiedini|spiedini di pollo", "yakitori|kushiyaki|kushikatsu", "焼鳥|焼き鳥|やきとり|串焼|串カツ|串かつ|yakitori"),
        dish("Yakiniku", "🥩", "yakiniku|wagyu|manzo di kobe|carne di kobe|kobe beef|barbecue giapponese|barbecue coreano|bbq coreano|korean bbq", "yakiniku|korean_barbecue|wagyu", "焼肉|焼き肉|やきにく|和牛|神戸牛|yakiniku|wagyu"),
        dish("Okonomiyaki", "🥞", "okonomiyaki|monjayaki|monja|frittata giapponese", "okonomiyaki|monja", "お好み焼|おこのみ焼|もんじゃ|okonomiyaki"),
        dish("Takoyaki", "🐙", "takoyaki|polpette di polpo|palline di polpo", "takoyaki", "たこ焼|タコ焼|たこやき|takoyaki"),
        dish("Tonkatsu", "🍱", "tonkatsu|cotoletta giapponese|cotoletta|cotolette|katsu|katsudon", "tonkatsu|katsu", "とんかつ|トンカツ|豚かつ|かつや|牛かつ|かつ丼|tonkatsu|gyukatsu"),
        dish("Gyoza e ravioli", "🥟", "gyoza|ravioli|ravioli giapponesi|ravioli cinesi|ravioli al vapore|dumpling|dumplings", "gyoza|dumpling|dim_?sum", "餃子|ギョーザ|ぎょうざ|gyoza|dumpling"),
        dish("Izakaya", "🏮", "izakaya|osteria giapponese|locale giapponese", "izakaya", "居酒屋|酒場|izakaya"),
        dish("Curry", "🍛", "curry|curry giapponese|kare", "curry", "カレー|咖喱|curry"),
        dish("Ciotole di riso", "🍚", "gyudon|donburi|ciotola di riso|ciotole di riso|riso con carne", "gyudon|donburi|beef_bowl", "牛丼|海鮮丼|吉野家|松屋|すき家|なか卯|donburi|gyudon"),
        dish("Kaiseki", "🍱", "kaiseki|cena tradizionale giapponese", "kaiseki", "懐石|会席|割烹|kaiseki"),
        dish("Hot pot", "🍲", "shabu shabu|shabu|sukiyaki|hot pot|hotpot|fonduta cinese|fonduta giapponese", "shabu|sukiyaki|hot_?pot", "しゃぶ|すき焼|すきやき|火鍋|火锅|hot ?pot|shabu"),
        dish("Bento", "🍱", "bento|pranzo da asporto|onigiri", "bento|onigiri", "弁当|おにぎり|bento|onigiri", more = listOf("[shop~\"^(deli|convenience)$\"][name~\"弁当|おにぎり|bento\",i]")),
        dish("Dolci giapponesi", "🍡", "dolci giapponesi|dolce giapponese|mochi|wagashi|dorayaki|taiyaki|dango|pasticceria giapponese", "wagashi|taiyaki|mochi", "和菓子|甘味|たい焼|鯛焼|大福|団子|どら焼|餅菓子|もち|taiyaki|wagashi|mochi", more = listOf("[shop~\"^(confectionery|pastry)$\"][name~\"和菓子|たい焼|大福|団子|どら焼|餅|mochi|wagashi\",i]")),
        dish("Cucina giapponese", "🍱", "giapponese|giapponesi|cucina giapponese|ristorante giapponese|cibo giapponese|mangiare giapponese", "japanese|sushi|ramen|udon|soba|izakaya|tempura|tonkatsu"),
        // ---- cucine del mondo
        dish("Pizza", "🍕", "pizza|pizze|pizzeria|pizzerie|pizza al taglio|pizza napoletana|pizza a portar via|trancio di pizza", "pizza", "pizz|ピザ|ピッツ|피자|披萨"),
        dish("Cucina italiana", "🍝", "italiano|italiana|cucina italiana|ristorante italiano|cibo italiano|mangiare italiano|pasta|spaghetti|carbonara|lasagne", "italian|pasta", "イタリア|trattoria|osteria|spaghetti|パスタ"),
        dish("Hamburger", "🍔", "hamburger|burger|hamburgeria|hamburgerie|cheeseburger|smash burger|panino con hamburger", "burger", "burger|バーガー"),
        dish("Kebab", "🥙", "kebab|kebap|doner|shawarma|kebabbaro|gyros pita", "kebab|kebap|doner|shawarma|gyros", "kebab|kebap|d(ö|o|oe)ner|shawarma|ケバブ"),
        dish("Panini", "🥪", "panini|panino|panineria|paninoteca|sandwich|tramezzino|tramezzini|club sandwich|piadina|piadine|piadineria|toast", "sandwich|piadina|panini|toast|bagel", "panin|piadin|sandwich|サンドイッチ", more = listOf("[shop=deli]")),
        dish("Carne alla griglia", "🥩", "carne|bistecca|bistecche|steak|steakhouse|steak house|braceria|griglieria|carne alla griglia|grigliata|barbecue|bbq|costata|fiorentina|costine", "steak|barbecue|bbq|grill|meat|churrasc", "steak|ステーキ|barbecue|bbq|braceria|churrasc"),
        dish("Pesce", "🐟", "pesce|ristorante di pesce|frutti di mare|crostacei|granchio|ostriche|aragosta|gamberi|crudo di pesce", "fish|seafood|oyster|crab|lobster", "seafood|海鮮|魚|かに|牡蠣|pescheria"),
        dish("Fish and chips", "🐟", "fish and chips|fish chips|pesce e patatine", "fish_and_chips", "fish ?(and|&|'?n'?) ?chips|chippy"),
        dish("Cucina cinese", "🥡", "cinese|cinesi|cucina cinese|ristorante cinese|cibo cinese|mangiare cinese|dim sum|riso alla cantonese|anatra alla pechinese", "chinese|cantonese|sichuan|dim_?sum|shanghai|dumpling", "中華|中国料理|中餐|dim ?sum|chinese"),
        dish("Cucina coreana", "🍲", "coreano|coreana|cucina coreana|ristorante coreano|cibo coreano|bibimbap|kimchi|tteokbokki|pollo fritto coreano", "korean", "韓国|한식|korean"),
        dish("Cucina thailandese", "🍜", "thailandese|thai|cucina thailandese|ristorante thailandese|cucina thai|pad thai|tom yum", "thai", "タイ料理|thai|อาหาร"),
        dish("Cucina vietnamita", "🍜", "vietnamita|cucina vietnamita|ristorante vietnamita|pho|banh mi", "vietnamese|pho|banh_mi", "ベトナム|vietnam|ph(ở|o) |bánh"),
        dish("Cucina indiana", "🍛", "indiano|indiana|cucina indiana|ristorante indiano|cibo indiano|naan|tandoori|tikka masala", "indian|nepal|curry", "インド|ネパール|indian|tandoor"),
        dish("Cucina messicana", "🌮", "messicano|messicana|cucina messicana|ristorante messicano|taco|tacos|burrito|burritos|nachos|tex mex", "mexican|tex-?mex|taco|burrito", "taco|taquer|burrito|メキシ"),
        dish("Cucina greca", "🥗", "greco|cucina greca|ristorante greco|gyros|souvlaki|moussaka", "greek|gyros|souvlaki", "taverna|greek|souvlaki"),
        dish("Cucina turca", "🍢", "turco|cucina turca|ristorante turco|meze", "turkish", "トルコ|turk|ocakba"),
        dish("Cucina mediorientale", "🧆", "libanese|arabo|cucina araba|cucina libanese|ristorante arabo|ristorante libanese|falafel|hummus|mediorientale|medio orientale", "lebanese|arab|falafel|middle_eastern|syrian|persian|israeli", "falafel|libanes|lebanese|hummus"),
        dish("Cucina marocchina", "🍲", "cucina marocchina|ristorante marocchino|couscous|cous cous|tajine|tagine", "moroccan|couscous|tunisian|algerian", "couscous|tajine|tagine|maroc"),
        dish("Cucina spagnola", "🥘", "spagnolo|cucina spagnola|ristorante spagnolo|tapas|paella|pinchos|pintxos", "spanish|tapas|paella|pintxos", "tapas|paella|taberna|bodega"),
        dish("Cucina portoghese", "🐟", "portoghese|cucina portoghese|bacalhau", "portuguese", "tasca|bacalhau"),
        dish("Cucina francese", "🥐", "francese|cucina francese|ristorante francese|bistrot|bistro|brasserie", "french|bistro|brasserie", "bistro|brasserie|フレンチ|フランス料理|ビストロ"),
        dish("Cucina americana", "🍟", "americano|cucina americana|ristorante americano|diner|alette di pollo|pollo fritto|hot dog", "american|diner|hot_?dog|chicken|wings", "diner|hot ?dog|fried chicken"),
        dish("Cucina peruviana", "🐟", "peruviano|cucina peruviana|ceviche", "peruvian|ceviche", "ceviche|cevicher"),
        dish("Cucina brasiliana", "🥩", "brasiliano|cucina brasiliana|churrasco|rodizio", "brazilian|churrasc", "churrasc|rodizio|rodízio"),
        dish("Cucina etiope", "🍲", "etiope|cucina etiope|eritreo|cucina eritrea|cucina africana", "ethiopian|eritrean|african"),
        dish("Cucina tipica", "🍽️", "tipico|cucina tipica|cucina locale|piatti tipici|ristorante tipico|cucina tradizionale|ristorante tradizionale|specialita locali|piatto tipico|specialita del posto", "regional|local|traditional"),
        dish("Buffet", "🍽️", "buffet|all you can eat|mangia quanto vuoi|a volonta", "buffet|all_you_can_eat", "食べ放題|バイキング|buffet|all ?you ?can ?eat", more = listOf("[buffet~\"^(yes|only)$\"]")),
        // ---- colazione, dolci e bere
        Thing("Colazione", "🥐", Cat.BAR, "colazione|colazioni|fare colazione|brunch|pancake|pancakes|uova e bacon", listOf("[amenity=cafe]", "$EAT[cuisine~\"breakfast|brunch|pancake|bagel\",i]", "[shop~\"^(bakery|pastry)$\"]"), "breakfast|brunch|pancake|パンケーキ"),
        Thing("Gelato", "🍦", Cat.BAR, "gelato|gelati|gelateria|gelaterie|granita|sorbetto|frozen yogurt|soft cream", listOf("[amenity=ice_cream]", "[shop=ice_cream]", "$EAT[cuisine~\"ice_cream|gelato|frozen_yogurt\",i]", "$EAT[name~\"gelat|glacier|ice ?cream|ソフトクリーム|アイス\",i]"), "gelat|glacier|ice ?cream|ジェラート|アイスクリーム"),
        Thing("Dolci e pasticcerie", "🍰", Cat.BAR, "dolci|dolce|torta|torte|dessert|pasticceria|pasticcerie|crepe|crepes|waffle|ciambella|ciambelle|donut|donuts|cioccolato|cioccolata|cioccolateria|macaron|biscotti|caramelle|qualcosa di dolce", listOf("[shop~\"^(pastry|confectionery|chocolate)$\"]", "$EAT[cuisine~\"cake|dessert|crepe|waffle|pastry|donut|chocolate|pie\",i]"), "p(â|a)tisserie|pasticcer|ケーキ|洋菓子|パティスリ|donut|crep|crêp|chocolat"),
        Thing("Caffè", "☕", Cat.BAR, "caffe|un caffe|caffetteria|caffetterie|cappuccino|espresso|coffee|coffee shop|cafe|macchiato|latte macchiato", listOf("[amenity=cafe]", "[shop=coffee]", "$EAT[cuisine~\"coffee\",i]"), "coffee|caff|珈琲|コーヒー|喫茶"),
        Thing("Caffè con gli animali", "🐱", Cat.BAR, "cat cafe|caffe dei gatti|caffe con i gatti|bar dei gatti|bar con i gatti|bar con gatti|neko cafe|gatti|animal cafe|caffe con animali|caffe degli animali|caffe con gli animali|gufi|ricci|shiba|caffe dei gufi", listOf("$EAT$PETS", "[leisure]$PETS", "[shop]$PETS", "[amenity=animal_cafe]"), ANIMALS, reach = FAR, signs = listOf("cat cafe", "猫カフェ", "neko cafe")),
        Thing("Tè e matcha", "🍵", Cat.BAR, "te|un te|te verde|matcha|sala da te|sale da te|casa da te|cerimonia del te|tea room|teahouse|tisana", listOf("$EAT[cuisine~\"(^|;) *(tea|matcha)\",i]", "[shop=tea]", "$EAT[name~\"抹茶|茶寮|茶屋|茶房|お茶|matcha|tea ?(room|house|salon)|salon de th|teestube\",i]"), "抹茶|茶|matcha|\\btea\\b|\\bth(é|e)\\b"),
        Thing("Bubble tea", "🧋", Cat.BAR, "bubble tea|boba|tapioca|bubble the", listOf("$EAT[cuisine~\"bubble_tea\",i]", "[shop=bubble_tea]", "$EAT[name~\"bubble ?tea|タピオカ|珍珠|奶茶|boba|gong ?cha|貢茶\",i]"), "bubble ?tea|タピオカ|珍珠|奶茶|boba|gong ?cha|貢茶"),
        Thing("Aperitivo e cocktail", "🍸", Cat.BAR, "aperitivo|aperitivi|spritz|cocktail|cocktails|cocktail bar|drink|bere qualcosa|bere un drink|qualcosa da bere|da bere|rooftop|rooftop bar", listOf("[amenity~\"^(bar|pub)$\"]"), "cocktail|rooftop"),
        Thing("Birra e pub", "🍺", Cat.BAR, "birra|birre|birreria|birrerie|pub|birrificio|birra artigianale|beer|craft beer|irish pub|biergarten", listOf("[amenity~\"^(pub|biergarten)$\"]", "[craft=brewery]", "[microbrewery=yes]", "$EAT[name~\"beer|ビール|brew|birr|bier\",i]"), "beer|ビール|brew|birr|bier|pub"),
        Thing("Vino ed enoteche", "🍷", Cat.BAR, "vino|vini|enoteca|enoteche|wine bar|bicchiere di vino|cantina|cantine|degustazione di vini", listOf("[shop=wine]", "$EAT[cuisine~\"wine\",i]", "[craft=winery]", "[amenity~\"^(bar|pub|restaurant)$\"][name~\"wine|enotec|vineria|ワイン|vino|cave à vin\",i]"), "wine|enotec|viner|ワイン|vino"),
        Thing("Sake e distillati", "🍶", Cat.BAR, "sake|sakè|whisky|whiskey|degustazione di sake|distilleria|soju|liquori", listOf("[shop=alcohol]", "[craft~\"^(distillery|sake|brewery)$\"]", "[amenity~\"^(bar|pub|restaurant)$\"][name~\"日本酒|酒蔵|地酒|sake|whisk\",i]"), "日本酒|酒|sake|whisk|liquor"),
        Thing("Bar", "🍸", Cat.BAR, "bar|baretto|bar aperti", listOf("[amenity~\"^(bar|cafe|pub)$\"]"), broad = true),
        // ---- mangiare in generale
        Thing("Cibo veloce", "🍟", Cat.CIBO, "fast food|mangiare veloce|mangiare velocemente|cibo veloce|spuntino|merenda|patatine|patatine fritte|snack|al volo|mangiare al volo", listOf("[amenity=fast_food]", "[amenity=food_court]")),
        Thing("Cibo di strada", "🍢", Cat.CIBO, "street food|cibo di strada|bancarelle di cibo|mercato del cibo|food market|hawker|food court", listOf("[amenity~\"^(food_court|marketplace)$\"]", "[amenity=fast_food][street_vendor=yes]", "[amenity=fast_food][cuisine]"), "屋台|street ?food|food ?(market|court|hall)|hawker"),
        Thing("Pane e forni", "🥖", Cat.BAR, "pane|panetteria|panetterie|panificio|panifici|forno|forni|focaccia|focacceria|croissant|cornetto|cornetti|brioche|baguette|bakery", listOf("[shop=bakery]", "$EAT[cuisine~\"bakery\",i]"), "ベーカリー|パン|bakery|boulanger|bäckerei|panific|forno"),
        Thing("Ristoranti", "🍽️", Cat.CIBO, "ristorante|ristoranti|mangiare|qualcosa da mangiare|da mangiare|fame|cena|cenare|pranzo|pranzare|trattoria|trattorie|osteria|osterie|taverna|locale|locali|cibo|restaurant|tavola calda", listOf("[amenity~\"^(restaurant|fast_food|food_court)$\"]"), broad = true),

        // ---- servizi di tutti i giorni
        near("Bancomat", "🏧", "bancomat|atm|prelevare|prelevare soldi|prelevare contanti|contanti|contante|prelievo|sportello automatico|soldi", "[amenity=atm]", "[amenity=bank][atm=yes]"),
        near("Bagni pubblici", "🚻", "bagno|bagni|bagno pubblico|bagni pubblici|toilette|toilet|toilets|wc|gabinetto|gabinetti|servizi igienici|pipi|andare in bagno|andare al bagno|orinatoio|restroom", "[amenity=toilets]"),
        near("Fasciatoio", "🚼", "fasciatoio|fasciatoi|cambio pannolino|cambiare il pannolino|cambiare il bambino|cambiare il bimbo", "[changing_table=yes]", "[diaper=yes]"),
        near("Acqua da bere", "🚰", "fontanella|fontanelle|acqua potabile|acqua da bere|riempire la borraccia|borraccia|bere acqua|acqua|fontana per bere|sete", "[amenity=drinking_water]", "[amenity=water_point]", "[amenity=fountain][drinking_water=yes]"),
        near("Distributori automatici", "🥤", "distributore automatico|distributori automatici|macchinetta|macchinette|distributore di bibite|vending machine|bibita|bibite", "[amenity=vending_machine][vending!~\"parking|ticket|excrement|fuel|parcel|cigarettes|condoms\",i]"),
        near("Cestini", "🗑️", "cestino|cestini|spazzatura|buttare la spazzatura|pattumiera|bidone|bidoni|cestino dei rifiuti|immondizia|rifiuti", "[amenity~\"^(waste_basket|recycling|waste_disposal)$\"]"),
        near("Panchine e posti per riposare", "🪑", "panchina|panchine|sedersi|sedermi|riposare|riposarmi|riposarsi", "[amenity=bench]", "[amenity=shelter]"),
        near("Aree fumatori", "🚬", "area fumatori|aree fumatori|zona fumatori|sala fumatori|fumare|smoking area", "[amenity=smoking_area]", "[smoking=dedicated]"),
        near("Defibrillatori", "❤️", "defibrillatore|defibrillatori|dae|aed", "[emergency=defibrillator]"),
        near("Fermate del bus", "🚌", "fermata del bus|fermate del bus|fermata bus|fermata dell autobus|fermate dell autobus|autobus|bus|fermata del pullman|fermata|fermate|pullman|corriera", "[highway=bus_stop]", "[amenity=bus_station]"),
        near("Fermate del tram", "🚋", "tram|fermata del tram|fermate del tram", "[railway=tram_stop]"),
        near("Minimarket", "🏪", "minimarket|mini market|konbini|combini|convenience|convenience store|negozietto|drogheria", "[shop=convenience]"),
        near("Internet e Wi-Fi", "📶", "wifi|wi fi|internet|wifi gratis|wi fi gratis|wifi gratuito|connessione", "[internet_access~\"^(wlan|yes)$\"][~\"^(amenity|tourism|shop)$\"~\"^(cafe|library|restaurant|fast_food|information|mall|internet_cafe|community_centre)$\"]", "[amenity=internet_cafe]"),
        use("Farmacie", "💊", "farmacia|farmacie|parafarmacia|medicine|medicina|medicinale|medicinali|aspirina|antidolorifico|antidolorifici|cerotto|cerotti|tachipirina|sciroppo|collirio|crema solare|repellente|zanzare|antizanzare|termometro|assorbenti|preservativi|test di gravidanza|mal di testa|mal di gola|mal di pancia|mal di stomaco|febbre|raffreddore|tosse|pharmacy|drugstore|farmacia di turno|farmacia notturna", "[amenity=pharmacy]", "[shop=chemist]"),
        Thing("Ospedali e pronto soccorso", "🏥", Cat.SERVIZI, "ospedale|ospedali|pronto soccorso|clinica|cliniche|hospital", listOf("[amenity=hospital]", "[healthcare=hospital]"), reach = FAR),
        use("Medici", "🩺", "medico|medici|dottore|dottori|dottoressa|guardia medica|ambulatorio|pediatra|doctor|studio medico|mi sento male|sto male|non mi sento bene", "[amenity~\"^(doctors|clinic)$\"]", "[healthcare~\"^(doctor|clinic)$\"]"),
        use("Dentisti", "🦷", "dentista|dentisti|mal di denti|dentist", "[amenity=dentist]", "[healthcare=dentist]"),
        use("Veterinari", "🐾", "veterinario|veterinari|clinica veterinaria|veterinary", "[amenity=veterinary]"),
        use("Banche", "🏦", "banca|banche|filiale", "[amenity=bank]"),
        use("Cambio valuta", "💱", "cambio|cambiavalute|cambia valute|cambio valuta|cambio soldi|cambiare soldi|cambiare i soldi|cambiare valuta|cambiare euro|ufficio di cambio|ufficio cambio|cambio moneta|money exchange", "[amenity=bureau_de_change]", "[bureau_de_change=yes]", "[currency_exchange=yes]"),
        use("Deposito bagagli", "🧳", "deposito bagagli|depositi bagagli|deposito valigie|armadietto|armadietti|lasciare le valigie|lasciare la valigia|lasciare i bagagli|lasciare il bagaglio|coin locker|coin lockers|locker|lockers|bagagli|bagaglio|valigie|luggage storage", "[amenity=luggage_locker]", "[amenity=left_luggage]", "[luggage_locker=yes]", "[locker=yes]", "[amenity=lockers]"),
        use("Lavanderie", "🧺", "lavanderia|lavanderie|lavanderia a gettoni|lavanderia automatica|lavasecco|tintoria|lavare i vestiti|lavare i panni|fare il bucato|bucato|lavatrice|laundry", "[shop~\"^(laundry|dry_cleaning)$\"]", "[amenity=laundry]"),
        use("Uffici postali", "📮", "posta|poste|ufficio postale|uffici postali|francobollo|francobolli|spedire|spedire un pacco|spedire una cartolina|post office", "[amenity=post_office]"),
        near("Cassette postali", "📮", "cassetta postale|cassette postali|cassetta delle lettere|buca delle lettere|imbucare|imbucare una cartolina", "[amenity=post_box]"),
        use("Polizia", "👮", "polizia|carabinieri|questura|commissariato|koban|stazione di polizia|denuncia|police", "[amenity=police]"),
        // Chi usa l'app è italiano: "ambasciata" da sola è quella d'Italia.
        Thing("Ambasciata d'Italia", "🇮🇹", Cat.SERVIZI, "ambasciata|consolato|ambasciata italiana|consolato italiano|ambasciata d italia|consolato d italia|ambasciata dell italia|perso il passaporto|passaporto|passaporto smarrito", listOf("[office=diplomatic][country=IT]", "[amenity=embassy][country=IT]"), reach = WIDE, no = Regex("cultur|istituto|institut|\\bice\\b|commerc|\\btrade|residen", RegexOption.IGNORE_CASE)),
        Thing("Ambasciate e consolati", "🏛️", Cat.SERVIZI, "ambasciate|consolati|embassy|embassies", listOf("[office=diplomatic]", "[amenity=embassy]"), reach = FAR),
        use("Informazioni turistiche", "ℹ️", "informazioni|informazioni turistiche|ufficio informazioni|ufficio turistico|uffici turistici|info point|infopoint|punto informazioni|mappa turistica|tourist information", "[tourism=information][information~\"^(office|visitor_centre)$\"]"),
        use("Parcheggi", "🅿️", "parcheggio|parcheggi|parcheggiare|posteggio|garage|autorimessa|parking|parcheggio auto", "[amenity=parking][access!~\"^(private|no|customers|permit|residents)$\"]"),
        use("Benzinai", "⛽", "benzina|benzinaio|benzinai|distributore di benzina|distributore benzina|carburante|gasolio|diesel|rifornimento|fare benzina|fare il pieno|stazione di servizio|gpl|metano", "[amenity=fuel]"),
        use("Ricarica auto elettriche", "🔌", "colonnina|colonnine|colonnina di ricarica|ricarica elettrica|ricaricare l auto|ricarica auto|ricarica auto elettrica|charging station", "[amenity=charging_station]"),
        use("Noleggio auto", "🚗", "noleggio auto|noleggio macchina|autonoleggio|autonoleggi|noleggiare un auto|noleggiare una macchina|affittare un auto|affittare una macchina|rent a car|car rental", "[amenity=car_rental]"),
        use("Noleggio bici", "🚲", "noleggio bici|noleggio biciclette|bici a noleggio|biciclette a noleggio|noleggiare una bici|noleggiare una bicicletta|affittare una bici|affittare una bicicletta|bici|bicicletta|biciclette|bike sharing|monopattino|monopattini", "[amenity=bicycle_rental]", "[shop=bicycle][\"service:bicycle:rental\"=yes]", "[amenity=kick-scooter_rental]"),
        use("Noleggio scooter", "🛵", "noleggio scooter|noleggio moto|noleggio motorino|scooter|motorino|moto a noleggio|noleggiare uno scooter|noleggiare un motorino", "[amenity=motorcycle_rental]", "[shop=motorcycle_rental]"),
        use("Taxi", "🚕", "taxi|posteggio taxi|stazione taxi|stazione dei taxi|fermata dei taxi", "[amenity=taxi]"),
        use("Metropolitana", "🚇", "metro|metropolitana|fermata della metro|fermata metro|fermate della metro|stazione della metro|stazione metro|subway", "[railway=station][station=subway]", "[railway=station][subway=yes]", "[railway=subway_entrance]"),
        Thing("Stazioni", "🚉", Cat.SERVIZI, "stazione|stazioni|stazione dei treni|stazione ferroviaria|treno|treni|shinkansen|prendere il treno", listOf("[railway~\"^(station|halt)$\"]"), reach = USUAL),
        Thing("Traghetti e battelli", "⛴️", Cat.SERVIZI, "traghetto|traghetti|battello|battelli|imbarco|imbarcadero|porto turistico", listOf("[amenity=ferry_terminal]"), reach = FAR),
        Thing("Aeroporti", "✈️", Cat.SERVIZI, "aeroporto|aeroporti|airport", listOf("[aeroway=aerodrome][iata]"), reach = WIDE),
        Thing("Dove dormire", "🛏️", Cat.SERVIZI, "hotel|hotels|albergo|alberghi|ostello|ostelli|hostel|dormire|bed and breakfast|b b|ryokan|capsule hotel|hotel a capsule|pensione|agriturismo|agriturismi|motel|guest house", listOf("[tourism~\"^(hotel|hostel|guest_house|motel)$\"]")),
        Thing("Campeggi", "⛺", Cat.SERVIZI, "campeggio|campeggi|camping|area camper|aree camper|area di sosta camper|camper", listOf("[tourism~\"^(camp_site|caravan_site)$\"]"), reach = FAR),
        use("Parrucchieri e barbieri", "💈", "parrucchiere|parrucchieri|parrucchiera|barbiere|barbieri|taglio di capelli|tagliare i capelli|barber|barber shop", "[shop=hairdresser]"),
        use("Massaggi ed estetica", "💆", "massaggio|massaggi|estetista|estetiste|manicure|unghie|centro estetico|centro massaggi|massage", "[shop~\"^(massage|beauty)$\"]"),
        use("Tabacchi", "🚬", "tabacchi|tabaccheria|tabaccherie|tabaccaio|tabaccai|sigarette|sigaretta|accendino|sigari", "[shop=tobacco]", "[shop=e-cigarette]", "[amenity=vending_machine][vending~\"cigarettes\"]"),
        use("Biblioteche", "📚", "biblioteca|biblioteche|studiare|library", "[amenity=library]"),
        use("Uffici condivisi", "💻", "coworking|co working|lavorare al computer|ufficio condiviso|spazio di lavoro|internet cafe|internet point|manga cafe", "[amenity~\"^(coworking_space|internet_cafe)$\"]", "[office=coworking]"),

        // ---- negozi
        Thing("Supermercati", "🛒", Cat.SHOPPING, "supermercato|supermercati|supermarket|spesa|fare la spesa|alimentari|negozio di alimentari|comprare da mangiare|comprare acqua|bottiglia d acqua", listOf("[shop~\"^(supermarket|grocery)$\"]")),
        shop("Frutta e verdura", "🍎", "frutta|verdura|frutta e verdura|fruttivendolo|fruttivendoli|ortolano", "greengrocer|farm"),
        shop("Centri commerciali", "🛍️", "centro commerciale|centri commerciali|mall|shopping mall|grande magazzino|grandi magazzini|department store|outlet", "mall|department_store"),
        shop("Vestiti", "👕", "vestiti|vestito|abbigliamento|abiti|maglietta|magliette|maglione|felpa|felpe|giacca|giacche|pantaloni|jeans|intimo|mutande|calze|calzini|costume da bagno|costume|cappello|guanti|sciarpa|boutique|negozio di vestiti|negozi di vestiti", "clothes|fashion|boutique|fashion_accessories"),
        shop("Scarpe", "👟", "scarpe|scarpa|calzature|sneaker|sneakers|sandali|ciabatte|stivali|negozio di scarpe|calzolaio", "shoes|shoe_repair"),
        shop("Souvenir e regali", "🎁", "souvenir|souvenirs|regalo|regali|ricordo|ricordini|calamita|calamite|cartolina|cartoline|idee regalo|omiyage", "gift|souvenir|craft", "土産|みやげ|souvenir"),
        shop("Kimono", "👘", "kimono|yukata|noleggio kimono|kimono a noleggio|affittare un kimono", "kimono", "着物|きもの|呉服|浴衣|kimono", listOf("[amenity][name~\"着物レンタル|レンタル着物|kimono ?rental|rental ?kimono\",i]")),
        shop("Anime e manga", "🎌", "anime|manga|fumetti|fumetto|fumetteria|fumetterie|action figure|action figures|figure|gashapon|gachapon|gacha|otaku|cosplay|modellini|modellismo|gundam", "anime|comics|hobby|model", "まんだらけ|アニメイト|駿河屋|らしんばん|ガチャ|ガシャポン|フィギュア|mandarake|animate|gashapon|comic|manga"),
        shop("Carte collezionabili", "🃏", "carte collezionabili|carte pokemon|carte dei pokemon|carte da gioco collezionabili|carte magic|carte yugioh|carte one piece|bustine pokemon", "trading_cards|collector|games", "カード|card ?(shop|game)|tcg"),
        shop("Videogiochi", "🎮", "videogiochi|videogioco|video giochi|videogames|videogame|retrogaming|retro gaming|console|giochi retro|nintendo switch|playstation", "video_games|games", "ゲーム|video ?game|game ?(shop|stop)"),
        shop("Giocattoli", "🧸", "giocattoli|giocattolo|giochi|giochi per bambini|lego|peluche|bambole|negozio di giocattoli", "toys", "おもちゃ|玩具|toy"),
        shop("Libri e giornali", "📚", "libri|libro|libreria|librerie|edicola|edicole|giornali|giornale|riviste|bookshop|bookstore", "books|newsagent"),
        shop("Elettronica", "🔌", "elettronica|negozio di elettronica|adattatore|adattatori|adattatore di corrente|adattatore per la presa|caricabatterie|caricabatteria|caricatore|cavo|cavetto|power bank|powerbank|cuffie|auricolari|computer|pile|batterie|chiavetta usb|scheda di memoria", "electronics|computer|hifi|mobile_phone|appliance", "ビックカメラ|ヨドバシ|ヤマダ|電気|electronic"),
        shop("Telefoni e SIM", "📱", "sim|scheda sim|esim|sim card|sim locale|telefono|riparare il telefono|riparazione telefono|riparazione telefoni|cellulare|cellulari|schermo rotto|telefonia", "mobile_phone|telecommunication"),
        shop("Fotografia", "📷", "fotografia|macchina fotografica|macchine fotografiche|fotocamera|fotocamere|rullino|rullini|pellicola|obiettivo|obiettivi|stampare foto|negozio di fotografia", "camera|photo", "カメラ|写真|camera|photo"),
        shop("Ottici", "👓", "occhiali|occhiali da sole|ottico|ottici|lenti a contatto|lenti|optician", "optician", "眼鏡|メガネ|optic"),
        shop("Gioielli e orologi", "⌚", "gioielli|gioiello|gioielleria|gioiellerie|orologio|orologi|orologeria|orologiaio|anello|collana|bracciale", "jewelry|watches"),
        shop("Cosmetici e profumi", "💄", "cosmetici|cosmetico|trucco|trucchi|profumo|profumi|profumeria|profumerie|skincare|skin care|creme|maschere viso|shampoo|bagnoschiuma", "cosmetics|perfumery|chemist"),
        shop("Cartolerie", "✏️", "cartoleria|cartolerie|penna|penne|quaderno|quaderni|washi tape|matite|pennarelli|stationery", "stationery", "文房具|文具"),
        shop("Usato e vintage", "🧥", "vintage|usato|negozio dell usato|negozi dell usato|second hand|seconda mano|vestiti usati|vestiti vintage|mercatino dell usato", "second_hand|charity", "古着|リサイクル|ブックオフ|ハードオフ|vintage|second ?hand", listOf("[shop][second_hand~\"^(yes|only)$\"]")),
        shop("Antiquariato", "🕰️", "antiquariato|antiquario|antiquari|oggetti antichi|cose antiche|mobili antichi", "antiques", "骨董|古美術|アンティーク|antiqu|antichit"),
        shop("Dischi e musica", "💿", "dischi|disco in vinile|vinili|vinile|negozio di dischi|negozi di dischi|negozio di musica|negozi di musica|record shop|cd musicali", "music", "レコード|ディスクユニオン|records|vinyl|dischi|disques|schallplatten"),
        shop("Strumenti musicali", "🎸", "strumenti musicali|strumento musicale|chitarra|chitarre|negozio di strumenti musicali|violino|tamburi", "musical_instrument", "楽器"),
        shop("Artigianato", "🧶", "artigianato|artigiano|artigiani|bottega|botteghe|bottega artigiana|botteghe artigiane|fatto a mano|fatti a mano|cose fatte a mano|prodotti artigianali", "craft|handicraft|pottery", "工芸|民芸|artigian|handmade|handcraft|handicraft", listOf(Niche.tags[1])),
        shop("Coltelli e cucina", "🔪", "coltello|coltelli|coltelli giapponesi|coltello giapponese|bacchette|stoviglie|ceramica|ceramiche|tazze|casalinghi|articoli per la casa|utensili da cucina", "kitchen|houseware|knives|pottery|tableware|interior_decoration", "刃物|包丁|陶器|食器|knife|knives|ceramic|pottery"),
        shop("Ferramenta", "🔧", "ferramenta|fai da te|bricolage|cacciavite|colla|nastro adesivo", "hardware|doityourself"),
        shop("Sport e trekking", "🎒", "articoli sportivi|negozio di sport|negozio sportivo|attrezzatura sportiva|attrezzatura da trekking|trekking|zaino|zaini|articoli da pesca|articoli da montagna|scarponi", "sports|outdoor|fishing"),
        shop("Valigie e borse", "👜", "comprare una valigia|valigia|valigia nuova|valigia rotta|trolley|borsa|borse|borsetta|portafoglio|portafogli|pelletteria", "bag|leather"),
        shop("Tutto a poco prezzo", "🪙", "100 yen|100 yen shop|cento yen|negozio da 100 yen|negozi da 100 yen|tutto a 100 yen|tutto a un euro|poco prezzo|ombrello|ombrelli|impermeabile|variety store|discount", "variety_store", "ダイソー|セリア|キャンドゥ|百均|100円|ドン・キホーテ|daiso|seria|don ?quijote"),
        shop("Fiori", "💐", "fiori|fiore|fiorista|fioristi|fioraio|mazzo di fiori", "florist"),
        shop("Per bambini", "🍼", "pannolino|pannolini|latte in polvere|negozio per bambini|passeggino|articoli per neonati|omogeneizzati", "baby_goods|chemist|supermarket"),
        Thing("Mercati", "🧺", Cat.SHOPPING, "mercato|mercati|mercatino|mercatini|mercato del pesce|bancarelle|mercato coperto|mercato notturno|night market|mercatini di natale|mercatino delle pulci|flea market", listOf("[amenity=marketplace]"), "市場|夜市|marché|market", reach = FAR),
        // Le parole di tutti i giorni per dire "un negozio che da noi non c'è". Che cosa vende ciascuno lo dice [Niche].
        Thing(Niche.LABEL, Niche.EMOJI, Cat.SHOPPING, "negozi particolari|negozio particolare|negozi di nicchia|negozio di nicchia|negozi curiosi|negozio curioso|negozi insoliti|negozio insolito|negozi originali|negozio originale|negozi strani|negozio strano|negozi speciali|negozio speciale|negozi specializzati|negozio specializzato|negozi alternativi|shopping di nicchia|shopping particolare|shopping insolito|shopping originale|collezionismo|collezionista|collezionisti|oggetti da collezione|cose particolari|cose curiose|cose introvabili", Niche.tags),
        Thing("Negozi", "🛍️", Cat.SHOPPING, "negozio|negozi|shopping|fare shopping|comprare|acquisti|via dello shopping", listOf("[shop~\"^(mall|department_store|clothes|gift|variety_store|boutique)$\"]"), broad = true),

        // ---- da vedere e da fare
        see("Musei e gallerie", "🏛️", Cat.MUSEO, "museo|musei|galleria d arte|gallerie d arte|galleria|gallerie|mostra|mostre|pinacoteca|arte|museum", FAR, "[tourism~\"^(museum|gallery)$\"]"),
        see("Templi e santuari", "⛩️", Cat.TEMPIO, "tempio|templi|santuario|santuari|tempio buddista|tempio shintoista|pagoda|pagode|torii|shrine|temple", FAR, "[amenity=place_of_worship][religion~\"^(buddhist|shinto|hindu|taoist|jain|sikh)$\"][name]"),
        see("Chiese", "⛪", Cat.TEMPIO, "chiesa|chiese|messa|cattedrale|cattedrali|basilica|basiliche|duomo|chiesa cattolica|chiese cattoliche|church", FAR, "[amenity=place_of_worship][religion=christian][name]"),
        see("Moschee", "🕌", Cat.TEMPIO, "moschea|moschee|preghiera islamica|sala di preghiera|mosque", FAR, "[amenity=place_of_worship][religion=muslim]"),
        see("Sinagoghe", "🕍", Cat.TEMPIO, "sinagoga|sinagoghe|synagogue", FAR, "[amenity=place_of_worship][religion=jewish]"),
        see("Parchi e giardini", "🌳", Cat.PARCO, "parco|parchi|giardino|giardini|verde|passeggiata nel verde|picnic|pic nic|ciliegi|ciliegi in fiore|sakura|hanami|foglie rosse|natura|giardino botanico|orto botanico|bosco", FAR, "[leisure~\"^(park|garden|nature_reserve)$\"][name]"),
        see("Parchi giochi", "🛝", Cat.FAMIGLIA, "parco giochi|parchi giochi|area giochi|aree giochi|giostra|giostre|altalena|altalene|scivolo|playground|far giocare i bambini", USUAL, "[leisure=playground]"),
        see("Zoo", "🦁", Cat.FAMIGLIA, "zoo|bioparco|giardino zoologico|panda|parco safari|safari", WIDE, "[tourism=zoo]"),
        see("Acquari", "🐠", Cat.FAMIGLIA, "acquario|acquari|aquarium|delfini|pinguini", WIDE, "[tourism=aquarium]"),
        see(PARKS, "🎢", Cat.FAMIGLIA, "parco divertimenti|parchi divertimenti|parco divertimento|parchi divertimento|parco di divertimenti|parco dei divertimenti|parchi dei divertimenti|parco a tema|parchi a tema|parco tematico|parchi tematici|luna park|montagne russe|parco acquatico|parchi acquatici|theme park|ruota panoramica", WIDE, "[tourism=theme_park]", "[leisure=water_park]", "[attraction=big_wheel]"),
        see("Panorami", "🌇", Cat.PANORAMA, "panorama|panorami|vista|vista dall alto|bella vista|belvedere|tramonto|alba|punto panoramico|punti panoramici|terrazza panoramica|osservatorio|skyline|viewpoint|posti da foto|fare foto", FAR, "[tourism=viewpoint]", "[\"tower:type\"=observation][name]"),
        see("Spiagge", "🏖️", Cat.PARCO, "spiaggia|spiagge|mare|lido|lidi|stabilimento balneare|stabilimenti balneari|fare il bagno al mare|beach|onde|surf", WIDE, "[natural=beach]", "[leisure=beach_resort]"),
        see("Terme e onsen", "♨️", Cat.ONSEN, "terme|onsen|sento|bagno termale|bagni termali|spa|sauna|saune|centro benessere|bagno turco|hammam|acque termali|acqua termale|bagno giapponese|bagni giapponesi", FAR, "[amenity=public_bath]", "[leisure~\"^(spa|sauna)$\"]", "[natural=hot_spring]"),
        see("Castelli e fortezze", "🏯", Cat.ATTRAZIONE, "castello|castelli|fortezza|fortezze|castle|palazzo reale|palazzi storici|rovine|scavi archeologici|sito archeologico", WIDE, "[historic~\"^(castle|fort|palace|ruins|archaeological_site)$\"][name]"),
        see("Da vedere", "⭐", Cat.ATTRAZIONE, "da vedere|cosa vedere|cose da vedere|posti da vedere|luoghi da vedere|attrazione|attrazioni|monumento|monumenti|da visitare|visitare|cosa visitare|luoghi di interesse|cosa fare|cose da fare|turistico|turistici|interessante|interessanti", FAR, "[tourism=attraction][name]", "[historic~\"^(castle|monument|archaeological_site)$\"][wikidata]"),
        see("Cinema", "🎬", Cat.ATTRAZIONE, "cinema|film|vedere un film|movie", FAR, "[amenity=cinema]"),
        see("Teatri", "🎭", Cat.ATTRAZIONE, "teatro|teatri|spettacolo|spettacoli|kabuki|opera|musical|balletto|theatre|theater", FAR, "[amenity=theatre]"),
        see("Musica dal vivo", "🎷", Cat.ATTRAZIONE, "musica dal vivo|musica live|concerto|concerti|jazz|live music|live house|locale jazz", FAR, "[amenity=music_venue]", "[amenity~\"^(bar|pub|nightclub|cafe|restaurant)$\"][live_music=yes]", "[amenity~\"^(bar|pub|nightclub|cafe|theatre|arts_centre)$\"][name~\"jazz|ジャズ|live ?house|ライブハウス|blue ?note\",i]"),
        see("Discoteche e locali notturni", "🪩", Cat.BAR, "discoteca|discoteche|ballare|andare a ballare|nightclub|night club|locale notturno|locali notturni|vita notturna|club", FAR, "[amenity=nightclub]"),
        see("Karaoke", "🎤", Cat.ATTRAZIONE, "karaoke|cantare", USUAL, "[amenity=karaoke_box]", "[karaoke=yes]", "[amenity][name~\"カラオケ|karaoke\",i]", "[leisure][name~\"カラオケ|karaoke\",i]", "[shop=karaoke]"),
        see("Sale giochi", "🕹️", Cat.ATTRAZIONE, "sala giochi|sale giochi|arcade|game center|videogiochi arcade|ufo catcher|macchinette con i peluche|purikura|flipper|pachinko", USUAL, "[leisure=amusement_arcade]", "[leisure=adult_gaming_centre]", "[leisure][name~\"$ARCADE\",i]", "[shop~\"^(video_games|games|amusements)$\"][name~\"$ARCADE\",i]"),
        see("Bowling e giochi", "🎳", Cat.ATTRAZIONE, "bowling|escape room|minigolf|mini golf|pattinaggio|pista di pattinaggio|pattinare|biliardo|laser game", FAR, "[leisure~\"^(bowling_alley|escape_game|miniature_golf|ice_rink)$\"]", "[sport~\"^(billiards|laser_tag)$\"]"),
        see("Casinò", "🎰", Cat.ATTRAZIONE, "casino|casinò|roulette|slot machine", WIDE, "[amenity=casino]"),
        see("Palestre", "🏋️", Cat.SERVIZI, "palestra|palestre|gym|fitness|allenarmi|yoga|pilates|arrampicata", USUAL, "[leisure=fitness_centre]", "[amenity=gym]"),
        see("Piscine", "🏊", Cat.SERVIZI, "piscina|piscine|nuotare|swimming pool", FAR, "[leisure=swimming_pool][name][access!~\"^(private|no|customers)$\"]", "[leisure=sports_centre][sport~\"swimming\"]"),
        see("Stadi e palazzetti", "🏟️", Cat.ATTRAZIONE, "stadio|stadi|palazzetto|partita|partita di calcio|partita di baseball|baseball|calcio|sumo|arena|stadium", WIDE, "[leisure=stadium]", "[building=stadium][name]"),
        see("Campi da golf", "⛳", Cat.ATTRAZIONE, "golf|campo da golf|campi da golf", WIDE, "[leisure=golf_course]"),
    )
    fun plain(s: String): String = java.text.Normalizer.normalize(java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("[\\u0300-\\u036f]"), ""), java.text.Normalizer.Form.NFC)
        .replace(Regex("[^\\p{L}\\p{M}\\p{N}]+"), " ").trim()
    /** Le parole di ogni cosa, dalla frase più lunga: "parco giochi" vince su "parco", "bagno termale" su "bagno". */
    private val book: List<Pair<String, Thing>> = things.flatMap { t -> t.words.map { plain(it) to t } }.distinctBy { it.first }.sortedByDescending { it.first.length }
    fun named(label: String): Thing? = things.firstOrNull { it.label == label }
    /** Che cos'è un luogo con queste etichette, con la parola più precisa. */
    fun kind(t: Map<String, String>): Thing? = things.filter { it.has(t) }.minWithOrNull(compareBy({ it.broad }, { it.width(t) }))
    private val signs by lazy { things.associate { it.one to it.emoji } + mapOf("Convenience store" to "🏪", "Armadietti per bagagli" to "🧳", "Ingresso della metro" to "🚇", "Quartiere" to "🏙️", "Città" to "🏙️", "Paese" to "🏘️", "Strada" to "🛣️", "Edificio" to "🏢", "Isola" to "🏝️") }
    /** Il simbolo di un servizio, dalla sua descrizione: "Farmacia" è 💊, non 🏧. */
    fun icon(about: String?): String? = about?.let { signs[it.substringBefore(",").trim()] }

    private const val A = "(?:a|ad|al|all|allo|alla|ai|agli|alle|da|dal|dall|dalla|dallo|dai|dagli|dalle|di|del|dell|dello|della|dei|degli|delle)"
    private const val BY = "(?:(?:qui |piu )?vicin[oaie] $A|accanto $A|di fronte $A|davanti $A|dietro $A|intorno $A|attorno $A|presso|(?:nei|nelle) (?:pressi|vicinanze|dintorni|paraggi) $A|dintorni $A|dalle parti $A|(?:in |nella |dalla )?zona(?: $A)?|(?:nel |in )?quartiere(?: di)?|a due passi $A)"
    /** Dopo "al" o "alla" solo queste parole aprono il nome di un posto: "alla stazione", non "alla romana". */
    private const val SITE = "stazione|aeroporto|terminal|piazza|piazzale|via|viale|corso|largo|lungomare|torre|ponte|palazzo|castello|duomo|cattedrale|basilica|colosseo|fontana|stadio|porto|lago|fiume|parco|tempio|santuario|museo|mercato|teatro|universita|ospedale|centro commerciale|spiaggia|mare|quartiere|hotel|incrocio|belvedere|zoo|acquario|metro|fermata"
    private const val THE = "(?:(?:il|lo|la|l|i|gli|le) )?"
    private val bed = Regex("\\b(?:$BY $THE(?:mi[oa] |nostr[oa] )?(?:hotel|albergo|alloggio|ostello|appartamento|ryokan|casa|b b|bnb|stanza|camera)|(?:(?:vicino |intorno )?a )?dove (?:dormo|dormiamo|alloggio|alloggiamo|sto dormendo|ho l hotel|abbiamo l hotel))\\b(?! (?:di|del|della|d) )")
    private val me = Regex("\\b(?:(?:nella|in|della|dalla) zona (?:(?:in cui|dove) (?:sono|siamo|mi trovo|ci troviamo|sto|stiamo)|qui|mia)|(?:vicino |intorno )?(?:a )?(?:dove|in cui) (?:sono|siamo|mi trovo|ci troviamo)(?: adesso| ora)?|(?:piu )?vicin[oaie] (?:a me|a noi|a qui|da qui)|(?:intorno|attorno|accanto) (?:a me|a noi|a qui)|qui (?:vicino|intorno|attorno|in zona|nei dintorni|nei paraggi|accanto)|da queste parti|(?:dalla |alla |nella )?(?:la )?mia (?:posizione|zona)|qui|qua)\\b")
    private val around = Regex("\\b(?:in zona|nella zona|in questa zona|(?:nei|nelle) (?:dintorni|vicinanze|paraggi|pressi)|a due passi|in centro|in citta|a piedi|raggiungibil[ei]|(?:il |la |i |le |l )?piu vicin[oaie]|vicin[oaie](?: vicin[oaie])?|intorno|attorno|a portata di mano)\\b")
    private val openRx = Regex("\\b(?:(?:che (?:sia|siano|e|sono) )?(?:ancora |gia )?apert[oaie](?: (?:adesso|ora|a quest ora|in questo momento|subito|di notte|la notte|la sera|stasera|fino a tardi|a tarda notte|24 ore(?: su 24)?|24 h|h24|oggi))?|h24|24 ore su 24|24 ore|adesso|in questo momento|a quest ora)\\b")
    /** "Aperto domenica", "aperto fino alle 23": non è adesso, quindi non si scarta nessuno. */
    private val later = Regex("\\b(?:che (?:sia|siano|e|sono) )?(?:ancora |anche )?apert[oaie] (?:(?:anche )?(?:(?:di|la|il|a|per|nel|i) )?(?:domani|dopodomani|lunedi|martedi|mercoledi|giovedi|venerdi|sabato|domenica|weekend|fine settimana|natale|santo stefano|capodanno|pasqua|ferragosto|festivi|giorni festivi|mattina|mattino|pranzo|cena)|(?:(?:fino )?(?:a|alle|dopo le|dalle)) (?:mezzanotte|mezzogiorno|\\d{1,2}(?: \\d{2})?))\\b")
    private val far = Regex("\\b(?:entro|a meno di|meno di|nel raggio di|a massimo|al massimo a|massimo|max) (\\d{1,5}|un|mezzo|mezz) ?(metri|metro|m|km|chilometri|chilometro|minuti|minuto|min|ora)\\b")
    /** Parole della richiesta che non dicono che cosa si cerca. */
    private val chat = ("cerca|cercami|cercare|cerco|cercaci|cerchiamo|cercarmi|trova|trovami|trovare|trovaci|trovo|troviamo|trovarmi|portami|portaci|mostrami|mostraci|mostra|fammi|facci|vedere|dimmi|dicci|indicami|indicaci|consigliami|consigliaci|consigli|consiglio|suggeriscimi|suggerisci|mi|ci|me|si|serve|servono|servirebbe|servirebbero|voglio|vogliamo|vorrei|vorremmo|voglia|avrei|avremmo|posso|possiamo|potrei|potremmo|puoi|potresti|puo|devo|dobbiamo|dovrei|dovremmo|ho|abbiamo|bisogno|andrebbe|andiamo|andare|vado|vai|facciamo|fare|" +
        "c|ce|e|ed|o|od|oppure|anche|magari|tipo|sono|sia|siano|siamo|sto|essere|esiste|esistono|trovano|no|non|per|favore|cortesia|piacere|grazie|ciao|ehi|hey|ok|okay|app|un|uno|una|il|lo|la|l|i|gli|le|qualche|qualcuno|qualcuna|qualcosa|alcuni|alcune|dei|degli|delle|del|dello|della|dell|di|d|da|dal|dall|dalla|dove|dov|quale|quali|qual|che|cui|cosa|come|quando|quanto|con|su|sul|sulla|nel|nella|nello|nei|nelle|negli|in|al|allo|alla|all|ai|agli|alle|a|ad|" +
        "posto|posti|luogo|luoghi|zona|bel|bello|bella|belli|belle|bravo|buon|buono|buona|buoni|buone|ottimo|ottima|ottimi|ottime|miglior|migliore|migliori|meglio|famoso|famosa|famosi|famose|economico|economica|economici|economiche|carino|carina|carini|carine|vero|vera|veri|vere|proprio|solo|subito|adesso|ora|oggi|stasera|stamattina|domani|sera|mattina|notte|mezzogiorno|presto|tardi|veloce|velocemente|prossimo|prossima|piu|meno|molto|tanto|tutto|tutti|tutte|altro|altri|altre|" +
        "finito|finiti|finita|rimasto|rimasti|senza|mangio|mangiamo|lascio|lasciare|lasciamo|metto|mettere|depositare|trovasse|bere|bevo|beviamo|comprare|compro|prendere|prendo|prendiamo|assaggiare|provare|piatto|piatti|specializzato|specializzati|vende|vendono|venda|fa|fanno|faccia|facciano|lista|elenco|mappa|vicino|vicina|vicini|vicine|lontano|minuti|metri|km|entro|massimo|raggio|qualita|voti|recensioni|lunedi|martedi|mercoledi|giovedi|venerdi|sabato|domenica|festivi|weekend").split('|').toSet()
    /** Dopo "a" o "in" queste parole non sono un posto dove andare. */
    private val nowhere = setOf("piedi", "domicilio", "portar", "poco", "buon", "prezzo", "base", "caso", "mangiare", "bere", "comprare", "fare", "vedere", "visitare", "provare", "cena", "pranzo", "colazione", "merenda", "zona", "giro", "offerta", "bici", "bicicletta", "macchina", "auto", "fretta", "famiglia", "coppia", "compagnia", "gruppo", "contanti", "gettoni", "noleggio", "buffet", "centro", "citta", "tema", "vapore", "nastro", "taglio", "volonta", "me", "noi", "te", "qui", "qua", "quest", "questa", "questo", "queste", "un", "una", "uno", "cui", "carta", "italiano", "inglese", "piacere", "tavola", "mano", "basso", "alto", "due", "tre", "meno", "massimo", "quale")
    private val spot = Regex("(?<= )(?:($BY)|a|ad|in|nel|nella|nell|verso|dentro|(?:al|allo|alla|all|ai|agli|alle)(?= (?:$SITE)\\b)) $THE(?=[\\p{L}\\p{N}])")
    /** Qui il nome del posto finisce e ricomincia la richiesta: "vicino a Piazza Navona un caffè". */
    private val pause = Regex(" (?:un|uno|una|che|dove|per|con|cerca|cercami|cerco|trova|trovami|voglio|vorrei|vorremmo|mi|c|dammi|qualcosa|qualche|dei|delle|e|ma|entro)(?= )")
    /** Punti di cui ce n'è più di uno: "vicino alla stazione" è la stazione più vicina, "vicino al duomo" è il nome di un posto. */
    private val bases = setOf("stazione", "stazione dei treni", "stazione ferroviaria", "metro", "metropolitana", "fermata della metro", "fermata metro", "stazione della metro", "spiaggia", "mare", "aeroporto", "ospedale", "parco", "centro commerciale", "stadio", "zoo", "acquario", "fermata del bus", "fermata dell autobus", "mercato", "supermercato", "traghetto", "imbarco")
    /** Aggettivi che da soli sono una cucina ("un giapponese"), ma accanto a un'altra cosa la descrivono soltanto ("gelato italiano"). */
    private val adjective = setOf("giapponese", "giapponesi", "italiano", "italiana", "cinese", "cinesi", "coreano", "coreana", "thailandese", "vietnamita", "indiano", "indiana", "messicano", "messicana", "greco", "turco", "libanese", "arabo", "spagnolo", "portoghese", "francese", "americano", "peruviano", "brasiliano", "etiope", "eritreo", "tipico", "mediorientale")
    private class Span(val from: Int, val to: Int, val thing: Thing, val word: String)

    /** Nullo se non c'è niente da cercare. */
    fun read(said: String): Ask? {
        var s = " " + plain(said.take(200)) + " "; if (s.isBlank()) return null
        fun cut(r: Regex): MatchResult? { val m = r.find(s) ?: return null; s = (s.substring(0, m.range.first) + " " + s.substring(m.range.last + 1)).replace(Regex(" +"), " "); return m }
        // Le condizioni si tolgono dalla frase una per volta: resta che cosa si cerca e, a volte, il nome di un posto.
        val within = cut(far)?.destructured?.let { (n, u) -> val k = n.toIntOrNull()?.toDouble() ?: if (n == "un") 1.0 else .5; (if (u.startsWith("min")) k * 70 else if (u == "ora") k * 4200 else if (u.startsWith("m")) k else k * 1000).toInt().coerceIn(100, 50_000) }
        var where = if (cut(bed) != null) Where.ALLOGGIO else Where.MAPPA
        // "Dove sono i bagni?" chiede dei bagni, non dice dove si è.
        Regex("^ (?:mi dici |sai |dimmi |scusa )?dove (?:sono|siamo) (?:i|gli|le|dei|degli|delle) ").find(s)?.let { s = " " + s.substring(it.range.last + 1) }
        if (cut(me) != null && where == Where.MAPPA) where = Where.QUI
        val diet = Diet.entries.filter { cut(it.rx) != null }
        s = s.replace(Regex(" all aperto(?= )"), "")
        while (cut(later) != null) Unit; val open = cut(openRx) != null; while (cut(openRx) != null) Unit

        val busy = BooleanArray(s.length); val spans = ArrayList<Span>()
        for ((w, t) in book) { var i = s.indexOf(" $w "); while (i >= 0) { val r = i + 1..i + w.length; if (r.none { busy[it] }) { r.forEach { busy[it] = true }; spans += Span(r.first, r.last + 1, t, w) }; i = s.indexOf(" $w ", i + 1) } }
        fun plainly(from: Int, to: Int) = s.substring(from, to).split(' ').any { it.length > 2 && it !in chat && it.toIntOrNull() == null }

        var place = ""; var near: Thing? = null; var area = IntRange.EMPTY
        if (where == Where.MAPPA) for (m in spot.findAll(s)) {
            val from = m.range.first; val at = m.range.last + 1; if (busy[from] || s.substring(at).substringBefore(' ') in nowhere) continue
            val before = spans.any { it.to <= from } || plainly(0, from)
            // "A Shibuya cercami ramen": il posto può venire prima, ma solo se la frase comincia così o dice "vicino a".
            if (!before && from > 1 && m.groupValues[1].isEmpty()) continue
            var end = pause.find(s, at)?.range?.first ?: (s.length - 1)
            if (!before) { val c = spans.firstOrNull { it.from in at + 1 until end }; if (c != null) end = c.from - 1 else if (spans.none { it.from >= end } && !plainly(end, s.length)) continue }
            val words = s.substring(at, maxOf(at, end)).trim().split(' ').dropLastWhile { it in chat }; if (words.none { it !in chat && it.length > 1 }) continue
            place = words.joinToString(" "); area = from until at + place.length; where = Where.LUOGO
            near = spans.firstOrNull { it.from == at && it.to == at + place.length && it.word in bases }?.thing; break
        }
        val mine = spans.filter { it.from !in area }.sortedBy { it.from }; val all = (mine.filter { it.word !in adjective && !it.thing.broad }.ifEmpty { mine }).map { it.thing }.distinct()
        val known = if (all.any { !it.broad }) all.filter { !it.broad } else all
        // Quello che resta: parole che il dizionario non conosce, cioè un nome.
        val hidden = StringBuilder(s); area.forEach { hidden[it] = ' ' }; mine.forEach { q -> for (i in q.from until q.to) hidden[i] = ' ' }
        var spare = " " + hidden.toString().trim().replace(Regex(" +"), " ") + " "; while (true) { val m = around.find(spare) ?: break; spare = spare.removeRange(m.range) }
        val rest = spare.split(' ').filter { it.isNotEmpty() && it !in chat }.let { l -> if (l.all { it.toIntOrNull() != null || it.length < 2 }) emptyList() else l }
        if (known.isEmpty() && rest.isEmpty()) return when {
            place.isNotEmpty() -> Ask(said.trim(), emptyList(), place, place, open = open, diet = diet, within = within)
            diet.isNotEmpty() -> Ask(said.trim(), listOf(named("Ristoranti")!!), where = where, open = open, diet = diet, within = within)
            else -> null
        }
        // Con una cosa conosciuta contano poche parole in più ("museo Ghibli"): una frase lunga è solo un modo di dire.
        val more = known.isEmpty() || rest.size <= 3 && rest.any { it.length > 2 }
        val name = if (!more) "" else { val left = StringBuilder(s); area.forEach { left[it] = ' ' }; var t = " " + left.toString().trim().replace(Regex(" +"), " ") + " "; while (true) { val m = around.find(t) ?: break; t = t.removeRange(m.range) }; t.trim().split(Regex(" +")).dropWhile { it in chat }.dropLastWhile { it in chat }.joinToString(" ") }
        return Ask(said.trim(), known, name, if (more) rest.joinToString(" ") else "", where, place, near, open, diet, within)
    }
    /** Una sola lettera diversa in una parola lunga: "farmcia", "sushii". Solo se con il nome scritto così non si trova niente. */
    fun guess(a: Ask): Ask? {
        if (a.things.isNotEmpty() || ' ' in a.name || a.name.length < 5) return null; val w = listOf(a.name)
        val t = w.firstNotNullOfOrNull { x -> book.filter { (b, _) -> ' ' !in b && b.length >= 4 && kotlin.math.abs(b.length - x.length) <= 1 }.map { (b, t) -> off(x, b) to t }.filter { it.first <= if (x.length >= 9) 2 else 1 }.minByOrNull { it.first }?.second } ?: return null
        return a.copy(things = listOf(t), name = "", rest = "")
    }
    /** Quante delle parole cercate si leggono nel nome trovato, da 0 a 1; un errore di battitura si perdona. */
    fun match(name: String, found: String): Double {
        val a = plain(name).split(' ').filter { it !in chat }.ifEmpty { plain(name).split(' ') }; val f = plain(found); val b = f.split(' '); val tight = f.replace(" ", "")
        return a.count { x -> x in f || x.length >= 4 && x in tight || x.length >= 5 && b.any { off(x, it) <= if (x.length >= 9) 2 else 1 } }.toDouble() / a.size
    }
    private val stop = Regex("\\b(sta|station|stazione|gare|bahnhof|bf|hbf|estacion|estacio|estacao|eki)\\b")
    /**
     * "Vicino alla stazione di Kyoto": tra le fermate trovate vale quella che si chiama proprio così, non "Kyoto Court" che è un autobus inglese.
     * [near]: dove si è e dove si dorme; [city]: la città con quel nome, se c'è. Un nome che somiglia ("London Victoria" per "Victoria") vale solo se è in zona.
     */
    fun <T> station(name: String, found: List<T>, near: List<LatLon>, city: LatLon?, nameOf: (T) -> String, posOf: (T) -> LatLon): T? {
        fun bare(s: String) = plain(s).replace(stop, " ").replace(Regex(" +"), " ").trim()
        fun far(t: T) = near.minOfOrNull { Geo.km(it, posOf(t)) } ?: 0.0
        val l = found.filter { match(name, nameOf(it)) >= .99 }; val same = l.filter { bare(nameOf(it)) == bare(name) }
        if (city != null) (same + l).firstOrNull { Geo.km(city, posOf(it)) < 30 }?.let { return it }
        return same.filter { far(it) < 100 }.minByOrNull(::far) ?: l.filter { far(it) < 30 }.minByOrNull(::far) ?: same.firstOrNull() ?: l.firstOrNull()
    }
    /** Quante lettere cambiano tra due parole; due lettere scambiate valgono una. */
    private fun off(a: String, b: String): Int {
        val d = Array(a.length + 1) { i -> IntArray(b.length + 1) { j -> if (i == 0) j else if (j == 0) i else 0 } }
        for (i in 1..a.length) for (j in 1..b.length) {
            d[i][j] = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) d[i][j] = minOf(d[i][j], d[i - 2][j - 2] + 1)
        }
        return d[a.length][b.length]
    }

    /** Tra i luoghi già sul telefono: vale il tipo di locale oppure il nome. Serve senza rete, quindi solo per ciò che i luoghi salvati dicono di sé. */
    fun fits(a: Ask, p: Place): Boolean {
        val about = " " + plain("${p.name} ${p.localName} ${p.description.orEmpty()}") + " "; val sign = "${p.name} ${p.localName}"
        if (a.diet.any { d -> " ${if (d == Diet.VEGANO) "vegan" else if (d == Diet.VEGETARIANO) "veg" else plain(d.label)}" !in about }) return false
        if (a.name.isNotEmpty() && match(a.rest.ifEmpty { a.name }, "${p.name} ${p.localName}") >= .99) return true
        return a.things.any { t -> t.no?.containsMatchIn(sign) != true && (t.rx?.containsMatchIn(sign) == true || t.words.any { " ${plain(it)} " in about } || t.broad && t.cat == p.cat || p.cat == t.cat && t.label in plainCats || t.label == Niche.LABEL && Niche.has(p)) }
    }
    /** Le ricerche che sul telefono sono una categoria intera. */
    private val plainCats = setOf("Musei e gallerie", "Templi e santuari", "Chiese", "Moschee", "Parchi e giardini", "Panorami", "Da vedere", "Terme e onsen")
    /** Prima i più vicini; chi a quell'ora risulta chiuso va in fondo, chi non dice gli orari paga poche centinaia di metri. */
    fun sort(l: List<Place>, at: LatLon, d: LocalDate, t: LocalTime, open: Boolean): List<Place> = l.distinctBy { it.id }.map { it to Food.open(it, d, t) }
        .filter { !open || it.second != false }
        .sortedBy { (p, o) -> Geo.km(at, p.pos) + when (o) { true -> 0.0; null -> if (open) 5.0 else .15; false -> 50.0 } }.map { it.first }

    /** I risultati da mostrare: se si è cercato un nome l'ordine è già quello giusto. */
    fun show(l: List<Place>, at: LatLon, d: LocalDate, t: LocalTime, open: Boolean, named: Boolean): List<Place> = if (named) l.filter { !open || Food.open(it, d, t) != false } else sort(l, at, d, t, open)
    /** Che cosa si è capito, in una riga: "Ramen · senza glutine · vicino all'alloggio · aperto adesso". */
    fun brief(a: Ask, map: String?): String = listOfNotNull(a.title, when (a.where) { Where.QUI -> "qui vicino"; Where.ALLOGGIO -> "vicino all'alloggio"; Where.LUOGO -> if (a.name == a.place && a.things.isEmpty()) null else "in zona ${a.place.split(' ').joinToString(" ") { w -> if (w in small) w else w.replaceFirstChar { it.uppercase() } }}"; Where.MAPPA -> map }, a.within?.let { "entro ${Geo.distanceText(it / 1000.0)}" }, if (a.open) "aperto adesso" else null).joinToString(" · ")
    private val small = setOf("di", "del", "della", "dello", "dell", "dei", "degli", "delle", "da", "la", "il", "lo", "le", "i", "gli", "e", "d", "l", "stazione", "museo", "piazza", "via", "ponte", "torre", "parco", "tempio", "castello", "aeroporto")
    /** Cose senza porta e senza personale: dire che mancano gli orari non serve a nessuno. */
    private val always = listOf("Fontanella", "Panchina", "Cestino", "Area fumatori", "Defibrillatore", "Fermata del bus", "Fermata del tram", "Cassetta postale", "Ingresso della metro", "Posteggio taxi", "Stazione della metro", "Stazione", "Quartiere", "Città", "Paese", "Isola", "Strada")
    fun timeless(about: String?) = about?.substringBefore(",")?.trim() in always

    /** Un gruppo di proposte con il suo titolo. */
    class Tips(val title: String, val words: List<String>)
    /** Che cosa proporre prima ancora che si scriva: dipende dal paese e dall'ora. */
    fun tips(l: Land, hour: Int): List<Tips> {
        val eat = when {
            l.japan -> if (hour in 6..10) listOf("Colazione", "Caffè", "Ramen", "Sushi") else listOf("Ramen", "Sushi", "Izakaya", "Caffè")
            l.italy -> if (hour in 6..10) listOf("Colazione", "Pizza", "Gelato") else listOf("Pizza", "Gelato", "Trattoria", "Aperitivo")
            hour in 6..10 -> listOf("Colazione", "Caffè", "Cucina tipica")
            hour in 16..19 -> listOf("Aperitivo", "Cucina tipica", "Pizza", "Caffè")
            else -> listOf("Cucina tipica", "Pizza", "Caffè", "Gelato")
        }
        // Di notte musei e parchi sono chiusi: prima ciò che si fa la sera.
        val late = hour >= 18 || hour < 5
        val day = listOf("Attrazioni", "Parchi divertimento", "Panorami", "Acquari", "Zoo"); val night = if (l.japan) listOf("Sale giochi", "Karaoke") else listOf("Musica dal vivo", "Teatri")
        val shops = if (l.japan) listOf("Anime e manga", "Carte Pokémon", "Giochi retro", "Kimono", "Coltelli giapponesi", "Cartolerie", "Vintage") else listOf("Artigianato", "Vintage", "Vinili", "Antiquariato", "Fumetti", "Mercatini")
        return listOf(
            Tips("Mangiare e bere", eat),
            Tips("Da vedere e da fare", (if (late) night + day else day + night) + if (l.japan) "Onsen" else "Terme"),
            Tips("Negozi e shopping", listOf(Niche.LABEL) + shops + "Souvenir"),
            Tips("Servizi", listOf(if (l.japan) "Konbini" else "Supermercato", "Bancomat", "Bagno pubblico", "Farmacia", "Deposito bagagli", "Lavanderia")),
        )
    }
}
