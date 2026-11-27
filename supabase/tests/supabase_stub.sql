-- Minimální napodobení prostředí Supabase pro lokální testy (NEPOUŽÍVAT v Supabase).
create role anon nologin;
create role authenticated nologin;
create schema auth;
create table auth.users (
    id uuid primary key,
    email text,
    raw_user_meta_data jsonb default '{}'::jsonb
);
create function auth.uid() returns uuid language sql stable as $$
    select nullif(current_setting('request.jwt.claim.sub', true), '')::uuid
$$;
grant usage on schema auth to anon, authenticated;
grant execute on function auth.uid() to anon, authenticated;
grant usage on schema public to anon, authenticated;
-- Nové projekty Supabase (volba „Grant API access to new tables automatically“ vypnutá)
-- nepřidělují tabulkám žádná výchozí práva => migrace musí práva přidělit samy.
-- Pro test starších projektů s automatickými právy spusťte: GRANT_ALL=1 npm test
create publication supabase_realtime;
