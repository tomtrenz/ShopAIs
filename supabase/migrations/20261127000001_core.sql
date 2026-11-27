-- =============================================================================
-- ShopAIs – základní schéma v1: profily, týmy, členství, pozvánky, nákupní seznamy
-- =============================================================================
-- Bezpečnostní model:
--  * Aplikace používá jen veřejný (anon/publishable) klíč + JWT přihlášeného uživatele.
--  * Každá tabulka má zapnuté RLS. Přístup k datům týmu má jen jeho člen
--    (funkce is_team_member). Změna ID v požadavku nic nezpřístupní.
--  * Operace, které mění členství (založení týmu, pozvánky, role, odchod),
--    jdou jen přes funkce SECURITY DEFINER, které samy kontrolují roli.
--  * Kdo položku přidal/koupil a časové údaje nastavuje server (triggery),
--    klient je nemůže podvrhnout.
-- =============================================================================

-- ---------- Číselníky (sdílené, jen ke čtení) ----------

create table public.units (
    code        text primary key,
    name_cs     text not null,
    dimension   text not null check (dimension in ('count', 'package', 'mass', 'volume')),
    -- násobek základní jednotky dimenze: ks / bal / g / ml
    to_base     numeric not null check (to_base > 0),
    sort_order  int not null default 0
);

insert into public.units (code, name_cs, dimension, to_base, sort_order) values
    ('ks',  'kus',       'count',   1,    1),
    ('bal', 'balení',    'package', 1,    2),
    ('g',   'gram',      'mass',    1,    3),
    ('dkg', 'dekagram',  'mass',    10,   4),
    ('kg',  'kilogram',  'mass',    1000, 5),
    ('ml',  'mililitr',  'volume',  1,    6),
    ('dl',  'decilitr',  'volume',  100,  7),
    ('l',   'litr',      'volume',  1000, 8);

create table public.categories (
    code        text primary key,
    name_cs     text not null,
    sort_order  int not null default 0
);

insert into public.categories (code, name_cs, sort_order) values
    ('produce',   'Ovoce a zelenina',      1),
    ('bakery',    'Pečivo',                2),
    ('dairy',     'Mléčné a vejce',        3),
    ('meat',      'Maso a ryby',           4),
    ('frozen',    'Mražené',               5),
    ('pantry',    'Trvanlivé',             6),
    ('drinks',    'Nápoje',                7),
    ('sweets',    'Sladkosti a snacky',    8),
    ('household', 'Drogerie a domácnost',  9),
    ('other',     'Ostatní',              10);

-- ---------- Profily ----------

create table public.profiles (
    id            uuid primary key references auth.users (id) on delete cascade,
    display_name  text not null check (char_length(btrim(display_name)) between 1 and 60),
    created_at    timestamptz not null default now(),
    updated_at    timestamptz not null default now()
);

-- ---------- Týmy a členství ----------

create table public.teams (
    id          uuid primary key default gen_random_uuid(),
    name        text not null check (char_length(btrim(name)) between 1 and 60),
    created_by  uuid references public.profiles (id) on delete set null,
    created_at  timestamptz not null default now(),
    updated_at  timestamptz not null default now()
);

create table public.team_members (
    team_id     uuid not null references public.teams (id) on delete cascade,
    user_id     uuid not null references public.profiles (id) on delete cascade,
    role        text not null default 'member' check (role in ('admin', 'member')),
    joined_at   timestamptz not null default now(),
    updated_at  timestamptz not null default now(),
    primary key (team_id, user_id)
);
create index team_members_user_idx on public.team_members (user_id);

create table public.team_invites (
    id          uuid primary key default gen_random_uuid(),
    team_id     uuid not null references public.teams (id) on delete cascade,
    code        text not null unique check (code ~ '^[A-Z2-9]{8}$'),
    created_by  uuid references public.profiles (id) on delete set null,
    created_at  timestamptz not null default now(),
    expires_at  timestamptz not null default now() + interval '7 days',
    max_uses    int not null default 20 check (max_uses > 0),
    use_count   int not null default 0,
    revoked_at  timestamptz
);
create index team_invites_team_idx on public.team_invites (team_id);

-- ---------- Nákupní seznamy a položky ----------
-- ID generuje klient (UUID) => opakované odeslání nevytvoří duplicitu.
-- Mazání je měkké (deleted_at) a konečné => smazaná položka se nevrátí.

