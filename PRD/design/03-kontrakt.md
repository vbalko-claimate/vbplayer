# Kontrakt mezi rozhraním a backendem

Rozhraní zná jen sadu rozhraní v Kotlinu a jejich datové typy. Neví, jestli za nimi je domácí server, nebo testovací data, a už vůbec ne, odkud server obsah bere. Prototyp nahoře to dokazuje: běží nad falešným backendem se stejným kontraktem.

<!-- fig:layers -->

## Kde kontrakt leží

Televize mluví jen s domácím serverem, server se zdroji přes adaptér. Jsou to dvě hranice a každá má svůj kontrakt:

| Hranice | Kontrakt | Kdo ho plní |
|---|---|---|
| rozhraní a data v televizi | `TvBackend.kt`, tento dokument | `:backend-http`, `:backend-fake` |
| server a zdroj | kontrakt adaptéru 1.3 | adaptéry v `src/adapters/` na serveru |

Výměna zdroje proto nezmění nic v televizi. Důvody jednotlivých voleb jsou v [návrhu změn](04-zmeny-ui-kontraktu.md).

## Moduly

| Modul | Obsah | Smí záviset na |
|---|---|---|
| `:contract` | rozhraní a typy, čistý Kotlin | jen `kotlinx-coroutines-core` |
| `:tv-ui` | Compose, přehrávač, texty | `:contract` |
| `:backend-http` | volání domácího serveru, hledání v síti, úložiště tokenu | `:contract` |
| `:backend-fake` | data pro vývoj, náhledy a testy | `:contract` |
| `:app` | jediné místo, kde se vybírá backend | vše |

Hranici hlídá překladač: `:tv-ui` nemá `:backend-http` v závislostech, takže jeho třídy nejdou importovat.

## Pět portů

| Port | K čemu je | Nejdůležitější záruka |
|---|---|---|
| `CatalogPort` | Domů, procházení, hledání, detail | první emise Domů obsahuje všechny řady v konečném pořadí |
| `LibraryPort` | rozkoukané, chci vidět, dokoukané, odebrání z historie | zápis nastavuje cílový stav, opakování neškodí |
| `PlaybackPort` | otevření, varianty, hlášení pozice | session obsahuje vše, přehrávač nic nedotahuje |
| `SessionPort` | nalezení serveru, párování, odpojení | údaje ke zdroji televize nikdy nevidí |
| `PreferencesPort` | kvalita, jazyk, titulky | změna se hned projeví ve `StateFlow` |

## Pravidla

1. **Chyba je hodnota.** Metody nevyhazují výjimky, vracejí `Outcome.Failed` s kódem z uzavřeného seznamu.
2. **Prázdno a chyba jsou různé výsledky.** Hledání bez shody je `Ok([])`, výpadek je `Failed`.
3. **Identifikátory jsou neprůhledné.** Rozhraní je neskládá ani nečte.
4. **O významu rozhoduje backend.** Co je rozkoukané, dokoukané nebo další na řadě, přijde hotové v `Progress` a `primaryPlay`.
5. **O podobě rozhoduje rozhraní.** Kontrakt neobsahuje barvy, ikony ani texty chyb.
6. **Co backend neumí, to přizná.** Přes `Capability`, a rozhraní prvek vůbec nezobrazí.
7. **Tajemství zůstávají za hranicí.** `diagnostic` nesmí obsahovat token, údaje ke zdroji ani celou adresu.

Token zařízení patří do úložiště chráněného Android Keystore a mimo zálohu (`allowBackup=false`).

## Server a párování

| Stav | Co to znamená | Co ukáže rozhraní |
|---|---|---|
| `NoServer` | televize žádný server nezná | hledání, po 10 s i ruční adresu |
| `Unpaired(server)` | server známe, spárováno není | QR kód a čtyřmístný kód |
| `Paired(server, deviceName)` | hotovo | aplikaci |

- Pořadí je `findServers` nebo ruční adresa, `connect`, `pairWithPhone`. Jediný nalezený server připojí rozhraní samo.
- `connect` při neúspěchu vrátí `SERVER_UNREACHABLE` a stav nezmění.
- Vypršelý kód není chyba, přijde nové `Waiting` s novým kódem.
- Na odpověď 401 backend sám přejde do `Unpaired` a volání vrátí `DEVICE_REVOKED`. Nedostupný server stav `Paired` neruší.
- `unpair` token smaže, i když server neodpovídá. Změna serveru je `unpair` a nové `connect`.

