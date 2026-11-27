// Testy izolace týmů, oprávnění a synchronizačních pravidel.
// Spuštění:  cd supabase/tests && npm install && npm test
// Běží nad PGlite (PostgreSQL ve WASM) s napodobeným Supabase Auth – nepotřebuje účet ani Docker.
import { PGlite } from '@electric-sql/pglite';
import { readFileSync, readdirSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));
const migrations = join(here, '..', 'migrations');

const db = new PGlite();
await db.exec(readFileSync(join(here, 'supabase_stub.sql'), 'utf8'));
if (process.env.GRANT_ALL) {
  await db.exec(`alter default privileges in schema public grant all on tables to anon, authenticated;
                 alter default privileges in schema public grant all on sequences to anon, authenticated;`);
}
for (const f of readdirSync(migrations).filter((f) => f.endsWith('.sql')).sort()) {
  await db.exec(readFileSync(join(migrations, f), 'utf8'));
}

let passed = 0;
let failed = 0;
function check(name, cond, detail = '') {
  if (cond) { passed++; console.log(`  ✓ ${name}`); }
  else { failed++; console.log(`  ✗ ${name} ${detail}`); }
}

const U = {
  alice: '11111111-1111-4111-8111-111111111111',
  bob: '22222222-2222-4222-8222-222222222222',
  carol: '33333333-3333-4333-8333-333333333333',
};

// Dotaz pod identitou uživatele (role authenticated + JWT sub), jako přes PostgREST.
async function as(user, sql, params = []) {
  await db.exec('reset role');
  if (user) {
    await db.query(`select set_config('request.jwt.claim.sub', $1, false)`, [user]);
    await db.exec('set role authenticated');
  } else {
    await db.query(`select set_config('request.jwt.claim.sub', '', false)`);
    await db.exec('set role anon');
  }
  try {
    const r = await db.query(sql, params);
    return { rows: r.rows, affected: r.affectedRows ?? 0, error: null };
  } catch (e) {
    return { rows: [], affected: 0, error: e.message };
  } finally {
    await db.exec('reset role');
  }
}
const one = async (user, sql, params) => (await as(user, sql, params)).rows[0];

console.log('Registrace a profily');
for (const [name, id] of Object.entries(U)) {
  await db.query(`insert into auth.users (id, email, raw_user_meta_data) values ($1, $2, $3)`,
    [id, `${name}@example.com`, { display_name: name[0].toUpperCase() + name.slice(1) }]);
}
check('profil se založí triggerem', (await db.query('select count(*)::int c from public.profiles')).rows[0].c === 3);
await db.query(`insert into auth.users (id, email, raw_user_meta_data) values ('44444444-4444-4444-8444-444444444444', 'g@example.com', '{"full_name":"Jana Googleová"}')`);
check('účet z Google převezme jméno z full_name', (await db.query(`select display_name from public.profiles where id = '44444444-4444-4444-8444-444444444444'`)).rows[0]?.display_name === 'Jana Googleová');

console.log('Týmy');
const teamA = (await one(U.alice, `select public.create_team('My') as id`)).id;
const teamB = (await one(U.bob, `select public.create_team('Bráchové') as id`)).id;
check('Alice je správce týmu A', (await one(U.alice, `select role from team_members where team_id = $1 and user_id = $2`, [teamA, U.alice]))?.role === 'admin');
check('Bob nevidí tým A', (await as(U.bob, `select * from teams where id = $1`, [teamA])).rows.length === 0);
check('Bob vidí jen svůj tým', (await as(U.bob, `select id from teams`)).rows.map((r) => r.id).join() === teamB);
const direct = await as(U.bob, `insert into team_members (team_id, user_id, role) values ($1, $2, 'admin')`, [teamA, U.bob]);
check('Bob se nemůže sám vložit do cizího týmu', direct.error !== null, direct.error);
const inv = await as(U.bob, `select public.create_team_invite($1)`, [teamA]);
check('Bob nemůže vytvořit pozvánku do týmu A', /NOT_ADMIN/.test(inv.error ?? ''), inv.error);
check('Anonym nevidí nic', (await as(null, `select * from teams`)).error !== null || (await as(null, `select * from teams`)).rows.length === 0);
check('Anonym nemůže volat create_team', (await as(null, `select public.create_team('x')`)).error !== null);

