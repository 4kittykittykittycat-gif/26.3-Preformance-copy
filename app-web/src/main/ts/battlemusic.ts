/*
 * The last fight's music, for whoever has it: the player picks their own copies of the songs, they're
 * kept in this browser and nowhere else, and each comes in at its moment. None of it's part of the game.
 */

/** Which song is which, by its file's name. The more particular first. */
const SONGS: [string, RegExp][] = [
  ["playful2", /2\s*v\s*1000/i],
  ["playful", /playful|massac/i],
  ["obsidian", /obsidian|altered|shattered/i],
  ["chaos", /chaos/i],
  ["above", /above.*law/i],
  ["deadlock", /deadlock/i],
];

/** What plays when, whichever of them there is; the second round goes from one to the next. */
const CUES: Record<string, { songs: string[]; next?: boolean; level: number; fade: number }> = {
  arrive: { songs: ["obsidian", "deadlock"], level: 0.8, fade: 1.5 },
  fight: { songs: ["playful", "playful2"], level: 1, fade: 0.12 },
  hush: { songs: [], level: 0, fade: 1.6 },
  wall: { songs: ["above", "deadlock", "obsidian"], level: 0.5, fade: 2 },
  horde: { songs: ["chaos", "above", "deadlock", "obsidian"], next: true, level: 1, fade: 0.12 },
  last: { songs: ["playful2", "playful"], level: 1, fade: 0.6 },
};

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

interface Playing {
  audio: HTMLAudioElement;
  url: string;
  level: number;
  to: number;
  fade: number;
}

let playing: Playing[] = [];
let cueNow = "";
let turn = 0;
let last = 0;

function list(cue: string): Song[] {
  const of = CUES[cue];
  if (!of) return [];
  const found = of.songs.flatMap((k) => songs.filter((s) => s.key === k));
  // Songs of another name are the long fight's too, and anywhere there's nothing better.
  const others = songs.filter((s) => !s.key);
  const all = of.next || !found.length ? [...found, ...others] : found;
  return all.length || !of.songs.length ? all : songs;
}

function drop(p: Playing): void {
  p.audio.pause();
  p.audio.removeAttribute("src");
  URL.revokeObjectURL(p.url);
}

function begin(cue: string, from: number): void {
  const of = CUES[cue];
  for (const p of playing) {
    p.to = 0;
    p.fade = of?.fade ?? 1;
  }
  const all = list(cue);
  const song = all[from % Math.max(1, all.length)];
  if (!of || !song) return;
  const url = URL.createObjectURL(song.file);
  const audio = new Audio(url);
  audio.loop = !of.next || all.length === 1;
  audio.volume = 0;
  const p: Playing = { audio, url, level: 0, to: of.level, fade: of.fade };
  audio.onended = () => {
    if (cueNow === cue && playing.at(-1) === p) begin(cue, ++turn);
  };
  audio.onerror = () => {
    // Not something this browser can play: the next one, or quiet.
    if (cueNow === cue && playing.at(-1) === p && ++turn < 12 && all.length > 1) begin(cue, turn);
  };
  playing.push(p);
}

export function stopSongs(): void {
  playing.forEach(drop);
  playing = [];
  cueNow = "";
  turn = 0;
}

/** Each frame: whether the player's own songs are playing here, and the game's score isn't to. */
export function playSongs(cue: string | undefined, volume: number, paused: boolean): boolean {
  if (!cue || !songs.length) {
    if (playing.length) stopSongs();
    return false;
  }
  const now = performance.now(),
    step = Math.min(0.25, (now - last) / 1000);
  last = now;
  if (cue !== cueNow) {
    cueNow = cue;
    turn = 0;
    begin(cue, 0);
  }
  for (const p of playing) {
    const by = step / p.fade;
    p.level = p.to > p.level ? Math.min(p.to, p.level + by) : Math.max(p.to, p.level - by);
    p.audio.volume = Math.max(0, Math.min(1, p.level * volume));
    if (paused) {
      if (!p.audio.paused) p.audio.pause();
    } else if (p.audio.paused && !p.audio.ended && !p.audio.error) void p.audio.play().catch(() => undefined);
  }
  playing = playing.filter((p) => {
    if (p.to > 0 || p.level > 0) return true;
    drop(p);
    return false;
  });
  return true;
}
