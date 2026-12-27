# PRD: MediaHub – klient pro Sosáč + Streamuj.tv (konkrétní verze)

Verze: 0.2 (draft)
Stav: k review
Autor: (doplnit)
Datum: (doplnit)

## 0. Jak tento dokument používat

Tento PRD je vstup pro Claude Code. Obsahuje:
- **Use cases** (sekce 5) – co má aplikace umět.
- **Deliverables pro Claude Code** (sekce 6) – co má vygenerovat
  (UI návrh + backend kontrakt).
- **Funkční a nefunkční požadavky** (sekce 7–8) – omezení a kvalita.
- **Architektura a integrace** (sekce 9) – konkrétní upstream.

Při práci s Claude Code odkazuj na ID (UC-xx, FR-xx, NFR-xx, DC-xx).

## 1. Přehled

MediaHub je aplikace pro Google TV (Android TV) a doprovodný middleware server.
Umožňuje uživateli přihlásit se vlastním účtem k **Sosáč / Streamuj.tv**
a nabízí lepší uživatelský zážitek (vyhledávání, katalog, přehrávač, historie)
než výchozí webové rozhraní.

Aplikace v TV je tenký klient. Veškerá komunikace se Sosáčem a Streamuj.tv,
autentizace a resolvování streamů probíhá na middlewaru, který uživatel provozuje
pod svou kontrolou (Raspberry Pi, NAS, mini PC).

## 2. Cíle

- Nahradit nespolehlivý Kodi plugin (`plugin.video.sosac.ph`) stabilnější aplikací.
- Mít přihlašovací údaje a veškerou logiku pod vlastní kontrolou.
- Poskytnout plynulé přehrávání na Google TV s ovládáním dálkovým ovladačem.
- Umožnit snadnou údržbu při změnách na straně Sosáče / Streamuj.tv.
- Mít jasně oddělené rozhraní mezi klientem a middlewarem (kontrakt).

## 3. Slovník a integrační body

### 3.1 Klíčové služby

| Služba                    | Role                                                       |
|---------------------------|------------------------------------------------------------|
| **tv.sosac.to**           | JSON API pro navigaci: katalog, hledání, detaily, epizody  |
| **streamuj.tv**           | Přihlášení uživatele + resolvování přehratelných streamů   |
| **prehraj.me**            | Starý frontend; **NENÍ** zdrojem pro middleware            |
| **prehraj.to**            | Jiná služba; **NENÍ** součástí projektu                    |

**Důležité:** Middleware **nescrapuje `prehraj.me`**. Navigační data bere
z `tv.sosac.to` JSON souborů, přehrávání řeší přes `streamuj.tv`. Důvodem je
stabilita (JSON místo HTML) a doporučení komunity (Wecko/sosac-ha,
OpenSosacTV, Matt5454/Sosio).

### 3.2 Termíny

| Termín              | Význam                                                  |
|---------------------|---------------------------------------------------------|
| **Katalog**         | JSON data z `tv.sosac.to` (filmy, seriály, epizody)     |
| **Titul**           | Film nebo seriál                                        |
| **Epizoda**         | Konkrétní epizoda seriálu                               |
| **Stream**          | Přehratelná URL vrácená `streamuj.tv` po resolvu       |
| **Session**         | Stav přihlášení uživatele u `streamuj.tv`               |
| **Resolve**         | Krok, kdy middleware z titulu/epizody získá stream URL  |

## 4. Persony

- **Uživatel („Pavel“)** – má vlastní účet u Sosáč/Streamuj.tv, používá Google TV,
  chce rychle najít a přehrát titul, pokračovat tam, kde skončil.
- **Správce („Pavel v roli admina“)** – provozuje middleware, spravuje API klíče,
  sleduje logy a aktualizuje adaptér při změnách na `tv.sosac.to` / `streamuj.tv`.

## 5. Use cases