create table public.shopping_lists (
    id          uuid primary key default gen_random_uuid(),
    team_id     uuid not null references public.teams (id) on delete cascade,
    name        text not null check (char_length(btrim(name)) between 1 and 60),
    created_by  uuid references public.profiles (id) on delete set null,
    created_at  timestamptz not null default now(),
    updated_at  timestamptz not null default now(),
    deleted_at  timestamptz
);
create index shopping_lists_team_updated_idx on public.shopping_lists (team_id, updated_at);
create index shopping_lists_updated_idx on public.shopping_lists (updated_at);

create table public.shopping_items (
    id          uuid primary key default gen_random_uuid(),
    list_id     uuid not null references public.shopping_lists (id) on delete cascade,
    -- odvozeno ze seznamu triggerem; slouží pro rychlé RLS a filtrování
    team_id     uuid not null references public.teams (id) on delete cascade,
    name        text not null check (char_length(btrim(name)) between 1 and 200),
    quantity    numeric(12, 3) check (quantity is null or quantity > 0),
    unit        text references public.units (code),
    category    text references public.categories (code),
    note        text check (note is null or char_length(note) <= 1000),
    is_bought   boolean not null default false,
    bought_by   uuid references public.profiles (id) on delete set null,
    bought_at   timestamptz,
    created_by  uuid references public.profiles (id) on delete set null,
    created_at  timestamptz not null default now(),
    updated_at  timestamptz not null default now(),
    deleted_at  timestamptz
);
create index shopping_items_list_idx on public.shopping_items (list_id);
create index shopping_items_team_updated_idx on public.shopping_items (team_id, updated_at);
create index shopping_items_updated_idx on public.shopping_items (updated_at);

-- =============================================================================
-- Pomocné funkce pro RLS (SECURITY DEFINER, aby nevznikala rekurze přes RLS)
-- =============================================================================

create or replace function public.is_team_member(p_team_id uuid)
returns boolean language sql stable security definer set search_path = '' as $$
    select exists (
        select 1 from public.team_members m
        where m.team_id = p_team_id and m.user_id = (select auth.uid())
    );
$$;

create or replace function public.is_team_admin(p_team_id uuid)
returns boolean language sql stable security definer set search_path = '' as $$
    select exists (
        select 1 from public.team_members m
        where m.team_id = p_team_id and m.user_id = (select auth.uid()) and m.role = 'admin'
    );
$$;

create or replace function public.shares_team_with(p_user_id uuid)
returns boolean language sql stable security definer set search_path = '' as $$
    select exists (
        select 1
        from public.team_members a
        join public.team_members b on a.team_id = b.team_id
        where a.user_id = (select auth.uid()) and b.user_id = p_user_id
    );
$$;

-- =============================================================================
-- Triggery
-- =============================================================================

-- Profil se založí automaticky při registraci (jméno z user metadata).
create or replace function public.handle_new_user()
returns trigger language plpgsql security definer set search_path = '' as $$
begin
    insert into public.profiles (id, display_name)
    values (
        new.id,
        left(coalesce(nullif(btrim(new.raw_user_meta_data ->> 'display_name'), ''),
                      split_part(coalesce(new.email, 'uživatel'), '@', 1)), 60)
    )
    on conflict (id) do nothing;
    return new;
end;
$$;

create trigger on_auth_user_created
    after insert on auth.users
    for each row execute function public.handle_new_user();

create or replace function public.touch_updated_at()
returns trigger language plpgsql as $$
begin
    new.updated_at := now();
    return new;
end;
$$;

create trigger profiles_touch before update on public.profiles
    for each row execute function public.touch_updated_at();

create or replace function public.teams_guard()
returns trigger language plpgsql as $$
begin
    new.id := old.id;
    new.created_by := old.created_by;
    new.created_at := old.created_at;
    new.updated_at := now();
    return new;
end;
$$;

create trigger teams_guard before update on public.teams
    for each row execute function public.teams_guard();

-- ----- Seznamy -----
create or replace function public.shopping_lists_before_insert()
returns trigger language plpgsql as $$
begin
    new.created_by := auth.uid();
    new.created_at := now();
    new.updated_at := now();
    if new.deleted_at is not null then new.deleted_at := now(); end if;
    return new;
end;
$$;

