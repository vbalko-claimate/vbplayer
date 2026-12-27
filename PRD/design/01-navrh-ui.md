# Návrh rozhraní

Výchozím bodem je appka OpenSosacTV, ze které VBPlayer přebírá rozložení. Má dobrý základ: lištu vlevo, řady s velkým náhledem a čistý vzhled. Neměnil bych značku ani rozložení. Měnil bych **chování**: kam jde fokus, co dělá Zpět, jak se posouvá video a co se stane, když něco vypadne.

Vycházím z větve `main`, revize `533f92e`. Současný stav jsem posuzoval čtením kódu, appku jsem na televizi nespouštěl.

## Co dnes na ovladači nejvíc bolí

Seřazeno podle dopadu na diváka. Prvních pět bych opravil i bez zbytku návrhu.

| Problém | Co se děje | Kde |
|---|---|---|
| Posun videa funguje jen napoprvé | První šipka posune o 10 s a zobrazí ovládání. Tím fokus skočí na tlačítko Přehrát, takže druhá šipka už jen přejde na vedlejší tlačítko. Na časovou osu se dostat nedá vůbec. | [Player.kt:267](src:ui/Player.kt#L267), [215](src:ui/Player.kt#L215) |
| Bez internetu je Domů prázdné | Chyby se mění na prázdné seznamy a prázdné řady se zahodí. Divák uvidí černou plochu s lištou, bez vysvětlení a bez tlačítka. | [Repo.kt:173](src:data/Repo.kt#L173), [278](src:data/Repo.kt#L278) |
| Výpadek vypadá jako „nic tu není“ | Hledání při chybě sítě napíše „Nic nenalezeno“, Můj seznam „Zatím tu nic není“. | [Lists.kt:214](src:ui/Lists.kt#L214), [326](src:ui/Lists.kt#L326) |
| Video hraje dál po stisku Domů | Přehrávač nereaguje na odchod z aplikace. Google požaduje, aby se video pozastavilo (TV-NP). | [Player.kt:184](src:ui/Player.kt#L184) |
| Heslo se píše ovladačem | Kodi verze už přihlášení telefonem má, Android TV ne. | [Profile.kt:83](src:ui/Profile.kt#L83) |
| Písmo je malé a málo kontrastní | Texty mají 10 až 13 sp. Nejslabší šedá má kontrast jen 3,1 : 1, minimum pro běžný text je 4,5 : 1. | [Theme.kt:46](src:ui/Theme.kt#L46), [21](src:ui/Theme.kt#L21) |
| V mřížce není vidět, co je vybrané | Jakmile se načte plakát, překryje název. Fokus nic dalšího neukáže. | [Lists.kt:135](src:ui/Lists.kt#L135) |
| K podobným titulům se jde přes všechny díly | Díly jsou pod sebou. U série s 24 díly je to 26 stisků. | [Detail.kt:181](src:ui/Detail.kt#L181) |
| Odchod z aplikace se potvrzuje | Google to výslovně nedoporučuje: Zpět nemá končit dotazem. | [Root.kt:141](src:ui/Root.kt#L141) |
| Nastavení se přepíná naslepo | OK přeskočí na další hodnotu, ostatní možnosti nejsou vidět. | [Profile.kt:123](src:ui/Profile.kt#L123) |
| Sbalená lišta je blízko kraje | Začíná 30 dp od kraje, doporučená bezpečná zóna je 48 dp. | [Root.kt:228](src:ui/Root.kt#L228) |

Potvrzení odchodu přibylo v posledním commitu, takže to nejspíš byl záměr. Pokud chrání před nechtěným odchodem, stejnou službu udělá Zpět na lištu: z obsahu se odchází na dva stisky, ne na jeden.

## Šest zásad, ze kterých plyne zbytek

1. **Obrazovka je sloupec zón.** Nahoru a dolů se mění zóna, vlevo a vpravo položka. Divák se to naučí jednou a platí to všude.
2. **Fokus je vždy vidět a nikdy nezmizí.** Když prvek pod fokusem zanikne, fokus přejde na nejbližší smysluplný. Po návratu je přesně tam, kde byl.
3. **Fokus ukazuje, OK koná.** Samotný pohyb nikdy nesahá na síť ani nic nezmění. Výjimkou je přepnutí série, protože její díly už jsou v paměti.
4. **Zpět je vždy o krok blíž ven.** Nic nepřepíná, na nic se neptá a při opakování vždy skončí na ploše Google TV.
5. **Jedno OK a hraje.** Každý detail začíná fokusem na akci, kterou divák nejspíš chce.
6. **Chyba není prázdno.** Appka řekne, co se stalo, a nabídne jednu akci. Výpadek jedné řady neshodí ostatní.

## Kolik stisků to ušetří

Současné hodnoty jsou odvozené z kódu, nové změřené v prototypu.

<!-- fig:presses -->

Poctivě: změna jazyka v nastavení se o dva stisky prodlouží (ze dvou na čtyři). Divák za to vidí všechny možnosti a ví, co vybral. Je to jediné místo, kde vyměňuji rychlost za jistotu.

## Obrazovky

### Domů

![Domů](img/domu.jpg)

Nahoře je popis vybraného titulu, pod ním řady. Aktivní řada stojí vždy na stejném místě a obsah pod ní projíždí, takže oči zůstávají v klidu. Vykukuje začátek další řady, aby bylo jasné, že je kam jít dolů.

- **První řada je Pokračovat ve sledování**, filmy i seriály dohromady podle posledního sledování. Dnes jsou to dvě řady a divák musí vědět, do které titul patří.
- OK na široké kartě rovnou přehrává (karta ukazuje symbol přehrání), OK na plakátu otevře detail.
- Každá řada se načítá samostatně. Pořadí je pevné od první chvíle, takže se obsah pod fokusem nikdy nepohne.

### Filmy a Seriály

![Filmy](img/filmy.jpg)

Šest plakátů vedle sebe, filtry nahoře, název a hodnocení vybraného titulu dole na pevném místě.

- Žánry se přesunuly z dvacetičlenné řady do panelu s mřížkou. Nejvzdálenější žánr je na 9 stisků místo 20.
- Výchozí je Nově přidané. Řazení a filtr se kombinují: Pohádky jdou seřadit podle hodnocení.
- **Procházení podle písmen patří sem**, ne do Hledání. Je to způsob procházení katalogu, stejně jako rok.
- Zpět z hloubky mřížky vrátí nejdřív na filtry, až potom na lištu. Jinak by se divák k filtrům vracel přes desítky řádků.

### Hledání

![Hledání](img/hledat.jpg)

Klávesnice je součástí obrazovky a výsledky jsou celou dobu vidět vedle ní. Systémová klávesnice by je překryla.

- Hlas je první volba. Na Google TV ho jde spustit systémovým rozpoznáváním řeči.
- Klávesnice nemá diakritiku, protože ji hledání nepotřebuje: „udoli“ najde Údolí mlhy.
- Prázdné hledání ukazuje nově přidané seriály, ne prázdnou plochu.

### Detail filmu a seriálu

![Detail seriálu](img/detail.jpg)

Hlavní tlačítko přesně říká, co se stane: „Pokračovat 2. sérii, 4. díl“, u filmu „Přehrát“. Divák není překvapený až po minutě.

Díly jsou vodorovně, popis vybraného dílu je pod nimi. Podobné tituly jsou tak vždy nejvýš tři stisky pod hlavním tlačítkem, i když má série 24 dílů.

### Přehrávač

![Přehrávač](img/prehravac.jpg)

Fokus je na časové ose a zůstává tam. To je celá oprava posouvání.

| Tlačítko | Ovládání skryté | Fokus na ose |
|---|---|---|
| OK | pozastaví a ukáže ovládání | pozastaví nebo pustí |
| ← → | posun o 10 s | posun o 10 s, znovu a znovu |
| ← → podržet | posun zrychluje: 10, 30, 60 s, nejvýš jeden krok za 120 ms | totéž, video skočí až po puštění |
| ↑ | jen ukáže informace | nic |
| ↓ | jen ukáže informace | přejde na tlačítka |
| Zpět | odejde z přehrávače | zruší rozdělaný posun, pak schová ovládání |

- Samostatné tlačítko přehrání chybí záměrně, tuhle práci dělá OK a multimediální tlačítko.
- Stisky se sčítají a přehrávač skočí jednou, 0,6 s po posledním. Šest stisků neznamená šest načítání.
- Další díl se nabídne při závěrečných titulcích. Po třech dílech bez zásahu se appka zeptá „Ještě se díváte?“.

### Nastavení

![Nastavení](img/nastaveni.jpg)

OK otevře panel se všemi možnostmi a krátkým vysvětlením, co která znamená. Aplikace se spustí rovnou na Domů, žádný server se nehledá ani nepáruje. Nastavení, historie a oblíbené zůstávají jen v této televizi. Pod přehráváním je účet ke zdroji a mazání dat; smazání historie se potvrzuje.

### Účet ke zdroji

![Přihlášení](img/prihlaseni.jpg)

Účet je nepovinný a aplikace se na něj při startu neptá. Když ho titul potřebuje, tlačítko u hlášky vede rovnou na přihlášení a po něm se titul sám pustí. V aplikaci píše systémová klávesnice, do které jde psát i z telefonu; v prototypu ji zastupuje jednoduchá náhrada.

### Možnosti po podržení OK

![Možnosti](img/moznosti.jpg)

Podržení OK na kartě nabídne přehrání od začátku, Chci vidět nebo odebrání z historie, i u dokoukaných. Je to zkratka, ne jediná cesta. Výjimkou je odebrání z historie, které jinde není, a proto ho appka má jednou připomenout nápovědou.

### Když něco nejde

![Bez internetu](img/offline.jpg)

| Situace | Co divák vidí |
|---|---|
| Načítání do 300 ms | nic, jen se to nehýbe |
| Delší načítání | obrys karet ve skutečné velikosti |
| Výpadek jedné řady | tlačítko pro opakování přímo v řadě |
| Bez internetu | celá obrazovka s vysvětlením a jednou akcí |
| Zdroj je nedostupný | totéž, ale jiný důvod; poslední známá data z cache zůstanou |
| Titul vyžaduje přihlášení | výzva k přihlášení ke zdroji, titul zůstane otevřený |
| Video nejde přehrát | důvod a „Zkusit znovu“, ne jen „Zpět“ |
| Zdroj odmítl přístup | titul zůstane otevřený, hláška zkontrolovat účet ke zdroji |

## Co jsem zvažoval a zamítl

- **Záložky nahoře místo lišty.** Fungují, ale lišta už v appce je, diváci ji znají a svisle se do ní vejde všech šest cílů.
- **Přepínání obrazovek pouhým fokusem na liště.** Každé projetí lišty by spustilo několik dotazů na síť.
- **Video ukázka na pozadí Domů.** Zdroj ukázky nedodává a na slabých boxech by brzdila posun.
- **Světlý vzhled.** Televize se sleduje v šeru, bílá plocha oslňuje.

## Pořadí prací

1. **Opravy bez přestavby:** posun videa, pozastavení při odchodu, odlišení chyby od prázdna, zrušení potvrzení odchodu, písmo a kontrast.
2. **Přímý backend v aplikaci:** modul s kontraktem a adaptér na zdroj přímo v televizi. Divák nic nepozná.
3. **Nové obrazovky nad kontraktem:** Domů, Filmy a Seriály, detail, přehrávač.
4. **Pohodlí:** volitelný účet ke zdroji, hlas, možnosti po podržení OK.
5. **Napojení na Google TV:** řada Pokračovat ve sledování na ploše a ovládání médií hlasem (`MediaSession`). Profily z webové verze.

## Co ještě nevíme

- Zda zdroj někdy pošle začátek závěrečných titulků. Bez něj se další díl nabídne 30 s před koncem.
- Jak plynulé bude vše na nejlevnějších boxech. Prototyp v prohlížeči to neukáže.
- Jak si s návrhem poradí skuteční diváci. Doporučuji pět lidí, jejich vlastní televizi a tyto úkoly: pokračuj v seriálu, vrať se o minutu, najdi pohádku, přidej film na seznam, spáruj televizi.

## Zdroje

Pravidla jsem ověřil 27. 12. 2026 v dokumentaci Google:
[kvalita TV aplikací](https://developer.android.com/docs/quality-guidelines/tv-app-quality),
[navigace a tlačítko Zpět](https://developer.android.com/design/ui/tv/guides/foundations/navigation-on-tv),
[rozvržení](https://developer.android.com/design/ui/tv/guides/styles/layouts),
[fokus](https://developer.android.com/design/ui/tv/guides/styles/focus-system),
[ovládání přehrávače](https://developer.android.com/training/tv/playback/controls),
[lišta](https://developer.android.com/design/ui/tv/guides/components/navigation-drawer),
[Pokračovat ve sledování na ploše](https://developer.android.com/training/tv/discovery/watch-next-add-programs).
