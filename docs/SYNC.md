# Synchronizace, souběžné úpravy a mazání

Cíl: aplikace funguje stejně online i offline a změny od více lidí se sloučí předvídatelně. Nevznikají duplicity a smazané věci se nevracejí.

## Jak to funguje

```
 UI ──zápis──▶ Room (místní DB) ──▶ označí řádek jako neodeslaný ──▶ WorkManager (až bude síť)
  ▲                                                                      │
  └──── Flow z Room ◀── sloučení ◀── stažení změn (REST, RLS) ◀── SyncEngine ──▶ odeslání změn (REST, RLS)
                                         ▲
                       Supabase Realtime ┘ („něco se změnilo“ → spusť synchronizaci)
```

1. **Zápis vždy nejdřív místně.** Každá úprava se okamžitě uloží do Room a UI ji hned zobrazí. Řádek dostane příznaky:
   - `isNew`: řádek ještě není na serveru,
   - `dirtyFields`: seznam změněných sloupců, například `name,is_bought`,
   - `localRev`: počítadlo místních úprav.
2. **Odeslání (push).** `SyncEngine` projde neodeslané řádky. Nejdřív odešle seznamy, potom položky.
   - Nový řádek se vloží jako `INSERT … ON CONFLICT (id) DO NOTHING`.
   - Existující řádek dostane `UPDATE` **jen změněných sloupců**.
3. **Stažení (pull).** Přírůstkově se stáhne vše, kde `updated_at >= poslední kurzor − 2 minuty`. Výsledek se sloučí s místními daty, viz pravidla níže.
4. **Spouštění.**
   - Po každé místní změně (WorkManager s podmínkou „připojeno k síti“ a s opakováním při chybě).
   - Po signálu z Realtime (s 300 ms zpožděním, aby se sloučily rychlé série změn).
   - Při otevření aplikace a jednou za hodinu na pozadí jako pojistka.
   - Vždy běží nejvýš jedna synchronizace najednou (Mutex) a celá je **idempotentní**: lze ji kdykoli přerušit a zopakovat.

Realtime slouží jen jako „zvonek“. Data se vždy čtou přes REST se stejnými oprávněními. Když se zpráva ztratí, například při výpadku sítě, další synchronizace stav dorovná.

## Pravidla

| # | Situace | Pravidlo |
|---|---|---|
| 1 | Opakované odeslání téže položky (ztracená odpověď, restart, retry) | ID (UUID) vzniká v telefonu, server má `ON CONFLICT DO NOTHING`. **Duplicita nevznikne.** |
| 2 | Dva lidé změní **různá** pole téže položky (A množství, B „koupeno“) | Posílají se jen změněné sloupce. **Zachovají se obě změny.** |
| 3 | Dva lidé změní **totéž** pole | **Vyhraje změna, která dorazí na server později.** Druhý telefon ji při příští synchronizaci převezme. |
| 4 | Položka je smazaná a někdo ji mezitím offline upravil | **Smazání vyhrává vždy.** Server smazaný řádek odmítne měnit a klient tombstone převezme i přes neodeslané úpravy. **Smazané se nevrátí.** |
| 5 | Někdo offline přidá položku do seznamu, který jiný člen mezitím smazal | Položka se na serveru založí rovnou jako smazaná a z telefonu zmizí. |
| 6 | Uživatel upraví položku během jejího odesílání | Po odeslání se příznak „neodesláno“ smaže jen tehdy, když se `localRev` nezměnil. Nová úprava se odešle v dalším kole. |
| 7 | Kdo položku přidal nebo koupil, časy `created_at`, `updated_at`, `deleted_at` | Určuje **výhradně server** (`auth.uid()`, `now()`). Klient je nemůže podvrhnout. Místní hodnoty jsou jen dočasný odhad pro okamžité zobrazení. |
| 8 | Server požadavek trvale odmítne (4xx kromě 401/408/429, například ztráta členství) | Klient převezme stav serveru. Řádek, který uživatel nevidí, se z telefonu odstraní. |
| 9 | Uživatel byl z týmu odebrán | Při příští synchronizaci týmů se data týmu z telefonu smažou. |
| 10 | Odhlášení | Místní databáze se vymaže (data nezůstanou dalšímu účtu na sdíleném telefonu). Před odhlášením s neodeslanými změnami aplikace varuje. |

### „Zpět“ po smazání

Smazání se dá vrátit tlačítkem *Zpět* jen do chvíle, kdy odejde na server. Potom už platí pravidlo 4. Je to záměr: jinak by smazání mohlo „obživnout“ na ostatních telefonech.

### Proč 2minutový překryv při stahování

`updated_at` nastavuje server na začátku transakce. Transakce, která začala dřív, ale potvrdila se později, by mohla mít čas menší než už stažený kurzor. Překryv zajistí, že ji klient neminul. Opakované zpracování téhož řádku je díky pravidlům neškodné.

### Úklid

Tombstony (smazané položky) se z telefonu mažou po 7 dnech. Na serveru zůstávají kvůli klientům, kteří byli dlouho offline. Pokud to bude potřeba, můžeme je později mazat například po 90 dnech (pg_cron).

## Co vyžaduje připojení

Tyto akce vyžadují internet, protože mění oprávnění a musí je okamžitě potvrdit server:

- založení a smazání týmu,
- pozvánky a připojení kódem,
- změny rolí a odchod z týmu.

Offline se zobrazí srozumitelná chyba. Seznamy a položky fungují offline plně.
