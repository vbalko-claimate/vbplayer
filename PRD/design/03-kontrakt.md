# Kontrakt mezi rozhraním a backendem

Rozhraní zná jen sadu rozhraní v Kotlinu a jejich datové typy. Neví, jestli za nimi je přímé volání zdroje, nebo testovací data. Prototyp nahoře to dokazuje: běží nad falešným backendem se stejným kontraktem.

<!-- fig:layers -->

## Kde kontrakt leží

Aplikace v Chromecastu s Google TV mluví přímo se zdrojem – žádný domácí server mezi nimi není. Jsou to dvě hranice uvnitř aplikace a každá má svůj kontrakt:

| Hranice | Kontrakt | Kdo ho plní |
|---|---|---|
| rozhraní a data v televizi | `TvBackend.kt`, tento dokument | `:backend-direct` |
| obecný backend a zdroj | kontrakt adaptéru 1.4 (`ContentAdapter`) | `:backend-sosac` |

Výměna zdroje proto nezmění obrazovky, historii ani nastavení, jen modul zdroje a jeho výběr v `:app`. Hlídá to `contract/separation-tests.mjs`. Důvody jednotlivých voleb jsou v [záznamu změn](04-zmeny-ui-kontraktu.md).

## Moduly

| Modul | Obsah | Smí záviset na |
|---|---|---|
| `:contract` | rozhraní a typy, čistý Kotlin | jen `kotlinx-coroutines-core` |
| `:tv-ui` | Compose, přehrávač, texty | `:contract` |
| `:backend-direct` | místní data, mezipaměť, účet, výběr zvuku a kvality, překlad chyb | `:contract` |
| `:backend-sosac` | jen znalost zdroje: adaptér, který `:backend-direct` volá | `:backend-direct` |
| `:backend-fake` | ukázkový adaptér pro vývoj a testy, používá stejný `:backend-direct` jako skutečný zdroj | `:backend-direct` |
| `:app` | jediné místo, kde se vybírá backend | vše |

Hranici hlídá překladač: `:tv-ui` nemá žádný backend v závislostech, takže jeho třídy nejdou importovat.

## Pět portů

| Port | K čemu je | Nejdůležitější záruka |
|---|---|---|
| `CatalogPort` | Domů, procházení, hledání, detail | první emise Domů obsahuje všechny řady v konečném pořadí |
| `LibraryPort` | rozkoukané, chci vidět, dokoukané, odebrání z historie | zápis nastavuje cílový stav, opakování neškodí |
| `PlaybackPort` | otevření, varianty, hlášení pozice | session obsahuje vše, přehrávač nic nedotahuje |
| `SessionPort` | volitelný účet ke zdroji, odhlášení | údaje zůstávají jen v zařízení a nikdy se nelogují |
| `PreferencesPort` | kvalita, jazyk, titulky | změna se hned projeví ve `StateFlow` |

## Pravidla

1. **Chyba je hodnota.** Metody nevyhazují výjimky, vracejí `Outcome.Failed` s kódem z uzavřeného seznamu.
2. **Prázdno a chyba jsou různé výsledky.** Hledání bez shody je `Ok([])`, výpadek je `Failed`.
3. **Identifikátory jsou neprůhledné.** Rozhraní je neskládá ani nečte.
4. **O významu rozhoduje backend.** Co je rozkoukané, dokoukané nebo další na řadě, přijde hotové v `Progress` a `primaryPlay`.
5. **O podobě rozhoduje rozhraní.** Kontrakt neobsahuje barvy, ikony ani texty chyb.
6. **Co backend neumí, to přizná.** Přes `Capability`, a rozhraní prvek vůbec nezobrazí.
7. **Tajemství zůstávají za hranicí.** `diagnostic` nesmí obsahovat údaje ke zdroji, tokeny ani celou adresu streamu.

