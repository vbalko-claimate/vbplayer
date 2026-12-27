# Designová příručka

Závazná pravidla pro každou obrazovku. Rozměry jsou v dp na plátně 960 × 540, písmo v sp. Prototyp používá stejné hodnoty.

## Plátno a mřížka

<!-- fig:canvas -->

| Hodnota | Velikost | Proč |
|---|---|---|
| Bezpečná zóna | 48 vlevo a vpravo, 27 nahoře a dole | doporučení Google, starší televize obraz ořezávají |
| Sbalená lišta | 48 až 92 | ikony jsou celé uvnitř bezpečné zóny |
| Začátek obsahu | 112 | stejná svislice na všech obrazovkách s lištou i v detailu |
| Šířka obsahu | 800 | přesně 6 plakátů, nebo 3 široké karty |
| Plakát | 120 × 180 | 6 × 120 + 5 × 16 = 800 |
| Široká karta | 256 × 144 | 3 × 256 + 2 × 16 = 800 |
| Mezera mezi kartami | 16, mezi řádky mřížky 20 | místo pro zvětšení a rámeček |

Pozadí jde vždy až do kraje. Řady smí vpravo pokračovat za okraj, tím naznačují pokračování. Vybraná karta je ale vždy celá v bezpečné zóně.

## Písmo

Geist, jako dnes. Pět velikostí, žádná jiná.

<!-- fig:type -->

**Pod 14 sp se nejde.** Na 55" televizi ze tří metrů má malé písmeno při 14 sp zorný úhel asi 11 úhlových minut, při dnešních 10 sp jen necelých 8. Hranice rozlišení zdravého oka je 5 minut, pohodlné čtení potřebuje zhruba dvojnásobek. Je to vlastní výpočet, ne měření s diváky.

- Verzálky nepoužívat, ani v nadpisech.
- Popis má nejvýš 3 řádky, název na kartě 2, název v detailu 2.
- Místo S02E04 psát „2. série, 4. díl“. Kód čtou fanoušci, větu všichni.

## Barvy

<!-- fig:colors -->

- **Oranžová nese význam**, nikdy text: průběh sledování a právě platná volba.
- **Bílá plocha znamená fokus.** Nic jiného ve scéně nesmí být bílá plocha. Jedinou výjimkou je QR kód.
- Zelená a žlutá patří jen hodnocení a vždy u nich stojí číslo, takže informaci nenese samotná barva.
- Text přes obrázek má vždy ztmavení. Ověřuje se na nejsvětlejším obrázku, ne na průměrném.

## Fokus

Fokus je kurzor televize. Každý druh prvku má jediný způsob zvýraznění.

<!-- fig:focus -->

- Rámeček odděluje od karty 3dp mezera v barvě pozadí. Bez ní bílý rámeček na světlém plakátu zmizí.
- Zvětšení nikdy neposouvá okolí. Prostor pro ně je v mezerách.
- **Platná volba a fokus jsou dvě různé věci** a musí jít poznat naráz: platná volba má oranžovou značku, fokus bílou plochu.
- Na obrazovce svítí vždy právě jeden prvek. Jedinou výjimkou je načítání videa, kdy funguje jen Zpět.

### Kam jde fokus

| Událost | Kam |
|---|---|
| Otevření Domů | první karta první řady |
| Otevření detailu | hlavní tlačítko přehrání |
| Otevření přehrávače | časová osa |
| Start aplikace | první karta na Domů |
| Přihlášení | pole Jméno |
| Otevření panelu | právě platná volba, jinak první položka |
| Otevření potvrzení | bezpečná volba (Zrušit) |
| Zavření panelu | prvek, který ho otevřel |
| Návrat Zpět | přesně ta karta, ze které se odešlo |
| Přechod mezi řadami | naposledy navštívená karta řady |
| Prvek pod fokusem zmizel | soused na stejné pozici, pak první zóna obrazovky, pak lišta |
| Dorazila nová data | nikam, fokus drží na stejném titulu |

### Pohyb

| Situace | Pravidlo |
|---|---|
| Svislý posun na Domů | aktivní řada je vždy na stejném místě |
| Vodorovný posun | vybraná karta stojí vlevo, na konci řady dojede k pravému kraji |
| Mřížka | posune se jen o tolik, aby byl celý řádek vidět |
| Konec řady | krátké poskočení o 5 dp, nikdy skok na začátek |
| Vlevo z první položky | otevře lištu |
| V panelu | fokus nesmí ven, končí se Zpět |

