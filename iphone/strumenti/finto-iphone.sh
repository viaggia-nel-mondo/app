#!/bin/bash
# Costruisce l'app, la apre dentro un finto iPhone, fotografa le pagine e, se ci sono, rifà lì dentro le prove della logica.
# Gira su un Mac, vero o di GitHub (.github/workflows/iphone.yml). Non servono l'account Apple né parole segrete: i viaggi sono inventati.
# Con PROVA=veloce costruisce e guarda solo le pagine principali: consuma pochi minuti, finché qualcosa non va.
# Con PROVA=apple fa in una volta sola il giro breve su iPhone e su iPad da 13 pollici, con le foto della misura che vuole l'App Store, e costruisce la versione per i telefoni veri.
# Con PROVA=ritocco rifà solo le foto principali dell'iPhone, con una sola accensione: consuma il meno possibile.
# Con PROVA=definitiva costruisce la versione che andrà ad Apple, senza firma, e controlla solo che si apra.
# Raccoglie tutto in prove-iphone.zip anche quando qualcosa va storto; lì dentro esito.txt dice in poche righe com'è andata.
set -u
cd "$(dirname "$0")/.." || exit 1
FUORI="$(cd .. && pwd)/prove-iphone"
LAVORO="$PWD/build/xcode"
APP=it.viaggianelmondo.app
COSE=(-project xcode/Viaggia.xcodeproj -scheme Viaggia -configuration Debug -derivedDataPath "$LAVORO")
MODO="${PROVA:-completa}"
VELOCE=no; [ "$MODO" = completa ] || VELOCE=si
rm -rf "$FUORI"
mkdir -p "$FUORI" "$LAVORO"
touch "$FUORI/.inizio"
# Comunque finisca, si porta via quello che c'è. Se un programma si è chiuso da solo, il Mac ne conserva il resoconto.
raccogli() {
    pgrep -f GradleDaemon > /dev/null 2>&1 && bash ./gradlew --stop > /dev/null 2>&1
    find ~/Library/Logs/DiagnosticReports -name '*.ips' -newer "$FUORI/.inizio" -exec cp {} "$FUORI/" \; 2> /dev/null
    cd "$FUORI/.." && rm -f prove-iphone.zip prove-iphone/.inizio && zip -qr prove-iphone.zip prove-iphone
}
trap raccogli EXIT

dico() { echo "$(date +%H:%M:%S) $*" | tee -a "$FUORI/esito.txt"; }
# Un comando che non può durare più dei secondi dati.
entro() { local s=$1; shift; if command -v perl > /dev/null; then perl -e 'alarm shift @ARGV; exec @ARGV or die' "$s" "$@"; else "$@"; fi; }

{ xcodebuild -version; sw_vers; java -version; xcrun simctl list runtimes; } > "$FUORI/mac.txt" 2>&1

# Il finto iPhone con la versione di iOS di questo Xcode, se c'è: i Mac di GitHub ne hanno anche di più nuove, che questo Xcode può non accettare.
KIT="com.apple.CoreSimulator.SimRuntime.iOS-$(xcrun --sdk iphonesimulator --show-sdk-version | tr . -)"
xcrun simctl list runtimes | grep -q "$KIT" || KIT=""
telefono() { xcrun simctl create "$1" "$2" ${KIT:+"$KIT"}; }
TEL=$(telefono "Viaggia" "${MODELLO:-iPhone 17}") || { dico "Questo Mac non ha il finto ${MODELLO:-iPhone 17}"; exit 1; }

# Acceso, in italiano, fermo davanti alla Torre di Londra.
accendi() {
    entro 300 xcrun simctl bootstatus "$1" -b > /dev/null 2>&1
    xcrun simctl spawn "$1" defaults write -g AppleLanguages -array it-IT
    xcrun simctl spawn "$1" defaults write -g AppleLocale -string it_IT
    # Senza il suggerimento che la prima volta copre la tastiera.
    xcrun simctl spawn "$1" defaults write com.apple.keyboard.preferences DidShowContinuousPathIntroduction -bool true
    # Per il ritocco la lingua la dice già il robot all'app: si risparmia un minuto.
    if [ "$MODO" != ritocco ]; then
        xcrun simctl shutdown "$1"
        entro 300 xcrun simctl bootstatus "$1" -b > /dev/null 2>&1
    fi
    xcrun simctl location "$1" set 51.5081,-0.0759
}

