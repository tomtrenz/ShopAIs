# ShopAIs

Nativní Android aplikace pro společné rodinné nákupy. Seznamy se mezi členy týmu (domácnosti) sdílejí v reálném čase a fungují i bez internetu.

> **ShopAIs** je pracovní název: shop + AI + špajz. Přejmenování popisuje kapitola [Přejmenování](#přejmenování).

## Co umí verze 0.1

- Registrace, přihlášení, odhlášení a profil (jméno viditelné v týmu).
- **Přihlášení přes Google** (systémový výběr účtu, bez prohlížeče) a **propojení** existujícího e-mailového účtu s Googlem v profilu.
- **Zámek otiskem prstu** (nebo obličejem či zámkem obrazovky). Je jen v telefonu a zapíná se v profilu. Aplikace se zamkne při spuštění a po 30 s na pozadí.
- Týmy, například „My“, „Rodiče“ nebo „Bráchové“. Jeden člověk může být ve více týmech a má v každém roli **správce** nebo **člen**.
- Pozvánka do týmu kódem (`ABCD-EFGH`) nebo odkazem `shopais://join/KOD`.
- Více nákupních seznamů v týmu.
- Položka obsahuje název, množství, jednotku, kategorii a poznámku. Jde ji přidat, upravit, smazat (s možností vrátit) a označit jako koupenou.
- U položky je vidět, kdo ji přidal a kdo ji koupil.
- Změny ostatních členů se zobrazí okamžitě (Supabase Realtime).
- Offline provoz. Změny se uloží v telefonu a odešlou po připojení (WorkManager).
- České rozhraní, světlý i tmavý vzhled.

Rychlé přidání rozumí zápisům „2 kg jablka“, „mléko 2 l“ nebo „3x rohlík“.

## Přidávání zvenku a AI asistenti

- **Hlasem:** podržte ikonu ShopAIs → *Přidat hlasem*, nebo ťukněte na mikrofon v seznamu. Rozumí větám typu „přidej do nákupu brambory dvě kila a mléko“ nebo „na grilovačku 6 klobás“.
- **Sdílením:** v jakékoli aplikaci (ChatGPT, Gemini, poznámky…) zvolte *Sdílet → ShopAIs*. Každý řádek se přidá jako položka.
- **Odkazem:** `shopais://add?text=brambory%202%20kg&list=Nákup`. Hodí se pro Tasker, Automate nebo NFC štítek.
- **ChatGPT / Claude přes MCP:** v aplikaci *Profil → AI asistenti → Propojit s ChatGPT* zkopíruje osobní odkaz `https://<projekt>.supabase.co/functions/v1/shopais-mcp/sai_…`. Postup v ChatGPT (Plus a vyšší):
  1. Na webu otevřete *Nastavení → Apps → Advanced settings* a zapněte **Developer mode**.
  2. Zvolte *Create*, vložte odkaz a jako přihlášení *No authentication*.
  3. Konektor pak funguje i v mobilní aplikaci ChatGPT.

  Nástroje: výpis seznamů, obsah seznamu, přidání položek, odškrtnutí, odebrání a nový seznam. Odkaz je jako heslo a jde zrušit v aplikaci.
  Gemini zatím aplikace třetích stran volat neumí. Google to chystá přes AppFunctions, které jsou v roce 2026 jen v privátním testu.

## Aktualizace (stabilní kanál)

Stálý odkaz na nejnovější stabilní APK: <https://github.com/tomtrenz/ShopAIs/releases/latest/download/ShopAIs.apk>

Aplikace jednou za 12 h zkontroluje poslední release na GitHubu. Pokud najde novější verzi, nabídne stažení. Pre-release (beta) verze GitHub do kanálu „latest“ nezahrnuje.

## Technologie

| Vrstva | Použito |
|---|---|
| UI | Kotlin, Jetpack Compose, Material 3, Navigation Compose |
| Místní data | Room (SQLite) |
| Synchronizace na pozadí | WorkManager |
| Server | Supabase: PostgreSQL + RLS, Auth (e-mail a heslo), Realtime |
| Klient Supabase | supabase-kt 3.9 + Ktor OkHttp |
| Sestavení | AGP 9.5, Gradle 9.9, Kotlin 2.4, compileSdk 37.1, minSdk 26 (Android 8.0) |

Architekturu, synchronizaci a datový model popisují soubory:

- [docs/ARCHITEKTURA.md](docs/ARCHITEKTURA.md): vrstvy projektu a kde co najdete.
- [docs/SYNC.md](docs/SYNC.md): pravidla synchronizace, souběžných úprav a mazání.
- [docs/DATOVY_MODEL.md](docs/DATOVY_MODEL.md): tabulky, vztahy a příprava na zásoby a katalog výrobků.

---

## Nastavení Supabase (jednou, zhruba 10 minut)

### 1. Projekt

1. Zaregistrujte se na <https://supabase.com> a klikněte na **New project**.
2. Vyberte region blízko ČR, například *Europe / Central EU (Frankfurt)*. Heslo k databázi nechte vygenerovat (*Generate a password*), aplikace ho nepotřebuje a v nastavení projektu ho jde kdykoli změnit.
   - Volbu *Grant API access to new tables automatically* nechte **vypnutou**. Migrace přidělují práva samy a jen tam, kde je potřeba.
3. Tarif **Free** stačí. Limity ověřené 27. 11. 2026:
   - 2 aktivní projekty, 500 MB databáze, 5 GB přenosu za měsíc, 50 000 aktivních uživatelů za měsíc.
   - Realtime: 200 současných připojení, 2 miliony zpráv za měsíc.
   - Projekt se **po týdnu bez aktivity uspí**. V dashboardu ho pak jedním kliknutím obnovíte (*Restore*).
   - Free tarif nemá automatické zálohy. Pro ostré používání zvažte tarif Pro nebo pravidelný `pg_dump`.
   - Vestavěný e-mail Supabase je jen pro testy: 2 zprávy za hodinu a jen na adresy členů vaší Supabase organizace. Proto v kroku 3 potvrzování e-mailem vypínáme.

### 2. Databáze (migrace)

V dashboardu otevřete **SQL Editor → New query**. Postupně vložte a spusťte (**Run**) tyto dva soubory:

Spouštějte je v pořadí podle čísla v názvu.

1. [`supabase/migrations/20261127000001_core.sql`](supabase/migrations/20261127000001_core.sql): profily, týmy, pozvánky, seznamy, položky, RLS a Realtime.
2. [`supabase/migrations/20261127000002_inventory_catalog.sql`](supabase/migrations/20261127000002_inventory_catalog.sql): příprava pro zásoby a katalog výrobků. Aplikace ji zatím nevyužívá, ale je dobré ji spustit hned.

Pokud máte nainstalované [Supabase CLI](https://supabase.com/docs/guides/cli), můžete místo toho použít `supabase link` a `supabase db push`.

### 3. Přihlašování

V **Authentication → Sign In / Providers → Email**:

- **Enable Email provider**: zapnuto.
- **Confirm email**: **vypnuto**. Registrace pak hned přihlásí a není potřeba e-mailový server.
- Doporučená minimální délka hesla je 8 znaků. Aplikace ji vyžaduje i sama.

> **Volitelně později: e-maily přes splnsito.cz**
> Až budete chtít potvrzování e-mailu nebo obnovu hesla, nastavte v **Authentication → Emails → SMTP Settings** SMTP server vaší domény (například `noreply@splnsito.cz`), zapněte *Confirm email* a do **URL Configuration → Redirect URLs** přidejte `shopais://auth-callback`. Aplikace na to už je připravená: po registraci s potvrzením zobrazí „Poslali jsme vám potvrzovací e-mail“.

### 4. Klíče pro aplikaci

V **Project Settings → API Keys** zkopírujte:

- **Project URL**, například `https://abcdefgh.supabase.co`.
- **Publishable key** (`sb_publishable_…`), případně starší **anon public** klíč.

> ⚠️ Klíč **secret / service_role** do aplikace **nikdy** nedávejte. Obchází všechna oprávnění. Aplikace ho nepotřebuje, protože vše hlídá RLS na serveru.

### 5. Přihlášení přes Google (volitelné)

1. V [Google Cloud Console](https://console.cloud.google.com) založte projekt a otevřete **Google Auth Platform**. Vyplňte název aplikace a e-mail a zvolte *Audience: External*.
2. **Clients → Create client** založte dva klienty:
   - **Web application** s *Authorized redirect URI* `https://<projekt>.supabase.co/auth/v1/callback`. Jeho **Client ID** potřebuje Supabase i aplikace.
   - **Android** s package name `cz.splnsito.shopais` a otiskem **SHA-1** podpisového klíče. U debug klíče ho zjistíte příkazem níže pod tímto seznamem. Každý počítač má svůj debug klíč, takže kdo sestavuje aplikaci jinde, přidá další Android klienta se svým SHA-1.
3. V Supabase otevřete **Authentication → Sign In / Providers → Google**:
   - zapněte *Enable Sign in with Google*,
   - do *Client IDs* vložte Client ID webového klienta,
   - *Client Secret* nechte prázdný, Android přihlášení ho nepotřebuje.
4. Ve stejné sekci zapněte **Allow manual linking**, aby šlo propojit e-mailový účet s Googlem.
5. Do `local.properties` přidejte `GOOGLE_WEB_CLIENT_ID=…` (Client ID webového klienta). Bez něj se tlačítko Google v aplikaci nezobrazí.
6. Dokud je aplikace v Google Auth Platform v režimu **Testing**, přihlásí se jen uživatelé přidaní v *Audience → Test users* (max. 100). Pro zveřejnění (*Publish app*) je potřeba vyplnit *Branding* včetně odkazu na zásady ochrany osobních údajů.

Otisk SHA-1 debug klíče zjistíte takto:

```bash
keytool -list -v -keystore ~/.android/debug.keystore -alias androiddebugkey -storepass android | grep SHA1
```

Nakonec spusťte migrace `20261127000003_google_profile_name.sql` (jméno profilu z Google účtu), `20261127000004_delete_account.sql` (smazání účtu z aplikace) a `20261127000005_mcp.sql` (AI asistenti).

### 6. MCP server pro AI asistenty (volitelné)

1. V Supabase otevřete **Edge Functions → Deploy a new function → Via Editor**.
2. Vložte `supabase/functions/shopais-mcp/index.ts` a funkci pojmenujte `shopais-mcp`. Případně použijte CLI: `supabase functions deploy shopais-mcp --no-verify-jwt`.
3. V *Settings* funkce vypněte **Verify JWT**. Funkce místo toho ověřuje osobní token a nemá žádný privilegovaný klíč, oprávnění hlídají databázové funkce `mcp_*`.

---

## Spuštění v Android Studiu

1. Naklonujte repozitář:
   ```bash
   git clone https://github.com/tomtrenz/ShopAIs.git
   ```
2. V Android Studiu (2026.2 nebo novějším) zvolte **File → Open** a vyberte složku projektu. Počkejte na *Gradle Sync*.
   - Pokud Studio nahlásí chybějící **Android SDK Platform 37.1**, nainstalujte ji podle nabídky, nebo přes **Tools → SDK Manager → SDK Platforms**.
3. V kořeni projektu vytvořte soubor `local.properties`. Bývá tam už řádek `sdk.dir`, který doplnilo Studio. Přidejte do něj:
   ```properties
   SUPABASE_URL=https://abcdefgh.supabase.co
   SUPABASE_PUBLISHABLE_KEY=sb_publishable_xxxxxxxx
   ```
   Soubor je v `.gitignore` a do Gitu se nedostane. Vzor najdete v `local.properties.example`.
4. Vyberte zařízení a klikněte na ▶ **Run**:
   - **Emulátor**: Device Manager → **Pixel 6a** (systémový obraz s Google Play, arm64).
   - **Telefon** (například vivo): Nastavení → O telefonu → 7× klepnout na *Verze softwaru*. Pak v *Možnostech pro vývojáře* zapnout **Ladění USB**. Na vivo navíc zapnout **Instalace přes USB**, což může vyžadovat přihlášení k vivo účtu. Telefon připojte kabelem, nebo použijte *Bezdrátové ladění*.

Z příkazové řádky jde sestavit APK takto:

```bash
./gradlew assembleDebug
```

APK vznikne v `app/build/outputs/apk/debug/app-debug.apk`.

### Vyzkoušení na dvou telefonech

1. Na telefonu A se zaregistrujte, založte tým „My“ a vytvořte seznam.
2. Na telefonu A otevřete **Členové → Pozvat do týmu** a kód pošlete přes **Sdílet**.
3. Na telefonu B se zaregistrujte jiným e-mailem a zvolte **Připojit se kódem**.
4. Přidávejte a odškrtávejte položky na obou telefonech. Změny se objeví do vteřiny.
5. **Test offline:** na telefonu B zapněte režim Letadlo a přidejte, upravte nebo smažte pár položek. Nahoře se ukáže „Offline · N změn čeká“. Mezitím měňte stejný seznam na telefonu A. Po vypnutí režimu Letadlo se vše sloučí podle pravidel v [docs/SYNC.md](docs/SYNC.md).

---

## Testy

```bash
./gradlew :app:testDebugUnitTest
```

Unit testy ověřují slučování offline změn, parser rychlého přidání a převody jednotek.

```bash
cd supabase/tests && npm install && npm test
```

Testy databáze a oprávnění (81 scénářů) spouští všechny migrace na lokálním PostgreSQL (PGlite) s napodobeným Supabase Auth. Ověřují:

- izolaci týmů (cizí ID v požadavku nic nezpřístupní),
- role správce a člena,
- pozvánky,
- že nelze podvrhnout, kdo položku přidal nebo koupil,
- slučování souběžných úprav po polích,
- idempotentní odesílání (žádné duplicity),
- konečnost mazání (smazané se nevrací),
- přípravu zásob a katalogu.

Spouští se na Node.js 18+ a nepotřebuje účet Supabase ani Docker.

## Web a zásady ochrany osobních údajů

Stránka aplikace a zásady ochrany osobních údajů jsou ve složce `docs/` a zveřejňují se přes GitHub Pages:

- <https://tomtrenz.github.io/ShopAIs/>
- <https://tomtrenz.github.io/ShopAIs/privacy/>

Odkaz na zásady je i v aplikaci. Účet jde smazat v *Profil → Smazat účet*. Obojí vyžadují Google (přihlášení Googlem) i Google Play.

## Přejmenování

Název je soustředěný na několik míst:

- `app/src/main/res/values/strings.xml`: `app_name` (název pod ikonou),
- `app/src/main/java/.../domain/Catalog.kt`: `AppInfo.NAME` a `INVITE_SCHEME`,
- `AndroidManifest.xml`: `android:scheme="shopais"` (odkazy pozvánek),
- `SupabaseProvider.kt`: `scheme` pro budoucí e-mailové odkazy,
- `app/build.gradle.kts`: `applicationId` (mění identitu aplikace v obchodě; před prvním vydáním).

Balíček v kódu (`cz.splnsito.shopais`) přejmenovávat nemusíte.

## Co zatím chybí a plán

- **Integrace mimo v1:** skenování čárových kódů, Open Food Facts (licence ODbL, nutné uvádět zdroj), ruční zadání výrobku s fotkou a odkaz na vyhledání EAN. Databáze je na ně připravená, aplikace na nich nezávisí. Kalorické Tabulky jen s oficiálním API nebo se souhlasem provozovatele.
- **Odkazy pozvánek přes `https://splnsito.cz/...`** (Android App Links) vyžadují ověřený hosting souboru `/.well-known/assetlinks.json`. Zatím se používá kód a odkaz `shopais://join/KOD`.
- Před vydáním do Google Play: vlastní podpisový klíč (release se zatím podepisuje ladicím klíčem) a zásady ochrany osobních údajů.