### UC-01: Vyhledání titulu
- **Aktér:** Uživatel
- **Předpoklady:** Aplikace je spuštěna, middleware je dostupný.
- **Hlavní tok:** Uživatel zadá dotaz → aplikace zavolá `GET /api/v1/search?q=`
  → middleware prohledá `tv.sosac.to` JSON indexy → vrátí výsledky
  → aplikace zobrazí výsledky s plakáty, rokem a typem (film/seriál).
- **Alternativní tok:** Prázdný výsledek → „Nic nenalezeno“. Chyba middlewaru
  → chybová zpráva s možností opakovat.
- **Akceptační kritéria:** Výsledky do 2 s; plná obsluha D-padem.

### UC-02: Procházení katalogu
- **Aktér:** Uživatel
- **Hlavní tok:** Uživatel zvolí filmy nebo seriály → aplikace načte stránkovaný
  katalog (`GET /api/v1/catalog?type=&page=`) → middleware čte
  `tv.sosac.to` JSON (`vystupy5981/serialy/*.json`, `tvpismena/*.json`)
  → zobrazí mřížku titulů.
- **Akceptační kritéria:** Stránkování plynulé, načítání další stránky neblokuje UI.

### UC-03: Detail titulu
- **Aktér:** Uživatel
- **Hlavní tok:** Uživatel vybere titul → `GET /api/v1/title/:id` → middleware
  načte JSON z `tv.sosac.to` → zobrazí popis, rok, žánry, hodnocení;
  u seriálu seznam sérií a epizod.
- **Akceptační kritéria:** Detail do 1,5 s; přepínání sérií a výběr epizod.

### UC-04: Přehrání filmu
- **Aktér:** Uživatel
- **Předpoklady:** Uživatel je přihlášen (UC-10), middleware má platnou
  session u `streamuj.tv`.
- **Hlavní tok:** Uživatel zvolí „Přehrát“ → `GET /api/v1/stream/:id`
  → middleware provede **resolve krok** vůči `streamuj.tv` (portováno
  z Kodi pluginu) → vrátí URL streamu nebo proxy URL → aplikace spustí přehrávač.
- **Alternativní tok:** Stream nedostupný → chyba a nabídka zkusit jiný zdroj.
  Session vypršela → middleware se pokusí obnovit, jinak vrátí 401.
- **Akceptační kritéria:** Přehrávání do 5 s; seek funguje (HTTP Range);
  ovládání dálkovým ovladačem.

### UC-05: Přehrání epizody seriálu
- **Aktér:** Uživatel
- **Hlavní tok:** Uživatel v detailu vybere epizodu → stejný tok jako UC-04
  (resolve vůči `streamuj.tv`).
- **Akceptační kritéria:** Po skončení epizody nabídka přechodu na další.

### UC-06: Pokračování v přehrávání (resume)
- **Aktér:** Uživatel
- **Hlavní tok:** Aplikace ukládá pozici lokálně i na middleware
  (`PUT /api/v1/progress/:id`). Při dalším otevření titulu aplikace nabídne
  „Pokračovat od 12:34“.
- **Akceptační kritéria:** Pozice uložena při pauze/ukončení; přežije restart.

### UC-07: Titulky
- **Aktér:** Uživatel
- **Hlavní tok:** Middleware vrátí dostupné titulky v `/api/v1/stream/:id`
  (pokud je `streamuj.tv` poskytuje) → aplikace je nabídne v přehrávači
  → uživatel je zapne/vypne.
- **Akceptační kritéria:** Přepínání mezi titulky a vypnutím; české preferované.

### UC-08: Historie sledování
- **Aktér:** Uživatel
- **Hlavní tok:** Aplikace zobrazí naposledy sledované tituly.
- **Akceptační kritéria:** Alespoň 20 položek, možnost odstranit.

### UC-09: Oblíbené / watchlist
- **Aktér:** Uživatel
- **Hlavní tok:** Přidání/odebrání titulu → uloženo na middleware
  (`POST/DELETE /api/v1/favorites/:id`).