# Ciò che scrive l'app. Di quello che ci scrivono i pezzi di Apple, che è quasi tutto, restano solo gli errori.
registro() { xcrun simctl spawn "$1" log show --style compact --last "$2" --predicate 'process == "Viaggia"' 2> /dev/null | awk '/^[0-9-]+ [0-9:.]+ / { tieni = $0 !~ /\[com\.apple\./ || $3 ~ /^[EF]/ } tieni' | tail -n 4000; }

# ---------------- la versione definitiva
# Quella per i telefoni veri si costruisce per intero ma senza firma: non si può installare, però dice se è tutto a posto prima di pagare l'account Apple.
# La stessa, per il finto iPhone, deve aprirsi e restare aperta: il compilatore lì lavora in un altro modo e può dare errori suoi.
definitiva() {
    dico "Costruisco la versione definitiva per $1"
    xcodebuild build -project xcode/Viaggia.xcodeproj -scheme Viaggia -configuration Release -derivedDataPath "$LAVORO" -destination "$2" COMPILER_INDEX_STORE_ENABLE=NO CODE_SIGNING_ALLOWED=NO > "$FUORI/definitiva-$3.log" 2>&1 && return 0
    dico "NON si costruisce. I primi errori:"
    grep -E 'error:|^e: |What went wrong|Undefined symbol|ld: |^Inside: |^Caused by' "$FUORI/definitiva-$3.log" | sort -u | cut -c1-600 | head -n 60 | tee -a "$FUORI/esito.txt"
    return 1
}
pesa() {
    definitiva "gli iPhone veri" "generic/platform=iOS" iphoneos || return 1
    local PROG="$LAVORO/Build/Products/Release-iphoneos/Viaggia.app"
    { du -sh "$PROG"; ls -la "$PROG"; lipo -info "$PROG/Viaggia"; otool -l "$PROG/Viaggia" | grep -A 5 LC_BUILD_VERSION; otool -L "$PROG/Viaggia"; plutil -p "$PROG/Info.plist"; } > "$FUORI/definitiva.txt" 2>&1
    # I permessi che il programma nomina: per ognuno Apple vuole una spiegazione in Info.plist.
    strings -a "$PROG/Viaggia" | grep -E '^(request[A-Za-z]*(Authorization|Access|Permission)[A-Za-z:]*|NS[A-Za-z]*UsageDescription)$' | sort -u > "$FUORI/permessi.txt"
    dico "Pronta: $(du -sh "$PROG" | cut -f1) sul telefono, da scaricare circa $(( $(zip -qr - "$PROG" | wc -c) / 1048576 )) MB"
}
if [ "$MODO" = definitiva ]; then
    TUTTO=0
    pesa || TUTTO=1
    if definitiva "il finto iPhone" "platform=iOS Simulator,id=$TEL" iphonesimulator; then
        bash ./gradlew --stop > /dev/null 2>&1
        accendi "$TEL"
        xcrun simctl install "$TEL" "$LAVORO/Build/Products/Release-iphonesimulator/Viaggia.app"
        xcrun simctl privacy "$TEL" grant location "$APP"
        xcrun simctl launch "$TEL" "$APP" -AppleLanguages "(it)" -AppleLocale it_IT > "$FUORI/apertura.txt" 2>&1
        for s in 3 12; do sleep "$s"; xcrun simctl io "$TEL" screenshot --type=jpeg "$FUORI/definitiva-$s.jpg" > /dev/null 2>&1; done
        if xcrun simctl spawn "$TEL" launchctl list | grep -q "$APP"; then dico "Si apre e resta aperta"; else dico "Si è CHIUSA da sola"; TUTTO=1; fi
        registro "$TEL" 5m > "$FUORI/telefono.log"
    else TUTTO=1; fi
    dico "Finito"
    exit "$TUTTO"
fi

