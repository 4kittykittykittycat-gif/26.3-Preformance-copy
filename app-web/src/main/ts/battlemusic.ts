/*
 * The last fight's music: four of AZALI's songs, used with permission and credited in the game's
 * credits, cut into the parts the fight needs (unstable/mission/battle).
 *
 * Nothing starts anywhere by chance, or all at once. In a scene the song runs on the scene's own
 * clock, so its drop is the explosion. In the battle, the next song is brought up under the last one
 * from the moment a strike's rod comes out: the last one's bass gives way and it thins out while the
 * next opens up, and the next one's drop is that strike going off. All of it is laid down ahead on
 * the audio clock, so it's as smooth at ten frames a second as at sixty.
 */

/** A part of a song: where its file starts in the song, its drop, and by when the next must have taken over. */
interface Part {
  file: string;
  starts: number;
  drop: number;
  to: number;
}

const OBSIDIAN: Part = { file: "obsidian-1", starts: -3.85, drop: 28.95, to: 69.2 },
  OBSIDIAN_TWO: Part = { file: "obsidian-2", starts: 78.4, drop: 85.9, to: 125.8 },
  CHAOS: Part = { file: "chaos-1", starts: 1.36, drop: 24.02, to: 54.5 },
  CHAOS_TWO: Part = { file: "chaos-2", starts: 50.4, drop: 57.6, to: 105.2 },
  PLAYFUL: Part = { file: "playful-1", starts: 12.4, drop: 19.5, to: 76.8 },
  PLAYFUL_TWO: Part = { file: "playful-2", starts: 93.5, drop: 101.2, to: 120 },
  SKY: Part = { file: "sky-1", starts: 2.4, drop: 10.03, to: 26 },
  SKY_TWO: Part = { file: "sky-2", starts: 35.2, drop: 42.63, to: 58.4 },
  SKY_END: Part = { file: "sky-3", starts: 57.4, drop: 58.4, to: 76.2 };

/** What the battle goes through, in each part of it, round and round until that part's over. */
const BATTLE: Record<string, Part[]> = {
  fight: [OBSIDIAN, PLAYFUL, PLAYFUL_TWO, CHAOS_TWO, SKY_TWO, OBSIDIAN_TWO],
  horde: [CHAOS, CHAOS_TWO, SKY, SKY_TWO, PLAYFUL, PLAYFUL_TWO, OBSIDIAN_TWO, OBSIDIAN],
  last: [PLAYFUL_TWO, CHAOS_TWO, SKY_TWO, OBSIDIAN_TWO, PLAYFUL],
};
/** Seconds between strikes in each, near enough. */
const EVERY: Record<string, number> = { fight: 12.3, horde: 11.3, last: 0 };

/** A scene's: where the song is at the scene's moment, how it comes in, and how the last one goes. */
interface Scene {
  part: Part;
  zero: number;
  rise: number;
  fall: number;
  /** Until when what was playing plays on. */
  keep?: number;
  /** A silence in the song just before the moment, where it can be put right without being heard. */
  mend: number;
}

const SCENES: Record<string, Scene> = {
  // It swells up out of nothing, the drums start as he lands on the roof, and it drops on the first explosion.
  arrive: { part: OBSIDIAN, zero: OBSIDIAN.drop, rise: 4, fall: 3, mend: -1.9 },
  // The last of the round sinks away; it creeps in once they're told to turn round, and drops as the first jumps.
  talk: { part: CHAOS, zero: CHAOS.drop, rise: 9, fall: 5, mend: -0.8 },
  // It runs with him and sinks when he's caught, and what's left of it is quiet.
  yield: { part: SKY_END, zero: 47.4, rise: 3.5, fall: 1.6, keep: 3.6, mend: 99 },
  taken: { part: OBSIDIAN, zero: -3.9, rise: 5, fall: 3, mend: 99 },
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
  part: Part;
  source: AudioBufferSourceNode;
  high: BiquadFilterNode;
  low: BiquadFilterNode;
  rise: GainNode;
  fall: GainNode;
  /** The audio clock's time at the song's beginning. */
  zero: number;
  begun: number;
  going: boolean;
}

let audio: AudioContext | null = null;
let master: GainNode | null = null;
let fetchFile: typeof fetch | null = null;
const buffers = new Map<string, Promise<AudioBuffer | null>>();
const decoded = new Map<string, AudioBuffer>();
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

/** A part's sound, decoded ahead of its time. Only the ones about to be needed are kept: they're big. */
function ready(part: Part): AudioBuffer | null {
  const known = decoded.get(part.file);
  if (known) return known;
  const context = audio,
    get = fetchFile;
  if (context && get && !buffers.has(part.file))
    buffers.set(
      part.file,
      get(`unstable/mission/battle/${part.file}.ogg`)
        .then(async (answer) => (answer.ok ? context.decodeAudioData(await answer.arrayBuffer()) : null))
        .then(
          (buffer) => {
            if (buffer && buffers.has(part.file)) decoded.set(part.file, buffer);
            return buffer;
          },
          () => null,
        ),
    );
  return null;
}