- **Akceptační kritéria:** Stav konzistentní mezi restarty.

### UC-10: Přihlášení a session
- **Aktér:** Uživatel, Middleware
- **Hlavní tok:** Uživatel v aplikaci zadá přihlašovací údaje (Sosáč/Streamuj.tv)
  → aplikace je odešle middlewaru (`POST /api/v1/auth/login`) → middleware
  provede přihlášení k `streamuj.tv` (session cookie nebo token) a uloží
  session na serveru → vrátí aplikaci krátkodobý token.
- **Alternativní tok:** Neplatné údaje → chyba, možnost zadat znovu.
  Vypršení session → výzva k opětovnému zadání.
- **Akceptační kritéria:** Údaje se nikdy neukládají v TV; middleware je ukládá
  šifrovaně (NFR-01). Session cookie `streamuj.tv` nikdy neopustí middleware.

### UC-11: Správa middlewaru
- **Aktér:** Správce
- **Hlavní tok:** Správce spravuje API klíče (`/admin/api-keys`), sleduje health
  (`/api/v1/health`), čte logy, mění strategii adaptéru konfigurací.
- **Akceptační kritéria:** Rotace API klíče bez výpadku (přechodné období dvou klíčů).

### UC-12: Diagnostika a zdraví
- **Aktér:** Uživatel, Správce
- **Hlavní tok:** Aplikace při startu ověří `GET /api/v1/health` → při nedostupnosti
  zobrazí srozumitelnou chybu.
- **Akceptační kritéria:** Health je veřejný (bez API klíče) a vrací stav
  `tv.sosac.to` (veřejné) i `streamuj.tv` (autentizované).

## 6. Deliverables pro Claude Code

### DC-01: Návrh UI (UI design specification)

**Formát:** Markdown `docs/ui-design.md` + Compose for TV komponenty.

**Musí obsahovat:**
1. Mapu obrazovek (Home, Search, Catalog, Detail, Player, Login, Settings, Error)
   s přiřazením k UC.
2. Navigační diagram (D-pad, Back, Home, výběr).
3. Layout každé obrazovky – wireframe v ASCII nebo popis rozložení.
4. Design tokens – barvy, typografie, spacing, radius, elevation.
5. Komponenty – karta titulu, řada katalogu, přehrávač, dialog, toast,
   empty state, error state, loading skeleton.
6. Přístupnost – kontrast, velikost textu, focus order.
7. Responzivní chování – 720p, 1080p, 4K.

**Akceptační kritéria:**
- Každá obrazovka mapovaná na alespoň jeden UC.
- Všechny interaktivní prvky mají focus stav.
- Design tokens použitelné v kódu bez překladu.

### DC-02: Backend kontrakt (API specification)

**Formát:** OpenAPI 3.1 `docs/openapi.yaml` + Markdown `docs/api-contract.md`.

**Musí obsahovat:**
1. Endpointy: `GET /api/v1/health`, `POST /api/v1/auth/login`,
   `POST /api/v1/auth/logout`, `GET /api/v1/search`, `GET /api/v1/catalog`,
   `GET /api/v1/title/{id}`, `GET /api/v1/stream/{id}`,
   `GET/PUT /api/v1/progress/{id}`, `GET /api/v1/favorites`,
   `POST/DELETE /api/v1/favorites/{id}`.
2. Request/response schémata (Title, Episode, Stream, Progress, Favorite, Error).
3. Autentizace: `X-API-Key` pro klienta; session `streamuj.tv` je interní
   záležitost middlewaru.
4. Chybové stavy: jednotný formát (`code`, `message`, `details`) + HTTP statusy.
5. Stránkování: `page`, `pageSize`, `total`, `nextCursor`.
6. Verzování: `/api/v1/` prefix.
7. Příklady request/response pro každý endpoint.
8. Rate limiting: hlavičky `X-RateLimit-*`.
9. CORS a HTTPS pravidla pro TV aplikaci.