console.log('Seznamy a položky – izolace');
const listA = 'aaaaaaaa-0000-4000-8000-000000000001';
const listB = 'bbbbbbbb-0000-4000-8000-000000000001';
check('Alice vytvoří seznam v A', (await as(U.alice, `insert into shopping_lists (id, team_id, name) values ($1, $2, 'Týden')`, [listA, teamA])).error === null);
check('Bob vytvoří seznam v B', (await as(U.bob, `insert into shopping_lists (id, team_id, name) values ($1, $2, 'Grilovačka')`, [listB, teamB])).error === null);
const spoofList = await as(U.bob, `insert into shopping_lists (team_id, name) values ($1, 'hack')`, [teamA]);
check('Bob nevloží seznam do týmu A', spoofList.error !== null, spoofList.error);
const spoofItem = await as(U.bob, `insert into shopping_items (list_id, team_id, name) values ($1, $2, 'hack')`, [listA, teamB]);
check('Bob nevloží položku do seznamu týmu A (ani s team_id = B)', spoofItem.error !== null, spoofItem.error);
const itemB = 'bbbbbbbb-1111-4000-8000-000000000001';
await as(U.bob, `insert into shopping_items (id, list_id, team_id, name) values ($1, $2, $3, 'uhlí')`, [itemB, listB, teamA]);
check('team_id položky se vždy odvodí ze seznamu', (await one(U.bob, `select team_id from shopping_items where id = $1`, [itemB]))?.team_id === teamB);
check('Alice nevidí položky týmu B', (await as(U.alice, `select * from shopping_items where team_id = $1`, [teamB])).rows.length === 0);

const item1 = 'aaaaaaaa-1111-4000-8000-000000000001';
await as(U.alice, `insert into shopping_items (id, list_id, team_id, name, quantity, unit, category) values ($1, $2, $3, 'Mléko', 2, 'l', 'dairy')`, [item1, listA, teamA]);
const bobUpd = await as(U.bob, `update shopping_items set name = 'hack' where id = $1`, [item1]);
check('Bob neupraví cizí položku (0 řádků)', bobUpd.affected === 0 && bobUpd.error === null, JSON.stringify(bobUpd));
const move = await as(U.bob, `update shopping_items set list_id = $1 where id = $2`, [listA, itemB]);
check('Bob nepřesune svou položku do cizího seznamu', (await one(U.bob, `select list_id from shopping_items where id = $1`, [itemB]))?.list_id === listB, move.error);

console.log('Pozvánky');
const code = (await one(U.alice, `select public.create_team_invite($1) as code`, [teamA])).code;
check('kód má 8 znaků', /^[A-Z2-9]{8}$/.test(code), code);
const bad = await as(U.bob, `select public.join_team_with_code('XXXXXXXX')`);
check('neplatný kód je odmítnut', /INVITE_INVALID/.test(bad.error ?? ''), bad.error);
const pretty = code.slice(0, 4).toLowerCase() + '-' + code.slice(4);
check('Bob se připojí kódem (i s pomlčkou a malými písmeny)', (await one(U.bob, `select public.join_team_with_code($1) as t`, [pretty]))?.t === teamA);
check('opakované připojení nevytvoří duplicitu', (await one(U.bob, `select public.join_team_with_code($1) as t`, [code]))?.t === teamA
  && (await one(U.alice, `select count(*)::int c from team_members where team_id = $1`, [teamA])).c === 2);
