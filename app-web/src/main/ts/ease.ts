/**
 * The picture made a little smaller inside, and shown at the same size, on a computer whose graphics can't
 * keep up with it. Tried a step at a time, and taken back where it doesn't help: then it isn't the graphics.
 */

/** What a step is judged by: how long it's watched, below what it's too slow, and what it must gain. */
const WATCH = 4000,
  SLOW = 40,
  GAIN = 1.1,
  STEP = 0.82,
  LEAST = 0.5,
  WAIT = 60000,
  EASY = 57,
  UP = 45000;
/** The most pixels a frame is drawn at, whatever the screen. */
const MOST = 2560 * 1600;

/** Decides the scale from how the frames come; no page in it, so it can be tested. */
export class Easing {
  scale: number;
  private frames = 0;
  private from = -1;
  private slow = 0;
  private before = 0;
  private trying = 0;
  private notBefore = 0;
  private easySince = -1;
  private settled = 0;

  constructor(start = 1) {
    this.scale = Math.min(1, Math.max(LEAST, start));
  }

  /** Not playing just now: what came before says nothing about what comes next. */
  rest(): void {
    this.from = -1;
    this.easySince = -1;
  }

  /** A frame at {@code now} (ms); true when the scale has changed. */
  frame(now: number): boolean {
    if (this.from < 0 || now - this.from > WATCH * 3) {
      this.from = now;
      this.frames = 0;
      return false;
    }
    this.frames++;
    const took = now - this.from;
    if (took < WATCH) return false;
    const rate = (this.frames * 1000) / took;
    this.from = now;
    this.frames = 0;
    if (this.settled > 0) {
      this.settled--; // the first look after a change has the change itself in it
      return false;
    }
    if (this.trying > 0) {
      const was = this.trying;
      this.trying = 0;
      if (rate < this.before * GAIN) {
        this.scale = was;
        this.notBefore = now + WAIT;
        this.settled = 1;
        return true;
      }
    }
    if (rate < SLOW) {
      this.easySince = -1;
      if (++this.slow >= 2 && now >= this.notBefore && this.scale > LEAST) {
        this.slow = 0;
        this.before = rate;
        this.trying = this.scale;
        this.scale = Math.max(LEAST, this.scale * STEP);
        this.settled = 1;
        return true;
      }
      return false;
    }
    this.slow = 0;
    if (rate < EASY || this.scale >= 1) {
      this.easySince = -1;
    } else if (this.easySince < 0) {
      this.easySince = now;
    } else if (now - this.easySince > UP) {
      this.easySince = -1;
      this.scale = Math.min(1, this.scale / STEP);
      this.settled = 1;
      return true;
    }
    return false;
  }
}

const KEPT = "unstable.picture";

interface Page extends Window {
  __incariScale?: number;
  /** Set by the checks, whose clicks need the picture to stay as it is. */
  __incariFixed?: boolean;
}

/** Watches the game's frames from now on, while {@code playing} says it's being played. */
export function easePicture(page: Page, playing: () => boolean): void {
  let start = 1;
  try {
    start = Number(page.localStorage.getItem(KEPT)) || 1;
  } catch {
    // Not kept, then.
  }
  const easing = new Easing(start);
  const apply = (): void => {
    const pixels = page.innerWidth * page.innerHeight * page.devicePixelRatio ** 2;
    const scale = Math.min(1, Math.sqrt(MOST / Math.max(1, pixels))) * easing.scale;
    if (Math.abs(scale - (page.__incariScale ?? 1)) < 0.004) return;
    page.__incariScale = scale;
    page.dispatchEvent(new Event("resize"));
  };
  page.addEventListener("resize", () => {
    apply();
  });
  apply();
  const frame = (now: number): void => {
    page.requestAnimationFrame(frame);
    if (page.document.hidden || !playing() || page.__incariFixed) {
      easing.rest();
    } else if (easing.frame(now)) {
      console.log(`[Unstable] The picture is drawn at ${String(Math.round(easing.scale * 100))}%`);
      apply();
    }
  };
  page.requestAnimationFrame(frame);
  // Written down once, as the page goes: the browser puts off everything else that's kept when there's a lot of it.
  page.addEventListener("pagehide", () => {
    try {
      if (easing.scale !== start) page.localStorage.setItem(KEPT, String(easing.scale));
    } catch {
      // Not kept, then.
    }
  });
}
