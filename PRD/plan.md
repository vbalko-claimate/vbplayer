# VBPlayer: plán realizace

Stav: návrh ke schválení, 27. 12. 2026. Co se staví, říká [zadání](zadani.md), tady je v jakém pořadí.

Pořadí má jeden důvod: **co nejdřív přehrát video na skutečné televizi.** Tam jsou věci, které prototyp v prohlížeči neukáže: rychlost, formáty videa a chování opravdového ovladače.

**Architektura: přímé připojení bez serveru.** Aplikace v Chromecastu s Google TV volá zdroj sama; domácí server, párování, web správa, OpenAPI a synchronizace mezi televizemi se ruší.

## Co už je

| Podklad PRD | Stav |
|---|---|
| DC-01 Návrh UI | hotové obrazovky, příručka a prototyp; obrazovky bez hledání serveru a párování |
| DC-02 Kontrakt | `TvBackend.kt` v `tv/contract` je v přímém režimu (bez serveru, lokální účet), [záznam změn](design/04-zmeny-ui-kontraktu.md); Kotlin se překládá |
| DC-03 Shoda UI a API | tabulka v zadání; kontraktní testy hlídají shodu prototypu, mocku a Kotlin kontraktu |
| DC-04 Adaptér | [kontrakt 1.4](prd/kontrakt%20metatada.md) je hotový a CI hlídá oddělení zdroje; `:backend-direct` má rozhraní adaptéru a místní data, `:backend-sosac` je prázdný |

## Struktura projektu

```
vbplayer/
  PRD/       zadání, plán, návrh a prototyp
  tv/        contract, tv-ui, backend-direct, backend-sosac, backend-fake, app
```

Moduly `server/`, `api/` a `tv/backend-http` byly zrušeny přechodem na přímé připojení.

## Etapy

### 0. Příprava
Repozitář, sestavení aplikace, CI.
**Hotovo 27. 12. 2026:** `:contract` se překládá, prázdná aplikace běží v emulátoru Google TV (Android 36) a CI na GitHubu prošlo.
**Hotovo, když** se `:contract` přeloží, prázdná aplikace se spustí v emulátoru a CI projde.

### 1. Kontrakt
Úpravy kontraktu, prototypu a příručky podle zadání jsou hotové. Přechod na přímý režim bez serveru odstranil párování, serverové chyby a OpenAPI; UI kontrakt popisuje lokální účet, přímé volání adaptéru a lokální knihovnu.
**Hotovo 27. 12. 2026:** `TvBackend.kt` je v přímém režimu, prototyp a mock ho splňují, 33 kontraktních pravidel a 4 pravidla oddělení prochází v `tools/test.sh`, který pouští CI.
**Hotovo, když** kontraktní testy projdou v CI a prototyp projde náhodnou chůzí.

### 2. První přehrání na televizi
Nejtenčí možný průchod: spustit aplikaci, zobrazit jednu řadu z `:backend-fake`, pustit film, uložit pozici lokálně. Místní úložiště vzniká rovnou v `:backend-direct`, kde ho použije i skutečný zdroj. Aplikace používá `Media3` a lokální úložiště.
**Hotovo, když** na vaší televizi film hraje do 5 s, jde posouvat a po restartu televize pokračuje.
**Stav 27. 12. 2026:** v emulátoru Google TV hotovo, na Chromecastu ještě nevyzkoušeno. Hraje Full HD film, posun, podržený posun, další díl v pokračování, výpadek sítě a pokračování po restartu zařízení. První obraz přišel za 1 až 2,5 s z rychlého serveru, u pomalého archivu až za 11 s.
Ukázková data jsou proti původnímu plánu adaptér nad `:backend-direct`, aby se místní data zkoušela na stejném kódu jako u skutečného zdroje.
Soubor mkv nebo webm s rejstříkem jen na konci se před startem stahoval celý (47 s). S formáty skutečného zdroje se to musí ověřit v etapě 3.
**Tady se rozhodne,** zda stačí přehrávání bez překódování.

### 3. Skutečný zdroj
Obecný `:backend-direct` (zbývá mezipaměť, převod titulků do UTF-8 a účet v Android Keystore) a `:backend-sosac` jako adaptér: čtení JSON API zdroje a resolve přehrávání.
**Hotovo, když** projde stejnými testy jako `:backend-fake`, při odpojeném zdroji jde katalog procházet z cache a přidání adaptéru nezměnilo nic v `:tv-ui`, `:contract` ani `:backend-direct` a v `:app` jen výběr zdroje.

### 4. Obrazovky
Domů, Filmy a Seriály, Detail, Hledání, Můj seznam, Nastavení. Vyvíjejí se nad `:backend-fake`, takže mohou běžet souběžně s etapou 3.
**Hotovo, když** náhodná chůze ovladačem neztratí fokus a počty stisků odpovídají prototypu.

### 5. Přehrávač
Zrychlený posun, titulky, zvuk a kvalita, další díl, „Ještě se díváte?“, pozastavení při odchodu, obnovení vypršené adresy.
**Hotovo, když** projdou UC-04 až UC-07 na televizi a video hraje 45 minut bez zaseknutí.

### 6. Odolnost a bezpečnost
Všechny chybové stavy, lokální diagnostika, měření rychlosti, bezpečnostní kontrola podle NFR-01 a NFR-07, záloha/obnova lokálních dat aplikace.
**Hotovo, když** jsou splněné všechny řádky v kapitole 9 zadání.

### 7. Zkouška s lidmi a vydání
Pět lidí na vlastní televizi: pokračuj v seriálu, vrať se o minutu, najdi pohádku, přidej film na seznam, přihlas se ke zdroji. Pak podepsané APK a návod.
**Hotovo, když** aspoň čtyři z pěti zvládnou každý úkol bez rady a instalace podle návodu projde na čistém zařízení.

## Závislosti

```
0 → 1 → 2 → 3 ──┐
         ├→ 4 ──┼→ 6 → 7
         └→ 5 ──┘
```

## Rizika

| Riziko | Kdy se ukáže | Co s tím |
|---|---|---|
| Televize neumí formát videa nebo zvuku | etapa 2 | seznam podporovaných formátů, jinak jasný důvod; překódování až podle výsledku |
| Zdroj omezí přístup z aplikace (Cloudflare, změna API) | etapa 3 | adaptér jako modul, cache posledních dat, jasná chyba `SERVICE_DOWN` |
| Účet ke zdroji v zařízení | etapa 3 | Android Keystore, `allowBackup=false`, žádné logování údajů |
| Nejlevnější televize se trhá | etapy 2 a 4 | měřit od začátku na nejslabším dostupném zařízení |
| Prototyp a Kotlin kontrakt se rozejdou | průběžně | kontraktní testy porovnávají porty, pole, chyby i řazení s `TvBackend.kt` |

## Co potřebuji od vás

1. **Potvrzení zdroje.** Cílový zdroj je Sosáč / Streamuj.tv s vlastním účtem; pro vývoj je `:backend-fake`.
2. **Zařízení.** Chromecast s Google TV HD se zapnutým laděním.
3. **Volitelný účet ke zdroji** pro testování obsahu, který vyžaduje přihlášení (nikdy se neukládá do repa).

Etapa 2 na účtu nezávisí. Účet je potřeba až v etapě 3 při ověřování skutečného zdroje.
