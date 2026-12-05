// Axon: passes the website's TorBox requests on to TorBox's API.
// Browsers won't let a web page call api.torbox.app directly, so the site calls this instead.
// Only for people signed in to this Supabase project, and only to TorBox's API, for the few
// things Axon does there. The TorBox key comes with each request and is never stored or logged.

const TORBOX = "https://api.torbox.app/v1/api/";
const ALLOWED_ORIGINS = ["https://jsbccy7mks-art.github.io"];
const ALLOWED_PATHS = [
  "torrents/createtorrent",
  "torrents/mylist",
  "torrents/checkcached",
  "torrents/controltorrent",
  "queued/controlqueued",
  "user/me",
];

function cors(origin: string | null): Record<string, string> {
  const allow = origin && (ALLOWED_ORIGINS.includes(origin) || origin.startsWith("http://localhost")) ? origin : ALLOWED_ORIGINS[0];
  return {
    "Access-Control-Allow-Origin": allow,
    "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
    "Access-Control-Allow-Headers": "authorization, apikey, content-type, x-torbox-key, x-client-info",
    "Access-Control-Max-Age": "86400",
    "Vary": "Origin",
  };
}

function reply(body: unknown, status: number, headers: Record<string, string>) {
  return new Response(JSON.stringify(body), { status, headers: { ...headers, "Content-Type": "application/json" } });
}

Deno.serve(async (req) => {
  const headers = cors(req.headers.get("Origin"));
  if (req.method === "OPTIONS") return new Response(null, { status: 204, headers });

  // Signed in to this project? Ask Supabase about the token that came with the request.
  const token = (req.headers.get("Authorization") || "").replace(/^Bearer\s+/i, "");
  if (!token) return reply({ success: false, error: "NO_AUTH", detail: "Sign in to Axon first." }, 401, headers);
  const who = await fetch(`${Deno.env.get("SUPABASE_URL")}/auth/v1/user`, {
    headers: { apikey: Deno.env.get("SUPABASE_ANON_KEY") ?? "", Authorization: `Bearer ${token}` },
  });
  if (!who.ok) return reply({ success: false, error: "NO_AUTH", detail: "Your Axon sign-in has run out. Sign in again." }, 401, headers);

  // Which TorBox call: everything after the function's own name in the address
  // (…/functions/v1/<name>/torrents/mylist → torrents/mylist), whatever the function is called.
  const url = new URL(req.url);
  const path = url.pathname.replace(/^\/(functions\/v1\/)?[^/]+\/?/, "").replace(/^torbox\//, "");
  if (!ALLOWED_PATHS.includes(path)) return reply({ success: false, error: "INVALID_OPTION", detail: "Not something Axon asks TorBox for." }, 400, headers);

  const key = req.headers.get("x-torbox-key") || "";
  if (!key) return reply({ success: false, error: "NO_AUTH", detail: "No TorBox key was sent." }, 400, headers);

  const forward: Record<string, string> = { Authorization: `Bearer ${key}` };
  const type = req.headers.get("Content-Type");
  if (type) forward["Content-Type"] = type;
  try {
    const r = await fetch(TORBOX + path + url.search, {
      method: req.method,
      headers: forward,
      body: req.method === "GET" ? undefined : await req.arrayBuffer(),
    });
    return new Response(await r.text(), { status: r.status, headers: { ...headers, "Content-Type": r.headers.get("Content-Type") || "application/json" } });
  } catch (_e) {
    return reply({ success: false, error: "DOWNLOAD_SERVER_ERROR", detail: "Couldn't reach TorBox from Supabase." }, 502, headers);
  }
});
