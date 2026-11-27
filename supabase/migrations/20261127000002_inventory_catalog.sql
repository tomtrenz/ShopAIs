-- =============================================================================
-- ShopAIs – příprava pro budoucí funkce (zatím BEZ uživatelského rozhraní)
--   A) katalog výrobků (EAN, značka, balení, fotografie, nutriční údaje, hodnocení, ceny)
--   B) domácí zásoby (místa, šarže s expirací, pohyby, minimální zásoby)
-- =============================================================================
-- Klíčové principy:
--  * Výrobek (katalog) ≠ zásoba. Jeden výrobek může mít mnoho šarží (stock_lots)
--    s různou expirací a na různých místech. EAN určuje výrobek, NE šarži ani expiraci.
--  * Položka nákupu i šarže fungují i jako volný text bez vazby na výrobek (product_id null).
--  * Výrobky jsou buď globální (team_id null – např. převzaté z Open Food Facts, zapisuje
--    jen server/servisní funkce), nebo týmové (vlastní výrobky, i bez EAN).
--  * Množství = numeric + kód jednotky (public.units). Převod v rámci dimenze přes
--    units.to_base; převod „bal“ ↔ g/ml přes velikost balení výrobku
--    (products.package_quantity + package_unit), např. 1 bal = 500 g.
-- =============================================================================

-- ---------------------------- A) Katalog výrobků ----------------------------

create table public.products (
    id                uuid primary key default gen_random_uuid(),
    team_id           uuid references public.teams (id) on delete cascade, -- null = globální katalog
    name              text not null check (char_length(btrim(name)) between 1 and 200),
    brand             text,
    category          text references public.categories (code),
    package_quantity  numeric(12, 3) check (package_quantity is null or package_quantity > 0),
    package_unit      text references public.units (code),
    default_unit      text references public.units (code),
    image_path        text,       -- cesta v Supabase Storage nebo URL zdroje
    image_source      text,       -- např. 'off' (Open Food Facts) / 'user'
    source            text not null default 'user' check (source in ('user', 'off', 'import')),
    source_ref        text,       -- např. kód produktu v Open Food Facts
    source_license    text,       -- např. 'ODbL 1.0' / 'CC BY-SA 3.0' (uvádění zdroje)
    created_by        uuid references public.profiles (id) on delete set null,
    created_at        timestamptz not null default now(),
    updated_at        timestamptz not null default now(),
    deleted_at        timestamptz
);
create index products_team_idx on public.products (team_id);

-- Jeden výrobek může mít více EAN (různá balení / změny obalu).
create table public.product_barcodes (
    id          uuid primary key default gen_random_uuid(),
    product_id  uuid not null references public.products (id) on delete cascade,
    team_id     uuid references public.teams (id) on delete cascade, -- kopie z products kvůli RLS
    barcode     text not null check (barcode ~ '^[0-9]{6,14}$'),
    created_at  timestamptz not null default now()
);
-- Globálně unikátní EAN; v rámci týmu také (tým může mít vlastní přiřazení).
create unique index product_barcodes_global_uq on public.product_barcodes (barcode) where team_id is null;
create unique index product_barcodes_team_uq on public.product_barcodes (team_id, barcode) where team_id is not null;

create table public.product_nutrition (
    product_id      uuid primary key references public.products (id) on delete cascade,
    basis           text not null default '100g' check (basis in ('100g', '100ml', 'serving')),
    serving_size    numeric(10, 2),
    energy_kj       numeric(10, 2),
    energy_kcal     numeric(10, 2),
    fat             numeric(10, 2),
    saturated_fat   numeric(10, 2),
    carbohydrates   numeric(10, 2),
    sugars          numeric(10, 2),
    fiber           numeric(10, 2),
    protein         numeric(10, 2),
    salt            numeric(10, 2),
    source          text,
    updated_at      timestamptz not null default now()
);

-- Hodnocení a komentáře – viditelné v rámci týmu.
create table public.product_reviews (
    id          uuid primary key default gen_random_uuid(),
    product_id  uuid not null references public.products (id) on delete cascade,
    team_id     uuid not null references public.teams (id) on delete cascade,
    user_id     uuid not null references public.profiles (id) on delete cascade default auth.uid(),
    rating      smallint check (rating between 1 and 5),
    comment     text check (comment is null or char_length(comment) <= 2000),
    created_at  timestamptz not null default now(),
    updated_at  timestamptz not null default now(),
    unique (product_id, team_id, user_id)
);

create table public.stores (
    id          uuid primary key default gen_random_uuid(),
    team_id     uuid not null references public.teams (id) on delete cascade,
    name        text not null check (char_length(btrim(name)) between 1 and 100),
    created_at  timestamptz not null default now(),
    deleted_at  timestamptz
);

