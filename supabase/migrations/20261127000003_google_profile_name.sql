-- Jméno profilu i pro účty založené přes Google (metadata full_name / name).
create or replace function public.handle_new_user()
returns trigger language plpgsql security definer set search_path = '' as $$
begin
    insert into public.profiles (id, display_name)
    values (
        new.id,
        left(coalesce(
            nullif(btrim(new.raw_user_meta_data ->> 'display_name'), ''),
            nullif(btrim(new.raw_user_meta_data ->> 'full_name'), ''),
            nullif(btrim(new.raw_user_meta_data ->> 'name'), ''),
            split_part(coalesce(new.email, 'uživatel'), '@', 1)
        ), 60)
    )
    on conflict (id) do nothing;
    return new;
end;
$$;
revoke execute on function public.handle_new_user() from public, anon, authenticated;
