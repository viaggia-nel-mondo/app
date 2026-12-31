package it.viaggio.giappone

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.activity.viewModels
import androidx.core.content.IntentCompat
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import it.viaggio.giappone.core.Pilot
import it.viaggio.giappone.ui.*
import it.viaggio.giappone.ui.Text
import kotlinx.coroutines.launch

/** La pagina vera. "MainActivity" nel manifest è solo una delle porte con il logo: vedi [Skin]. */
class AppActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Prima del primo disegno il fondo della finestra è già quello del tema.
        if (vm.look == "nero") window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.BLACK))
        if (android.os.Build.VERSION.SDK_INT >= 31) splashScreen.setOnExitAnimationListener(::takeOff)
        // I colori li decide il tema scelto nell'app, non quello del telefono.
        enableEdgeToEdge(SystemBarStyle.light(0, 0), SystemBarStyle.light(0, 0))
        OfflineMaps.install(this)
        if (savedInstanceState == null) {
            receive(intent)
            vm.erased()?.let { all -> say(if (all) "Dati del viaggio cancellati." else "Viaggio cancellato, ma qualche file è rimasto. Per toglierlo: Impostazioni di Android → App → Viaggia nel mondo → Cancella dati.") }
        }
        setContent {
            // Al sole serve tutta la luminosità; spegnendo la modalità torna quella del telefono.
            LaunchedEffect(vm.sun) { window.attributes = window.attributes.apply { screenBrightness = if (vm.sun) 1f else -1f } }
            LaunchedEffect(vm.look) { Skin.splash(this@AppActivity, vm.look) }
            val dark = vm.look == "nero" && !vm.sun
            LaunchedEffect(dark) { val s = if (dark) SystemBarStyle.dark(0) else SystemBarStyle.light(0, 0); enableEdgeToEdge(s, s) }
            AppTheme(vm.sun, vm.look) { App(vm, ::erase, ::restore) }
        }
    }

    /** Girando il telefono Android rimette i colori dell'avvio: ora e batteria restano come le vuole la pagina che si sta guardando, o nel tema Nero sparirebbero. */
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        val c = androidx.core.view.WindowCompat.getInsetsController(window, window.decorView); val bar = c.isAppearanceLightStatusBars; val nav = c.isAppearanceLightNavigationBars
        super.onConfigurationChanged(newConfig)
        window.decorView.post { c.isAppearanceLightStatusBars = bar; c.isAppearanceLightNavigationBars = nav }
    }

    /** Finita la tendina del finestrino, ci si passa attraverso. Se le animazioni sono spente, o il telefono non le conta, si entra subito. */
    @androidx.annotation.RequiresApi(31)
    private fun takeOff(v: android.window.SplashScreenView) {
        val start = v.iconAnimationStart; val time = v.iconAnimationDuration; val icon = v.iconView
        if (start == null || time == null || icon == null || !android.animation.ValueAnimator.areAnimatorsEnabled()) { v.remove(); return }
        val left = (time.toMillis() - java.time.Duration.between(start, java.time.Instant.now()).toMillis()).coerceIn(0, time.toMillis())
        v.postDelayed({
            icon.animate().scaleX(5f).scaleY(5f).setDuration(320).setInterpolator(android.view.animation.AccelerateInterpolator()).start()
            v.animate().alpha(0f).setStartDelay(120).setDuration(200).withEndAction { v.remove() }.start()
        }, left)
    }

    private val vm: AppViewModel by viewModels()

    /** Avviso di sistema: gli altri messaggi dell'avvio non lo coprono. */
    private fun say(text: String) = android.widget.Toast.makeText(this, text, android.widget.Toast.LENGTH_LONG).show()

    /** Cancella e riapre l'app da capo, come appena installata. */
    private fun erase(maps: Boolean, online: Boolean) {
        if (vm.erasing || vm.syncing) return
        lifecycleScope.launch {
            // Prima la copia online: se non ci si riesce sul telefono non è ancora sparito niente, e si può decidere.
            if (online) vm.dropCloud()?.let { why -> say("$why Non ho cancellato nulla."); return@launch }
            vm.eraseTrip(maps)
            startActivity(Intent.makeRestartActivityTask(android.content.ComponentName(this@AppActivity, AppActivity::class.java)))
        }
    }
    private fun restore() {
        val b = vm.pendingBackup ?: return; if (vm.erasing) return
        lifecycleScope.launch {
            val text = vm.restore(b); vm.pendingBackup = null; say(text)
        }
    }

    /** La copia automatica parte lasciando l'app, quando il lavoro è finito. */
    override fun onStop() { super.onStop(); vm.front = false; if (!isChangingConfigurations) { vm.autoCopy(); vm.sync(leaving = true); Skin.icon(this, vm.look) } }
    override fun onStart() { super.onStart(); vm.front = true; vm.sync(); vm.follow() }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); receive(intent) }

    /** Contenuti condivisi dalla posta, da Google Maps o dalla galleria. Restano dati: niente viene salvato senza conferma. */
    private fun receive(i: Intent) {
        if (i.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        i.getStringExtra(Alerts.OPEN)?.let { vm.asked = it; return }
        val uris = when (i.action) {
            Intent.ACTION_VIEW -> listOfNotNull(i.data)
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(i, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(i, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            else -> return
        }.filter { it.scheme == "content" && it.authority != "$packageName.files" }
        val text = i.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
        vm.readError = null; vm.showImport = true
        when {
            uris.isEmpty() -> vm.receive(text.orEmpty().take(200_000))
            (i.type ?: contentResolver.getType(uris[0])).orEmpty().startsWith("image/") || uris.size > 1 -> { vm.showImport = false; vm.showAdd = true; vm.openTickets(uris) }
            else -> vm.openFile(uris[0])
        }
    }
}

private const val TODAY = 0; private const val DAY = 1; private const val EXPLORE = 2; private const val TRANSIT = 3; private const val TICKETS = 4
/** Pagina di Oggi, senza un pulsante suo nella barra. */
private const val RETURN = 5
private val tabs = listOf("Oggi" to R.drawable.ic_today, "Programma" to R.drawable.ic_day, "Esplora" to R.drawable.ic_map, "Trasporti" to R.drawable.ic_train, "Biglietti" to R.drawable.ic_ticket)

@Composable
private fun App(vm: AppViewModel, erase: (Boolean, Boolean) -> Unit, restore: () -> Unit) {
    // Prima di tutto si dice che cosa si usa e perché: solo dopo l'app chiede la posizione e cerca qualcosa.
    if (!vm.told) return FirstPage(vm)
    var tab by rememberSaveable { mutableIntStateOf(TODAY) }
    var settings by rememberSaveable { mutableStateOf(false) }
    var setup by rememberSaveable { mutableStateOf(false) }
    var offline by rememberSaveable { mutableStateOf(false) }
    var releases by rememberSaveable { mutableStateOf(false) }
    var privacy by rememberSaveable { mutableStateOf(false) }
    var erasing by rememberSaveable { mutableStateOf(false) }
    var help by rememberSaveable { mutableStateOf(false) }
    val tour = rememberSaveable(saver = Tour.Saver) { Tour() }
    val snack = remember { SnackbarHostState() }
    var tapped by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r -> if (r.values.any { it }) vm.locate(tapped) else vm.unplaced(tapped) }
    val find = { byHand: Boolean ->
        tapped = byHand
        if (vm.hasLocationPermission()) vm.locate(byHand)
        else ask.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    }
    val locate = { find(true) }
    LaunchedEffect(vm.wantsPlace) { if (vm.wantsPlace) { vm.wantsPlace = false; locate() } }
    // Quando non c'è ancora niente le domande le fa il pilota; dopo, date e alloggi stanno in una pagina sola.
    val plan = { if (vm.trip == null && vm.rooms.isEmpty()) vm.openPilot() else setup = true }
    // Il permesso di posizione si chiede dopo le domande del pilota, non sopra. Chi ha detto di no non se lo sente richiedere a ogni apertura.
    LaunchedEffect(setup, vm.showPilot) { if (!setup && !vm.showPilot && !vm.placed) { vm.placed = true; if (vm.hasLocationPermission() || vm.firstAsk()) find(false) else vm.unplaced(false) } }
    LaunchedEffect(tab) { vm.follow() }
    // Toccando un avviso si arriva alla pagina che serve.
    LaunchedEffect(vm.asked) { vm.asked?.let { val fly = it.startsWith(Alerts.CHECK); tab = if (fly) TICKETS else TODAY; if (vm.showPilot) vm.closePilot(); vm.shownTour = null; vm.shownShare = null; vm.showJoin = false; vm.showJourney = false; vm.showAdd = false; vm.showMake = false; vm.showAdvance = it == Alerts.SALE; if (fly) { settings = false; vm.shownTicket = it.substringAfter("/") }; vm.asked = null } }
    // I biglietti hanno il loro pulsante: solo durante la preparazione del viaggio si aprono sopra. Il pilota li mostra già nella sua pagina.
    LaunchedEffect(vm.showTickets, setup, vm.showPilot) { if (vm.showTickets && (vm.showPilot || !setup)) { if (!vm.showPilot) { tab = TICKETS; settings = false; vm.showJourney = false; vm.showAdvance = false }; vm.showTickets = false } }
    // Entrati in un viaggio si vede il viaggio, da qualunque pagina si sia partiti.
    LaunchedEffect(vm.joined) { if (vm.joined) { settings = false; setup = false; vm.joined = false } }
    LaunchedEffect(vm.message) { vm.message?.let { t ->
        val back = vm.undo?.takeIf { it.first == t }?.second
        if (t.isNotBlank() && snack.showSnackbar(t, if (back != null) "Annulla" else null, duration = if (back != null) SnackbarDuration.Long else SnackbarDuration.Short) == SnackbarResult.ActionPerformed) back?.invoke()
        vm.message = null
    } }

    val veil = LocalFlat.current?.back ?: Color.White
    val haze = rememberHazeState(); val scheme = MaterialTheme.colorScheme; val dots = LocalFlat.current?.dots == true
    val accent = if (dots) scheme.onSurface else scheme.secondary; val spot = if (dots) scheme.onSurface else accent.copy(alpha = .16f); val onSpot = if (dots) scheme.surface else accent
    val typing = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val fit = remember(androidx.compose.ui.platform.LocalConfiguration.current) { mutableFloatStateOf(1f) }
    // Diverso da zero solo con i tre pulsanti Android (indietro, home, recenti); con i gesti è zero.
    val keys = WindowInsets.tappableElement.asPaddingValues()
    val keysBelow = keys.calculateBottomPadding() > 0.dp
    val route = { s: Spot -> vm.goTo(s); tab = TRANSIT }
    androidx.activity.compose.BackHandler(tab != TODAY) { tab = TODAY }
    val lit = if (tab == RETURN) TODAY else tab
    CompositionLocalProvider(LocalTour provides tour) { Zoomed(tour) { BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 600.dp; val low = maxHeight < 480.dp
        val space = when { typing -> 0.dp; wide -> bottom + 8.dp; keysBelow -> bottom + 72.dp; else -> bottom + 84.dp }
        val sides = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)
        Box(Modifier.fillMaxSize().hazeSource(haze)) {
            Aurora()
            CompositionLocalProvider(LocalBarSpace provides space, LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
                Box(Modifier.windowInsetsPadding(sides).padding(start = if (wide) 96.dp else 0.dp)) {
                    if (tab == EXPLORE) ExploreScreen(vm, locate, { settings = true }) { s -> vm.reach(s); tab = TRANSIT }
                    else if (tab == TICKETS) TicketsTab(vm) { settings = true }
                    else Column(Modifier.statusBarsPadding()) {
                        if (!vm.online) OfflineLine()
                        when (tab) {
                            TODAY -> TodayScreen(vm, { settings = true }, { tab = DAY }, { tab = RETURN }, plan, { tour.step = 0 }, route)
                            DAY -> DayScreen(vm, { settings = true }, { tab = EXPLORE }, { tab = RETURN }, plan, route)
                            TRANSIT -> TransitScreen(vm)
                            else -> ReturnScreen(vm, locate, plan, { tab = TODAY }, route)
                        }
                    }
                }
            }
        }
        if (wide) {
            Box(Modifier.windowInsetsPadding(sides).statusBarsPadding().padding(start = 12.dp, top = 6.dp, bottom = bottom + 8.dp).width(76.dp).fillMaxHeight().glass(haze, veil = .42f), Alignment.Center) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(if (low) 0.dp else 12.dp)) {
                    tabs.forEachIndexed { i, (label, icon) ->
                        NavigationRailItem(lit == i, { tab = i }, { TabIcon(i, icon, vm) }, Modifier.spot("tab$i"), label = { TabLabel(label, fit) },
                            colors = NavigationRailItemDefaults.colors(indicatorColor = spot, selectedIconColor = onSpot, selectedTextColor = accent))
                    }
                }
            }
            KeyStrip(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(keys.calculateBottomPadding()))
        } else if (!typing) {
            val bar: @Composable () -> Unit = {
                // Nei temi a puntini le lettere sono più larghe: senza questo margine "Biglietti" tocca il bordo curvo.
                NavigationBar(Modifier.padding(horizontal = 6.dp).height(68.dp), containerColor = Color.Transparent, windowInsets = WindowInsets(0)) {
                    tabs.forEachIndexed { i, (label, icon) ->
                        NavigationBarItem(lit == i, { tab = i }, { TabIcon(i, icon, vm) }, Modifier.spot("tab$i"), label = { TabLabel(label, fit) },
                            colors = NavigationBarItemDefaults.colors(indicatorColor = spot, selectedIconColor = onSpot, selectedTextColor = accent))
                    }
                }
            }
            if (keysBelow) Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().glass(haze, RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp), .62f)) {
                bar(); KeyStrip(Modifier.fillMaxWidth().height(bottom))
            } else {
                // Le liste sfumano prima della barra, così le scritte non spuntano sotto.
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(bottom + 96.dp).background(Brush.verticalGradient(0f to Color.Transparent, .3f to veil.copy(alpha = .8f), .6f to veil.copy(alpha = .97f), 1f to veil.copy(alpha = .97f))))
                Box(Modifier.align(Alignment.BottomCenter).padding(start = 16.dp, end = 16.dp, bottom = bottom + 8.dp).glass(haze, veil = .42f)) { bar() }
            }
        } else KeyStrip(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(keys.calculateBottomPadding()))
        // In orizzontale su alcuni telefoni i tre pulsanti stanno di lato.
        KeyStrip(Modifier.align(Alignment.CenterStart).fillMaxHeight().width(keys.calculateLeftPadding(LayoutDirection.Ltr)))
        KeyStrip(Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(keys.calculateRightPadding(LayoutDirection.Ltr)))
    } } }
    if (vm.showJourney) JourneyScreen(vm, plan, { tab = DAY; vm.showJourney = false }) { vm.showJourney = false }
    val askGoal = { vm.openPilot(if (vm.trip == null) null else Pilot.Ask.META) }
    if (vm.showMake && !setup) MakeScreen(vm, askGoal) { vm.showMake = false }
    if (vm.showMedals && !settings) MedalsScreen(vm) { vm.showMedals = false }
    if (vm.showAdvance) AdvanceScreen(vm) { vm.showAdvance = false }
    // Le pagine aperte da qui stanno sopra: Indietro riporta alle impostazioni.
    if (settings) SettingsScreen(vm, { offline = true }, { releases = true }, { privacy = true }, { erasing = true }, { setup = true }, { help = true }) { settings = false }
    if (vm.showMedals && settings) MedalsScreen(vm) { vm.showMedals = false }
    if (setup) TripSetup(vm) { setup = false }
    if (vm.showMake && setup) MakeScreen(vm, askGoal) { vm.showMake = false; if (vm.showJourney) { setup = false; settings = false } }
    vm.shownTour?.let { b -> TourPage(vm, b) { vm.shownTour = null } }
    if (vm.showPilot) PilotScreen(vm) { make -> vm.closePilot(); settings = false; setup = false; tab = TODAY; vm.showMake = make; if (make) vm.makeTrip(false) }
    vm.shownShare?.let { b -> SharePage(vm, b) { vm.shownShare = null } }
    if (vm.showJoin) JoinPage(vm) { vm.showJoin = false }
    if (offline) OfflineScreen(vm) { offline = false }
    if (vm.showTickets && setup) TicketsPage(vm) { vm.showTickets = false }
    if (vm.showAdd) AddScreen(vm) { vm.showAdd = false }
    if (vm.showSeek) SeekDialog(vm, { vm.showSeek = false }) { vm.showSeek = false; tab = EXPLORE }
    if (vm.showSpend) SpendScreen(vm) { vm.showSpend = false }
    if (vm.showRates) RateScreen(vm) { vm.showRates = false }
    if (vm.showWords) WordsScreen(vm) { vm.showWords = false }
    if (vm.showRescue) RescueScreen(vm) { vm.showRescue = false }
    TicketSheets(vm)
    GoogleDoor(vm)
    if (help) HelpScreen({ help = false; settings = false; tour.step = 0 }) { help = false; vm.seeHelp() }
    TourLayer(tour, { tab = it }) { go -> tour.step = -1; vm.seeHelp(); if (go) plan() else tab = TODAY }
    vm.shownTicket?.let { id -> val t = vm.tickets.firstOrNull { it.id == id }; if (t == null) vm.shownTicket = null else TicketView(vm, t, { from, to, at, arrive -> vm.shownTicket = null; vm.showJourney = false; vm.showAdvance = false; vm.showAdd = false; settings = false; vm.goTo(from, to, at, arrive); tab = TRANSIT }) { vm.shownTicket = null } }
    CodeSheet(vm)
    if (vm.ticketScan) CodeCamera({ c -> vm.ticketScan = false; vm.readCode(c) }) { vm.ticketScan = false }
    if (vm.inviteScan) CodeCamera({ c -> vm.inviteScan = false; vm.readInvite(c.text) }, "Inquadra il codice dell'invito") { vm.inviteScan = false }
    vm.live?.let { l -> LiveScreen(vm, l) { vm.live = null } }
    if (vm.showImport) ImportScreen(vm) { vm.showImport = false }
    vm.review?.let { ReviewScreen(vm, it) }
    if (releases) ReleasesScreen { releases = false }
    if (privacy) PrivacyScreen(vm, { erasing = true }) { privacy = false }
    if (erasing) EraseDialog(vm, erase) { erasing = false }
    vm.pendingBackup?.let { RestoreDialog(vm, it, restore) }
    vm.tip?.let { TipDialog(vm, it) }
    vm.gift?.let { t -> GiftPage(vm, t) { vm.gift = null; vm.showImport = false } }
    vm.invite?.let { i -> InvitePage(vm, i) { vm.invite = null; vm.showImport = false } }
    // Sopra a tutto, anche alle pagine a schermo intero. Con il telefono sdraiato gli avvisi stanno in alto: in basso coprirebbero la pagina o i suoi pulsanti.
    val flat = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp < 480
    Box(Modifier.fillMaxSize().safeDrawingPadding().padding(top = if (flat) 10.dp else 0.dp, bottom = if (flat) 0.dp else 76.dp), if (flat) Alignment.TopCenter else Alignment.BottomCenter) { SnackbarHost(snack, Modifier.widthIn(max = 560.dp)) { Snackbar(it, shape = PanelShape, containerColor = MaterialTheme.colorScheme.onSurface, contentColor = MaterialTheme.colorScheme.surface, actionColor = MaterialTheme.colorScheme.surface) } }
}

/** Fondo pieno dietro ai pulsanti di Android: si vedono bene ovunque. */
@Composable private fun KeyStrip(m: Modifier) = Box(m.background((LocalFlat.current?.card ?: Color.White).copy(alpha = .94f)))
/** Con i caratteri grandi il nome cresce finché ci sta nel pulsante. */
@Composable private fun TabLabel(text: String, fit: MutableFloatState) {
    val s = MaterialTheme.typography.labelSmall; val top = with(androidx.compose.ui.platform.LocalDensity.current) { (if (LocalFlat.current == null) 13 else 11.5).toFloat().dp.toSp() }
    FitText(text, if (s.fontSize.value > top.value) s.copy(fontSize = top) else s, fit = fit)
}
@Composable private fun TabIcon(i: Int, icon: Int, vm: AppViewModel) =
    BadgedBox(badge = { if (i == DAY && vm.stops.isNotEmpty()) Badge { Text("${vm.stops.size}") } }) { Icon(painterResource(icon), null) }