## Chyby

| Kód | Zkusit znovu | Co udělá rozhraní |
|---|---|---|
| `OFFLINE` | ano | stavová obrazovka, po návratu sítě obnoví samo |
| `SERVER_UNREACHABLE` | ano | stavová obrazovka s jiným důvodem, spárování zůstává |
| `TIMEOUT`, `SERVICE_DOWN` | ano | chyba v místě, kde vznikla |
| `RATE_LIMITED` | ano | vysvětlí; nejdřív za `retryAfterMs` |
| `SOURCE_DENIED` | ne | vysvětlí, že to opraví správce; procházet jde dál |
| `DEVICE_REVOKED` | ne | přejde na párování a řekne proč |
| `NOT_FOUND`, `NO_STREAM` | ne | vysvětlí a nechá ostatní obsah funkční |
| `UNSUPPORTED` | ne | nemá nastat, prvek měl být skrytý |
| `INTERNAL` | ano | obecná zpráva, zápis do logu |

Převod z HTTP a z chyb adaptéru je v [zadání](../zadani.md), kap. 7.

„Zkusit znovu“ u `NO_STREAM` divák dostane také, ale rozhraní nic neopakuje samo.

## Katalog a schopnosti

`BrowseQuery` má nezávislý filtr (vše, žánr, písmeno, rok) a řazení. Výchozí je Nově přidané, každé řazení má pevný směr. Nehodnocené tituly jsou v Nejlépe hodnocených poslední.

`Capability` má dvě části. Seznam přání, průběh, profily, umístění zdroje a začátek závěrečných titulků ručí server. Filtry, řazení, podobné tituly, titulky, zvuk a kvalitu odvozuje server ze schopností adaptéru.

Schopnost rozhoduje o předvolbě v nastavení a o filtrech. Tlačítka v přehrávači se řídí skutečnou session: výběr se ukáže, jen když je z čeho vybírat.

## Varianty a titulky

| Co dodá zdroj | Kolik voleb | Co se stane při změně |
|---|---|---|
| jedno video bez údajů | 1, zvuk i kvalita `null` | tlačítko pro výběr se neukáže |
| soubor s více jazyky | 1 za každý jazyk | adresa zůstane, přepne se stopa podle `audioLanguage` |
| soubor pro každý jazyk | 1 za soubor | nová adresa, stejná pozice |
| neznámá kvalita | `quality = null`, případně `qualityLabel` | vybere se sama, jen když jiná není |

- Kvalita se počítá z rozměrů: `HD` od šířky 1280 nebo výšky 720, `FHD` od 1920 nebo 1080, `UHD` od 3840 nebo 2160. Platí vyšší výsledek, protože širokoúhlý film má nižší výšku.
- Nejdřív rozhoduje jazyk podle nastavení, potom nejlepší kvalita do limitu. Když jsou všechny nad limitem, vybere se nejnižší.
- Titulky vedou na server jako UTF-8 SRT nebo VTT a mají vždy popisek.

## Průběh přehrávání

<!-- fig:playback -->

- `open` zjistí stream, vybere zvuk, kvalitu a titulky podle nastavení a připraví adresu.
- `report` se nečeká. Backend hlášení slučuje a po výpadku sítě doručí poslední stav, takže se pozice neztratí.
- Když adresa vyprší, rozhraní jednou samo zavolá `refresh` a pokračuje ze stejného místa. Teprve druhé selhání do minuty ukáže divákovi. V prototypu to předvádějí situace „Adresa videa vyprší“ a „Video se zasekne nadobro“.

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

36 testů v `contract/contract-tests.mjs` dnes hlídá falešný backend a v `api/` stejná pravidla i přes HTTP. Porovnávají také názvy portů, metod, datových polí, řazení a kódů chyb s Kotlin souborem, aby se nerozešly. V projektu se z nich stane abstraktní třída `BackendContractTest`, kterou zdědí `:backend-http` i `:backend-fake`.

Kotlin soubor leží v `tv/contract` a překládá se s každým sestavením aplikace, varování se počítají jako chyby. Ve složce `contract/` tady je na něj jen odkaz, aby testy i tato stránka četly tentýž soubor.

## Celý kontrakt

<!-- fig:code -->