check('Bob je v týmu A člen', (await one(U.bob, `select role from team_members where team_id = $1 and user_id = $2`, [teamA, U.bob]))?.role === 'member');
check('Bob nyní vidí položky týmu A', (await as(U.bob, `select * from shopping_items where team_id = $1`, [teamA])).rows.length === 1);
check('Bob vidí profil Alice', (await as(U.bob, `select display_name from profiles where id = $1`, [U.alice])).rows[0]?.display_name === 'Alice');
check('Carol nevidí profil Alice', (await as(U.carol, `select * from profiles where id = $1`, [U.alice])).rows.length === 0);
check('Carol nevidí pozvánky', (await as(U.carol, `select * from team_invites`)).rows.length === 0);
check('člen Bob nevidí kódy pozvánek', (await as(U.bob, `select * from team_invites where team_id = $1`, [teamA])).rows.length === 0);
const bobInvite = await as(U.bob, `select public.create_team_invite($1)`, [teamA]);
check('člen nemůže zvát', /NOT_ADMIN/.test(bobInvite.error ?? ''));
const bobRole = await as(U.bob, `select public.set_member_role($1, $2, 'admin')`, [teamA, U.bob]);
check('člen si nemůže zvýšit roli', /NOT_ADMIN/.test(bobRole.error ?? ''));
const bobDel = await as(U.bob, `select public.delete_team($1)`, [teamA]);
check('člen nemůže smazat tým', /NOT_ADMIN/.test(bobDel.error ?? ''));
const bobRename = await as(U.bob, `update teams set name = 'hack' where id = $1`, [teamA]);
check('člen nemůže přejmenovat tým', bobRename.affected === 0);

console.log('Souběžné úpravy (po polích) a kdo koupil');
await as(U.alice, `update shopping_items set quantity = 3 where id = $1`, [item1]);
await as(U.bob, `update shopping_items set is_bought = true, bought_by = $2 where id = $1`, [item1, U.alice]);
const r1 = await one(U.alice, `select quantity, is_bought, bought_by, created_by from shopping_items where id = $1`, [item1]);
check('změny různých polí se nepřepíšou', Number(r1.quantity) === 3 && r1.is_bought === true, JSON.stringify(r1));
check('bought_by určuje server (nelze podvrhnout)', r1.bought_by === U.bob, r1.bought_by);
check('created_by určuje server', r1.created_by === U.alice);
await as(U.alice, `update shopping_items set name = 'Mléko polotučné' where id = $1`, [item1]);
await as(U.bob, `update shopping_items set name = 'Mléko plnotučné' where id = $1`, [item1]);
check('stejné pole: vyhrává později doručená změna', (await one(U.alice, `select name from shopping_items where id = $1`, [item1])).name === 'Mléko plnotučné');
await as(U.alice, `update shopping_items set is_bought = false where id = $1`, [item1]);
const r2 = await one(U.alice, `select bought_by, bought_at from shopping_items where id = $1`, [item1]);
check('odznačení koupení smaže kdo/kdy', r2.bought_by === null && r2.bought_at === null);

console.log('Idempotence a mazání');
const item2 = 'aaaaaaaa-1111-4000-8000-000000000002';
const ins = `insert into shopping_items (id, list_id, team_id, name) values ($1, $2, $3, 'Chleba') on conflict (id) do nothing`;
await as(U.bob, ins, [item2, listA, teamA]);
await as(U.bob, ins, [item2, listA, teamA]);
check('opakované odeslání nevytvoří duplicitu', (await one(U.alice, `select count(*)::int c from shopping_items where id = $1`, [item2])).c === 1);
await as(U.alice, `update shopping_items set deleted_at = '2000-01-01' where id = $1`, [item2]);
const del = await one(U.alice, `select deleted_at from shopping_items where id = $1`, [item2]);
check('čas smazání určuje server', del.deleted_at && new Date(del.deleted_at).getFullYear() > 2000);
const late = await as(U.bob, `update shopping_items set name = 'Chleba žitný', deleted_at = null where id = $1`, [item2]);
check('pozdní úprava smazané položky ji neobnoví', late.affected === 0
  && (await one(U.alice, `select deleted_at, name from shopping_items where id = $1`, [item2])).name === 'Chleba');
