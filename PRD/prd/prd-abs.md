# PRD: MediaHub – univerzální klient pro obsah s vlastním účtem (abstraktní verze)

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
- **Architektura** (sekce 9) – jak do sebe části zapadají.

Při práci s Claude Code odkazuj na ID (UC-xx, FR-xx, NFR-xx, DC-xx).
Názvy upstream služeb jsou záměrně abstrahované (viz sekce 3).

## 1. Přehled

MediaHub je aplikace pro Google TV (Android TV) a doprovodný middleware server.
Umožňuje uživateli přihlásit se vlastním účtem k poskytovateli obsahu, kterého
legitimně využívá, a nabízí lepší uživatelský zážitek (vyhledávání, katalog,
přehrávač, historie) než výchozí webové rozhraní poskytovatele.

Aplikace v TV je tenký klient. Veškerá komunikace s poskytovatelem, autentizace
a resolvování streamů probíhá na middlewaru, který uživatel provozuje pod svou
kontrolou (Raspberry Pi, NAS, mini PC).

## 2. Cíle

- Nahradit nespolehlivé existující řešení stabilnější aplikací.
- Mít přihlašovací údaje a veškerou logiku pod vlastní kontrolou.
- Poskytnout plynulé přehrávání na Google TV s ovládáním dálkovým ovladačem.
- Umožnit snadnou údržbu při změnách na straně poskytovatele.
- Mít jasně oddělené rozhraní mezi klientem a middlewarem (kontrakt).

## 3. Slovník a abstrakce

| Termín                | Význam                                                  |
|-----------------------|---------------------------------------------------------|
| **Poskytovatel**      | Služba, ke které má uživatel vlastní účet a oprávnění  |
| **Účet uživatele**    | Přihlašovací údaje, které uživatel vlastní             |
| **Upstream API**      | Rozhraní poskytovatele (web/JSON), které middleware volá |
| **Katalog**           | Seznam titulů dostupných uživateli                     |
| **Titul**             | Film nebo seriál                                       |
| **Epizoda**           | Konkrétní epizoda seriálu                              |
| **Stream**            | Přehratelná URL nebo manifest                         |
| **Session**           | Stav přihlášení uživatele u poskytovatele              |

Konkrétní poskytovatel se do implementace doplní jako konfigurace middlewaru
(viz NFR-06). PRD ani kontrakt neobsahují názvy konkrétních služeb.

## 4. Persony

- **Uživatel („Pavel“)** – má vlastní účet u poskytovatele, používá Google TV,
  chce rychle najít a přehrát titul, pokračovat tam, kde skončil.
- **Správce („Pavel v roli admina“)** – provozuje middleware, spravuje API klíče,
  sleduje logy a aktualizuje adaptér při změnách upstream API.

## 5. Use cases

### UC-01: Vyhledání titulu
- **Aktér:** Uživatel
- **Předpoklady:** Aplikace je spuštěna, middleware je dostupný.
- **Hlavní tok:** Uživatel zadá dotaz → aplikace zavolá `GET /api/search?q=`
  → middleware vrátí seznam výsledků → aplikace zobrazí výsledky s plakáty,
  rokem a typem (film/seriál).
- **Alternativní tok:** Prázdný výsledek → „Nic nenalezeno“. Chyba middlewaru
  → chybová zpráva s možností opakovat.
- **Akceptační kritéria:** Výsledky do 2 s; plná obsluha D-padem.

### UC-02: Procházení katalogu
- **Aktér:** Uživatel
- **Hlavní tok:** Uživatel zvolí filmy nebo seriály → aplikace načte stránkovaný
  katalog (`GET /api/catalog?type=&page=`) → zobrazí mřížku titulů.
- **Akceptační kritéria:** Stránkování plynulé, načítání další stránky neblokuje UI.

### UC-03: Detail titulu
- **Aktér:** Uživatel
- **Hlavní tok:** Uživatel vybere titul → `GET /api/title/:id` → zobrazí popis,
  rok, žánry, hodnocení; u seriálu seznam sérií a epizod.