# ---------------- costruzione
costruisci() {
    xcodebuild build-for-testing "${COSE[@]}" -destination "platform=iOS Simulator,id=$TEL" COMPILER_INDEX_STORE_ENABLE=NO "$@" 2>&1 | tee "$FUORI/costruzione.log" | grep -E --line-buffered '^(\*\*|> Task|e: |w: .*deprecat|FAILURE|BUILD)|error:|Undefined symbol'
    return "${PIPESTATUS[0]}"
}
dico "Costruisco l'app"
costruisci
ESITO=$?
# Senza account Apple il permesso di iCloud può essere rifiutato: si ritenta senza, e quella pagina qui non si prova.
if [ "$ESITO" -ne 0 ] && grep -qE 'require signing|requires a development team|requires a provisioning profile' "$FUORI/costruzione.log"; then
    dico "Il permesso di iCloud vuole una firma vera: costruisco senza"
    costruisci CODE_SIGN_ENTITLEMENTS=
    ESITO=$?
fi
if [ "$ESITO" -ne 0 ]; then
    dico "L'app NON si costruisce. I primi errori:"
    grep -E 'error:|^e: |What went wrong|Undefined symbol|ld: |^Inside: |^Caused by' "$FUORI/costruzione.log" | sort -u | cut -c1-600 | head -n 60 | tee -a "$FUORI/esito.txt"
    exit 1
fi
PROG="$LAVORO/Build/Products/Debug-iphonesimulator/Viaggia.app"
{ du -sh "$PROG"; ls -la "$PROG"; ls "$PROG/dati"; plutil -p "$PROG/Info.plist"; codesign -d --entitlements - "$PROG"; } > "$FUORI/app.txt" 2>&1
dico "Costruita: $(du -sh "$PROG" | cut -f1)"
# Il finto iPhone ha bisogno della memoria che usa chi costruisce.
bash ./gradlew --stop > /dev/null 2>&1