await as(U.bob, ins, [item2, listA, teamA]);
check('opakovaný INSERT smazanou položku neobnoví', (await one(U.alice, `select deleted_at from shopping_items where id = $1`, [item2])).deleted_at !== null);
const hard = await as(U.alice, `delete from shopping_items where id = $1`, [item1]);
check('fyzické DELETE není povoleno', hard.error !== null);

console.log('Mazání seznamů');
const bobList = await as(U.bob, `update shopping_lists set deleted_at = now() where id = $1`, [listA]);
check('člen nesmaže cizí seznam', /NOT_ADMIN/.test(bobList.error ?? ''), bobList.error);
await as(U.alice, `update shopping_lists set deleted_at = now() where id = $1`, [listA]);
check('smazání seznamu smaže i položky', (await one(U.alice, `select count(*)::int c from shopping_items where list_id = $1 and deleted_at is null`, [listA])).c === 0);
const intoDeleted = await as(U.bob, `insert into shopping_items (list_id, team_id, name) values ($1, $2, 'pozdě') returning deleted_at`, [listA, teamA]);
check('položka přidaná offline do smazaného seznamu vznikne rovnou smazaná', intoDeleted.rows[0]?.deleted_at != null, JSON.stringify(intoDeleted));

console.log('Správa členů');
const lastAdmin = await as(U.alice, `select public.leave_team($1)`, [teamA]);
check('poslední správce nemůže odejít, když jsou v týmu jiní', /LAST_ADMIN/.test(lastAdmin.error ?? ''));
const demote = await as(U.alice, `select public.set_member_role($1, $2, 'member')`, [teamA, U.alice]);
check('poslední správce se nemůže degradovat', /LAST_ADMIN/.test(demote.error ?? ''));
await as(U.alice, `select public.set_member_role($1, $2, 'admin')`, [teamA, U.bob]);
check('Alice jmenuje Boba správcem', (await one(U.bob, `select public.is_team_admin($1) as a`, [teamA])).a === true);
await as(U.bob, `select public.set_member_role($1, $2, 'member')`, [teamA, U.bob]);
await as(U.alice, `select public.remove_team_member($1, $2)`, [teamA, U.bob]);
check('odebraný člen ztratí přístup', (await as(U.bob, `select * from shopping_lists where team_id = $1`, [teamA])).rows.length === 0);
check('odebraný člen nemůže zapisovat', (await as(U.bob, `insert into shopping_lists (team_id, name) values ($1, 'x')`, [teamA])).error !== null);
const tB = await as(U.bob, `select public.leave_team($1)`, [teamB]);
check('odchod posledního člena tým zruší', tB.error === null && (await db.query(`select count(*)::int c from teams where id = $1`, [teamB])).rows[0].c === 0);

