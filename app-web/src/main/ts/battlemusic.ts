/*
 * The last fight's music: four of AZALI's songs, used with permission and credited in the game's
 * credits (unstable/mission/battle, in pieces of twenty-four seconds).
 *
 * Nothing starts anywhere by chance, or all at once. In a scene the song runs on the scene's own
 * clock, so its drop is the explosion. In the battle a song plays through, and only as it's ending is
 * the next brought up under it, from the moment a strike's rod comes out: the last one's bass gives way
 * and it thins out while the next opens up, and the next one's drop is that strike going off. All of it
 * is laid down ahead on the audio clock, so it's as smooth at ten frames a second as at sixty.
 */

type Name = "obsidian" | "chaos" | "playful" | "sky";

/** Where each song's first piece starts, in the song's own seconds, and how many there are. */
const SONGS: Record<Name, { starts: number; pieces: number }> = {
  obsidian: { starts: -3.85, pieces: 6 },
  chaos: { starts: 0, pieces: 5 },
  playful: { starts: 0, pieces: 6 },
  sky: { starts: 0, pieces: 4 },
};
/** How long a piece is, and how much of the next one it has at its end, to be crossed over in. */
const PIECE = 24,
  OVER = 0.12;

/** A stretch of a song: its drop, and by when the next must have taken over. */
interface Part {
  song: Name;
  drop: number;
  to: number;
}

const OBSIDIAN: Part = { song: "obsidian", drop: 28.95, to: 125.6 },
  CHAOS: Part = { song: "chaos", drop: 24.02, to: 105 },
  PLAYFUL: Part = { song: "playful", drop: 19.5, to: 119.8 },
  SKY: Part = { song: "sky", drop: 10.03, to: 58.2 };

/** What the battle goes through in each round, one whole song after another. */
const BATTLE: Record<string, Part[]> = {
  fight: [{ ...OBSIDIAN, to: 69.2 }, PLAYFUL, SKY, CHAOS],
  horde: [CHAOS, OBSIDIAN, SKY, PLAYFUL],
};
/** Seconds between strikes in each, near enough. */
const EVERY: Record<string, number> = { fight: 12.3, horde: 11.3 };

/** A scene's: where the song is at the scene's moment, how it comes in, and how the last one goes. */
interface Scene {
  song: Name;
  zero: number;
  /** The first of it that's played. */
  from: number;
  rise: number;
  fall: number;
  /** Until when what was playing plays on. */
  keep?: number;
  /** A silence in the song just before the moment, where it can be put right without being heard. */
  mend: number;
}

const SCENES: Record<string, Scene> = {
  // It swells up out of nothing, the drums start as he lands on the roof, and it drops on the first explosion.
  arrive: { song: "obsidian", zero: OBSIDIAN.drop, from: -3.85, rise: 4, fall: 3, mend: -1.9 },
  // The last of the round sinks away; it creeps in once they're told to turn round, and drops as the first jumps.
  talk: { song: "chaos", zero: CHAOS.drop, from: 1.36, rise: 9, fall: 5, mend: -0.8 },
  // It runs with him and sinks when he's caught, and what's left of it is quiet.
  yield: { song: "sky", zero: 47.4, from: 57.4, rise: 3.5, fall: 1.6, keep: 3.6, mend: 99 },
  taken: { song: "obsidian", zero: -3.9, from: -3.85, rise: 5, fall: 3, mend: 99 },
};

/** From a strike's rod coming out to its going off, and from its TNT being let go. */
const ROD = 1.3,
  FALL = 4;

/** What the game says each frame: the part of the fight, seconds from a scene's moment, and since a strike was let go (less than nothing: the rod's out). */
interface Cue {
  cue?: string;
  at?: number;
  nuke?: number;
  paused: boolean;
  duck: boolean;
}

interface Voice {
  song: Name;
  sources: AudioBufferSourceNode[];
  /** The next piece to lay down. */
  piece: number;
  high: BiquadFilterNode;
  low: BiquadFilterNode;
  rise: GainNode;
  fall: GainNode;
  /** The audio clock's time at the song's beginning. */
  zero: number;
  begun: number;
}

let audio: AudioContext | null = null;
let master: GainNode | null = null;
let fetchFile: typeof fetch | null = null;
/** The pieces fetched and decoded, or on their way, and when each was last wanted: they're big, and let go once they're not. */
const pieces = new Map<string, { buffer: AudioBuffer | null; wanted: number }>();
let voice: Voice | null = null;
let cueNow = "";
let turn = 0;
/** When the part of the fight last was what it had been. */
let since = 0;
let struck = -99;
/** Whether the song that's on came in under a strike that's still falling. */
let falling = false;
let volumeNow = -1;

const RISE = new Float32Array(65).map((_, i) => Math.sin((i / 64) * (Math.PI / 2)) ** 1.3);
const SINK = new Float32Array(65).map((_, i) => Math.cos((i / 64) * (Math.PI / 2)));