# ---------------- giro tra le pagine
# $1 il codice del telefono, $2 la cartella delle foto, $3 "si" per il giro breve.
giro() {
    local dove="$FUORI/$2" esito
    mkdir -p "$dove"
    cp prova/dati/viaggio.json prova/dati/luogo.viaggio "$dove/"
    [ -f prova/dati/invito.viaggio ] && cp prova/dati/invito.viaggio "$dove/"
    accendi "$1"
    export TEST_RUNNER_GIRO_VETRINA=no TEST_RUNNER_GIRO_STANZA="${STANZA:-}"
    if [ "$MODO" = apple ] || [ "$MODO" = ritocco ]; then
        # Le foto per l'App Store: un viaggio inventato più ricco, a Covent Garden, con l'ora e il segnale delle foto di Apple.
        export TEST_RUNNER_GIRO_VETRINA=si
        [ "$MODO" = ritocco ] && export TEST_RUNNER_GIRO_VETRINA=ritocco
        cp prova/dati/vetrina.json "$dove/viaggio.json"
        xcrun simctl location "$1" set 51.5119,-0.1236
        xcrun simctl status_bar "$1" override --time 9:41 --dataNetwork wifi --wifiMode active --wifiBars 3 --cellularMode active --cellularBars 4 --batteryState charged --batteryLevel 100
    fi
    xcrun simctl install "$1" "$PROG"
    xcrun simctl privacy "$1" grant location "$APP"
    xcrun simctl addmedia "$1" prova/dati/biglietto.png
    export TEST_RUNNER_GIRO="$dove" TEST_RUNNER_GIRO_BREVE="$3"
    entro 1260 xcodebuild test-without-building "${COSE[@]}" -destination "platform=iOS Simulator,id=$1" -parallel-testing-enabled NO -resultBundlePath "$LAVORO/$2.xcresult" > "$dove/xcodebuild.log" 2>&1
    esito=$?
    if [ "$MODO" = ritocco ]; then registro "$1" 3m > "$dove/telefono.log"; else registro "$1" 20m > "$dove/telefono.log"; fi
    dico "Giro $2: $(ls "$dove/foto" 2> /dev/null | wc -l | tr -d ' ') foto, esito $esito"
    if [ -s "$dove/guai.txt" ]; then sed 's/^/    /' "$dove/guai.txt" | tee -a "$FUORI/esito.txt"; echo >> "$FUORI/esito.txt"; fi
    if [ -s "$dove/errori.txt" ]; then dico "Un errore ha chiuso l'app:"; head -n 40 "$dove/errori.txt" | tee -a "$FUORI/esito.txt"; fi
    # Il volo che il giro ha salvato, riletto dal calendario del telefono. Gli orari sono quelli di Greenwich, come a Londra d'inverno.
    find "$HOME/Library/Developer/CoreSimulator/Devices/$1/data" -iname '*calendar*.sqlite*' > "$dove/calendario-dove.txt" 2> /dev/null
    grep '/Calendar\.sqlitedb$' "$dove/calendario-dove.txt" | while read -r db; do
        sqlite3 -separator ' | ' "$db" "select summary, datetime(start_date + 978307200, 'unixepoch'), datetime(end_date + 978307200, 'unixepoch') from CalendarItem where summary like '%VM215%'"
    done > "$dove/calendario.txt" 2>&1
    if [ -s "$dove/calendario.txt" ]; then dico "Nel calendario: $(tr '\n' ' ' < "$dove/calendario.txt" | cut -c1-300)"; else dico "Nel calendario il volo non si trova"; fi
    # Se il giro non è nemmeno partito, il motivo è qui.
    if ! ls "$dove/foto"/*.jpg > /dev/null 2>&1; then grep -E 'error|Error|fail' "$dove/xcodebuild.log" | sort -u | head -n 30 | tee -a "$FUORI/esito.txt"; fi
}
dico "Giro sull'iPhone"
giro "$TEL" iphone "$VELOCE"
# Se l'app non resta aperta il resto consumerebbe minuti per niente. La prova veloce finisce qui in ogni caso.
if ! ls "$FUORI/iphone/foto"/*.jpg > /dev/null 2>&1 || grep -q 'chiusa durante Oggi' "$FUORI/iphone/guai.txt" 2> /dev/null; then dico "L'app non resta aperta: mi fermo qui"; exit 1; fi
if [ "$MODO" = veloce ]; then dico "Finita la prova veloce"; exit 0; fi
if [ "$MODO" = ritocco ]; then dico "Finito il ritocco"; exit 0; fi

# ---------------- prove della logica, dentro lo stesso finto iPhone già acceso
if [ "$MODO" = completa ] && [ -d prova/src ]; then
dico "Prove della logica"
entro 1500 bash ./gradlew :prova:iosSimulatorArm64Test -Pfinto="$TEL" --console=plain > "$FUORI/prove.log" 2>&1
mkdir -p "$FUORI/prove"
cp prova/build/test-results/iosSimulatorArm64Test/*.xml "$FUORI/prove/" 2> /dev/null
dico "Prove fatte e fallite: $(cat "$FUORI/prove"/*.xml 2> /dev/null | grep -o '<testsuite [^>]*>' | sed -E 's/.* tests="([0-9]+)".* failures="([0-9]+)".*/\1 \2/' | awk '{ t += $1; f += $2 } END { print t + 0, f + 0 }')"
grep -E ' FAILED$|^e: |What went wrong' "$FUORI/prove.log" | sort -u | head -n 60 | tee -a "$FUORI/esito.txt"
bash ./gradlew --stop > /dev/null 2>&1
fi
xcrun simctl shutdown "$TEL"

# ---------------- le pagine principali su un iPad
# Le foto per l'App Store si fanno su quello da 13 pollici: è la misura che Apple chiede.
TAV=""
if [ "${IPAD:-si}" = si ]; then
    if [ "$MODO" = apple ]; then TAV=$(telefono "Viaggia iPad" "iPad Pro 13-inch (M5)" 2> /dev/null || telefono "Viaggia iPad" "iPad Pro 13-inch (M4)" 2> /dev/null || telefono "Viaggia iPad" "iPad Air 13-inch (M3)" 2> /dev/null); fi
    [ -n "$TAV" ] || TAV=$(telefono "Viaggia iPad" "iPad (A16)")
fi
if [ -n "$TAV" ]; then
    dico "Giro sull'iPad"
    giro "$TAV" ipad si
    xcrun simctl shutdown "$TAV"
fi

# ---------------- la versione per i telefoni veri, per ultima: se il tempo non basta, le foto ci sono già
if [ "$MODO" = apple ]; then
    if [ "$SECONDS" -gt "${ENTRO:-1200}" ]; then dico "La versione per i telefoni veri non la costruisco: i minuti gratis non basterebbero"; else pesa || { dico "Finito, con un errore"; exit 1; }; fi
fi

dico "Finito"