create or replace function public.shopping_lists_before_update()
returns trigger language plpgsql as $$
begin
    -- Smazání je konečné: další úpravy smazaného seznamu se tiše ignorují.
    if old.deleted_at is not null then
        return null;
    end if;
    -- Neměnné sloupce (nelze přesunout seznam do jiného týmu).
    new.id := old.id;
    new.team_id := old.team_id;
    new.created_by := old.created_by;
    new.created_at := old.created_at;
    if new.deleted_at is not null then
        if not (public.is_team_admin(old.team_id) or old.created_by = auth.uid()) then
            raise exception 'NOT_ADMIN: seznam může smazat jen správce nebo autor'
                using errcode = '42501';
        end if;
        new.deleted_at := now();
    end if;
    new.updated_at := now();
    return new;
end;
$$;

-- Po smazání seznamu se měkce smažou i jeho položky (klienti dostanou tombstony).
create or replace function public.shopping_lists_after_delete_mark()
returns trigger language plpgsql as $$
begin
    update public.shopping_items set deleted_at = now()
    where list_id = new.id and deleted_at is null;
    return null;
end;
$$;

create trigger shopping_lists_bi before insert on public.shopping_lists
    for each row execute function public.shopping_lists_before_insert();
create trigger shopping_lists_bu before update on public.shopping_lists
    for each row execute function public.shopping_lists_before_update();
create trigger shopping_lists_au after update of deleted_at on public.shopping_lists
    for each row when (old.deleted_at is null and new.deleted_at is not null)
    execute function public.shopping_lists_after_delete_mark();

-- ----- Položky -----
create or replace function public.shopping_items_before_insert()
returns trigger language plpgsql as $$
declare
    v_team uuid;
    v_deleted timestamptz;
begin
    -- team_id vždy podle seznamu. Čtení běží pod RLS volajícího:
    -- cizí seznam „neexistuje“, takže vložení do cizího týmu selže.
    select l.team_id, l.deleted_at into v_team, v_deleted
    from public.shopping_lists l where l.id = new.list_id;
    if v_team is null then
        raise exception 'LIST_NOT_FOUND' using errcode = '42501';
    end if;
    new.team_id := v_team;
    new.created_by := auth.uid();
    new.created_at := now();
    new.updated_at := now();
    if new.is_bought then
        new.bought_by := auth.uid();
        new.bought_at := now();
    else
        new.bought_by := null;
        new.bought_at := null;
    end if;
    if new.deleted_at is not null or v_deleted is not null then
        new.deleted_at := now();
    end if;
    return new;
end;
$$;

create or replace function public.shopping_items_before_update()
returns trigger language plpgsql as $$
begin
    if old.deleted_at is not null then
        return null;  -- smazáno = konečný stav
    end if;
    new.id := old.id;
    new.list_id := old.list_id;
    new.team_id := old.team_id;
    new.created_by := old.created_by;
    new.created_at := old.created_at;
    if new.is_bought is distinct from old.is_bought then
        if new.is_bought then
            new.bought_by := auth.uid();
            new.bought_at := now();
        else
            new.bought_by := null;
            new.bought_at := null;
        end if;
    else
        new.bought_by := old.bought_by;
        new.bought_at := old.bought_at;
    end if;
    if new.deleted_at is not null then
        new.deleted_at := now();
    end if;
    new.updated_at := now();
    return new;
end;
$$;

create trigger shopping_items_bi before insert on public.shopping_items
    for each row execute function public.shopping_items_before_insert();
create trigger shopping_items_bu before update on public.shopping_items
    for each row execute function public.shopping_items_before_update();

-- =============================================================================
-- RLS
-- =============================================================================

alter table public.units          enable row level security;
alter table public.categories     enable row level security;
alter table public.profiles       enable row level security;
alter table public.teams          enable row level security;
alter table public.team_members   enable row level security;
alter table public.team_invites   enable row level security;
alter table public.shopping_lists enable row level security;
alter table public.shopping_items enable row level security;

create policy units_read on public.units for select to authenticated using (true);
create policy categories_read on public.categories for select to authenticated using (true);

create policy profiles_read on public.profiles for select to authenticated
    using (id = (select auth.uid()) or public.shares_team_with(id));
create policy profiles_update_own on public.profiles for update to authenticated
    using (id = (select auth.uid())) with check (id = (select auth.uid()));

create policy teams_read on public.teams for select to authenticated
    using (public.is_team_member(id));
create policy teams_update_admin on public.teams for update to authenticated
    using (public.is_team_admin(id)) with check (public.is_team_admin(id));
-- INSERT/DELETE týmů jen přes funkce create_team / delete_team.

create policy team_members_read on public.team_members for select to authenticated
    using (public.is_team_member(team_id));