console.log('Katalog a zásoby (příprava)');
await db.query(`insert into products (id, name, source) values ('cccccccc-0000-4000-8000-000000000001', 'Globální mléko', 'off')`);
check('globální výrobek vidí každý přihlášený', (await as(U.carol, `select * from products`)).rows.length === 1);
check('globální výrobek klient nezapíše', (await as(U.alice, `insert into products (name) values ('x')`)).error !== null);
const pr = await as(U.alice, `insert into products (team_id, name) values ($1, 'Domácí marmeláda') returning id`, [teamA]);
check('týmový výrobek bez EAN', pr.error === null, pr.error);
check('cizí tým týmový výrobek nevidí', (await as(U.carol, `select * from products where team_id = $1`, [teamA])).rows.length === 0);
const loc = (await one(U.alice, `insert into storage_locations (team_id, name, kind) values ($1, 'Lednice', 'fridge') returning id`, [teamA])).id;
const lot = await as(U.alice, `insert into stock_lots (team_id, product_id, name, location_id, quantity, unit, best_before) values ($1, $2, 'Marmeláda', $3, 1, 'ks', '2027-01-01') returning id`, [teamA, pr.rows[0].id, loc]);
check('šarže s expirací a místem', lot.error === null, lot.error);
const carolTeam = (await one(U.carol, `select public.create_team('Carol') as id`)).id;
const foreignLoc = await as(U.carol, `insert into stock_lots (team_id, name, location_id, quantity) values ($1, 'x', $2, 1)`, [carolTeam, loc]);
check('šarže nesmí odkazovat na cizí místo', foreignLoc.error !== null);
const mv = await as(U.alice, `insert into stock_movements (team_id, lot_id, kind, quantity_delta) values ($1, $2, 'consume', -0.5)`, [teamA, lot.rows[0].id]);
check('pohyb zásob se zapíše', mv.error === null, mv.error);
check('historii pohybů nelze přepsat', (await as(U.alice, `update stock_movements set quantity_delta = 0`)).affected === 0);

console.log('MCP tokeny (ChatGPT)');
{
  const tok = (await one(U.carol, `select public.create_mcp_token('ChatGPT') as t`)).t;
  check('token má tvar sai_ + 64 hex', /^sai_[0-9a-f]{64}$/.test(tok), tok);
  check('v DB je jen hash tokenu', (await db.query(`select count(*)::int c from mcp_tokens where token_hash = $1`, [tok])).rows[0].c === 0);
  const carolTeam2 = (await one(U.carol, `select public.create_team('Carolin tým') as id`)).id;
  const carolList = (await one(U.carol, `insert into shopping_lists (team_id, name) values ($1, 'Nákup') returning id`, [carolTeam2])).id;
  const lists = (await one(null, `select public.mcp_lists($1) as j`, [tok])).j;
  check('anon s tokenem vidí jen své seznamy', lists.length >= 1 && lists.every((l) => l.team !== 'My' && l.team !== 'Bráchové'), JSON.stringify(lists));
  const bad = await as(null, `select public.mcp_lists('sai_neplatny')`);
  check('neplatný token je odmítnut', /MCP_TOKEN_INVALID/.test(bad.error ?? ''), bad.error);
  const added = (await one(null, `select public.mcp_add_items($1, $2, $3::jsonb) as j`, [tok, carolList, JSON.stringify([{ name: 'brambory', quantity: '2', unit: 'kg' }, { name: 'mléko', unit: 'litr?' }])])).j;
  check('MCP přidá položky (neznámá jednotka se zahodí)', added.length === 2 && added[0].unit === 'kg' && added[1].unit === null, JSON.stringify(added));
  const it = (await db.query(`select created_by, team_id from shopping_items where id = $1`, [added[0].item_id])).rows[0];
  check('autorem je vlastník tokenu', it.created_by === U.carol && it.team_id === carolTeam2, JSON.stringify(it));
  const items = (await one(null, `select public.mcp_items($1, $2) as j`, [tok, carolList])).j;
  check('MCP čte položky i se jmény', items.length === 2 && items[0].added_by === 'Carol', JSON.stringify(items));
  await one(null, `select public.mcp_set_bought($1, $2, true)`, [tok, added[0].item_id]);
  check('MCP odškrtne položku a kupujícím je vlastník', (await db.query(`select bought_by from shopping_items where id = $1`, [added[0].item_id])).rows[0].bought_by === U.carol);
  const foreignList = (await one(U.alice, `insert into shopping_lists (team_id, name) values ($1, 'Cizí') returning id`, [teamA])).id;
  await as(U.alice, `insert into shopping_items (list_id, team_id, name) values ($1, $2, 'cizí položka')`, [foreignList, teamA]);
  {
    const steal = await as(null, `select public.mcp_items($1, $2)`, [tok, foreignList]);
    check('token nedá přístup k cizímu seznamu', /LIST_NOT_FOUND/.test(steal.error ?? ''), steal.error);
    const inject = await as(null, `select public.mcp_add_items($1, $2, '[{"name":"x"}]'::jsonb)`, [tok, foreignList]);
    check('token nezapíše do cizího seznamu', /LIST_NOT_FOUND/.test(inject.error ?? ''), inject.error);
  }
  const foreignItem = (await db.query(`select id from shopping_items where list_id = $1`, [foreignList])).rows[0].id;
  check('token neodškrtne cizí položku', (await as(null, `select public.mcp_set_bought($1, $2, true)`, [tok, foreignItem])).error !== null);
  check('anon nemůže volat interní mcp_auth', (await as(null, `select public.mcp_auth($1)`, [tok])).error !== null);
  check('anon nečte tabulku tokenů', (await as(null, `select * from mcp_tokens`)).error !== null);
  await one(U.carol, `select public.revoke_mcp_tokens()`);
  check('po zrušení token nefunguje', /MCP_TOKEN_INVALID/.test((await as(null, `select public.mcp_lists($1)`, [tok])).error ?? ''));
  const tok2 = (await one(U.carol, `select public.create_mcp_token() as t`)).t;
  const tok3 = (await one(U.carol, `select public.create_mcp_token() as t`)).t;
  check('nový token zneplatní předchozí', (await as(null, `select public.mcp_lists($1)`, [tok2])).error !== null && (await as(null, `select public.mcp_lists($1)`, [tok3])).error === null);
}