/** Where the songs are fetched from; there may be none, in a build without them. */
export function battleMusic(get: typeof fetch): void {
  fetchFile = get;
}

function pieceAt(song: Name, at: number): number {
  return Math.max(0, Math.floor((at - SONGS[song].starts) / PIECE));
}

/** A piece's sound, decoded ahead of its time. Asked for once, however often it's wanted before it comes. */
function ready(song: Name, piece: number): AudioBuffer | null {
  if (piece >= SONGS[song].pieces) return null;
  const file = `${song}-${String(piece)}`,
    now = performance.now(),
    known = pieces.get(file);
  if (known) {
    known.wanted = now;
    return known.buffer;
  }
  const context = audio,
    get = fetchFile;
  if (!context || !get) return null;
  const made: { buffer: AudioBuffer | null; wanted: number } = { buffer: null, wanted: now };
  pieces.set(file, made);
  get(`unstable/mission/battle/${file}.ogg`)
    .then(async (answer) => (answer.ok ? context.decodeAudioData(await answer.arrayBuffer()) : null))
    .then(
      (buffer) => {
        made.buffer = buffer;
      },
      () => undefined,
    );
  return null;
}

/** Gets what a song needs from a place in it, before it's started there. */
function prepare(song: Name, at: number): boolean {
  const first = pieceAt(song, at),
    one = ready(song, first),
    two = first + 1 >= SONGS[song].pieces || ready(song, first + 1);
  return !!one && !!two;
}

/** Lets go of whatever nobody's wanted for a while. */
function tidy(): void {
  const now = performance.now();
  for (const [file, piece] of pieces) if (now - piece.wanted > 8000) pieces.delete(file);
}

/** Takes a voice down: under another it thins out from the bottom; to silence, it sinks as if under water. */
function away(v: Voice, seconds: number, under: boolean): void {
  if (!audio) return;
  const now = audio.currentTime + 0.01,
    end = now + seconds;
  v.fall.gain.setValueCurveAtTime(SINK, now, seconds);
  if (under) {
    v.high.frequency.setValueAtTime(20, now);
    v.high.frequency.exponentialRampToValueAtTime(700, end);
  } else {
    v.low.frequency.cancelScheduledValues(now);
    v.low.frequency.setValueAtTime(12000, now);
    v.low.frequency.exponentialRampToValueAtTime(220, end);
  }
  for (const source of v.sources) source.stop(end + 0.05);
}

/** Lays the song's next pieces down as they're needed, each crossed over into the one after. */
function feed(v: Voice): void {
  if (!audio) return;
  const of = SONGS[v.song];
  while (v.piece < of.pieces) {
    const buffer = ready(v.song, v.piece),
      from = v.zero + of.starts + v.piece * PIECE;
    if (!buffer || from > audio.currentTime + PIECE / 2) return;
    const start = Math.max(from, v.begun, audio.currentTime + 0.005),
      gain = audio.createGain(),
      source = audio.createBufferSource();
    if (v.piece > 0 && start < from + 0.01) {
      gain.gain.setValueAtTime(0, start);
      gain.gain.linearRampToValueAtTime(1, from + OVER);
    }
    if (v.piece + 1 < of.pieces) {
      gain.gain.setValueAtTime(1, from + PIECE);
      gain.gain.linearRampToValueAtTime(0, from + PIECE + OVER);
    }
    source.buffer = buffer;
    source.connect(gain).connect(v.high);
    source.start(start, start - from);
    source.onended = () => {
      gain.disconnect();
      v.sources = v.sources.filter((s) => s !== source);
    };
    v.sources.push(source);
    v.piece++;
  }
}

/** Lays a song down so that it's {@code at} into it now, coming up over {@code rise} seconds. */
function lay(song: Name, at: number, rise: number, fall: number): Voice | null {
  if (!audio || !master || !prepare(song, at)) return null;
  if (voice) away(voice, fall, rise > 0.5);
  const begun = audio.currentTime + 0.03,
    high = audio.createBiquadFilter(),
    low = audio.createBiquadFilter(),
    up = audio.createGain(),
    down = audio.createGain();
  high.type = "highpass";
  high.frequency.value = 20;
  high.Q.value = 0.5;
  low.type = "lowpass";
  low.Q.value = 0.5;
  up.gain.value = 0;
  up.gain.setValueCurveAtTime(RISE, begun, Math.max(0.04, rise));
  if (rise > 0.5) {
    low.frequency.value = 350;
    low.frequency.setValueAtTime(350, begun);
    low.frequency.exponentialRampToValueAtTime(20000, begun + rise);
  } else low.frequency.value = 20000;
  high.connect(low).connect(up).connect(down).connect(master);
  voice = {
    song,
    sources: [],
    piece: pieceAt(song, at + 0.03),
    high,
    low,
    rise: up,
    fall: down,
    zero: audio.currentTime - at,
    begun,
  };
  feed(voice);
  return voice;
}

