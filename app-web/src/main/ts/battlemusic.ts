/*
 * The last fight's music, for whoever has it: the player picks their own copies of the songs, they're
 * kept in this browser and nowhere else, and each is cut to the fight. None of it's part of the game.
 *
 * Nothing here starts anywhere by chance. In a scene the song runs on the scene's own clock, so its
 * drop is the explosion. In the battle, the next song's build comes in under the last one while a
 * strike's TNT falls (four seconds, always), and its drop is that strike going off.
 */

/** Which song is which by its file's name, and how loud it's played: they're not all as loud as each other. */
const SONGS: [string, RegExp, number][] = [
  ["playful2", /2\s*v\s*1000/i, 0.8],
  ["playful", /playful|massac/i, 1],
  ["obsidian", /obsidian|altered|shattered/i, 0.66],
  ["chaos", /chaos/i, 0.66],
  ["sky", /broken.?sky|battle.?under/i, 0.66],
];

/** A stretch of a song: where it drops, and where it's over. Each has at least four seconds' build before it. */
interface Part {
  song: string;
  drop: number;
  to: number;
}

const OBSIDIAN = { song: "obsidian", drop: 28.95, to: 69.2 },
  OBSIDIAN_TWO = { song: "obsidian", drop: 85.9, to: 125.8 },
  CHAOS = { song: "chaos", drop: 24.02, to: 52.8 },
  CHAOS_TWO = { song: "chaos", drop: 57.6, to: 105.2 },
  PLAYFUL = { song: "playful", drop: 19.5, to: 76.8 },
  PLAYFUL_TWO = { song: "playful", drop: 101.2, to: 120 },
  SKY = { song: "sky", drop: 10.03, to: 25.6 },
  SKY_TWO = { song: "sky", drop: 42.63, to: 58.2 };

/** What the battle goes through, in each part of it, round and round until that part's over. */
const BATTLE: Record<string, Part[]> = {
  fight: [OBSIDIAN, PLAYFUL, PLAYFUL_TWO, CHAOS_TWO, SKY_TWO, OBSIDIAN_TWO],
  horde: [CHAOS, CHAOS_TWO, SKY, SKY_TWO, PLAYFUL, PLAYFUL_TWO, OBSIDIAN_TWO, OBSIDIAN],
  last: [PLAYFUL_TWO, CHAOS_TWO, SKY_TWO, OBSIDIAN_TWO, PLAYFUL],
};
/** Seconds between strikes in each, near enough. */
const EVERY: Record<string, number> = { fight: 12.3, horde: 11.3, last: 0 };

/** A scene's: where the song is at the scene's moment, the least of it that's played, and what's done with the last one. */
const SCENES: Record<string, { song: string; zero: number; from: number; keep?: number; fade: number }> = {
  // The drums start as he lands on the roof, stop as the last rod breaks, and it drops on the first explosion.
  arrive: { song: "obsidian", zero: OBSIDIAN.drop, from: 0.6, fade: 1 },
  // Nothing at all until they're told to turn round; and it drops as the first of them jumps.
  talk: { song: "chaos", zero: CHAOS.drop, from: 1.35, fade: 3 },
  // It runs with him, stops dead when he's caught, and what's left of it is quiet.
  yield: { song: "sky", zero: 46.4, from: 58.4, keep: 4, fade: 0.06 },
  taken: { song: "obsidian", zero: -3.9, from: 0, fade: 2.5 },
};

/** The least of it a strike's build needs: how long its TNT falls. */
const FALL = 4;

interface Song {
  name: string;
  key: string;
  file: Blob;
}

const songs: Song[] = [];

function key(name: string): string {
  return SONGS.find(([, like]) => like.test(name))?.[0] ?? "";
}

function store(mode: IDBTransactionMode, work: (all: IDBObjectStore) => IDBRequest): Promise<unknown> {
  return new Promise((done, failed) => {
    const open = indexedDB.open("unstable-music", 1);
    open.onupgradeneeded = () => open.result.createObjectStore("songs", { keyPath: "name" });
    open.onerror = () => {
      failed(open.error ?? new Error("no storage"));
    };
    open.onsuccess = () => {
      const change = open.result.transaction("songs", mode);
      const asked = work(change.objectStore("songs"));
      change.oncomplete = () => {
        open.result.close();
        done(asked.result);
      };
      change.onerror = change.onabort = () => {
        failed(change.error ?? new Error("not kept"));
      };
    };
  });
}

/** What was picked in an earlier visit. */
export async function loadSongs(): Promise<void> {
  try {
    for (const one of (await store("readonly", (all) => all.getAll())) as { name: string; file: Blob }[])
      if (!songs.some((s) => s.name === one.name)) songs.push({ name: one.name, key: key(one.name), file: one.file });
  } catch {
    // No storage here: they're picked again each visit.
  }
}

