-- Smazání vlastního účtu z aplikace (GDPR právo na výmaz, požadavek Google Play).
-- * Tým, kde je uživatel posledním členem, zanikne i se seznamy.
-- * Je-li posledním správcem týmu s dalšími členy, správcem se stane nejdéle přítomný člen.
-- * Smaže se přihlašovací účet (auth.users) => kaskádou profil a členství.
--   Položky ve sdílených seznamech zůstanou týmu, jen bez uvedení autora (created_by = null).
create or replace function public.delete_my_account()
returns void language plpgsql security definer set search_path = '' as $$
declare
    v_uid uuid := auth.uid();
    r record;
    v_next uuid;
begin
    if v_uid is null then
        raise exception 'NOT_AUTHENTICATED' using errcode = '42501';
    end if;
    for r in select team_id, role from public.team_members where user_id = v_uid loop
        if not exists (select 1 from public.team_members where team_id = r.team_id and user_id <> v_uid) then
            delete from public.teams where id = r.team_id;
        elsif r.role = 'admin' and not exists (
            select 1 from public.team_members where team_id = r.team_id and role = 'admin' and user_id <> v_uid
        ) then
            select user_id into v_next from public.team_members
            where team_id = r.team_id and user_id <> v_uid
            order by joined_at limit 1;
            update public.team_members set role = 'admin', updated_at = now()
            where team_id = r.team_id and user_id = v_next;
        end if;
    end loop;
    delete from auth.users where id = v_uid;
end;
$$;
revoke execute on function public.delete_my_account() from public, anon;
grant execute on function public.delete_my_account() to authenticated;

-- Oprava ochranných triggerů: dříve vracely created_by/bought_by na původní hodnotu
-- i při ON DELETE SET NULL (smazání profilu), čímž by zůstal odkaz na neexistující účet.
-- Nově je povolena jediná změna těchto sloupců: na NULL (anonymizace). Podvržení jiného
-- uživatele dál není možné.
create or replace function public.teams_guard()
returns trigger language plpgsql as $$
begin
    new.id := old.id;
    new.created_by := case when new.created_by is null then null else old.created_by end;
    new.created_at := old.created_at;
    new.updated_at := now();
    return new;
end;
$$;

create or replace function public.shopping_lists_before_update()
returns trigger language plpgsql as $$
begin
    if old.deleted_at is not null then
        -- smazaný seznam se nemění; výjimkou je jen anonymizace autora
        if new.created_by is null and old.created_by is not null then
            new := old; new.created_by := null; return new;
        end if;
        return null;
    end if;
    new.id := old.id;
    new.team_id := old.team_id;
    new.created_by := case when new.created_by is null then null else old.created_by end;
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

create or replace function public.shopping_items_before_update()
returns trigger language plpgsql as $$
declare
    v_created_by uuid := case when new.created_by is null then null else old.created_by end;
    v_bought_by uuid := case when new.bought_by is null then null else old.bought_by end;
begin
    if old.deleted_at is not null then
        -- smazaná položka se nemění; výjimkou je jen anonymizace autora/kupujícího
        if v_created_by is distinct from old.created_by or v_bought_by is distinct from old.bought_by then
            new := old;
            new.created_by := v_created_by;
            new.bought_by := v_bought_by;
            return new;
        end if;
        return null;
    end if;
    new.id := old.id;
    new.list_id := old.list_id;
    new.team_id := old.team_id;
    new.created_by := v_created_by;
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
        new.bought_by := v_bought_by;
        new.bought_at := old.bought_at;
    end if;
    if new.deleted_at is not null then
        new.deleted_at := now();
    end if;
    new.updated_at := now();
    return new;
end;
$$;
