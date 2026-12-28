/**
 * What the service worker (`sw.ts`) does with each request the page makes. Pure, so it can be
 * tested; the worker only carries it out.
 */

/**
 * - `build`: a build file, versioned by its hash in the URL (`?v=`): from the cache once it's there.
 * - `immutable`: a game asset named by its content hash (`assets/objects/ab/abcd...`): the same.
 * - `page`: the page and what it starts from: from the network while there is one, from the cache
 *   when offline, so a returning player can start without a connection.
 * - `pass`: not the worker's business (the client jar, which the storage worker keeps itself;
 *   other origins; the development server's own files).
 */
export type Strategy = "build" | "immutable" | "page" | "pass";

/** The worker's caches. A new layout gets a new name; the worker deletes names it doesn't know. */
export const CACHES = {
  build: "incari-build-v1",
  immutable: "incari-assets-v1",
  page: "incari-page-v1",
} as const;

/** Files the page starts from, kept for offline starts. */
const PAGE_FILES = new Set([
  "",
  "index.html",
  "boot.js",
  "loader.js",
  "features.js",
  "jspi.js",
  "wakeups.js",
  "game-worker.js",
  "cache-policy.js",
  "unstable.js",
  "battlemusic.js",
  "ease.js",
  "identity.js",
  "unstable/skins/spoke.png",
  "unstable/skins/parrotx2.png",
  "unstable/skins/wemmbu.png",
  "unstable/skins/flamefrags.png",
  "unstable/world.webp",
  "unstable/logo.webp",
  "unstable/capital-city-sm.webp",
  "unstable/capital-city-lg.webp",
  "unstable/clownpierce-castle-sm.webp",
  "unstable/clownpierce-castle-lg.webp",
  "unstable/highwater-city-sm.webp",
  "unstable/highwater-city-lg.webp",
  "unstable/merchant-city-sm.webp",
  "unstable/merchant-city-lg.webp",
  "unstable/spawn-sm.webp",
  "unstable/spawn-lg.webp",
  "unstable/mission/battle/obsidian-0.ogg",
  "unstable/mission/battle/obsidian-1.ogg",
  "unstable/mission/battle/obsidian-2.ogg",
  "unstable/mission/battle/obsidian-3.ogg",
  "unstable/mission/battle/obsidian-4.ogg",
  "unstable/mission/battle/obsidian-5.ogg",
  "unstable/mission/battle/chaos-0.ogg",
  "unstable/mission/battle/chaos-1.ogg",
  "unstable/mission/battle/chaos-2.ogg",
  "unstable/mission/battle/chaos-3.ogg",
  "unstable/mission/battle/chaos-4.ogg",
  "unstable/mission/battle/playful-0.ogg",
  "unstable/mission/battle/playful-1.ogg",
  "unstable/mission/battle/playful-2.ogg",
  "unstable/mission/battle/playful-3.ogg",
  "unstable/mission/battle/playful-4.ogg",
  "unstable/mission/battle/playful-5.ogg",
  "unstable/mission/battle/sky-0.ogg",
  "unstable/mission/battle/sky-1.ogg",
  "unstable/mission/battle/sky-2.ogg",
  "unstable/mission/battle/sky-3.ogg",
  "unstable/mission/Before-Dawn.ogg",
  "unstable/mission/Last-Crossing-road.ogg",
  "unstable/mission/Last-Crossing-suspicion.ogg",
  "unstable/mission/Last-Crossing-ambush.ogg",
  "unstable/mission/Last-Crossing-danger.ogg",
  "unstable/mission/Last-Crossing-delivered.ogg",
  "unstable/mission/Last-Crossing-parry.ogg",
  "unstable/mission/harbor.webp",
  "unstable/mission/city.zip",
  "unstable/mission/prison.zip",
  "unstable/mission/council.zip",
  "unstable/mission/city.far",
  "unstable/mission/prison.far",
  "unstable/mission/council.far",
  "unstable/mission/city.real",
  "unstable/mission/prison.real",
  "unstable/mission/council.real",
  "unstable/mission/council.vis",
  "unstable/mission/skins.png",
  "build.json",
  "asset-index.json",
]);

export function strategyFor(url: URL, scope: URL, method = "GET"): Strategy {
  if (method !== "GET" || url.origin !== scope.origin || !url.pathname.startsWith(scope.pathname)) {
    return "pass";
  }
  const path = url.pathname.slice(scope.pathname.length);
  if (path.startsWith("rust/")) {
    // The Rust build's own service worker keeps its files (ADR 0068).
    return "pass";
  }
  if (path === "client.jar") {
    // Kept by the storage worker (OPFS or IndexedDB, ADR 0011): caching it here would store it twice.
    return "pass";
  }
  if (url.searchParams.has("v")) {
    return "build";
  }
  if (/^assets\/objects\/[0-9a-f]{2}\/[0-9a-f]{40}$/.test(path)) {
    return "immutable";
  }
  if (PAGE_FILES.has(path)) {
    return "page";
  }
  return "pass";
}

/**
 * Which cached build files to drop once the page runs a build: every versioned URL the build
 * doesn't list. `keep` holds the URLs, relative to the scope, that the running build loads.
 */
export function staleBuildEntries(cached: readonly string[], keep: readonly string[], scope: URL): string[] {
  const wanted = new Set(keep.map((path) => new URL(path, scope).href));
  return cached.filter((href) => !wanted.has(href));
}