**Akceptační kritéria:**
- OpenAPI validuje bez chyb.
- Každý UC má pokrytý alespoň jeden endpoint.
- Chybové stavy popsány pro každý endpoint.
- Klient lze vygenerovat ze specifikace.

### DC-03: Konzistence mezi DC-01 a DC-02

- Každá obrazovka z DC-01 má data z DC-02.
- Žádný endpoint v DC-02 není nepoužitý.
- Chybové stavy v UI odpovídají chybovým stavům v kontraktu.

### DC-04: Adaptér pro upstream (integrace)

**Formát:** modul v middlewaru + Markdown `docs/upstream-adapter.md`.

**Musí popsat:**
1. **Mapování `tv.sosac.to` → interní model:**
   - Katalog: `vystupy5981/serialy/*.json` (seriály), `tvpismena/*.json`
     (abecední index), filmové indexy.
   - Hledání: lokální index postavený nad staženými JSONy (cache).
   - Detail: konkrétní JSON titulu + epizody.
2. **Přihlašovací tok `streamuj.tv`:**
   - Endpoint pro login, formát credentials, kde se drží session
     (cookie/token), jak se obnovuje.
   - Session se nikdy neposílá klientovi.
3. **Resolve tok:**
   - Vstup: `id` titulu nebo epizody z `tv.sosac.to`.
   - Krok: middleware zavolá resolve na `streamuj.tv` s platnou session.
   - Výstup: přehratelná URL + případné titulky.
   - Chování při expiraci session (retry / re-login).
4. **Chybové stavy upstreamu:**
   - Co znamená výpadek `tv.sosac.to` (metadata nedostupná, ale streamy můžou jít).
   - Co znamená výpadek `streamuj.tv` (streamy nedostupné, metadata fungují).
   - Jak se to projeví v `/api/v1/health`.
5. **Cache strategie:**
   - Katalog: dlouhá TTL (hodiny), invalidace při změně.
   - Detail: střední TTL (minuty).
   - Stream: bez cache (URL má krátkou platnost).

**Akceptační kritéria:**
- Adaptér je oddělený modul s jasným rozhraním.
- Změna upstream endpointu nevyžaduje změnu API kontraktu.
- Health endpoint reflektuje stav obou upstream služeb.

## 7. Funkční požadavky

| ID     | Požadavek                                              | Odkaz   |
|--------|--------------------------------------------------------|---------|
| FR-01  | Vyhledávání titulů (proti `tv.sosac.to`)               | UC-01   |
| FR-02  | Procházení katalogu (proti `tv.sosac.to`)              | UC-02   |
| FR-03  | Detail titulu a epizod (proti `tv.sosac.to`)           | UC-03   |
| FR-04  | Přehrávání přes `streamuj.tv` resolve                  | UC-04/05|
| FR-05  | Resume pozice                                          | UC-06   |
| FR-06  | Titulky                                                | UC-07   |
| FR-07  | Historie a oblíbené                                    | UC-08/09|
| FR-08  | Autentizace přes middleware (login `streamuj.tv`)      | UC-10   |
| FR-09  | Administrace API klíčů a health                        | UC-11/12|
| FR-10  | UI design specification                                | DC-01   |
| FR-11  | Backend kontrakt                                       | DC-02   |
| FR-12  | Konzistence UI ↔ kontrakt                              | DC-03   |
| FR-13  | Adaptér pro upstream                                   | DC-04   |

## 8. Nefunkční požadavky

- **NFR-01 Bezpečnost:** Přihlašovací údaje a session `streamuj.tv` pouze
  na serveru, šifrovaně. V TV žádné credentials. API klíč v hlavičce `X-API-Key`.
  HTTPS všude.
- **NFR-02 Výkon:** Vyhledávání < 2 s, detail < 1,5 s, start přehrávání < 5 s.
- **NFR-03 Spolehlivost:** Middleware cachuje `tv.sosac.to` katalogy a detaily;
  při výpadku `tv.sosac.to` vrací poslední známá data. Při výpadku `streamuj.tv`
  vrací jasnou chybu pro `/stream`.
