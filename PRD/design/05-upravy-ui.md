# Úpravy rozhraní podle konkurence

Stav: návrh ke schválení, 27. 12. 2026. Vychází ze spuštěné aplikace a z porovnání s jinými aplikacemi pro televizi. Obrázky jsou náhledy s ukázkovými daty, ne hotová aplikace.

![Přehled návrhu](img/navrh2-prehled.jpg)

## Co dělají ostatní

| Aplikace | Navigace | Domů | OK na titulu | Přehrávač |
|---|---|---|---|---|
| Stremio | úzká lišta ikon vlevo | velký obrázek, popis, plakáty bez názvů | detail | lišta s titulky, rychlostí a měřítkem (snímek je z mobilu) |
| Nuvio | lišta vlevo, jiné rozvržení nahoře | obrázek přes celou plochu | detail s tlačítkem Přehrát | neověřeno |
| Wholphin (Jellyfin) | lišta vlevo | velký obrázek, „Pokračovat“ první | detail, u seriálu série a díly | čas konce, titulky, zvuk, další díl, posun šipkami |
| Plex | v srpnu 2026 vrátil levou lištu po kritice horní | velký obrázek | detail | neověřeno |
| Netflix | nahoře, Zpět vede do nabídky | velké dlaždice s popisem, část diváků kritizuje, že vidí málo titulů | neověřeno | neověřeno |
| Google TV | nahoře, jen 3 záložky | obrázek přes celou plochu | – | – |

Pravidla Android TV pro přehrávání: OK pozastaví, vlevo a vpravo posouvá, nahoru a dolů jen ukáže ovládání.

## Co je v aplikaci špatně

1. **Chybí detail.** OK na seriálu rovnou pustí díl na řadě, jiný díl vybrat nejde.
2. **Domů je černé.** Zdroj široké obrázky dodává (`backdropUrl`), rozhraní je nezobrazuje.
3. **Horní lišta bere výšku** a z obsahu zbude jedna řada.
4. **Název je na plakátu dvakrát,** jednou v obrázku a jednou přes něj.
5. **Bílá náhradní cívka** od zdroje svítí víc než skutečné plakáty.
6. **Filmy a Seriály:** po „Načíst další“ skočí výběr na první titul, po návratu z přehrávače seznam začíná znovu.
7. **Hledání:** klávesnice zabírá půl obrazovky, na výsledky zbude jeden řádek.
8. **Přehrávač** má tlačítka, která ovladač už umí (−10 s, +10 s, Zpět), a chybí mu titulky, zvuk, kvalita a další díl. „Maximalizovat“ ve skutečnosti ořízne okraje.

## Návrh

### Domů
![Domů](img/navrh2-domu.jpg)

- Úzká lišta ikon vlevo, popisky se ukážou při otevření.
- Obrázek vybraného titulu vpravo nahoře, plynule přechází do černé.
- Rozkoukané první, pod nimi vždy vidět začátek další řady.
- Plakáty bez překryvu. Název je nahoře u vybraného titulu, na kartě jen když plakát chybí.

### Detail
![Detail](img/navrh2-detail.jpg)

- OK na titulu otevře detail, výběr stojí na „Pokračovat“ nebo „Přehrát“. Film tedy stojí jeden stisk navíc.
- Z „Pokračovat ve sledování“ se dál hraje rovnou.
- Seriál má série a díly s náhledem a průběhem.

### Filmy a Seriály
![Filmy](img/navrh2-filmy.jpg)

- Žánr a řazení nahoře, název a hodnocení vybraného titulu v pruhu dole.
- Další stránka se načte sama, místo v seznamu se pamatuje.

### Přehrávač
![Přehrávač](img/navrh2-prehravac.jpg)