Přihlašovací údaje ke zdroji se ukládají šifrovaně přes Android Keystore a mimo zálohu (`allowBackup=false`). Historie, oblíbené a pozice jsou jen lokálně v zařízení; mezi televizemi se nesdílejí.

## Zdroj a účet

- Aplikace mluví přímo s JSON API zdroje a s resolvem přehrávání. Žádný domácí server ani párování telefonem neexistuje.
- Bez účtu funguje veřejný katalog a volně dostupné streamy; účet ke zdroji je volitelný pro obsah, který ho vyžaduje (`AUTH_REQUIRED`).
- `SessionState` je `Guest` nebo `SignedIn(displayName)`. Špatné údaje vrátí `AUTH_FAILED`, odmítnutý účet `SOURCE_DENIED`.
- Skončené předplatné hlásí adaptér jako `SUBSCRIPTION_EXPIRED`, rozhraní dostane `SUBSCRIPTION_ENDED`. Musí ho rozlišit od špatného hesla i od výpadku. Když to zdroj nepozná, přehrávač přihlášenému divákovi předplatné aspoň připomene.
- Výzva `AUTH_REQUIRED` vede rovnou na přihlášení a po něm se akce sama zopakuje. Účet jde spravovat i z Nastavení.
- Knihovna (`LibraryPort`) a odhlášení fungují i bez sítě a při výpadku zdroje. Domů bez sítě ukáže důvod, Můj seznam jde otevřít dál.
- `backup` a `restore` přenášejí historii, pokračování a Chci vidět jako text. Obnovení nic nesmaže, u stejného titulu platí novější záznam. Cizí soubor vrátí `UNSUPPORTED`. Účet ani nastavení v záloze nejsou.
- `TitleCard.newEpisode` hlásí, že sledovanému seriálu přibyl díl. Zjišťuje se nejvýš jednou za půl dne a zmizí, jakmile divák seriál otevře nebo pustí.
- `clearHistory` nechá Chci vidět, `clearCache` se knihovny netýká.
- Historie, oblíbené, nastavení a cache jsou lokální. Po odinstalování nebo vymazání dat aplikace zmizí.

## Chyby

| Kód | Zkusit znovu | Co udělá rozhraní |
|---|---|---|
| `OFFLINE` | ano | stavová obrazovka, po návratu sítě obnoví samo |
| `TIMEOUT` | ano | chyba v místě, kde vznikla |
| `SERVICE_DOWN` | ano | zdroj je dole; poslední známá data z cache zůstanou |
| `RATE_LIMITED` | ano | vysvětlí; nejdřív za `retryAfterMs` |
| `AUTH_REQUIRED` | ne | vyzve k přihlášení ke zdroji a vrátí se zpět |
| `AUTH_FAILED` | ne | zpráva u přihlášení, údaje se dají opravit |
| `SOURCE_DENIED` | ne | vysvětlí, že zdroj odmítl účet |
| `SUBSCRIPTION_ENDED` | ne | řekne, že skončilo předplatné, a pošle na web zdroje |
| `NOT_FOUND`, `NO_STREAM` | ne | vysvětlí a nechá ostatní obsah funkční |
| `UNSUPPORTED` | ne | nemá nastat, prvek měl být skrytý |
| `INTERNAL` | ano | obecná zpráva, zápis do logu |

„Zkusit znovu“ u `NO_STREAM` divák dostane také, ale rozhraní nic neopakuje samo.

## Katalog a schopnosti

`BrowseQuery` má nezávislý filtr (vše, žánr, písmeno, rok) a řazení. Výchozí je Nově přidané, každé řazení má pevný směr. Nehodnocené tituly jsou v Nejlépe hodnocených poslední.

`Capability` kombinuje lokální schopnosti aplikace (`WATCHLIST`, `WATCH_PROGRESS`, `PROFILES`, `CREDITS_MARKER`) a schopnosti adaptéru (`BROWSE_BY_GENRE`, `BROWSE_BY_LETTER`, `BROWSE_BY_YEAR`, `BROWSE_SORT`, `SIMILAR_TITLES`, `SUBTITLES`, `AUDIO_TRACKS`, `QUALITY_SELECTION`).

