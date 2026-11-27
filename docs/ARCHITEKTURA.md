# Architektura

Jednomodulový projekt s jasně oddělenými vrstvami. Je záměrně jednoduchý (žádný DI framework ani clean-architecture use-casy). Až aplikace vyroste, dá se rozdělit do modulů podle složek.

```
app/src/main/java/cz/splnsito/shopais/
├── ShopAIsApp.kt          Application: spouští/zastavuje Realtime podle popředí a přihlášení
├── AppContainer.kt        ruční propojení závislostí (Supabase, Room, repozitáře, sync)
├── MainActivity.kt        Compose, splash, deep link shopais://join/KOD
├── domain/Catalog.kt      jednotky, kategorie, role, název aplikace
├── data/
│   ├── local/             Room: entity, DAO, databáze
│   ├── remote/            Supabase klient, DTO pro REST
│   ├── repo/              AuthRepository, TeamRepository (online RPC), ShoppingRepository (offline-first)
│   └── sync/              SyncEngine (push/pull), MergeRules, SyncWorker (WorkManager), RealtimeSync
└── ui/
    ├── theme/             barvy značky, typografie, tvary
    ├── components/        logo, prázdné stavy, dialogy, stav synchronizace, české chybové hlášky
    ├── navigation/        typově bezpečné trasy, přepínání přihlášen/odhlášen
    ├── auth/  teams/  team/  list/  profile/   obrazovky
```

## Obrazovky

1. **Přihlášení / registrace**: logo, nápis, e-mail, heslo a jméno.
2. **Týmy**: přehled mých týmů, „Nový tým“, „Připojit se kódem“, profil.
3. **Tým**: nákupní seznamy s průběhem (koupeno X z Y). Dlouhým stiskem nebo menu jde seznam přejmenovat nebo smazat.
4. **Členové**: role, pozvánka (kód + sdílení), správa rolí, odebrání člena, přejmenování týmu, odchod, smazání týmu.
5. **Seznam**:
   - položky k nákupu seskupené podle kategorie a sbalitelná sekce „Koupeno“,
   - rychlé přidání dole,
   - odškrtnutí zaškrtávátkem a smazání tažením doleva s možností vrátit,
   - klepnutím se otevře podrobný formulář.
6. **Profil**: jméno, stav synchronizace, ruční synchronizace a odhlášení.

## Proč takto

- **Offline-first přes Room:** UI čte jen z místní databáze (Flow), takže je vždy rychlé a funguje bez sítě.
- **Supabase přímo z aplikace, bez vlastního backendu:** oprávnění vynucuje PostgreSQL (RLS a funkce `SECURITY DEFINER`), takže zatím není potřeba vlastní server. Doménu splnsito.cz lze později použít pro e-maily (SMTP), odkazy pozvánek (App Links) nebo webovou verzi.
- **Realtime jen jako signál:** robustnější než zpracovávat obsah zpráv. Ztracená zpráva nic nerozbije.
- **Texty přímo v Compose (česky):** verze 1 je jen česká. Při překladu je vytáhneme do `strings.xml`.