- **Akceptační kritéria:** Detail do 1,5 s; přepínání sérií a výběr epizod.

### UC-04: Přehrání filmu
- **Aktér:** Uživatel
- **Předpoklady:** Uživatel je přihlášen (UC-10), middleware má platnou session.
- **Hlavní tok:** Uživatel zvolí „Přehrát“ → `GET /api/stream/:id` → middleware
  vrátí URL streamu nebo proxy URL → aplikace spustí přehrávač.
- **Alternativní tok:** Stream nedostupný → chyba a nabídka zkusit jiný zdroj.
- **Akceptační kritéria:** Přehrávání do 5 s; seek funguje (HTTP Range);
  ovládání dálkovým ovladačem.

### UC-05: Přehrání epizody seriálu
- **Aktér:** Uživatel
- **Hlavní tok:** Uživatel v detailu vybere epizodu → stejný tok jako UC-04.
- **Akceptační kritéria:** Po skončení epizody nabídka přechodu na další.

### UC-06: Pokračování v přehrávání (resume)
- **Aktér:** Uživatel
- **Hlavní tok:** Aplikace ukládá pozici lokálně i na middleware
  (`PUT /api/progress/:id`). Při dalším otevření titulu aplikace nabídne
  „Pokračovat od 12:34“.
- **Akceptační kritéria:** Pozice uložena při pauze/ukončení; přežije restart.

### UC-07: Titulky
- **Aktér:** Uživatel
- **Hlavní tok:** Middleware vrátí dostupné titulky v `/api/stream/:id`
  → aplikace je nabídne v přehrávači → uživatel je zapne/vypne.
- **Akceptační kritéria:** Přepínání mezi titulky a vypnutím; české preferované.

### UC-08: Historie sledování
- **Aktér:** Uživatel
- **Hlavní tok:** Aplikace zobrazí naposledy sledované tituly.
- **Akceptační kritéria:** Alespoň 20 položek, možnost odstranit.

### UC-09: Oblíbené / watchlist
- **Aktér:** Uživatel
- **Hlavní tok:** Přidání/odebrání titulu → uloženo na middleware
  (`POST/DELETE /api/favorites/:id`).
- **Akceptační kritéria:** Stav konzistentní mezi restarty.

### UC-10: Přihlášení a session
- **Aktér:** Uživatel, Middleware
- **Hlavní tok:** Uživatel v aplikaci zadá přihlašovací údaje → aplikace je
  odešle middlewaru (`POST /api/auth/login`) → middleware ověří a uloží session
  na serveru → vrátí aplikaci krátkodobý token.
- **Alternativní tok:** Neplatné údaje → chyba, možnost zadat znovu.
  Vypršení session → výzva k opětovnému zadání.
- **Akceptační kritéria:** Údaje se nikdy neukládají v TV; middleware je ukládá
  šifrovaně (NFR-01).

### UC-11: Správa middlewaru
- **Aktér:** Správce
- **Hlavní tok:** Správce spravuje API klíče (`/admin/api-keys`), sleduje health
  (`/api/health`), čte logy, mění strategii adaptéru konfigurací.
- **Akceptační kritéria:** Rotace API klíče bez výpadku (přechodné období dvou klíčů).

### UC-12: Diagnostika a zdraví
- **Aktér:** Uživatel, Správce
- **Hlavní tok:** Aplikace při startu ověří `GET /api/health` → při nedostupnosti
  zobrazí srozumitelnou chybu.
- **Akceptační kritéria:** Health je veřejný (bez API klíče) a vrací stav
  upstream závislostí.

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
1. Endpointy: `GET /api/health`, `POST /api/auth/login`,
   `POST /api/auth/logout`, `GET /api/search`, `GET /api/catalog`,
   `GET /api/title/{id}`, `GET /api/stream/{id}`,
   `GET/PUT /api/progress/{id}`, `GET /api/favorites`,
   `POST/DELETE /api/favorites/{id}`.
2. Request/response schémata (Title, Episode, Stream, Progress, Favorite, Error).
3. Autentizace: `X-API-Key` pro klienta; session token middlewaru vůči upstreamu
   (neexponovaný klientovi).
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

