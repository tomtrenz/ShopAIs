-- =============================================================================
-- MCP (ChatGPT / Claude a další AI asistenti) – osobní tokeny a bezpečné funkce
-- =============================================================================
-- * Uživatel si v aplikaci vygeneruje osobní token. V DB je jen jeho SHA-256 hash.
-- * Edge Function `shopais-mcp` používá jen veřejný klíč a volá funkce mcp_* s tokenem.
-- * Každá funkce token ověří, nastaví identitu uživatele (auth.uid()) a pracuje jen
--   s týmy, jejichž je uživatel členem. Bez platného tokenu nic nevrátí.
-- =============================================================================

create table public.mcp_tokens (
    id            uuid primary key default gen_random_uuid(),
    user_id       uuid not null references public.profiles (id) on delete cascade,
    token_hash    text not null unique,
    label         text not null default 'ChatGPT',
    created_at    timestamptz not null default now(),
    last_used_at  timestamptz,
    revoked_at    timestamptz
);
create index mcp_tokens_user_idx on public.mcp_tokens (user_id);

alter table public.mcp_tokens enable row level security;
create policy mcp_tokens_read_own on public.mcp_tokens for select to authenticated
    using (user_id = (select auth.uid()));
revoke all on public.mcp_tokens from anon;
grant select on public.mcp_tokens to authenticated;

-- Vytvoří nový token (předchozí zneplatní) a vrátí ho jedinkrát v čitelné podobě.
create or replace function public.create_mcp_token(p_label text default 'ChatGPT')
returns text language plpgsql security definer set search_path = '' as $$
declare
    v_uid uuid := auth.uid();
    v_token text;
begin
    if v_uid is null then raise exception 'NOT_AUTHENTICATED' using errcode = '42501'; end if;
    update public.mcp_tokens set revoked_at = now() where user_id = v_uid and revoked_at is null;
    v_token := 'sai_' || replace(gen_random_uuid()::text || gen_random_uuid()::text, '-', '');
    insert into public.mcp_tokens (user_id, token_hash, label)
    values (v_uid, encode(sha256(convert_to(v_token, 'UTF8')), 'hex'), left(coalesce(p_label, 'ChatGPT'), 40));
    return v_token;
end;
$$;

create or replace function public.revoke_mcp_tokens()
returns void language plpgsql security definer set search_path = '' as $$
begin
    update public.mcp_tokens set revoked_at = now() where user_id = auth.uid() and revoked_at is null;
end;
$$;

-- Interní: ověří token a nastaví identitu uživatele pro zbytek transakce.
create or replace function public.mcp_auth(p_token text)
returns uuid language plpgsql security definer set search_path = '' as $$
declare
    v_uid uuid;
    v_id uuid;
begin
    select t.user_id, t.id into v_uid, v_id from public.mcp_tokens t
    where t.token_hash = encode(sha256(convert_to(coalesce(p_token, ''), 'UTF8')), 'hex')
      and t.revoked_at is null;
    if v_uid is null then
        raise exception 'MCP_TOKEN_INVALID' using errcode = '42501';
    end if;
    update public.mcp_tokens set last_used_at = now()
    where id = v_id and (last_used_at is null or last_used_at < now() - interval '5 minutes');
    -- triggery (created_by, bought_by) i auth.uid() pak vidí tohoto uživatele
    perform set_config('request.jwt.claim.sub', v_uid::text, true);
    return v_uid;
end;
$$;

-- Seznamy uživatele (napříč týmy) s počty položek.
create or replace function public.mcp_lists(p_token text)
returns jsonb language plpgsql security definer set search_path = '' as $$
declare v_uid uuid := public.mcp_auth(p_token);
begin
    return coalesce((
        select jsonb_agg(jsonb_build_object(
            'list_id', l.id, 'list', l.name, 'team_id', t.id, 'team', t.name,
            'to_buy', (select count(*) from public.shopping_items i where i.list_id = l.id and i.deleted_at is null and not i.is_bought),
            'bought', (select count(*) from public.shopping_items i where i.list_id = l.id and i.deleted_at is null and i.is_bought),
            'created_at', l.created_at
        ) order by l.created_at desc)
        from public.shopping_lists l
        join public.teams t on t.id = l.team_id
        join public.team_members m on m.team_id = t.id and m.user_id = v_uid
        where l.deleted_at is null
    ), '[]'::jsonb);
end;
$$;

-- Interní: ověří, že seznam patří do týmu uživatele.
create or replace function public.mcp_check_list(p_uid uuid, p_list_id uuid)
returns void language plpgsql security definer set search_path = '' as $$
begin
    if not exists (
        select 1 from public.shopping_lists l
        join public.team_members m on m.team_id = l.team_id and m.user_id = p_uid
        where l.id = p_list_id and l.deleted_at is null
    ) then
        raise exception 'LIST_NOT_FOUND' using errcode = '42501';
    end if;
end;
$$;

create or replace function public.mcp_items(p_token text, p_list_id uuid)
returns jsonb language plpgsql security definer set search_path = '' as $$
declare v_uid uuid := public.mcp_auth(p_token);
begin
    perform public.mcp_check_list(v_uid, p_list_id);
    return coalesce((
        select jsonb_agg(jsonb_build_object(
            'item_id', i.id, 'name', i.name, 'quantity', i.quantity, 'unit', i.unit,
            'category', i.category, 'note', i.note, 'is_bought', i.is_bought,
            'added_by', pa.display_name, 'bought_by', pb.display_name
        ) order by i.is_bought, i.created_at)
        from public.shopping_items i
        left join public.profiles pa on pa.id = i.created_by
        left join public.profiles pb on pb.id = i.bought_by
        where i.list_id = p_list_id and i.deleted_at is null
    ), '[]'::jsonb);
