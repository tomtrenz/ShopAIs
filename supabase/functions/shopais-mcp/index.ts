// ShopAIs MCP server (Model Context Protocol, transport „Streamable HTTP“, odpovědi JSON).
// Běží jako Supabase Edge Function. Neobsahuje žádný privilegovaný klíč:
// volá databázové funkce mcp_* veřejným klíčem a osobním tokenem uživatele z URL.
//
// URL pro ChatGPT / Claude:  https://<projekt>.supabase.co/functions/v1/shopais-mcp/<osobní-token>
// (token si uživatel vygeneruje v aplikaci: Profil → Propojit s ChatGPT)
//
// Nasazení: viz README (Edge Function bez vynucené JWT verifikace – ověřuje se osobní token).

const SUPABASE_URL = Deno.env.get("SUPABASE_URL")!;
const PUBLIC_KEY = Deno.env.get("SUPABASE_ANON_KEY") ??
  (() => {
    try {
      return Object.values(JSON.parse(Deno.env.get("SUPABASE_PUBLISHABLE_KEYS") ?? "{}"))[0] as string;
    } catch {
      return undefined;
    }
  })();

const SERVER_INFO = { name: "shopais", title: "ShopAIs – rodinné nákupy", version: "0.3.0" };
const UNITS = ["ks", "bal", "g", "dkg", "kg", "ml", "dl", "l"];
const CATEGORIES = ["produce", "bakery", "dairy", "meat", "frozen", "pantry", "drinks", "sweets", "household", "other"];
const UNIT_SYNONYMS: Record<string, string> = {
  kus: "ks", kusy: "ks", "kusů": "ks", pcs: "ks", pc: "ks", x: "ks",
  "balení": "bal", pack: "bal", package: "bal",
  kilo: "kg", kila: "kg", kilogram: "kg", gram: "g", gramy: "g", deka: "dkg",
  litr: "l", litry: "l", liter: "l", litre: "l", decilitr: "dl", mililitr: "ml",
};

const INSTRUCTIONS =
  "ShopAIs spravuje sdílené rodinné nákupní seznamy (česky). Když uživatel chce něco koupit nebo přidat na nákup, " +
  "použij add_items. Pokud nejmenuje seznam, nech pole list prázdné – použije se nejnovější seznam. " +
  "Množství dávej zvlášť (quantity + unit: ks, bal, g, dkg, kg, ml, dl, l). Názvy položek piš česky, krátce, s malým písmenem.";

