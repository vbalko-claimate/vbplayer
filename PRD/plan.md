# VBPlayer: plán realizace

Stav: návrh ke schválení, 27. 12. 2026. Co se staví, říká [zadání](zadani.md), tady je v jakém pořadí.

Pořadí má jeden důvod: **co nejdřív přehrát video na skutečné televizi.** Tam jsou věci, které prototyp v prohlížeči neukáže: rychlost, formáty videa a chování opravdového ovladače.

## Co už je

| Podklad PRD | Stav |
|---|---|
| DC-01 Návrh UI | hotové obrazovky, příručka a prototyp; chybí obrazovky z etapy 1 a ověření na 720p a 4K |
| DC-02 Kontrakt | kontrakt UI je hotový včetně [schválených úprav](design/04-zmeny-ui-kontraktu.md), falešného backendu a testů; Kotlin se překládá v `tv/contract`; [OpenAPI](../api/README.md) je ověřené přes HTTP |
| DC-03 Shoda UI a API | tabulka v zadání; CI hlídá, že každé volání má metodu kontraktu a využití v prototypu |
| DC-04 Adaptér | [kontrakt 1.3](prd/kontrakt%20metatada.md) je hotový; kód chybí |

## Struktura projektu

```
vbplayer/
  PRD/       zadání, plán, návrh
  api/       openapi.yaml, příklady a falešný server
  tv/        contract, tv-ui, backend-http, backend-fake, app
  server/    src/ podle kontraktu adaptéru, kap. 8.2
```

## Etapy

### 0. Příprava
Repozitář, sestavení aplikace i serveru, CI.
**Hotovo 27. 12. 2026:** `:contract` se překládá, prázdná aplikace běží v emulátoru Google TV (Android 36) a CI na GitHubu prošlo.
**Hotovo, když** se `:contract` přeloží, prázdná aplikace se spustí v emulátoru a CI projde.

### 1. Kontrakt
Úpravy kontraktu, prototypu a příručky podle zadání, kap. 7, jsou hotové. K tomu `openapi.yaml` s příklady a falešný server vycházející z `mock-backend.js`.
**Hotovo 27. 12. 2026:** všech 36 pravidel kontraktu platí i přes HTTP, každá odpověď se přitom kontroluje proti `openapi.yaml`. Co se při tom upřesnilo, je v [api/README.md](../api/README.md).
**Hotovo, když** OpenAPI projde validací, všechna pravidla kontraktu platí přes HTTP a CI ověří, že každé volání má využití v UI.

### 2. První přehrání na televizi
Nejtenčí možný průchod: spárovat, zobrazit jednu řadu, pustit film, uložit pozici. Server s adaptérem `demo`, databází, podepsanými adresami a testem oddělení vrstev.
**Hotovo, když** na vaší televizi film hraje do 5 s, jde posouvat a po restartu pokračuje.
**Tady se rozhodne,** zda stačí přehrávání bez překódování.

### 3. Skutečný zdroj
Adaptér `jellyfin`, mezipaměť, údaje ke zdroji z prostředí, obnovení session po vypršení.
**Hotovo, když** projde stejnými testy jako `demo`, při odpojeném zdroji jde katalog dál procházet a přidání adaptéru nezměnilo nic v `core`, `services` ani `api`.

### 4. Obrazovky
Domů, Filmy a Seriály, Detail, Hledání, Můj seznam, Nastavení. Vyvíjejí se nad falešným backendem, takže mohou běžet souběžně s etapou 3.
**Hotovo, když** náhodná chůze ovladačem neztratí fokus a počty stisků odpovídají prototypu.

### 5. Přehrávač
Zrychlený posun, titulky, zvuk a kvalita, další díl, „Ještě se díváte?“, pozastavení při odchodu, obnovení vypršené adresy.
**Hotovo, když** projdou UC-04 až UC-07 na televizi a video hraje 45 minut bez zaseknutí.

### 6. Správa a odolnost
Web správy, všechny chybové stavy, měření rychlosti, bezpečnostní kontrola podle NFR-01 a NFR-07, záloha databáze.
**Hotovo, když** jsou splněné všechny řádky v kapitole 9 zadání.

### 7. Zkouška s lidmi a vydání
Pět lidí na vlastní televizi: pokračuj v seriálu, vrať se o minutu, najdi pohádku, přidej film na seznam, spáruj televizi. Pak podepsané APK, obraz serveru pro Docker a návod.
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
| Raspberry Pi nestačí na velké soubory | etapa 2 | změřit s nejdatovějším souborem, případně jiný stroj |
| Nejlevnější televize se trhá | etapy 2 a 4 | měřit od začátku na nejslabším dostupném zařízení |
| Kotlin kontrakt a OpenAPI se rozejdou | průběžně | společné příklady odpovědí testují obě strany |
| Certifikát pro domácí síť je složitý na nastavení | etapa 2 | připravit v Dockeru hotové nastavení, zkusit na čistém stroji |

## Co potřebuji od vás

1. **Souhlas se zdrojem.** Jellyfin předpokládám, v podkladech není. Máte ho, nebo je lepší jiný zdroj s vlastním obsahem či oficiálním API?
2. **Server.** Na čem poběží: Raspberry Pi, NAS, nebo mini PC?
3. **Televize.** Jaký model a zda na ní jde zapnout vývojářský režim.
4. **Doména** pro certifikát domácího serveru.

Etapa 0 na odpovědích nezávisí. Server, televize a doména jsou potřeba před etapou 2, zdroj před etapou 3.