-- Změny členství jen přes funkce níže.

create policy team_invites_read_admin on public.team_invites for select to authenticated
    using (public.is_team_admin(team_id));

create policy lists_read on public.shopping_lists for select to authenticated
    using (public.is_team_member(team_id));
create policy lists_insert on public.shopping_lists for insert to authenticated
    with check (public.is_team_member(team_id));
create policy lists_update on public.shopping_lists for update to authenticated
    using (public.is_team_member(team_id)) with check (public.is_team_member(team_id));
-- Fyzické DELETE není povoleno (měkké mazání přes deleted_at).

create policy items_read on public.shopping_items for select to authenticated
    using (public.is_team_member(team_id));
create policy items_insert on public.shopping_items for insert to authenticated
    with check (public.is_team_member(team_id));
create policy items_update on public.shopping_items for update to authenticated
    using (public.is_team_member(team_id)) with check (public.is_team_member(team_id));

-- Explicitní práva pro Data API. Nové projekty Supabase je už nemusí přidělovat automaticky
-- („Grant API access to new tables automatically“ je ve výchozím stavu vypnuto).
-- Co se smí v rámci těchto práv skutečně vidět a měnit, určuje RLS výše.
grant usage on schema public to authenticated;
grant select on public.units, public.categories to authenticated;
grant select, update on public.profiles, public.teams to authenticated;
grant select on public.team_members, public.team_invites to authenticated;
grant select, insert, update on public.shopping_lists, public.shopping_items to authenticated;

-- Anonymní (nepřihlášený) přístup nepotřebujeme vůbec.
revoke all on public.units, public.categories, public.profiles, public.teams, public.team_members,
    public.team_invites, public.shopping_lists, public.shopping_items from anon;
-- Členství a pozvánky klient přímo nezapisuje.
revoke insert, update, delete on public.team_members, public.team_invites from authenticated;
revoke insert, delete on public.teams, public.profiles from authenticated;
revoke delete on public.shopping_lists, public.shopping_items from authenticated;
revoke insert, update, delete on public.units, public.categories from authenticated;

-- =============================================================================
-- Funkce (RPC) pro týmy – kontrolují oprávnění samy
-- =============================================================================

create or replace function public.create_team(p_name text)
returns uuid language plpgsql security definer set search_path = '' as $$
declare
    v_uid uuid := auth.uid();
    v_team uuid;
begin
    if v_uid is null then raise exception 'NOT_AUTHENTICATED' using errcode = '42501'; end if;
    insert into public.teams (name, created_by) values (btrim(p_name), v_uid) returning id into v_team;
    insert into public.team_members (team_id, user_id, role) values (v_team, v_uid, 'admin');
    return v_team;
end;
$$;

create or replace function public.create_team_invite(p_team_id uuid)
returns text language plpgsql security definer set search_path = '' as $$
declare
    -- 32 znaků bez záměnných (0/O, 1/I): 256 % 32 = 0 => rovnoměrné rozdělení
    v_alphabet constant text := 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';
    v_code text;
    v_bytes bytea;
    i int;
begin
    if not public.is_team_admin(p_team_id) then
        raise exception 'NOT_ADMIN' using errcode = '42501';
    end if;
    loop
        -- gen_random_uuid() používá kryptograficky bezpečný generátor
        v_bytes := uuid_send(gen_random_uuid()) || uuid_send(gen_random_uuid());
        v_code := '';
        for i in 0..7 loop
            -- bajty 0–5 a 16–17 neobsahují pevné verzové bity UUID v4
            v_code := v_code || substr(v_alphabet, (get_byte(v_bytes, case when i < 6 then i else i + 10 end) % 32) + 1, 1);
        end loop;
        begin
            insert into public.team_invites (team_id, code, created_by) values (p_team_id, v_code, auth.uid());
            return v_code;
        exception when unique_violation then
            -- extrémně nepravděpodobné, zkusíme jiný kód
        end;
    end loop;
end;
$$;

create or replace function public.join_team_with_code(p_code text)
returns uuid language plpgsql security definer set search_path = '' as $$
declare
    v_uid uuid := auth.uid();
    v_code text := upper(regexp_replace(coalesce(p_code, ''), '[^A-Za-z0-9]', '', 'g'));
    v_invite public.team_invites%rowtype;
    v_inserted int;
