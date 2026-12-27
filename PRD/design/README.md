# VBPlayer na televizi: návrh rozhraní a kontrakt

- `index.html` – vše na jedné stránce: živý prototyp, návrh, příručka, kontrakt
- `01-navrh-ui.md`, `02-designova-prirucka.md`, `03-kontrakt.md` – zdrojové texty
- `04-zmeny-ui-kontraktu.md` – záznam změn kontraktu a jejich důvodů (přímý režim, implementováno)
- `contract/TvBackend.kt` – kontrakt v Kotlinu, balíček `app.vbplayer.contract` (odkazuje na `tv/contract`)
- `contract/contract-tests.mjs` – pravidla kontraktu, spouští se proti ukázkovému backendu
- `prototype/index.html` – samotný prototyp bez serveru a párování

Testy: `bash tools/test.sh` (potřebuje Node a Google Chrome).
Po úpravě textů: `node tools/build.mjs` znovu sestaví `index.html`.
