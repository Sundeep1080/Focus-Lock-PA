// Cloudflare Worker: keeps your Gemini key off the phones, lets only your customers' tokens through,
// and fetches weather from MET Norway on their behalf (they ask apps to use their own proxy and cache).
// Settings (Worker > Settings > Variables): GEMINI_KEY (secret), TOKENS (comma-separated customer tokens),
// MODELS (optional, default gemini-3.5-flash-lite), UA (your real contact, e.g. "FocusLockAssistant/1.0 you@example.com").
// In the app: Assistant > settings > Proxy address = your worker URL, Proxy access token = one of TOKENS.
function authorised(req, env) {
  const tokens = (env.TOKENS || "").split(",").map((s) => s.trim()).filter(Boolean);
  return tokens.includes(req.headers.get("X-Install-Token") || "");
}

export default {
  async fetch(req, env, ctx) {
    const url = new URL(req.url);

    if (req.method === "POST" && url.pathname === "/gemini") {
      if (!authorised(req, env)) return new Response("Unauthorized", { status: 401 });
      const model = url.searchParams.get("model") || "gemini-3.5-flash-lite";
      const allowed = (env.MODELS || "gemini-3.5-flash-lite").split(",").map((s) => s.trim());
      if (!allowed.includes(model)) return new Response("Model not allowed", { status: 400 });
      const body = await req.text();
      if (body.length > 1500000) return new Response("Too large", { status: 413 }); // receipts are photos
      const r = await fetch(`https://generativelanguage.googleapis.com/v1beta/models/${model}:generateContent`, {
        method: "POST",
        headers: { "Content-Type": "application/json", "x-goog-api-key": env.GEMINI_KEY },
        body,
      });
      return new Response(r.body, { status: r.status, headers: { "Content-Type": "application/json" } });
    }

    if (req.method === "GET" && url.pathname === "/weather") {
      if (!authorised(req, env)) return new Response("Unauthorized", { status: 401 });
      const lat = parseFloat(url.searchParams.get("lat"));
      const lon = parseFloat(url.searchParams.get("lon"));
      if (!isFinite(lat) || !isFinite(lon)) return new Response("Bad request", { status: 400 });
      const target = `https://api.met.no/weatherapi/locationforecast/2.0/compact?lat=${lat.toFixed(2)}&lon=${lon.toFixed(2)}`;
      const cache = caches.default;
      const hit = await cache.match(target);
      if (hit) return hit;
      const r = await fetch(target, { headers: { "User-Agent": env.UA || "FocusLockAssistant/0.1 (set-a-contact)" } });
      const res = new Response(r.body, { status: r.status, headers: { "Content-Type": "application/json", "Cache-Control": "public, max-age=900" } });
      if (r.ok) ctx.waitUntil(cache.put(target, res.clone()));
      return res;
    }

    return new Response("Not found", { status: 404 });
  },
};