function keep(...parts: Part[]): void {
  for (const file of [...buffers.keys()])
    if (!parts.some((p) => p.file === file)) {
      buffers.delete(file);
      decoded.delete(file);
    }
  for (const part of parts) ready(part);
}

/** Takes a voice down: under another it thins out from the bottom; to silence, it sinks as if under water. */
function away(v: Voice, seconds: number, under: boolean): void {
  if (v.going || !audio) return;
  v.going = true;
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
  v.source.stop(end + 0.05);
}

/** Lays a part down so that it's {@code at} into the song now, coming up over {@code rise} seconds. */
function lay(part: Part, at: number, rise: number, fall: number): Voice | null {
  const buffer = ready(part);
  if (!audio || !master || !buffer) return null;
  if (voice) away(voice, fall, rise > 0.5);
  const lead = 0.03,
    now = audio.currentTime + lead,
    offset = at + lead - part.starts,
    begun = now + Math.max(0, -offset);
  const source = audio.createBufferSource(),
    high = audio.createBiquadFilter(),
    low = audio.createBiquadFilter(),
    up = audio.createGain(),
    down = audio.createGain();
  source.buffer = buffer;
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
  source.connect(high).connect(low).connect(up).connect(down).connect(master);
  source.start(begun, Math.max(0, offset));
  source.onended = () => {
    down.disconnect();
  };
  voice = { part, source, high, low, rise: up, fall: down, zero: audio.currentTime - at, begun, going: false };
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
  if (cue === "arrive") keep(OBSIDIAN, PLAYFUL);
  else if (cue === "talk") keep(CHAOS, CHAOS_TWO);
  else if (cue === "yield") {
    ready(SKY_END);
    ready(OBSIDIAN);
  } else keep(OBSIDIAN);
  if (of.keep !== undefined && at < of.keep) return; // what's playing plays on
  if (fresh || (of.keep !== undefined && voice && voice.part !== of.part)) quiet(of.fall);
  const want = of.zero + at;
  if (want < of.part.starts) return;
  if (!voice) {
    lay(of.part, want, of.rise, of.fall);
    return;
  }
  // The scene waits for its ground on a slow computer, and the song doesn't: put right under a long
  // crossing, or, just before the moment, in the song's own silence.
  const out = Math.abs(position(voice) - want),
    settled = (audio?.currentTime ?? 0) - voice.begun > of.rise + 0.5;
  if (Math.abs(at - of.mend) < 0.2 ? out > 0.02 : out > 0.3 && settled)
    lay(of.part, want, out > 0.3 ? 0.45 : 0.04, 0.45);
}

function battle(cue: string, nuke: number | undefined, fresh: boolean): void {
  const all = BATTLE[cue];
  if (!all || !audio) return;
  const pick = (n: number): Part => all[n % all.length] ?? OBSIDIAN;
  if (fresh) {
    turn = 0;
    // Straight on out of the scene, when it's the same song.
    if (voice?.part !== pick(0)) {
      const first = pick(0);
      if (!lay(first, first.drop - FALL - ROD, voice ? FALL + ROD : 3, FALL + ROD)) cueNow = "";
      falling = false;
    }
  }
  const v = voice;
  if (!v) {
    const next = pick(turn);
    lay(next, next.drop - FALL, 2.5, 2.5);
    return;
  }
  const next = pick(turn + 1),
    now = position(v);
  keep(v.part, next);
  const out = nuke !== undefined && nuke < 0 && struck >= 0,
    left = FALL - (nuke ?? 0);
  if (nuke === undefined) struck = 99;
  else if (nuke >= 0 && struck < 0 && falling) {
    // Let go: from here on it's known to the hundredth when it lands.
    if (Math.abs(v.part.drop - left - now) > 0.05) lay(v.part, v.part.drop - left, 0.45, 0.45);
    falling = false;
  }
  if (nuke !== undefined) struck = nuke < 0 ? nuke : 1;
  if (out && now > v.part.drop + 4 && now + left + (EVERY[cue] ?? 0) > v.part.to) {
    // It wouldn't last until the strike after this one: this one's the next song's drop.
    if (lay(next, next.drop - left, left * 0.95, left * 0.97)) {
      turn++;
      falling = true;
    }
  } else if (now > v.part.to - 4.5 && lay(next, next.drop - 5, 4.6, 4.5)) turn++;
}

export function stopSongs(): void {
  quiet(0.5);
  cueNow = "";
  turn = 0;
  struck = 99;
  falling = false;
  buffers.clear();
  decoded.clear();
}

/** Each frame: whether the fight's songs are playing here, and the game's score isn't to. */
export function playSongs(m: Cue | undefined, volume: number): boolean {
  const cue = m?.cue;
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
  return true;
}