Zvýraznění trvá 140 ms, posun 200 ms. Popis nahoře se mění 140 ms po zastavení, aby při rychlém projíždění neblikal. Se zapnutým omezením animací se vše přepíná okamžitě.

## Tlačítka ovladače

Appka se musí dát celá ovládat šipkami, OK a Zpět. Ostatní tlačítka jsou zkratky.

| Tlačítko | Význam |
|---|---|
| Šipky | pohyb fokusu, při přehrávání posun |
| OK | hlavní akce, při přehrávání pozastavit a pustit |
| OK podržet (500 ms) | další možnosti titulu |
| Zpět | o krok blíž ven |
| Přehrát / pozastavit | funguje vždy, když je otevřený přehrávač |

### Co udělá Zpět

<!-- fig:back -->

Na obrazovce nikdy není tlačítko „Zpět“, má ho ovladač. „Zrušit“ patří jen vedle akce, která něco maže nebo mění.

## Komponenty

### Karta

Plakát pro filmy a seriály, široká karta pro rozkoukané a díly. V jedné řadě je vždy jen jeden druh.

- Rozkoukaný titul má pruh průběhu, dokoukaný díl značku. Titul v Chci vidět má záložku.
- Bez obrázku se na ploše `povrch 1` ukáže název. Nikdy ne rozbitý obrázek ani prázdné místo.
- Na kartě nejsou žádná vnořená tlačítka. Vše ostatní je pod podržením OK.

### Tlačítko

Výška 44, vždy text, ikona jen jako doplněk. Hlavní akce je vždy první vlevo. V řadě nejvýš čtyři.

### Panel

Vyjíždí zprava, šířka 372, pro mřížku 600. Používá se pro výběr z možností. Otevře se na platné volbě, OK vybere a zavře, Zpět zavře beze změny. Panel se nikdy neotevírá z panelu.

### Potvrzení

Jen pro nevratné akce, které mažou data (například smazání historie). Nadpis je otázka, tlačítko opakuje sloveso z otázky („Smazat“, ne „Ano“).

### Oznámení

Vpravo nahoře, 2,6 s, bez fokusu. Potvrzuje provedenou akci. Chyba, kterou má divák řešit, do oznámení nepatří.

## Texty

- Krátce, věcně a vykáním. Bez vykřičníků a bez technických kódů.
- Nejdřív co se stalo, potom co s tím. „Televize není připojená k internetu. Zkontrolujte Wi-Fi nebo kabel.“
- Tlačítko říká výsledek: „Pokračovat 2. sérii, 4. díl“, „Přehrát“, „Zkusit znovu“.
- Texty chyb vlastní rozhraní. Backend posílá jen kód.

Dnešní appka divákovi tyká. Vykání je můj návrh, protože na televizi se dívá celá rodina. Když zůstanete u tykání, nic dalšího to nezmění, jen musí být všude stejné.

## Přístupnost

- Každý prvek má popis pro TalkBack: název, díl, kolik zbývá. Dnes v kódu popisy obrázků ani prvků nejsou.
- Kontrast textu nejméně 4,5 : 1, rámečku fokusu 3 : 1.
- Titulky: 26 sp, bílé s obrysem, posunou se nad ovládání. Respektují systémové nastavení titulků.
- Ukazatel a dotykový ovladač musí umět totéž co šipky.

## Kontrola před vydáním

- [ ] Celá appka projde jen šipkami, OK a Zpět.
- [ ] Opakované Zpět odkudkoli skončí na ploše Google TV.
- [ ] Na obrazovce svítí vždy právě jeden prvek, i při načítání.
- [ ] Vybraný prvek je celý v bezpečné zóně.
- [ ] Šest stisků vpravo při přehrávání posune video o minutu.
- [ ] Odpojená síť nikde neukáže prázdno ani „nic nenalezeno“.
- [ ] Stisk Domů pozastaví video a uloží pozici.
- [ ] Žádný text pod 14 sp.
- [ ] Vše je čitelné ze tří metrů na skutečné televizi.
- [ ] Vyzkoušeno na nejslabším podporovaném zařízení.
