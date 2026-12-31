# Dati, immagini e librerie di altri

La licenza in [LICENSE](LICENSE) vale per il codice. Quello che segue ha la sua.

## Dati e immagini dentro l'app

I percorsi partono da `app/app/src/main/`.

| Che cosa | Dove | Da dove viene | Licenza |
|---|---|---|---|
| Luoghi famosi | `resources/famosi.txt` | Wikidata (CC0), completato con OpenStreetMap | [ODbL 1.0](https://opendatacommons.org/licenses/odbl/1-0/), © i contributori di OpenStreetMap |
| Aeroporti | `resources/aeroporti.txt` | OurAirports (pubblico dominio), nomi italiani di Wikidata (CC0), fusi orari di [Open-Meteo](https://open-meteo.com/) (CC BY 4.0) | quelle indicate accanto |
| Confini delle regioni | `resources/regioni.bin` | Natural Earth, semplificati | pubblico dominio |
| Numeri di emergenza, ambasciate e consolati | `resources/emergenze.txt` | Wikidata, libphonenumber (Apache 2.0), siti ufficiali e Ministero degli Esteri, letti il 28/12/2026 | quelle indicate accanto |
| Frasi da mostrare | `resources/frasi.txt` | tradotte con l'intelligenza artificiale, non controllate da un traduttore | MPL 2.0 |
| Loghi delle compagnie | `assets/loghi/` | Wikimedia Commons, rimpiccioliti e ritagliati | per ognuno autore e licenza sono in `assets/loghi.txt` |
| Carattere Doto | `res/font/` | The Doto Project Authors | SIL Open Font License 1.1, testo in `assets/doto-licenza.txt` |

I loghi servono solo a riconoscere la compagnia di un volo. Sono marchi dei loro proprietari e l'app non è collegata a nessuna di loro. Quelli con licenza CC BY-SA restano con quella licenza anche rimpiccioliti.

I simboli di Google, Microsoft e Apple in `res/drawable/` sono marchi dei loro proprietari e indicano solo con quale account si entra.

In `famosi.txt` ci sono solo i nomi delle foto di Wikimedia Commons, non le foto. Ognuna ha il suo autore e la sua licenza: l'app porta alla pagina che li dice.

## Librerie

| Libreria | Licenza |
|---|---|
| Jetpack Compose e AndroidX, Compose Multiplatform | Apache 2.0 |
| Kotlin: coroutines, datetime, atomicfu | Apache 2.0 |
| OkHttp e Okio | Apache 2.0 |
| ZXing | Apache 2.0 |
| Haze | Apache 2.0 |
| MapLibre Native | BSD |
| org.json | pubblico dominio |
| Gradle Wrapper, i file `gradlew` e `gradle/wrapper` | Apache 2.0 |
| Google ML Kit, lettura del testo (solo Android) | non a codice aperto, ML Kit Terms of Service |
| Google Play services, accesso con Google (solo Android) | non a codice aperto, Android Software Development Kit License |

Le ultime due sono le sole parti chiuse. La prima legge gli screenshot dei biglietti sul telefono, la seconda serve a chi vuole ritrovare i viaggi con il suo account Google. Nella versione iPhone non ci sono: al loro posto lavorano le funzioni del telefono.