end;
$$;

-- Přidá položky: p_items = [{"name": "...", "quantity": 2, "unit": "kg", "category": "produce", "note": "..."}]
create or replace function public.mcp_add_items(p_token text, p_list_id uuid, p_items jsonb)
returns jsonb language plpgsql security definer set search_path = '' as $$
declare
    v_uid uuid := public.mcp_auth(p_token);
    v_item jsonb;
    v_unit text;
    v_cat text;
    v_qty numeric;
    v_out jsonb := '[]'::jsonb;
    v_id uuid;
begin
    perform public.mcp_check_list(v_uid, p_list_id);
    if jsonb_typeof(p_items) <> 'array' or jsonb_array_length(p_items) = 0 or jsonb_array_length(p_items) > 50 then
        raise exception 'ITEMS_INVALID' using errcode = 'P0001';
    end if;
    for v_item in select * from jsonb_array_elements(p_items) loop
        if coalesce(btrim(v_item ->> 'name'), '') = '' then continue; end if;
        v_unit := nullif(lower(btrim(v_item ->> 'unit')), '');
        if v_unit is not null and not exists (select 1 from public.units u where u.code = v_unit) then v_unit := null; end if;
        v_cat := nullif(lower(btrim(v_item ->> 'category')), '');
        if v_cat is not null and not exists (select 1 from public.categories c where c.code = v_cat) then v_cat := null; end if;
        v_qty := case when (v_item ->> 'quantity') ~ '^\s*[0-9]+([.,][0-9]+)?\s*$'
                      then nullif(replace(btrim(v_item ->> 'quantity'), ',', '.')::numeric, 0) end;
        insert into public.shopping_items (list_id, team_id, name, quantity, unit, category, note)
        select l.id, l.team_id, left(btrim(v_item ->> 'name'), 200), v_qty, v_unit, v_cat,
               nullif(left(btrim(v_item ->> 'note'), 1000), '')
        from public.shopping_lists l where l.id = p_list_id
        returning id into v_id;
        v_out := v_out || jsonb_build_object('item_id', v_id, 'name', btrim(v_item ->> 'name'), 'quantity', v_qty, 'unit', v_unit);
    end loop;
    return v_out;
end;
$$;

-- Označí / odznačí položku jako koupenou.
create or replace function public.mcp_set_bought(p_token text, p_item_id uuid, p_bought boolean default true)
returns jsonb language plpgsql security definer set search_path = '' as $$
declare v_uid uuid := public.mcp_auth(p_token); v_list uuid;
begin
    select i.list_id into v_list from public.shopping_items i where i.id = p_item_id and i.deleted_at is null;
    if v_list is null then raise exception 'ITEM_NOT_FOUND' using errcode = '42501'; end if;
    perform public.mcp_check_list(v_uid, v_list);
    update public.shopping_items set is_bought = coalesce(p_bought, true) where id = p_item_id;
    return jsonb_build_object('item_id', p_item_id, 'is_bought', coalesce(p_bought, true));
end;
$$;

-- Odebere položku (měkké smazání – synchronizace ho rozešle všem).
create or replace function public.mcp_remove_item(p_token text, p_item_id uuid)
returns jsonb language plpgsql security definer set search_path = '' as $$
declare v_uid uuid := public.mcp_auth(p_token); v_list uuid;
begin
    select i.list_id into v_list from public.shopping_items i where i.id = p_item_id and i.deleted_at is null;
    if v_list is null then raise exception 'ITEM_NOT_FOUND' using errcode = '42501'; end if;
    perform public.mcp_check_list(v_uid, v_list);
    update public.shopping_items set deleted_at = now() where id = p_item_id;
    return jsonb_build_object('item_id', p_item_id, 'removed', true);
end;
$$;

-- Nový seznam v týmu uživatele (tým jako ID nebo jediný/první tým).
create or replace function public.mcp_create_list(p_token text, p_name text, p_team_id uuid default null)
returns jsonb language plpgsql security definer set search_path = '' as $$
declare v_uid uuid := public.mcp_auth(p_token); v_team uuid; v_id uuid;
begin
    select m.team_id into v_team from public.team_members m
    where m.user_id = v_uid and (p_team_id is null or m.team_id = p_team_id)
    order by m.joined_at limit 1;
    if v_team is null then raise exception 'TEAM_NOT_FOUND' using errcode = '42501'; end if;
    insert into public.shopping_lists (team_id, name) values (v_team, left(btrim(p_name), 60)) returning id into v_id;
    return jsonb_build_object('list_id', v_id, 'list', btrim(p_name), 'team_id', v_team);
end;
$$;

-- Oprávnění: vnitřní funkce nikdo přímo nevolá; mcp_* volá Edge Function veřejným klíčem.
revoke execute on function public.mcp_auth(text) from public, anon, authenticated;
revoke execute on function public.mcp_check_list(uuid, uuid) from public, anon, authenticated;
do $$
declare f text;
begin
    foreach f in array array[
        'mcp_lists(text)', 'mcp_items(text, uuid)', 'mcp_add_items(text, uuid, jsonb)',
        'mcp_set_bought(text, uuid, boolean)', 'mcp_remove_item(text, uuid)', 'mcp_create_list(text, text, uuid)'
    ] loop
        execute format('revoke execute on function public.%s from public', f);
        execute format('grant execute on function public.%s to anon, authenticated', f);
    end loop;
end;
$$;
revoke execute on function public.create_mcp_token(text) from public, anon;
grant execute on function public.create_mcp_token(text) to authenticated;
revoke execute on function public.revoke_mcp_tokens() from public, anon;
grant execute on function public.revoke_mcp_tokens() to authenticated;