create table public.product_prices (
    id           uuid primary key default gen_random_uuid(),
    product_id   uuid not null references public.products (id) on delete cascade,
    team_id      uuid not null references public.teams (id) on delete cascade,
    store_id     uuid references public.stores (id) on delete set null,
    price        numeric(10, 2) not null check (price >= 0),
    currency     text not null default 'CZK',
    quantity     numeric(12, 3),
    unit         text references public.units (code),
    observed_at  timestamptz not null default now(),
    created_by   uuid references public.profiles (id) on delete set null default auth.uid()
);
create index product_prices_product_idx on public.product_prices (product_id, observed_at desc);

-- Vazba položky nákupu na výrobek (volitelná – volný text zůstává hlavní cestou).
alter table public.shopping_items
    add column product_id uuid references public.products (id) on delete set null;

-- ---------------------------- B) Domácí zásoby ----------------------------

create table public.storage_locations (
    id          uuid primary key default gen_random_uuid(),
    team_id     uuid not null references public.teams (id) on delete cascade,
    name        text not null check (char_length(btrim(name)) between 1 and 60),
    kind        text not null default 'other' check (kind in ('fridge', 'freezer', 'pantry', 'other')),
    sort_order  int not null default 0,
    created_at  timestamptz not null default now(),
    updated_at  timestamptz not null default now(),
    deleted_at  timestamptz
);
create index storage_locations_team_idx on public.storage_locations (team_id);

-- Šarže = konkrétní kus/balení v domácnosti (s vlastní expirací a místem).
create table public.stock_lots (
    id                uuid primary key default gen_random_uuid(),
    team_id           uuid not null references public.teams (id) on delete cascade,
    product_id        uuid references public.products (id) on delete set null,
    name              text not null check (char_length(btrim(name)) between 1 and 200), -- volný text / kopie názvu výrobku
    location_id       uuid references public.storage_locations (id) on delete set null,
    quantity          numeric(12, 3) not null check (quantity >= 0),  -- aktuální zbývající množství
    unit              text references public.units (code),
    lot_number        text,          -- šarže výrobce (je-li uvedena)
    best_before       date,          -- minimální trvanlivost
    use_by            date,          -- spotřebujte do
    opened_on         date,
    purchased_on      date,
    source_item_id    uuid references public.shopping_items (id) on delete set null, -- z jaké položky nákupu vznikla
    created_by        uuid references public.profiles (id) on delete set null default auth.uid(),
    created_at        timestamptz not null default now(),
    updated_at        timestamptz not null default now(),
    deleted_at        timestamptz
);
create index stock_lots_team_idx on public.stock_lots (team_id, updated_at);
create index stock_lots_expiry_idx on public.stock_lots (team_id, coalesce(use_by, best_before)) where deleted_at is null;

-- Historie pohybů (neměnná, jen se přidává).
create table public.stock_movements (
    id                uuid primary key default gen_random_uuid(),
    team_id           uuid not null references public.teams (id) on delete cascade,
    lot_id            uuid not null references public.stock_lots (id) on delete cascade,
    kind              text not null check (kind in ('purchase', 'consume', 'discard', 'move', 'open', 'adjust')),
    quantity_delta    numeric(12, 3) not null default 0,   -- záporné = úbytek
    unit              text references public.units (code),
    from_location_id  uuid references public.storage_locations (id) on delete set null,
    to_location_id    uuid references public.storage_locations (id) on delete set null,
    note              text,
    occurred_at       timestamptz not null default now(),
    created_by        uuid references public.profiles (id) on delete set null default auth.uid()
);
create index stock_movements_lot_idx on public.stock_movements (lot_id, occurred_at);

create table public.stock_minimums (
    id            uuid primary key default gen_random_uuid(),
    team_id       uuid not null references public.teams (id) on delete cascade,
    product_id    uuid references public.products (id) on delete cascade,
    name          text,                -- pro minimum bez vazby na výrobek
    location_id   uuid references public.storage_locations (id) on delete cascade,
    min_quantity  numeric(12, 3) not null check (min_quantity > 0),
    unit          text references public.units (code),
    created_at    timestamptz not null default now(),
    check (product_id is not null or name is not null)
);

-- ---------------------------- RLS ----------------------------

alter table public.products          enable row level security;
alter table public.product_barcodes  enable row level security;
alter table public.product_nutrition enable row level security;
alter table public.product_reviews   enable row level security;
alter table public.stores            enable row level security;
alter table public.product_prices    enable row level security;
alter table public.storage_locations enable row level security;
alter table public.stock_lots        enable row level security;
alter table public.stock_movements   enable row level security;
alter table public.stock_minimums    enable row level security;

-- Výrobky: globální čte každý přihlášený; týmové jen členové. Globální zapisuje jen server.
create policy products_read on public.products for select to authenticated
    using (team_id is null or public.is_team_member(team_id));
