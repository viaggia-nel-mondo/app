# Viaggia nel mondo

App gratuita per preparare un viaggio e seguirlo giorno per giorno, su Android e iPhone. Niente pubblicità, niente acquisti, nessun account obbligatorio.

- il programma di ogni giornata, con orari di apertura, pranzo e spostamenti
- i percorsi con i mezzi pubblici e l'ultimo mezzo per tornare in hotel
- biglietti e prenotazioni, letti dagli screenshot sul telefono
- spese divise, frasi da mostrare, numeri di emergenza
- lo stesso viaggio su due telefoni, cifrato

L'app è in italiano.

> **In English.** A free travel planner for Android and iPhone: day plans, public transport, tickets, shared expenses. No ads, no purchases, no analytics. Both versions are built from the same Kotlin sources. The code is licensed under the Mozilla Public License 2.0; bundled data, fonts and logos keep their own licences, listed in [FONTI.md](FONTI.md). Public transport routing and timetables come from [Transitous](https://transitous.org/) ([data sources](https://transitous.org/sources/)). The app itself is in Italian.

## Che cosa c'è qui

| Cartella | Contenuto |
|---|---|
| `app/` | l'app Android, in Kotlin con Jetpack Compose |
| `iphone/` | l'app per iPhone e iPad: usa gli stessi sorgenti di `app/` e rifà in `ponte/` i pezzi di Android che lì mancano |
| `insieme/` | le regole dello spazio online dove passano i viaggi condivisi |
| `.github/workflows/` | come i Mac di GitHub costruiscono e provano la versione iPhone |

## Costruirla

**Android.** Si apre la cartella `app` con Android Studio. Oppure, con Java 21 e l'SDK di Android già installati:

```
cd app
./gradlew :app:assembleDebug
```

**iPhone.** Servono un Mac con Xcode 26.4 e Java 21. Si apre `iphone/xcode/Viaggia.xcodeproj` e si preme Esegui. Senza un Mac, su GitHub: Actions, «Prova sul finto iPhone», Run workflow.

## Che cosa manca rispetto alle versioni degli store

Il codice dell'app è lo stesso, a parte qualche esempio riscritto. Restano fuori:

- la firma dell'app;
- la chiave che chiude le copie `.viaggio`. Qui ce n'è una di prova: le copie fatte con l'app degli store non si aprono con una costruita da questi sorgenti, e viceversa;
- il nome dello spazio online dei viaggi condivisi. Senza, quella funzione non compare; con la variabile d'ambiente `STANZA` si indica un proprio progetto Firebase, con le regole di `insieme/regole-firestore.txt`;
- le prove automatiche.

## Se ne fai una tua versione

Cambia il nome, l'icona, l'identificativo dell'app e l'indirizzo di contatto (`contact` in `app/gradle.properties` e in `iphone/app/build.gradle.kts`): i servizi gratuiti qui sotto devono poter scrivere a te. Leggi anche le loro condizioni. Transitous, per esempio, accetta solo app non commerciali e a codice aperto.

## Servizi usati

Orari e percorsi di [Transitous](https://transitous.org/) ([fonti](https://transitous.org/sources/)). Mappe e luoghi di [OpenStreetMap](https://www.openstreetmap.org/copyright), con OpenFreeMap, OpenMapTiles, Photon e gli archivi Overpass di private.coffee e dresel.systems. Poi Wikidata, Wikipedia e Wikimedia Commons, Open-Meteo per il meteo, l'ente cartografico giapponese (GSI) e zipcloud per gli indirizzi in Giappone, exchangerate.fun e Frankfurter per i cambi, adsb.lol e adsb.fi per i voli in diretta.

Che cosa riceve ognuno è scritto nell'app, alla pagina «Privacy e dati» (`app/app/src/main/java/it/viaggio/giappone/ui/Privacy.kt`).

## Come è fatta

Il codice è scritto con l'aiuto dell'intelligenza artificiale. Anche le traduzioni delle frasi da mostrare: non le ha controllate un traduttore.

## Licenza

Il codice è pubblicato con la Mozilla Public License 2.0: il testo è in [LICENSE](LICENSE).

> This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.

Copyright 2026 gli autori di Viaggia nel mondo.

La licenza non dà diritti sul nome «Viaggia nel mondo» e sul logo come segni dell'app: una versione modificata deve avere un altro nome e un'altra icona. I dati, il carattere e i loghi delle compagnie presi da altri hanno la loro licenza, scritta in [FONTI.md](FONTI.md).

## Scriverci

infoviaggianelmondo@gmail.com