function position(v: Voice): number {
  return (audio?.currentTime ?? 0) - v.zero;
}

function quiet(seconds: number): void {
  if (voice) away(voice, seconds, false);
  voice = null;
}

function scene(cue: string, at: number, fresh: boolean): void {
  const of = SCENES[cue];
  if (!of) return;
  const want = of.zero + at;
  prepare(of.song, Math.max(want, of.from));
  if (of.keep !== undefined && at < of.keep) return; // what's playing plays on
  if (fresh || (of.keep !== undefined && voice && voice.song !== of.song)) quiet(of.fall);
  if (want < of.from) return;
  if (!voice) {
    lay(of.song, want, of.rise, of.fall);
    return;
  }
  // The scene waits for its ground on a slow computer, and the song doesn't: put right under a long
  // crossing, or, just before the moment, in the song's own silence.
  const out = Math.abs(position(voice) - want),
    settled = (audio?.currentTime ?? 0) - voice.begun > of.rise + 0.5;
  if (Math.abs(at - of.mend) < 0.2 ? out > 0.02 : out > 0.3 && settled)
    lay(of.song, want, out > 0.3 ? 0.45 : 0.04, 0.45);
}

function battle(cue: string, nuke: number | undefined, fresh: boolean): void {
  const all = BATTLE[cue];
  if (!all || !audio) return;
  const pick = (n: number): Part => all[n % all.length] ?? OBSIDIAN;
  if (fresh) {
    turn = 0;
    falling = false;
    // Straight on out of the scene, when it's the same song; if not, one more turn and it comes in as any does.
    if (voice && voice.song !== pick(0).song) turn = all.length - 1;
  }
  const part = pick(turn),
    next = pick(turn + 1);
  if (!voice) {
    lay(part.song, part.drop - FALL, 3, 3);
    return;
  }
  const now = position(voice),
    ending = fresh || voice.song !== part.song || now > part.to - 30;
  // Only as this one's coming to its end is the next one wanted.
  if (ending) prepare(next.song, next.drop - FALL - ROD);
  const left = FALL - (nuke ?? 0),
    out = nuke !== undefined && nuke < 0 && struck >= 0;
  if (nuke !== undefined && nuke >= 0 && struck < 0 && falling) {
    // Let go: from here on it's known to the hundredth when it lands.
    if (Math.abs(part.drop - left - now) > 0.05) lay(part.song, part.drop - left, 0.45, 0.45);
    falling = false;
  }
  struck = nuke === undefined ? 99 : nuke < 0 ? nuke : 1;
  if (voice.song !== part.song || (out && now + left + (EVERY[cue] ?? 0) > part.to)) {
    // It wouldn't last until the strike after this one: this one's the next song's drop.
    if (out && lay(next.song, next.drop - left, left * 0.95, left * 0.97)) {
      turn++;
      falling = true;
    }
  } else if (now > part.to - 4.5 && lay(next.song, next.drop - 5, 4.6, 4.5)) turn++;
}

export function stopSongs(): void {
  quiet(0.5);
  cueNow = "";
  turn = 0;
  struck = 99;
  falling = false;
}

/** Each frame: whether the fight's songs are playing here, and the game's score isn't to. */
export function playSongs(m: Cue | undefined, volume: number): boolean {
  const cue = m?.cue === "last" ? "horde" : m?.cue; // the last of them, to the same song they came in to
  tidy();
  if (!m || !cue) {
    if (voice || cueNow) {
      quiet(m ? 3 : 0.5); // the fight's over: it goes out as the score comes back
      stopSongs();
    }
    return false;
  }
  if (typeof AudioContext === "undefined" || !fetchFile) return false;
  if (!audio) {
    audio = new AudioContext();
    master = audio.createGain();
    master.gain.value = 0;
    master.connect(audio.destination);
  }
  if (m.paused) {
    if (audio.state === "running") void audio.suspend();
    return true;
  }
  if (audio.state !== "running") void audio.resume();
  // A little under what's being said, slowly there and slowly back.
  const loud = m.at !== undefined && m.at > -2 && m.at < 5 && (cue === "arrive" || cue === "talk");
  const to = volume * 0.85 * (m.duck && !loud ? 0.8 : 1);
  if (to !== volumeNow) {
    volumeNow = to;
    master?.gain.setTargetAtTime(to, audio.currentTime, 0.25);
  }
  const now = performance.now(),
    fresh = cue !== cueNow;
  if (!fresh || !cueNow || cue in SCENES) since = now;
  // Between one scene and the next the battle can show for a moment: whatever's playing plays through that.
  if (!fresh || now - since > 700 || since === now) {
    cueNow = cue;
    since = now;
    if (cue in SCENES) scene(cue, m.at ?? 0, fresh);
    else battle(cue, m.nuke, fresh);
  }
  if (voice) feed(voice);
  return true;
}
