import openapi from "./openapi.json" with { type: "json" };

const MAX_ITEMS = 100;
const MAX_BODY_SIZE = 128 * 1024;
const encoder = new TextEncoder();

function json(value, status = 200) {
    return Response.json(value, { status, headers: { "Cache-Control": "no-store" } });
}

async function authorized(request, token) {
    const header = request.headers.get("Authorization");
    const expected = `Bearer ${token}`;
    if (typeof token !== "string" || token.length < 32 || header?.length !== expected.length) return false;
    const [actualDigest, expectedDigest] = await Promise.all(
        [header, expected].map(value => crypto.subtle.digest("SHA-256", encoder.encode(value))),
    );
    return crypto.subtle.timingSafeEqual(actualDigest, expectedDigest);
}

async function readPayload(request) {
    const buffer = new Uint8Array(MAX_BODY_SIZE);
    const reader = request.body?.getReader();
    if (!reader) return json({ error: "Expected a JSON body" }, 400);
    let size = 0;
    while (true) {
        const { value, done } = await reader.read();
        if (done) break;
        if (size + value.length > buffer.length) {
            await reader.cancel();
            return json({ error: "Request body is too large" }, 413);
        }
        buffer.set(value, size);
        size += value.length;
    }
    try {
        return JSON.parse(new TextDecoder("utf-8", { fatal: true }).decode(buffer.subarray(0, size)));
    } catch {
        return json({ error: "Invalid JSON" }, 400);
    }
}

function parseItem(item) {
    const title = typeof item?.title === "string" ? item.title.normalize("NFKC").trim().replace(/\s+/g, " ") : "";
    const source = typeof item?.source_url === "string" && item.source_url.match(
        /^https:\/\/(?:www\.)?instagram\.com\/(p|reel|tv)\/([A-Za-z0-9_-]{1,64})\/?(?:[?#].*)?$/i,
    );
    if (!title || title.length > 200 || /\p{Cc}/u.test(title) || !source) return null;
    const { kind, year } = item;
    if (!["movie", "tv"].includes(kind) || !Number.isInteger(year) || year < 1870 || year > 2100) return null;
    return [`https://www.instagram.com/${source[1].toLowerCase()}/${source[2]}/`, kind, title,
        title.toLowerCase(), year];
}

async function submit(request, db) {
    if (request.headers.get("Content-Type")?.split(";")[0].trim().toLowerCase() !== "application/json") {
        return json({ error: "Use application/json" }, 415);
    }
    const payload = await readPayload(request);
    if (payload instanceof Response) return payload;
    if (!Array.isArray(payload?.items) || payload.items.length < 1 || payload.items.length > MAX_ITEMS) {
        return json({ error: `Send between 1 and ${MAX_ITEMS} items` }, 400);
    }
    const rows = payload.items.map(parseItem);
    const invalidIndex = rows.indexOf(null);
    if (invalidIndex >= 0) return json({ error: "Invalid title, kind, year or Instagram URL", index: invalidIndex }, 400);
    const insert = db.prepare(`INSERT INTO imports (source_url, kind, title, title_key, year)
        VALUES (?, ?, ?, ?, ?) ON CONFLICT (source_url, kind, title_key, year) DO NOTHING`);
    const results = await db.batch(rows.map(row => insert.bind(...row)));
    const added = results.reduce((total, result) => total + result.meta.changes, 0);
    return json({ added, duplicates: rows.length - added }, added ? 201 : 200);
}

async function list(url, db) {
    const after = url.searchParams.get("after") ?? "0";
    if (!/^\d+$/.test(after) || !Number.isSafeInteger(Number(after))) return json({ error: "Invalid cursor" }, 400);
    const { results } = await db.prepare(`SELECT id, source_url, kind, title, year
        FROM imports WHERE id > ? ORDER BY id LIMIT ?`).bind(Number(after), MAX_ITEMS).all();
    return json({ items: results });
}

export default {
    async fetch(request, env) {
        const url = new URL(request.url);
        if (url.pathname === "/openapi.json") {
            if (request.method === "HEAD") return new Response(null, { headers: { "Content-Type": "application/json" } });
            if (request.method === "GET") return json({ ...openapi, servers: [{ url: url.origin }] });
            return json({ error: "Method not allowed" }, 405);
        }
        if (url.pathname !== "/imports") return json({ error: "Not found" }, 404);
        if (!["GET", "POST"].includes(request.method)) return json({ error: "Method not allowed" }, 405);
        const upload = request.method === "POST";
        const token = upload ? env.MUSE_UPLOAD_TOKEN : env.TELLY_READ_TOKEN;
        if (env.MUSE_UPLOAD_TOKEN === env.TELLY_READ_TOKEN || !await authorized(request, token)) {
            return json({ error: "Unauthorized" }, 401);
        }
        return upload ? submit(request, env.INBOX) : list(url, env.INBOX);
    },
};