const TOOLS = [
  {
    name: "list_shopping_lists",
    title: "Nákupní seznamy",
    description: "Vrátí všechny nákupní seznamy uživatele napříč jeho týmy (domácnostmi) s počtem položek k nákupu.",
    inputSchema: { type: "object", properties: {}, additionalProperties: false },
    annotations: { readOnlyHint: true, openWorldHint: false },
  },
  {
    name: "get_shopping_list",
    title: "Obsah seznamu",
    description: "Vrátí položky nákupního seznamu – co je potřeba koupit a co už je koupeno (i kdo přidal/koupil).",
    inputSchema: {
      type: "object",
      properties: { list: { type: "string", description: "Název seznamu nebo jeho ID. Prázdné = nejnovější seznam." } },
      additionalProperties: false,
    },
    annotations: { readOnlyHint: true, openWorldHint: false },
  },
  {
    name: "add_items",
    title: "Přidat na nákup",
    description: "Přidá jednu nebo více položek do nákupního seznamu. Ostatní členové rodiny je hned uvidí v aplikaci.",
    inputSchema: {
      type: "object",
      properties: {
        list: { type: "string", description: "Název nebo ID seznamu. Prázdné = nejnovější seznam." },
        items: {
          type: "array",
          minItems: 1,
          maxItems: 50,
          items: {
            type: "object",
            properties: {
              name: { type: "string", description: "Co koupit, např. „brambory“." },
              quantity: { type: "number", description: "Množství, např. 2." },
              unit: { type: "string", enum: UNITS, description: "Jednotka." },
              category: { type: "string", enum: CATEGORIES, description: "Kategorie (oddělení obchodu)." },
              note: { type: "string", description: "Poznámka, např. značka." },
            },
            required: ["name"],
            additionalProperties: false,
          },
        },
      },
      required: ["items"],
      additionalProperties: false,
    },
    annotations: { readOnlyHint: false, destructiveHint: false, openWorldHint: false },
  },
  {
    name: "mark_bought",
    title: "Označit jako koupené",
    description: "Označí položku jako koupenou (nebo zpět jako nekoupenou).",
    inputSchema: {
      type: "object",
      properties: {
        item: { type: "string", description: "Název položky nebo její item_id." },
        list: { type: "string", description: "Název nebo ID seznamu. Prázdné = nejnovější seznam." },
        bought: { type: "boolean", description: "true = koupeno (výchozí), false = vrátit mezi nekoupené." },
      },
      required: ["item"],
      additionalProperties: false,
    },
    annotations: { readOnlyHint: false, destructiveHint: false, openWorldHint: false },
  },
  {
    name: "remove_item",
    title: "Odebrat položku",
    description: "Odebere položku ze seznamu (pro všechny členy).",
    inputSchema: {
      type: "object",
      properties: {
        item: { type: "string", description: "Název položky nebo její item_id." },
        list: { type: "string", description: "Název nebo ID seznamu. Prázdné = nejnovější seznam." },
      },
      required: ["item"],
      additionalProperties: false,
    },
    annotations: { readOnlyHint: false, destructiveHint: true, openWorldHint: false },
  },
  {
    name: "create_list",
    title: "Nový seznam",
    description: "Vytvoří nový nákupní seznam (v prvním týmu uživatele, nebo v zadaném týmu).",
    inputSchema: {
      type: "object",
      properties: {
        name: { type: "string", description: "Název seznamu, např. „Grilovačka“." },
        team_id: { type: "string", description: "Volitelné ID týmu z list_shopping_lists." },
      },
      required: ["name"],
      additionalProperties: false,
    },
    annotations: { readOnlyHint: false, destructiveHint: false, openWorldHint: false },
  },
];

class ToolError extends Error {}

const UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const fold = (s: string) => s.normalize("NFD").replace(/\p{M}+/gu, "").toLowerCase().trim();

async function rpc(fn: string, args: Record<string, unknown>) {
  const res = await fetch(`${SUPABASE_URL}/rest/v1/rpc/${fn}`, {
    method: "POST",
    headers: { apikey: PUBLIC_KEY!, Authorization: `Bearer ${PUBLIC_KEY}`, "Content-Type": "application/json" },
    body: JSON.stringify(args),
  });
  const text = await res.text();
  if (!res.ok) {
    if (text.includes("MCP_TOKEN_INVALID")) throw new ToolError("Neplatný nebo zrušený token ShopAIs. Vygenerujte nový v aplikaci (Profil → Propojit s ChatGPT).");
    if (text.includes("LIST_NOT_FOUND")) throw new ToolError("Seznam nenalezen.");
    if (text.includes("ITEM_NOT_FOUND")) throw new ToolError("Položka nenalezena.");
    if (text.includes("TEAM_NOT_FOUND")) throw new ToolError("Uživatel není v žádném týmu.");
    throw new ToolError(`Chyba serveru (${res.status}).`);
  }
  return text ? JSON.parse(text) : null;
}

type ListRow = { list_id: string; list: string; team: string; team_id: string; to_buy: number; bought: number };

async function resolveList(token: string, wanted?: string): Promise<ListRow> {
  const lists = (await rpc("mcp_lists", { p_token: token })) as ListRow[];
  if (!lists.length) throw new ToolError("Uživatel zatím nemá žádný nákupní seznam. Vytvořte ho nástrojem create_list.");
  if (!wanted || !wanted.trim()) return lists[0];
  const w = fold(wanted);
  const hit = lists.find((l) => l.list_id === wanted) ?? lists.find((l) => fold(l.list) === w) ??
    lists.find((l) => fold(l.list).startsWith(w) || w.startsWith(fold(l.list)));
  if (!hit) throw new ToolError(`Seznam „${wanted}“ neexistuje. Dostupné: ${lists.map((l) => l.list).join(", ")}.`);
  return hit;
}

type ItemRow = { item_id: string; name: string; quantity: number | null; unit: string | null; is_bought: boolean; added_by: string | null; bought_by: string | null; note: string | null };