console.log('Smazání účtu');
const teamD = (await one(U.alice, `select public.create_team('Sdílený') as id`)).id;
const codeD = (await one(U.alice, `select public.create_team_invite($1) as code`, [teamD])).code;
await one(U.carol, `select public.join_team_with_code($1) as t`, [codeD]);
const listD = (await one(U.alice, `insert into shopping_lists (team_id, name) values ($1, 'L') returning id`, [teamD])).id;
const itemD = (await one(U.alice, `insert into shopping_items (list_id, team_id, name) values ($1, $2, 'Alicina položka') returning id`, [listD, teamD])).id;
const solo = (await one(U.alice, `select public.create_team('Jen Alice') as id`)).id;
const delAcc = await as(U.alice, `select public.delete_my_account()`);
check('smazání účtu proběhne', delAcc.error === null, delAcc.error);
check('účet a profil jsou pryč', (await db.query(`select count(*)::int c from auth.users where id = $1`, [U.alice])).rows[0].c === 0
  && (await db.query(`select count(*)::int c from public.profiles where id = $1`, [U.alice])).rows[0].c === 0);
check('tým, kde zbyl jen smazaný, zanikl', (await db.query(`select count(*)::int c from teams where id = $1`, [solo])).rows[0].c === 0);
check('ve sdíleném týmu se správcem stal další člen', (await one(U.carol, `select role from team_members where team_id = $1 and user_id = $2`, [teamD, U.carol]))?.role === 'admin');
check('položky ve sdíleném seznamu zůstaly bez autora', (await one(U.carol, `select created_by from shopping_items where id = $1`, [itemD]))?.created_by === null);
check('smazaná položka zůstává smazaná i po anonymizaci', (await db.query(`select count(*)::int c from shopping_items where created_by is not null and created_by not in (select id from profiles)`)).rows[0].c === 0);
check('nikde nezůstal odkaz na smazaný účet', (await db.query(`select (select count(*) from shopping_lists where created_by = $1) + (select count(*) from teams where created_by = $1) + (select count(*) from shopping_items where bought_by = $1) as c`, [U.alice])).rows[0].c == 0);
check('anonym nemůže mazat účty', (await as(null, `select public.delete_my_account()`)).error !== null);

console.log(`\n${passed} prošlo, ${failed} selhalo`);
process.exit(failed ? 1 : 0);
