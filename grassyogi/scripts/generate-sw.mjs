import { readdirSync, statSync, writeFileSync } from "node:fs";
import { join, relative } from "node:path";

const dist = new URL("../dist", import.meta.url).pathname;

function walk(dir) {
  const out = [];
  for (const name of readdirSync(dir)) {
    const full = join(dir, name);
    if (statSync(full).isDirectory()) out.push(...walk(full));
    else out.push("./" + relative(dist, full).replaceAll("\\", "/"));
  }
  return out;
}

const files = walk(dist).filter((f) => !f.endsWith("sw.js"));
const precache = ["./", "./index.html", ...files.filter((f) => f !== "./index.html")];
const cacheName = "grassyogi-v2";
const sw = `const CACHE = ${JSON.stringify(cacheName)};
const PRECACHE = ${JSON.stringify(precache, null, 2)};

function abs(url) {
  return new URL(url, self.location.href).href;
}

self.addEventListener("install", (event) => {
  event.waitUntil((async () => {
    const cache = await caches.open(CACHE);
    await Promise.all(PRECACHE.map(async (url) => {
      try {
        const response = await fetch(abs(url), { cache: "no-cache" });
        if (response.ok) {
          await cache.put(abs(url), response.clone());
          await cache.put(url, response);
        }
      } catch (_) {}
    }));
    await self.skipWaiting();
  })());
});

self.addEventListener("activate", (event) => {
  event.waitUntil(
    caches.keys().then((keys) => Promise.all(keys.filter((k) => k !== CACHE).map((k) => caches.delete(k)))).then(() => self.clients.claim())
  );
});

self.addEventListener("fetch", (event) => {
  if (event.request.method !== "GET") return;
  event.respondWith((async () => {
    const cached = await caches.match(event.request, { ignoreSearch: true, ignoreVary: true })
      || await caches.match(new URL(event.request.url).pathname, { ignoreSearch: true, ignoreVary: true });
    if (cached) return cached;
    try {
      const response = await fetch(event.request);
      const copy = response.clone();
      const cache = await caches.open(CACHE);
      cache.put(event.request, copy).catch(() => {});
      return response;
    } catch (err) {
      if (event.request.mode === "navigate") {
        const fallback = await caches.match(abs("./index.html")) || await caches.match("./index.html") || await caches.match("./");
        if (fallback) return fallback;
      }
      throw err;
    }
  })());
});
`;
writeFileSync(join(dist, "sw.js"), sw);
console.log(`Service worker precaches ${precache.length} files`);