create policy products_write on public.products for insert to authenticated
    with check (team_id is not null and public.is_team_member(team_id));
create policy products_update on public.products for update to authenticated
    using (team_id is not null and public.is_team_member(team_id))
    with check (team_id is not null and public.is_team_member(team_id));

create policy barcodes_read on public.product_barcodes for select to authenticated
    using (team_id is null or public.is_team_member(team_id));
create policy barcodes_insert on public.product_barcodes for insert to authenticated
    with check (team_id is not null and public.is_team_member(team_id)
                and exists (select 1 from public.products p where p.id = product_id and p.team_id = product_barcodes.team_id));

create policy nutrition_read on public.product_nutrition for select to authenticated
    using (exists (select 1 from public.products p where p.id = product_id
                   and (p.team_id is null or public.is_team_member(p.team_id))));
create policy nutrition_write on public.product_nutrition for all to authenticated
    using (exists (select 1 from public.products p where p.id = product_id
                   and p.team_id is not null and public.is_team_member(p.team_id)))
    with check (exists (select 1 from public.products p where p.id = product_id
                   and p.team_id is not null and public.is_team_member(p.team_id)));

create policy reviews_read on public.product_reviews for select to authenticated
    using (public.is_team_member(team_id));
create policy reviews_insert on public.product_reviews for insert to authenticated
    with check (user_id = (select auth.uid()) and public.is_team_member(team_id));
create policy reviews_update on public.product_reviews for update to authenticated
    using (user_id = (select auth.uid())) with check (user_id = (select auth.uid()) and public.is_team_member(team_id));
create policy reviews_delete on public.product_reviews for delete to authenticated
    using (user_id = (select auth.uid()));

-- Ostatní týmové tabulky: plný přístup pro členy týmu.
do $$
declare t text;
begin
    foreach t in array array['stores', 'product_prices', 'storage_locations', 'stock_lots', 'stock_minimums'] loop
        execute format('create policy %1$s_member_all on public.%1$s for all to authenticated
                        using (public.is_team_member(team_id)) with check (public.is_team_member(team_id))', t);
    end loop;
end;
$$;

-- Pohyby se jen čtou a přidávají (historie se nepřepisuje).
create policy movements_read on public.stock_movements for select to authenticated
    using (public.is_team_member(team_id));
create policy movements_insert on public.stock_movements for insert to authenticated
    with check (public.is_team_member(team_id)
                and exists (select 1 from public.stock_lots l where l.id = lot_id and l.team_id = stock_movements.team_id));

-- Explicitní práva pro Data API (viz poznámka v core migraci); řádky omezuje RLS.
grant select, insert, update on public.products to authenticated;
grant select, insert on public.product_barcodes, public.stock_movements to authenticated;
grant select, insert, update, delete on public.product_nutrition, public.product_reviews, public.stores,
    public.product_prices, public.storage_locations, public.stock_lots, public.stock_minimums to authenticated;

revoke all on public.products, public.product_barcodes, public.product_nutrition, public.product_reviews,
    public.stores, public.product_prices, public.storage_locations, public.stock_lots,
    public.stock_movements, public.stock_minimums from anon;
revoke update, delete on public.stock_movements from authenticated;
revoke delete on public.products from authenticated;

-- Položka nákupu smí odkazovat jen na výrobek, který daný tým vidí.
create or replace function public.shopping_items_check_product()
returns trigger language plpgsql as $$
begin
    if new.product_id is not null and not exists (
        select 1 from public.products p
        where p.id = new.product_id and (p.team_id is null or p.team_id = new.team_id)
    ) then
        raise exception 'PRODUCT_NOT_ALLOWED' using errcode = '42501';
    end if;
    return new;
end;
$$;
create trigger shopping_items_product_check
    before insert or update of product_id on public.shopping_items
    for each row execute function public.shopping_items_check_product();

-- Šarže a pohyby: kontrola, že místo a výrobek patří stejnému týmu.
create or replace function public.stock_lots_check_refs()
returns trigger language plpgsql as $$
begin
    if new.location_id is not null and not exists (
        select 1 from public.storage_locations s where s.id = new.location_id and s.team_id = new.team_id
    ) then
        raise exception 'LOCATION_NOT_ALLOWED' using errcode = '42501';
    end if;
    if new.product_id is not null and not exists (
        select 1 from public.products p where p.id = new.product_id and (p.team_id is null or p.team_id = new.team_id)
    ) then
        raise exception 'PRODUCT_NOT_ALLOWED' using errcode = '42501';
    end if;
    if tg_op = 'UPDATE' then
        new.team_id := old.team_id;
    end if;
    new.updated_at := now();
    return new;
end;
$$;
create trigger stock_lots_check before insert or update on public.stock_lots
    for each row execute function public.stock_lots_check_refs();