export function songCount(): number {
  return songs.length;
}

/** Adds what was picked; what to tell the player about it. */
export async function addSongs(files: FileList | null): Promise<string> {
  const picked = [...(files ?? [])].filter(
    (f) => f.type.startsWith("audio/") || /\.(mp3|ogg|wav|flac|m4a|opus)$/i.test(f.name),
  );
  if (!picked.length) return "Those aren't songs. MP3, OGG, WAV, FLAC and M4A work.";
  let kept = true;
  for (const file of picked) {
    const at = songs.findIndex((s) => s.name === file.name);
    if (at >= 0) songs.splice(at, 1);
    songs.push({ name: file.name, key: key(file.name), file });
    try {
      await store("readwrite", (all) => all.put({ name: file.name, file }));
    } catch {
      kept = false;
    }
  }
  const known = songs.filter((s) => s.key).length;
  return (
    `${String(songs.length)} song${songs.length === 1 ? "" : "s"} ready, ${String(known)} matched by name.` +
    (kept ? "" : " This browser won't keep them, so pick them again next time.")
  );
}

export async function clearSongs(): Promise<void> {
  songs.length = 0;
  stopSongs();
  try {
    await store("readwrite", (all) => all.clear());
  } catch {
    // Nothing was kept.
  }
}

/** What the game says each frame: the part of the fight, seconds from a scene's moment, and since a strike was let go. */
interface Cue {
  cue?: string;
  at?: number;
  nuke?: number;
  paused: boolean;
  duck: boolean;
}

interface Playing {
  audio: HTMLAudioElement;
  url: string;
  part: Part;
  gain: number;
  level: number;
  to: number;
  fade: number;
}

let playing: Playing[] = [];
let cueNow = "";
let turn = 0;
let last = 0;
let nukeWas = -1;
/** When the part of the fight last was what it had been. */
let since = 0;
/** While a strike falls: the song whose drop it'll be. */
let falling: Playing | null = null;
let ducked = 1;
let ready: Playing | null = null;

function find(song: string): Song | undefined {
  return (
    songs.find((s) => s.key === song) ?? (song === "playful" ? songs.find((s) => s.key === "playful2") : undefined)
  );
}

/** A part of the battle's songs, those there are; or whatever else the player's brought, from its beginning. */
function parts(cue: string): Part[] {
  const known = (BATTLE[cue] ?? []).filter((p) => find(p.song));
  return known.length ? known : songs.map((s) => ({ song: s.name, drop: FALL, to: Infinity }));
}

function make(part: Part, at: number): Playing | null {
  const song = find(part.song) ?? songs.find((s) => s.name === part.song);
  if (!song) return null;
  const url = URL.createObjectURL(song.file);
  const audio = new Audio();
  audio.preload = "auto";
  audio.src = url;
  audio.volume = 0;
  audio.currentTime = Math.max(0, at);
  return { audio, url, part, gain: SONGS.find(([k]) => k === song.key)?.[2] ?? 0.66, level: 0, to: 1, fade: 1 };
}

function drop(p: Playing): void {
  p.audio.pause();
  p.audio.removeAttribute("src");
  URL.revokeObjectURL(p.url);
}

function current(): Playing | undefined {
  const p = playing.at(-1);
  return p && p.to > 0 ? p : undefined;
}

function hush(fade: number): void {
  for (const p of playing) {
    if (p.to > 0 || p.fade > fade) p.fade = fade;
    p.to = 0;
  }
}

/** The next in, over the last one's end. */
function start(part: Part, at: number, fadeIn: number, fadeOut: number): Playing | null {
  hush(fadeOut);
  let p = ready;
  ready = null;
  if (p?.part !== part) {
    if (p) drop(p);
    p = make(part, at);
  } else p.audio.currentTime = Math.max(0, at);
  if (!p) return null;
  p.fade = fadeIn;
  playing.push(p);
  return p;
}

/** Keeps a song to a clock: a little faster or slower, too little to hear, and a jump only if it's well out. */
function follow(p: Playing, want: number, exact: boolean): void {
  const { audio } = p;
  if (audio.seeking || audio.readyState < 2) return;
  const out = want - audio.currentTime;
  if (Math.abs(out) > (exact ? 0.07 : 0.25)) {
    audio.currentTime = want + 0.02;
    audio.playbackRate = 1;
  } else audio.playbackRate = Math.abs(out) < 0.012 ? 1 : 1 + Math.max(-0.04, Math.min(0.04, out * 0.6));
}

export function stopSongs(): void {
  playing.forEach(drop);
  if (ready) drop(ready);
  ready = falling = null;
  playing = [];
  cueNow = "";
  turn = 0;
  nukeWas = -1;
}