- **NFR-04 UX:** Plná obsluha dálkovým ovladačem, D-pad navigace, focus stavy,
  čitelné fonty z 3 m.
- **NFR-05 Pozorovatelnost:** Strukturované logy, health endpoint s odděleným
  stavem `tv.sosac.to` a `streamuj.tv`, metriky úspěšnosti resolve.
- **NFR-06 Údržba:** Adaptér pro `tv.sosac.to` a `streamuj.tv` jako modul,
  konfigurovatelný (URL, timeouty, strategie) bez změny API kontraktu.
  Konfigurace obsahuje mapování JSON souborů (`vystupy5981/...`) na interní model.
- **NFR-07 Bezpečnost zařízení:** `allowBackup=false`, žádné logování citlivých
  hodnot v produkci.
- **NFR-08 Kontrakt:** API kontrakt je verzovaný a zpětně kompatibilní
  v rámci major verze.

## 9. Architektura a integrace
Google TV aplikace (Kotlin + Compose for TV + Media3 ExoPlayer)
│ HTTPS / JSON, hlavička X-API-Key
▼
Middleware (FastAPI / Node.js) – Raspberry Pi / NAS / mini PC
│
├── adaptér tv.sosac.to (veřejné JSON, cache)
└── adaptér streamuj.tv (session, resolve)
│
▼
tv.sosac.to + streamuj.tv

**Tok dat:**

1. TV aplikace → middleware (JSON, API klíč).
2. Middleware → `tv.sosac.to` (veřejné JSON: katalog, hledání, detail).
3. TV aplikace zobrazí výsledky.
4. Uživatel zvolí přehrát → middleware → `streamuj.tv` resolve (s interní session).
5. Middleware vrátí přehratelnou URL + titulky.
6. TV aplikace spustí ExoPlayer (nebo stream proxy s HTTP Range).

**Co middleware NEDĚLÁ:**
- Nescrapuje `prehraj.me` (starý frontend).
- Nepoužívá `prehraj.to` (jiná služba).
- Neposílá credentials ani session klientovi.

## 10. Rizika a mitigace

| Riziko                                   | Dopad | Mitigace                                  |
|------------------------------------------|-------|-------------------------------------------|
| Změna struktury JSON na `tv.sosac.to`     | Vysoký| Adaptér jako modul, testy, monitoring     |
| Změna auth/resolve na `streamuj.tv`       | Vysoký| Adaptér jako modul, alerty na resolve err |
| Nestabilita session `streamuj.tv`         | Střední| Auto re-login, retry                    |
| Právní / ToS aspekty                      | Vysoký| Pouze vlastní účet a legitimní obsah      |
| Bezpečnost middlewaru v LAN               | Střední| API klíč, VPN/allowlist, HTTPS           |
| Nekonzistence UI a kontraktu              | Střední| DC-03, CI validace OpenAPI              |

## 11. Metriky úspěchu

- Uživatel najde a spustí titul do 30 s od otevření aplikace.
- Přehrávání bez zaseknutí po dobu 45 min.
- Míra selhání startu přehrávání < 5 %.
- Žádné přihlašovací údaje ani session `streamuj.tv` v TV zařízení (audit).
- OpenAPI validuje, UI pokrývá všechny UC.
- Health endpoint rozlišuje stav `tv.sosac.to` a `streamuj.tv`.

## 12. Otevřené otázky

- Použít Python (FastAPI) nebo Node.js pro middleware?
- Bude middleware přístupný jen z LAN, nebo i přes VPN?
- Synchronizovat historii/oblíbené mezi zařízeními, nebo jen lokálně?
- Jak často refreshovat cache `tv.sosac.to` (hodiny vs. minuty)?
- Fallback při výpadku `tv.sosac.to` – zobrazit poslední cache, nebo chybu?