async function resolveItem(token: string, item: string, list?: string, wantBought?: boolean) {
  if (UUID_RE.test(item)) return { item_id: item };
  const l = await resolveList(token, list);
  const items = (await rpc("mcp_items", { p_token: token, p_list_id: l.list_id })) as ItemRow[];
  const w = fold(item);
  const pool = wantBought === undefined ? items : [...items.filter((i) => i.is_bought !== wantBought), ...items];
  const hit = pool.find((i) => fold(i.name) === w) ?? pool.find((i) => fold(i.name).includes(w) || w.includes(fold(i.name)));
  if (!hit) throw new ToolError(`Položka „${item}“ na seznamu „${l.list}“ není.`);
  return hit;
}

const fmtQty = (q: number | null, u: string | null) => (q == null ? (u ?? "") : `${String(q).replace(".", ",")}${u ? " " + u : ""}`);

async function callTool(token: string, name: string, a: Record<string, any>) {
  switch (name) {
    case "list_shopping_lists": {
      const lists = (await rpc("mcp_lists", { p_token: token })) as ListRow[];
      const text = lists.length
        ? lists.map((l) => `• ${l.list} (tým ${l.team}) – k nákupu ${l.to_buy}, koupeno ${l.bought}`).join("\n")
        : "Žádné seznamy.";
      return { text, data: { lists } };
    }
    case "get_shopping_list": {
      const l = await resolveList(token, a.list);
      const items = (await rpc("mcp_items", { p_token: token, p_list_id: l.list_id })) as ItemRow[];
      const line = (i: ItemRow) => {
        const q = fmtQty(i.quantity, i.unit);
        return `• ${i.name}${q ? " – " + q : ""}${i.note ? ` (${i.note})` : ""}`;
      };
      const toBuy = items.filter((i) => !i.is_bought), bought = items.filter((i) => i.is_bought);
      const text = `Seznam „${l.list}“ (tým ${l.team})\nK nákupu (${toBuy.length}):\n${toBuy.map(line).join("\n") || "—"}` +
        `\nKoupeno (${bought.length}):\n${bought.map(line).join("\n") || "—"}`;
      return { text, data: { list: l, items } };
    }
    case "add_items": {
      if (!Array.isArray(a.items) || !a.items.length) throw new ToolError("Chybí položky.");
      const l = await resolveList(token, a.list);
      const items = a.items.slice(0, 50).map((i: any) => {
        const u = typeof i.unit === "string" ? fold(i.unit) : null;
        return {
          name: String(i.name ?? "").slice(0, 200),
          quantity: typeof i.quantity === "number" && i.quantity > 0 ? String(i.quantity) : (typeof i.quantity === "string" ? i.quantity : null),
          unit: u ? (UNITS.includes(u) ? u : UNIT_SYNONYMS[u] ?? null) : null,
          category: CATEGORIES.includes(i.category) ? i.category : null,
          note: typeof i.note === "string" ? i.note.slice(0, 1000) : null,
        };
      });
      const added = await rpc("mcp_add_items", { p_token: token, p_list_id: l.list_id, p_items: items });
      const text = `Přidáno do „${l.list}“: ` +
        added.map((i: any) => (fmtQty(i.quantity, i.unit) ? `${i.name} (${fmtQty(i.quantity, i.unit)})` : i.name)).join(", ");
      return { text, data: { list: l.list, added } };
    }
    case "mark_bought": {
      const bought = a.bought !== false;
      const it = await resolveItem(token, String(a.item ?? ""), a.list, bought);
      await rpc("mcp_set_bought", { p_token: token, p_item_id: it.item_id, p_bought: bought });
      return { text: `${"name" in it ? it.name : "Položka"}: ${bought ? "koupeno ✓" : "vráceno mezi nekoupené"}`, data: { item_id: it.item_id, bought } };
    }
    case "remove_item": {
      const it = await resolveItem(token, String(a.item ?? ""), a.list);
      await rpc("mcp_remove_item", { p_token: token, p_item_id: it.item_id });
      return { text: `Odebráno: ${"name" in it ? it.name : it.item_id}`, data: { item_id: it.item_id } };
    }
    case "create_list": {
      if (!a.name || !String(a.name).trim()) throw new ToolError("Chybí název seznamu.");
      const r = await rpc("mcp_create_list", { p_token: token, p_name: String(a.name), p_team_id: UUID_RE.test(a.team_id ?? "") ? a.team_id : null });
      return { text: `Vytvořen seznam „${r.list}“.`, data: r };
    }
    default:
      throw new ToolError(`Neznámý nástroj ${name}.`);
  }
}