function scene(cue: string, at: number, fresh: boolean): void {
  const of = SCENES[cue];
  if (!of) return;
  const want = of.zero + at;
  if (of.keep !== undefined && at < of.keep) return; // what's playing plays on
  let p = current();
  const mine = p?.part.song === of.song && !fresh;
  if (want < of.from) {
    if (p) hush(of.fade);
    return;
  }
  if (!mine || !p) {
    if (!find(of.song)) {
      if (p) hush(of.fade);
      return;
    }
    p = start({ song: of.song, drop: of.zero, to: Infinity }, want, 0.05, of.fade) ?? undefined;
    if (!p) return;
  }
  // On the moment itself it's right on it; the silence before each drop hides the join.
  follow(p, want, at > -0.12 && at < 0.12);
}

function battle(cue: string, nuke: number | undefined, fresh: boolean): void {
  const all = parts(cue);
  if (!all.length) return;
  const pick = (n: number): Part => all[n % all.length] ?? OBSIDIAN;
  let p = current();
  if (fresh) {
    turn = 0;
    const first = pick(0);
    // Straight on out of the scene, when it's the same song.
    if (p?.part.song === first.song && p.audio.currentTime > first.drop - FALL && p.audio.currentTime < first.to) {
      p.part = first;
      p.audio.playbackRate = 1;
    } else p = start(first, first.drop - FALL, 0.8, FALL * 0.8) ?? undefined;
  }
  p ??= start(pick(turn), pick(turn).drop - 2, 0.3, 1) ?? undefined;
  if (!p) return;
  const now = p.audio.currentTime,
    end = Math.min(p.part.to, p.audio.duration || Infinity),
    released = nuke !== undefined && (nukeWas < 0 || nuke < nukeWas - 1);
  nukeWas = nuke ?? -1;
  if (released && nuke < 1 && now > p.part.drop && now + FALL - nuke + (EVERY[cue] ?? 0) > end) {
    // It wouldn't last until the strike after this one: this one's the next song's drop.
    const next = pick(++turn);
    falling = start(next, next.drop - FALL + nuke, 0.9, (FALL - nuke) * 0.85);
  } else if (now > end - 2 || p.audio.ended || p.audio.error) {
    if (all.length > 1 || p.part.to === Infinity || now > end - 0.1) {
      const next = pick(++turn);
      if (turn < 400) start(next, next.drop - 2, 0.3, 2);
    }
  } else if (falling === p && nuke !== undefined && nuke < FALL + 0.1) {
    follow(p, p.part.drop - FALL + nuke, nuke > FALL - 0.1);
  } else {
    if (falling) {
      falling.audio.playbackRate = 1;
      falling = null;
    }
    const next = pick(turn + 1);
    if (!ready && now > p.part.drop + 3) ready = make(next, next.drop - FALL);
  }
}

/** Each frame: whether the player's own songs are playing here, and the game's score isn't to. */
export function playSongs(m: Cue | undefined, volume: number): boolean {
  const now = performance.now(),
    step = Math.min(0.25, (now - last) / 1000);
  last = now;
  const cue = m?.cue;
  if (!m || !songs.length) {
    if (playing.length || ready) stopSongs();
    return false;
  }
  if (!cue) {
    if (!playing.length) return false;
    // The fight's over: it goes out as the score comes back.
    hush(0.9);
    cueNow = "";
  } else if (!m.paused) {
    const fresh = cue !== cueNow;
    if (!fresh || !cueNow || cue in SCENES) since = now;
    // Between one scene and the next the battle can show for a moment: whatever's playing plays through that.
    if (!fresh || now - since > 700 || since === now) {
      cueNow = cue;
      since = now;
      if (cue in SCENES) scene(cue, m.at ?? 0, fresh);
      else battle(cue, m.nuke, fresh);
    }
  }
  // Under what's being said, but never under a drop.
  const loud = m.at !== undefined && m.at > -0.2 && m.at < 4 && (cue === "arrive" || cue === "talk");
  const down = m.duck && !loud ? 0.68 : 1;
  ducked += Math.max(-step * 4, Math.min(step * 8, down - ducked));
  for (const p of playing) {
    const by = step / Math.max(0.01, p.fade);
    p.level = p.to > p.level ? Math.min(p.to, p.level + by) : Math.max(p.to, p.level - by);
    p.audio.volume = Math.max(0, Math.min(1, p.level * p.gain * ducked * volume));
    if (m.paused) {
      if (!p.audio.paused) p.audio.pause();
    } else if (p.audio.paused && !p.audio.ended && !p.audio.error) void p.audio.play().catch(() => undefined);
  }
  playing = playing.filter((p) => {
    if (p.to > 0 || p.level > 0) return true;
    drop(p);
    return false;
  });
  return !!cue;
}