begin
    if v_uid is null then raise exception 'NOT_AUTHENTICATED' using errcode = '42501'; end if;
    select * into v_invite from public.team_invites
    where code = v_code and revoked_at is null and expires_at > now() and use_count < max_uses
    for update;
    if not found then
        raise exception 'INVITE_INVALID' using errcode = 'P0001';
    end if;
    insert into public.team_members (team_id, user_id, role)
    values (v_invite.team_id, v_uid, 'member')
    on conflict (team_id, user_id) do nothing;
    get diagnostics v_inserted = row_count;
    if v_inserted > 0 then
        update public.team_invites set use_count = use_count + 1 where id = v_invite.id;
    end if;
    return v_invite.team_id;
end;
$$;

create or replace function public.revoke_team_invites(p_team_id uuid)
returns void language plpgsql security definer set search_path = '' as $$
begin
    if not public.is_team_admin(p_team_id) then
        raise exception 'NOT_ADMIN' using errcode = '42501';
    end if;
    update public.team_invites set revoked_at = now() where team_id = p_team_id and revoked_at is null;
end;
$$;

create or replace function public.set_member_role(p_team_id uuid, p_user_id uuid, p_role text)
returns void language plpgsql security definer set search_path = '' as $$
begin
    if not public.is_team_admin(p_team_id) then
        raise exception 'NOT_ADMIN' using errcode = '42501';
    end if;
    if p_role not in ('admin', 'member') then
        raise exception 'INVALID_ROLE' using errcode = 'P0001';
    end if;
    if p_role = 'member' and not exists (
        select 1 from public.team_members
        where team_id = p_team_id and role = 'admin' and user_id <> p_user_id
    ) then
        raise exception 'LAST_ADMIN' using errcode = 'P0001';
    end if;
    update public.team_members set role = p_role, updated_at = now()
    where team_id = p_team_id and user_id = p_user_id;
end;
$$;

-- Odebrání člena (správce) nebo odchod sebe sama.
create or replace function public.remove_team_member(p_team_id uuid, p_user_id uuid)
returns void language plpgsql security definer set search_path = '' as $$
declare
    v_uid uuid := auth.uid();
    v_others int;
begin
    if v_uid is null then raise exception 'NOT_AUTHENTICATED' using errcode = '42501'; end if;
    if p_user_id <> v_uid and not public.is_team_admin(p_team_id) then
        raise exception 'NOT_ADMIN' using errcode = '42501';
    end if;
    if not exists (select 1 from public.team_members where team_id = p_team_id and user_id = p_user_id) then
        return;
    end if;
    select count(*) into v_others from public.team_members where team_id = p_team_id and user_id <> p_user_id;
    if v_others = 0 then
        -- odchází poslední člen => tým zanikne
        delete from public.teams where id = p_team_id;
        return;
    end if;
    if not exists (
        select 1 from public.team_members
        where team_id = p_team_id and role = 'admin' and user_id <> p_user_id
    ) then
        raise exception 'LAST_ADMIN' using errcode = 'P0001';
    end if;
    delete from public.team_members where team_id = p_team_id and user_id = p_user_id;
end;
$$;

create or replace function public.leave_team(p_team_id uuid)
returns void language sql security definer set search_path = '' as $$
    select public.remove_team_member(p_team_id, auth.uid());
$$;

create or replace function public.delete_team(p_team_id uuid)
returns void language plpgsql security definer set search_path = '' as $$
begin
    if not public.is_team_admin(p_team_id) then
        raise exception 'NOT_ADMIN' using errcode = '42501';
    end if;
    delete from public.teams where id = p_team_id;
end;
$$;

-- Funkce smí volat jen přihlášení uživatelé.
do $$
declare f text;
begin
    foreach f in array array[
        'is_team_member(uuid)', 'is_team_admin(uuid)', 'shares_team_with(uuid)',
        'create_team(text)', 'create_team_invite(uuid)', 'join_team_with_code(text)',
        'revoke_team_invites(uuid)', 'set_member_role(uuid, uuid, text)',
        'remove_team_member(uuid, uuid)', 'leave_team(uuid)', 'delete_team(uuid)'
    ] loop
        execute format('revoke execute on function public.%s from public, anon', f);
        execute format('grant execute on function public.%s to authenticated', f);
    end loop;
end;
$$;
revoke execute on function public.handle_new_user() from public, anon, authenticated;

-- =============================================================================
-- Realtime: klienti dostávají změny (filtrované podle RLS) jako signál k synchronizaci
-- =============================================================================
alter publication supabase_realtime add table
    public.teams, public.team_members, public.shopping_lists, public.shopping_items;