async function handle(token: string, msg: any) {
  const { id, method, params } = msg ?? {};
  const ok = (result: unknown) => ({ jsonrpc: "2.0", id, result });
  const err = (code: number, message: string) => ({ jsonrpc: "2.0", id: id ?? null, error: { code, message } });
  if (typeof method !== "string") return err(-32600, "Invalid Request");
  if (method.startsWith("notifications/")) return null;
  switch (method) {
    case "initialize":
      return ok({
        protocolVersion: params?.protocolVersion ?? "2025-06-18",
        capabilities: { tools: { listChanged: false } },
        serverInfo: SERVER_INFO,
        instructions: INSTRUCTIONS,
      });
    case "ping":
      return ok({});
    case "tools/list":
      return ok({ tools: TOOLS });
    case "tools/call":
      try {
        const r = await callTool(token, params?.name, params?.arguments ?? {});
        return ok({ content: [{ type: "text", text: r.text }], structuredContent: r.data, isError: false });
      } catch (e) {
        const message = e instanceof ToolError ? e.message : "Nastala chyba.";
        if (!(e instanceof ToolError)) console.error(e);
        return ok({ content: [{ type: "text", text: message }], isError: true });
      }
    default:
      return err(-32601, `Method not found: ${method}`);
  }
}

const CORS = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "POST, GET, OPTIONS, DELETE",
  "Access-Control-Allow-Headers": "content-type, mcp-session-id, mcp-protocol-version, authorization, accept",
};

Deno.serve(async (req) => {
  if (req.method === "OPTIONS") return new Response(null, { status: 204, headers: CORS });
  const url = new URL(req.url);
  // Token je poslední část cesty …/shopais-mcp/<token>, případně ?token=… nebo hlavička Authorization: Bearer <token>
  const fromPath = url.pathname.split("/").filter(Boolean).pop() ?? "";
  const bearer = req.headers.get("authorization")?.replace(/^Bearer\s+/i, "") ?? "";
  const token = [fromPath, url.searchParams.get("token") ?? "", bearer].find((t) => t.startsWith("sai_")) ?? "";
  if (req.method === "GET") {
    return new Response(JSON.stringify({ name: SERVER_INFO.name, transport: "streamable-http", info: "Použijte POST (JSON-RPC 2.0)." }), {
      status: token ? 405 : 200, headers: { ...CORS, "Content-Type": "application/json", Allow: "POST" },
    });
  }
  if (req.method === "DELETE") return new Response(null, { status: 204, headers: CORS });
  if (req.method !== "POST") return new Response("Method Not Allowed", { status: 405, headers: CORS });
  if (!PUBLIC_KEY) return new Response("Server není nakonfigurován (chybí veřejný klíč).", { status: 500, headers: CORS });
  if (!token) {
    return new Response(JSON.stringify({ jsonrpc: "2.0", id: null, error: { code: -32001, message: "Chybí osobní token ShopAIs v URL." } }), {
      status: 401, headers: { ...CORS, "Content-Type": "application/json" },
    });
  }
  let body: any;
  try {
    body = await req.json();
  } catch {
    return new Response(JSON.stringify({ jsonrpc: "2.0", id: null, error: { code: -32700, message: "Parse error" } }), {
      status: 400, headers: { ...CORS, "Content-Type": "application/json" },
    });
  }
  const results = Array.isArray(body)
    ? (await Promise.all(body.map((m) => handle(token, m)))).filter(Boolean)
    : await handle(token, body);
  if (results === null || (Array.isArray(results) && results.length === 0)) {
    return new Response(null, { status: 202, headers: CORS });
  }
  return new Response(JSON.stringify(results), { headers: { ...CORS, "Content-Type": "application/json" } });
});
