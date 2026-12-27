# VBPlayer na televizi: návrh rozhraní a kontrakt

- `index.html` – vše na jedné stránce: živý prototyp, návrh, příručka, kontrakt
- `01-navrh-ui.md`, `02-designova-prirucka.md`, `03-kontrakt.md` – zdrojové texty
- `04-zmeny-ui-kontraktu.md` – záznam schválených změn kontraktu a jejich důvodů (implementováno)
- `contract/TvBackend.kt` – kontrakt v Kotlinu, balíček `app.vbplayer.contract` (odkaz na soubor v `tv/contract`)
- `contract/contract-tests.mjs` – pravidla kontraktu, spouští se proti ukázkovému backendu
- `prototype/index.html` – samotný prototyp; výběr situací obsahuje i první spuštění, odpojení a výpadky

Testy: `bash tools/test.sh` (potřebuje Node a Google Chrome).
Po úpravě textů: `node tools/build.mjs` znovu sestaví `index.html`.