## 7. Funkční požadavky

| ID     | Požadavek                                              | Odkaz   |
|--------|--------------------------------------------------------|---------|
| FR-01  | Vyhledávání titulů                                     | UC-01   |
| FR-02  | Procházení katalogu                                    | UC-02   |
| FR-03  | Detail titulu a epizod                                 | UC-03   |
| FR-04  | Přehrávání filmu i epizody                             | UC-04/05|
| FR-05  | Resume pozice                                          | UC-06   |
| FR-06  | Titulky                                                | UC-07   |
| FR-07  | Historie a oblíbené                                    | UC-08/09|
| FR-08  | Autentizace přes middleware                            | UC-10   |
| FR-09  | Administrace API klíčů a health                        | UC-11/12|
| FR-10  | UI design specification                                | DC-01   |
| FR-11  | Backend kontrakt                                       | DC-02   |
| FR-12  | Konzistence UI ↔ kontrakt                              | DC-03   |

## 8. Nefunkční požadavky

- **NFR-01 Bezpečnost:** Přihlašovací údaje pouze na serveru, šifrovaně.
  V TV žádné credentials. API klíč v hlavičce `X-API-Key`. HTTPS všude.
- **NFR-02 Výkon:** Vyhledávání < 2 s, detail < 1,5 s, start přehrávání < 5 s.
- **NFR-03 Spolehlivost:** Middleware cachuje katalogy a detaily; při výpadku
  upstreamu vrací poslední známá data, pokud jsou k dispozici.
- **NFR-04 UX:** Plná obsluha dálkovým ovladačem, D-pad navigace, focus stavy,
  čitelné fonty z 3 m.
- **NFR-05 Pozorovatelnost:** Strukturované logy, health endpoint, metriky
  úspěšnosti adaptéru.
- **NFR-06 Údržba:** Adaptér pro upstream jako modul, konfigurovatelný bez
  změny API kontraktu. Konkrétní poskytovatel se doplní konfigurací.
- **NFR-07 Bezpečnost zařízení:** `allowBackup=false`, žádné logování citlivých
  hodnot v produkci.
- **NFR-08 Kontrakt:** API kontrakt je verzovaný a zpětně kompatibilní
  v rámci major verze.

## 9. Architektura
Google TV aplikace (Kotlin + Compose for TV + Media3 ExoPlayer)
│ HTTPS / JSON, hlavička X-API-Key
▼
Middleware (FastAPI / Node.js) – Raspberry Pi / NAS / mini PC
│ adaptér pro upstream (konfigurovatelný)
▼
Upstream API poskytovatele

## 10. Rizika a mitigace

| Riziko                                   | Dopad | Mitigace                                  |
|------------------------------------------|-------|-------------------------------------------|
| Změna upstream API                        | Vysoký| Adaptér jako modul, testy, monitoring     |
| Blokace / CAPTCHA na upstreamu            | Vysoký| Více strategií, fallback, manuální zásah  |
| Nestabilita session                       | Střední| Automatické obnovení, retry             |
| Právní / ToS aspekty                      | Vysoký| Pouze vlastní účet a legitimní obsah      |
| Bezpečnost middlewaru v LAN               | Střední| API klíč, VPN/allowlist, HTTPS           |
| Nekonzistence UI a kontraktu              | Střední| DC-03, CI validace OpenAPI              |

## 11. Metriky úspěchu

- Uživatel najde a spustí titul do 30 s od otevření aplikace.
- Přehrávání bez zaseknutí po dobu 45 min.
- Míra selhání startu přehrávání < 5 %.
- Žádné přihlašovací údaje uložené v TV zařízení (audit).
- OpenAPI validuje, UI pokrývá všechny UC.

## 12. Otevřené otázky

- Použít Python (FastAPI) nebo Node.js pro middleware?
- Která strategie pro upstream bude primární?
- Bude middleware přístupný jen z LAN, nebo i přes VPN?
- Synchronizovat historii/oblíbené mezi zařízeními, nebo jen lokálně?