Schopnost rozhoduje o předvolbách v nastavení a o filtrech. Tlačítka v přehrávači se řídí skutečnou session: výběr se ukáže, jen když je z čeho vybírat.

## Varianty a titulky

| Co dodá zdroj | Kolik voleb | Co se stane při změně |
|---|---|---|
| jedno video bez údajů | 1, zvuk i kvalita `null` | tlačítko pro výběr se neukáže |
| soubor s více jazyky | 1 za každý jazyk | adresa zůstane, přepne se stopa podle `audioLanguage` |
| soubor pro každý jazyk | 1 za soubor | nová adresa, stejná pozice |
| neznámá kvalita | `quality = null`, případně `qualityLabel` | vybere se sama, jen když jiná není |

- Kvalita se počítá z rozměrů: `HD` od šířky 1280 nebo výšky 720, `FHD` od 1920 nebo 1080, `UHD` od 3840 nebo 2160. Platí vyšší výsledek, protože širokoúhlý film má nižší výšku.
- Nejdřív rozhoduje jazyk podle nastavení, potom nejlepší kvalita do limitu. Když jsou všechny nad limitem, vybere se nejnižší.
- Titulky se převádějí v backendu aplikace na UTF-8 SRT nebo VTT a mají vždy popisek.

## Průběh přehrávání

<!-- fig:playback -->

- `open` zjistí stream, vybere zvuk, kvalitu a titulky podle nastavení a připraví adresu.
- `report` se nečeká. Backend hlášení slučuje a po obnovení stav uloží lokálně, takže se pozice neztratí.
- Když adresa vyprší, rozhraní jednou samo zavolá `refresh` a pokračuje ze stejného místa. Teprve druhé selhání do minuty ukáže divákovi.

## Mezipaměť

- Domů ukáže hned poslední známé řady a na pozadí je obnoví. Co je vidět, nezmizí ani po neúspěchu.
- Seznamy a detaily se do 10 minut berou z mezipaměti, žánry do 24 hodin. Pak se ptá zdroje, a když do 5 s neodpoví, poslouží stará odpověď.
- Stará odpověď je označená `stale` a rozhraní to napíše vedle nadpisu. Titul, který zdroj zrušil, stará odpověď nezakryje.
- Klíčem je i adresa zdroje, po její změně se staré seznamy nepoužijí. Streamy a účet se neukládají.

## Rychlost

| Volání | Cíl | Co když ne |
|---|---|---|
| první emise `home()` | 100 ms | obrysy karet |
| `browse`, `search`, `detail` | 1 s | obrysy, po 15 s `TIMEOUT` |
| `open` | 2 s | točící se kolečko, Zpět funguje, po 20 s `TIMEOUT` |
| `report` | vrací se hned | nikdy neblokuje obraz |

Hodnoty jsou návrh. Skutečné časy jsem neměřil.

## Verze

- Přidané nepovinné pole nebo `Capability` zvyšuje minor.
- Odebrání, přejmenování, nová povinná metoda nebo změna významu zvyšuje major.
- Nový kód chyby je také major, protože rozhraní má větve pro všechny.

## Kontraktní testy

33 testů v `contract/contract-tests.mjs` hlídá falešný backend. Porovnávají také názvy portů, metod, datových polí, řazení a kódů chyb s Kotlin souborem, aby se nerozešly. Kotlin implementaci zkouší `DirectBackendTest` v `tv/backend-direct`.

Kotlin soubor leží v `tv/contract` a překládá se s každým sestavením aplikace, varování se počítají jako chyby. Ve složce `contract/` tady je na něj jen odkaz.

## Celý kontrakt

<!-- fig:code -->
