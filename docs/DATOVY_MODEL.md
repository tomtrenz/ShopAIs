# Datový model

## Verze 1: společné nákupy (`20261127000001_core.sql`)

```
auth.users 1─1 profiles
profiles  N─M teams        přes team_members (role: admin | member)
teams     1─N team_invites (kód, platnost 7 dní, max. 20 použití)
teams     1─N shopping_lists 1─N shopping_items
shopping_items → units (kód jednotky), categories (kód kategorie)
shopping_items.created_by / bought_by → profiles
```

| Tabulka | Účel | Poznámka |
|---|---|---|
| `profiles` | jméno viditelné v týmu | zakládá se triggerem při registraci |
| `teams` | domácnost nebo skupina | vytváří se jen RPC `create_team` (zakladatel = správce) |
| `team_members` | členství a role | mění se jen přes RPC; vždy zůstává alespoň 1 správce |
| `team_invites` | kódy pozvánek | čte jen správce; připojení přes `join_team_with_code` |
| `shopping_lists` | nákupní seznamy týmu | měkké mazání `deleted_at` |
| `shopping_items` | položky | `team_id` se odvozuje ze seznamu (pro RLS); volný text, `product_id` je volitelný |
| `units` | jednotky a převody | ks, bal, g, dkg, kg, ml, dl, l |
| `categories` | kategorie podle uspořádání obchodu | pevný číselník |

### Oprávnění (RLS)

- Vše týmové je vidět jen členům týmu (`is_team_member(team_id)`).
- Cizí `team_id` nebo `list_id` v požadavku nic nezpřístupní:
  - čtení vrátí 0 řádků,
  - zápis selže,
  - `team_id` položky přepíše trigger podle seznamu.
- Seznam smí smazat jen správce nebo autor. Položky smí upravovat a mazat každý člen týmu.
- Fyzické `DELETE` seznamů a položek je zakázané. Maže se jen měkce, tombstony jsou potřeba pro synchronizaci.
- Anonymní (nepřihlášený) přístup nemá k ničemu práva.

## Příprava: zásoby a katalog (`20261127000002_inventory_catalog.sql`)

Zatím **bez UI**. Schéma je hotové, aby šly funkce přidávat bez přestavby dat.

```
products 1─N product_barcodes (EAN; více EAN na výrobek)
products 1─1 product_nutrition (volitelné, na 100 g / 100 ml / porci)
products 1─N product_reviews (hodnocení 1–5 a komentář; viditelné v týmu)
products 1─N product_prices → stores (historie cen podle obchodu)
shopping_items.product_id → products (volitelně)

teams 1─N storage_locations (lednice, mrazák, spíž, vlastní)
teams 1─N stock_lots (konkrétní šarže: množství, jednotka, šarže, trvanlivost, otevřeno, místo)
stock_lots 1─N stock_movements (nákup, spotřeba, vyhození, přesun, otevření, úprava – jen přidávání)
teams 1─N stock_minimums (minimální zásoba výrobku/volného textu, volitelně pro místo)
stock_lots.source_item_id → shopping_items (přesun koupené položky do zásob)
```

### Klíčová rozhodnutí

- **Výrobek a zásoba jsou oddělené.** `products` je katalogová karta (co to je). `stock_lots` je konkrétní kus nebo balení doma (kolik, kde, do kdy). Jeden výrobek může mít mnoho šarží s různou expirací na různých místech.
- **EAN neurčuje šarži ani expiraci.** EAN vede jen na výrobek. Expirace a číslo šarže patří k `stock_lots`.
- **Volný text je plnohodnotný.** Položka nákupu i šarže mohou mít `product_id = null` a jen název.
- **Globální a týmové výrobky:**
  - Globální (`team_id is null`) čte každý přihlášený, zapisuje je jen server. Například budoucí funkce pro Open Food Facts, která ukládá `source_license` a odkaz kvůli uvádění zdroje.
  - Týmové (vlastní výrobky, i bez EAN) vidí a upravují jen členové týmu.
- **Jednotky:** množství je `numeric` a kód jednotky.
  - Převody uvnitř stejné dimenze (hmotnost, objem, počet) jdou přes `units.to_base`, například 1 kg = 1000 g a 15 dkg = 150 g.
  - Převod balení na hmotnost nebo objem jde přes velikost balení výrobku: `products.package_quantity` + `package_unit`, například 1 bal = 500 g.
  - Bez známého výrobku se „ks“ na „g“ nepřevádí. Funkce `Units.convert` vrátí `null`.
- **Historie pohybů je neměnná.** `stock_movements` jde jen přidávat. `stock_lots.quantity` drží aktuální zůstatek pro rychlé dotazy.

## Místní databáze (Room)

Místní databáze zrcadlí jen data v1: týmy, členy, seznamy a položky. K tomu má synchronizační sloupce (`isNew`, `dirtyFields`, `localRev`) a kurzory stahování. Schéma se exportuje do `app/schemas/`. Při změně entit zvyšte verzi `AppDatabase` a přidejte migraci, aby uživatelé nepřišli o neodeslaná data.