- Dole tenká osa a jen to, co ovladač neumí: titulky, zvuk a kvalita, další díl, od začátku.
- Vpravo nahoře čas a kdy film skončí.
- Šipky, OK a Zpět zůstávají. Šipka dolů přejde na tlačítka.
- Při posunu zmizí tlačítka a zůstane jen osa s časem.
- Měřítko obrazu patří do panelu „Zvuk a kvalita“ jako „Vyplnit obrazovku“.

### Hledání
Klávesnice vlevo, výsledky vpravo, jako v prototypu.

## Pořadí

1. Přehrávač: tlačítka, titulky, zvuk a kvalita, další díl.
2. Domů: lišta, obrázek na pozadí, čisté plakáty.
3. Detail se sériemi a díly.
4. Filmy, Seriály a Hledání.

## Stav

- Hotovo: přehrávač (titulky, zvuk a kvalita, další díl, od začátku, čas konce) a obrazovka účtu.
- Hotovo: Domů s lištou vlevo, obrázkem na pozadí a čistými plakáty. Náhradní obrázky zdroje se poznají podle toho, že je má tři a více titulů.
- Hotovo: Filmy a Seriály načítají další stránky samy. Místo v seznamu se pamatuje. Žánr, A–Z, rok a řazení se ukážou jen u zdroje, který je hlásí. Dole je pruh s popisem vybraného titulu.
- Hotovo: detail filmu a seriálu, výběr série a dílu, Chci vidět, odebrání z historie, podobné tituly. Z rozkoukaných se otevře podržením OK. Lišta v detailu není, ven vede Zpět na ovladači nebo viditelné tlačítko Zpět vlevo nahoře. Stejné tlačítko je i v přehrávači.
- Hotovo: ovládání myší, dotykem a klávesnicí na telefonu a Chromebooku. Rozvržení se zvětší nebo zmenší podle okna, telefon je vždy na šířku.
- Hotovo: díly jsou v mřížce po čtyřech, popis vybraného dílu je v pruhu dole.
- Hotovo: Hledání s klávesnicí vlevo a výsledky vpravo. Při psaní maže Zpět poslední písmeno. Vedle mezery je tlačítko „Hlasem“, když televize umí rozpoznat řeč.
- Hotovo: **další díl sám od sebe**. Nabídka se ukáže půl minuty před koncem, odpočítává do skutečného konce a teprve tam přepne, protože zdroje začátek titulků neuvádějí. Po třech dílech bez jediného stisku se zeptá „Ještě se díváte?“ a čeká. Vypíná se v Nastavení.
- Hotovo: **rychlost** 0,75× až 2×. Platí i pro další díl, u jiného titulu se vrátí na normální.
- Hotovo: **obraz při posunu**. Při podržení šipky nebo tažení po ose ukazuje přehrávač místo, kam divák míří. Samostatné náhledy by potřebovaly druhý dekodér, který malá televize nemá. Jednotlivé stisky dál skočí jednou, na konci.
- Hotovo: **z dílu na seriál**. Tlačítko Seriál v přehrávači otevře stránku seriálu s výběrem na dílu, který je na řadě. Zpět z ní vede tam, odkud divák díl pustil.
- Hotovo: **sekání videa**. Po třetím zadrhnutí během pěti minut nebo po 12 s čekání přehrávač řekne, že se video nestíhá načítat, a nabídne nejbližší nižší kvalitu ve stejném jazyce. Ta platí i pro další díl. Odmítnutí platí do konce titulu. Když nižší kvalita není, poradí zkontrolovat Wi-Fi a přihlášenému i předplatné. Jestli je pomalá síť, nebo zdroj, přehrávač nepozná.
- Hotovo: **nové díly**. Karta seriálu, který divák sleduje nebo má v Chci vidět, dostane štítek „Nový díl“. Dokoukaný seriál se s ním vrátí do Pokračovat ve sledování.
- Hotovo: **velikost a posun titulků** v panelu Titulky. Velikost platí všude, posun po 0,5 s jen pro spuštěný titul.
- Hotovo: **časovač vypnutí** v přehrávači pod Více: po tomto dílu, za 30, 60 nebo 90 minut. Na tlačítku je vidět, kolik zbývá.
- Hotovo: **záloha historie a Chci vidět** v Nastavení. Televize ukáže QR kód, v telefonu se záloha stáhne nebo nahraje zpátky. Stránka běží jen s otevřenou obrazovkou a na adrese s náhodným klíčem.
- Hotovo: **Nastavení pro diváka**: kvalita, jazyk zvuku, titulky, další díl, barva, řada na ploše televize a mazání dat. Adresy zdroje a aktualizací jsou pod Pokročilé.
- Hotovo: řada **Doporučeno pro vás** na konci Domů: nejlépe hodnocené z žánru, který má divák v historii a Chci vidět nejčastěji (aspoň dva tituly). Počítá se jen v televizi.
- Hotovo: **rozkoukané na domovské obrazovce televize** a ohlášení přehrávání systému (`MediaSession`). Google TV ji ukáže jen aplikacím, které Google schválil, na Chromecastu proto není a přepínač v Nastavení se tam neukazuje.
- Hotovo: **plynulost na Chromecastu HD**: přechody přes obrázek pozadí se připraví jednou předem, celá obrazovka má jen jednu vrstvu pozadí. Průhledné plochy přes velkou část obrazovky v každém snímku tam grafika nestíhá.
- Přihlášení: `VbAccount` v `:backend-sosac` ověří údaje přímo u Streamuj.tv (`POST /login`), teprve pak je šifrovaně uloží; tlačítko „Ověřit údaje“ je ověří bez uložení. Adresy API metadat a přehrávání jsou v sekci Nastavení předvyplněné a jdou změnit nebo vrátit na výchozí.
- Hotovo: vyhledávání podle žánru (i A–Z a roku) v sekci Filmy a Seriály; žánry se berou ze zdroje a jsou česky.
- Hotovo: samostatná sekce **Chci vidět** v levé liště pro tituly označené k pozdějšímu zhlédnutí.
- Hotovo: **Diagnostika** – rotační log v zařízení, lokální HTTP server s logem, MCP endpointem a OTA.
- Hotovo: **OTA přes GitHub Releases** – aplikace bere výchozí `update.json` z GitHub API posledního vydání (`releases/latest`), automaticky kontroluje jednou za 12 h (a při startu, pokud je čas), nebo ručně v Nastavení; když je nová verze, zeptá se dialogem „Nová verze VBPlayer“ s tlačítky Aktualizovat / Později. Instalaci vždy potvrdí uživatel na televizi. Vydání jde vytvořit tagem `vX.Y.Z` přes GitHub Actions nebo lokálně `tv/tools/ota-release.sh vX.Y.Z`; pro vývoj zůstává i push `tv/tools/ota-push.sh`.

## Zdroje

- [Android TV: ovládání přehrávání](https://developer.android.com/training/tv/playback/controls), [navigace](https://developer.android.com/design/ui/tv/guides/foundations/navigation-on-tv)
- [Netflix: nové rozhraní na TV](https://help.netflix.com/en/node/321880164349028), [kritika](https://www.techradar.com/streaming/netflix/as-netflix-users-rage-against-absolute-trash-ui-redesign-the-streaming-giant-claims-people-actually-like-it)
- [Plex vrací levou lištu](https://androidauthority.com/plex-brings-back-left-side-menu-3700033) (jen ze souhrnu vyhledávače, stránka se nenačetla)
- [Google TV: nová domovská obrazovka](https://9to5google.com/2025/11/13/google-tv-homescreen-redesign-2025/)
- [Wholphin](https://github.com/damontecres/Wholphin), [Nuvio](https://play.google.com/store/apps/details?id=com.nuvio.app), [Stremio](https://play.google.com/store/apps/details?id=com.stremio.one): snímky obrazovek
