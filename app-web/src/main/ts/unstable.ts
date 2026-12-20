/* eslint-disable @typescript-eslint/no-base-to-string, @typescript-eslint/no-confusing-void-expression, @typescript-eslint/no-empty-function, @typescript-eslint/no-unnecessary-condition, @typescript-eslint/no-unnecessary-type-assertion, @typescript-eslint/no-unnecessary-type-parameters, @typescript-eslint/non-nullable-type-assertion-style, @typescript-eslint/restrict-plus-operands -- ported from the Unstable SMP design script, kept close to it so the two compare line by line */
/**
 * The Unstable SMP main menu: the design's own SVG interface, drawn over the game's canvas while the
 * game shows its menu screen (client `incari.client.unstable`), and gone while a world plays.
 *
 * The game and this page talk through `window.__unstable` (app-web `WebMenuBridge`), which the game
 * polls once a tick: it says whether the menu shows, and takes what the player picked (`start`,
 * `options`), the sound toggle and the skin they uploaded. Nothing leaves the player's device: the
 * skin and the toggles are kept in localStorage.
 *
 * Its pictures (`unstable/world.jpg`, `unstable/logo.webp`) are fetched as the page's other files
 * are, so they work from a server and from the single-file build alike. While hidden, the scene, its
 * animation and the decoded background are let go.
 */

/** What the game reads; see app-web `WebMenuBridge`. */
export interface UnstableBridge {
  setVisible(visible: boolean): void;
  takeAction(): string;
  muted: boolean;
  skinVersion: number;
  skinData: string;
  skinSlim: boolean;
}

type Action = () => void;
type Pose = (t: number) => string;
interface Surface {
  id: string;
  mat: Pose;
  animated: boolean;
  node?: Element | null;
}
interface Skin {
  height: number;
}

const XLINK = "http://www.w3.org/1999/xlink";
const STORE = { skin: "unstable.skin", muted: "unstable.muted", motion: "unstable.motion" };

const CSS = `
#unstable{position:fixed;inset:0;z-index:20;overflow:hidden;background:#12122c;color:white;font-family:monospace;
 user-select:none;-webkit-user-select:none;overscroll-behavior:none}
#unstable[hidden]{display:none}
#unstable *{box-sizing:border-box}
#unstable main{position:absolute;inset:0;isolation:isolate;touch-action:none;cursor:grab;margin:0}
#unstable main.drag{cursor:grabbing}
#u-world{position:absolute;width:106%;height:106%;top:-3%;left:-3%;object-fit:cover;object-position:center;pointer-events:none;will-change:transform}
#u-view{position:absolute;inset:0;height:100%;width:100%;display:block;overflow:hidden;pointer-events:none}
#unstable [role=button]{outline:none;cursor:pointer;pointer-events:all;-webkit-tap-highlight-color:transparent;touch-action:manipulation}
#unstable [role=button] *{pointer-events:none}
#unstable [role=button]>rect:first-child{pointer-events:all}
#unstable [role=button] .surface{transition:transform 150ms ease,filter 140ms ease}
#unstable [role=button] .rim{opacity:0;transition:opacity .13s}
@media(hover:hover){
#unstable [role=button]:hover .surface{transform:translateY(-2px);filter:brightness(1.17)}
#unstable [role=button]:hover .rim{opacity:1}
}
#unstable [role=button]:focus-visible .rim{opacity:1}
#unstable [role=button]:active .surface{transform:translateY(3px);filter:brightness(.94)}
#u-notice{position:absolute;bottom:2%;left:50%;transform:translateX(-50%);background:#100f21ed;border:1px solid #b7a4e487;padding:12px 16px;text-align:center;max-width:90vw;width:max-content;border-radius:7px;font-size:clamp(13px,1.2vw,18px);pointer-events:none}
#u-notice:empty{display:none}
#unstable .atmos{animation:u-float 7s ease-in-out infinite alternate}
#unstable .blink{animation:u-shine 3.3s ease-in-out infinite alternate}
@keyframes u-float{to{transform:translate(4px,-18px);opacity:0.22}}
@keyframes u-shine{to{opacity:0.3}}
#unstable.still *{animation:none!important;transition:none!important}
`;

const DEFS = `
<image id="u-wordmark" width="3000" height="956" preserveAspectRatio="none"/>
<image id="u-atlas" width="64" height="64" preserveAspectRatio="none" style="image-rendering:pixelated"/>
<linearGradient id="u-horizon" x2="0" y2="1">
 <stop stop-color="#05132d" stop-opacity=".12"/><stop offset=".4" stop-color="#050b23" stop-opacity="0"/>
 <stop offset=".72" stop-color="#0a0c26" stop-opacity=".13"/><stop offset="1" stop-color="#05061b" stop-opacity=".64"/>
</linearGradient>
<linearGradient id="u-veil"><stop stop-color="#130d30" stop-opacity=".53"/><stop offset=".52" stop-color="#0b0821" stop-opacity=".08"/><stop offset=".93" stop-color="#030722" stop-opacity=".22"/></linearGradient>
<radialGradient id="u-vignette"><stop offset=".57" stop-color="#060317" stop-opacity="0"/><stop offset="1" stop-color="#070419" stop-opacity=".31"/></radialGradient>
<radialGradient id="u-halo"><stop stop-color="#f289ff" stop-opacity=".64"/><stop offset=".48" stop-color="#bd44ff" stop-opacity=".28"/><stop offset="1" stop-color="#a02def" stop-opacity="0"/></radialGradient>
<radialGradient id="u-pool"><stop stop-color="#0b0017" stop-opacity=".96"/><stop offset="1" stop-color="#060016" stop-opacity="0"/></radialGradient>
<linearGradient id="u-pink" x2=".13" y2="1"><stop stop-color="#cf43ef"/><stop offset=".43" stop-color="#b12fe3"/><stop offset=".44" stop-color="#a127d6"/><stop offset="1" stop-color="#7815be"/></linearGradient>
<linearGradient id="u-dark" x2=".04" y2="1"><stop stop-color="#302a49" stop-opacity=".96"/><stop offset="1" stop-color="#161329" stop-opacity=".96"/></linearGradient>
<linearGradient id="u-glass" x2=".25" y2="1"><stop stop-color="#f1e8ff" stop-opacity=".97"/><stop offset=".48" stop-color="#ac9fea" stop-opacity=".94"/><stop offset="1" stop-color="#7867be" stop-opacity=".96"/></linearGradient>
<linearGradient id="u-side" x2=".2" y2="1"><stop stop-color="#a699de" stop-opacity=".9"/><stop offset="1" stop-color="#653eab" stop-opacity=".88"/></linearGradient>
<filter id="u-shade" x="-30%" y="-50%" width="165%" height="220%" color-interpolation-filters="sRGB">
 <feGaussianBlur in="SourceAlpha" stdDeviation="12"/><feOffset dy="10"/><feComponentTransfer><feFuncA type="linear" slope=".85"/></feComponentTransfer><feMerge><feMergeNode/><feMergeNode in="SourceGraphic"/></feMerge>
</filter>
<path id="u-star" d="M-1 -5h2v3h1v1h3v2H2v1H1v3h-2V2h-1V1h-3v-2h3v-1h1Z"/>
<path id="u-arrow" d="M0 0h2v2h2v2h2v2h2v2H6v2H4v2H2v2H0v-2h2v-2h2V8h2V6H4V4H2V2H0Z"/>
`;

// The design's bitmap lettering: each glyph is rows of bits, as hex pairs.
const GLYPHS: Record<string, string> = {
  A: "0e11111f111111",
  B: "1e11111e11111e",
  C: "0f10101010100f",
  D: "1e11111111111e",
  E: "1f10101e10101f",
  F: "1f10101e101010",
  G: "0f10101711110f",
  H: "1111111f111111",
  I: "07020202020207",
  J: "0702020212120c",
  K: "11121418141211",
  L: "1010101010101f",
  M: "111b1515111111",
  N: "11191513111111",
  O: "0e11111111110e",
  P: "1e11111e101010",
  Q: "0e11111115120d",
  R: "1e11111e141211",
  S: "0f10100e01011e",
  T: "1f040404040404",
  U: "1111111111110e",
  V: "11111111110a04",
  W: "1111111515150a",
  X: "11110a040a1111",
  Y: "11110a04040404",
  Z: "1f01020408101f",
  a: "00000e010f110f",
  b: "10101e1111111e",
  c: "00000f1010100f",
  d: "01010f1111110f",
  e: "00000e111f100f",
  f: "0304081e080808",
  g: "00000f110f010e",
  h: "10101e11111111",
  i: "01000101010101",
  j: "01000101010106",
  k: "101011121c1211",
  l: "02020202020201",
  m: "00001a15151515",
  n: "00001e11111111",
  o: "00000e1111110e",
  p: "00001e111e1010",
  q: "00000f110f0101",
  r: "00001619101010",
  s: "00000f100e011e",
  t: "00081e08080806",
  u: "0000111111110f",
  v: "00001111110a04",
  w: "0000111515150a",
  x: "0000110a040a11",
  y: "000011110f010e",
  z: "00001f0204081f",
  "0": "0e11131519110e",
  "1": "02060202020207",
  "2": "0e11010204081f",
  "3": "1e01010e01011e",
  "4": "02060a121f0202",
  "5": "1f10101e01011e",
  "6": "0e10101e11110e",
  "7": "1f010204080808",
  "8": "0e11110e11110e",
  "9": "0e11110f01010e",
  ".": "00000000000001",
  "-": "0000000f000000",
  ":": "00010000000100",
  " ": "00000000000000",
};
const DESCENDERS: Record<string, string> = {
  g: "00000f11110f010e",
  p: "00001e11111e1010",
  q: "00000f11110f0101",
  y: "00001111110f010e",
  j: "0100010101010106",
};
const ICONS: Record<string, string> = {
  play: "M3 1h2v1h2v2h2v1h2v1h2v1h1v2h-1v1h-2v1H9v1H7v2H5v1H3Z",
  settings:
    "M6 0h4v2h2V1h2v1h1v2h-1v2h2v4h-2v2h1v2h-1v1h-2v-1h-2v2H6v-2H4v1H2v-1H1v-2h1v-2H0V6h2V4H1V2h1V1h2v1h2ZM6 5v1H5v4h1v1h4v-1h1V6h-1V5Z",
  skin: "M4 1h2v2h4V1h2v1h2v1h2v5h-3v7H3V8H0V3h2V2h2Z",
  sound: "M0 6h3V4h2V2h2V1h1v14H7v-1H5v-2H3v-2H0ZM10 5h2v6h-2zM12 2h2v2h-2zm2 2h2v8h-2zm-2 8h2v2h-2z",
  mute: "M0 6h3V4h2V2h2V1h1v14H7v-1H5v-2H3v-2H0ZM10 5h2v2h2V5h2v2h-2v2h2v2h-2V9h-2v2h-2V9h2V7h-2Z",
  full: "M0 0h6v2H2v4H0ZM10 0h6v6h-2V2h-4ZM0 10h2v4h4v2H0ZM14 10h2v6h-6v-2h4Z",
  shrink: "M0 4h4V0h2v6H0ZM10 0h2v4h4v2h-6ZM0 10h6v6H4v-4H0ZM10 10h6v2h-4v4h-2Z",
  back: "M0 7h2V5h2V3h2V1h2v6h8v2H8v6H6v-2H4v-2H2V9H0Z",
  check: "M0 8h2v2h2v2h2v-2h2V8h2V6h2V4h2V2h2v4h-2v2h-2v2h-2v2H8v2H6v2H4v-2H2v-2H0Z",
  motion:
    "M1 1h2v2h2v2H3v6h2v2H3v2H1v-2h1v-2H0V5h2V3H1ZM6 3h4v10H6ZM13 1h2v2h-1v2h2v6h-2v2h1v2h-2v-2h-2v-2h2V5h-2V3h2Z",
};

// SVG markup helpers, as the design writes them.
const sc = (x: number, y: number, k = 1): string => "translate(" + x + " " + y + ") scale(" + k + ")";
const group = (tr: string, inner: string, attrs = ""): string =>
  '<g transform="' + tr + '" ' + attrs + ">" + inner + "</g>";
const path = (d: string, fill: string, attrs = ""): string => '<path d="' + d + '" fill="' + fill + '" ' + attrs + "/>";
const rect = (x: number, y: number, w: number, h: number, fill: string, opacity = 1): string =>
  '<rect x="' +
  x +
  '" y="' +
  y +
  '" width="' +
  w +
  '" height="' +
  h +
  '" fill="' +
  fill +
  '" opacity="' +
  opacity +
  '"/>';
const ellipse = (x: number, y: number, rx: number, ry: number, fill: string, op = 1): string =>
  '<ellipse cx="' + x + '" cy="' + y + '" rx="' + rx + '" ry="' + ry + '" fill="' + fill + '" opacity="' + op + '"/>';
const use = (id: string, x = 0, y = 0, k = 1, color = "white"): string =>
  '<use href="#u-' + id + '" transform="' + sc(x, y, k) + '" fill="' + color + '"/>';
const paint = (id: string): string => "url(#u-" + id + ")";
const star = (x: number, y: number, s: number, color = "#ffd7fe"): string => use("star", x, y, s, color);
const cut = (w: number, h: number, c = 9, x = 0, y = 0): string =>
  "M" +
  (x + c) +
  " " +
  y +
  "h" +
  (w - 2 * c) +
  "v" +
  c +
  "h" +
  c +
  "v" +
  (h - 2 * c) +
  "h-" +
  c +
  "v" +
  c +
  "h-" +
  (w - 2 * c) +
  "v-" +
  c +
  "h-" +
  c +
  "v-" +
  (h - 2 * c) +
  "h" +
  c +
  "Z";
const outline = (d: string, col: string, w: number, attrs = ""): string =>
  path(d, "none", 'stroke="' + col + '" stroke-width="' + w + '" ' + attrs);

const fontCache = new Map<string, [number, string]>();
function text(
  str: string,
  x: number,
  y: number,
  size: number,
  fill = "white",
  align = "middle",
  space = 1,
  limit = Infinity,
): string {
  const key = str + "|" + space;
  let cached = fontCache.get(key);
  if (cached === undefined) {
    let width = 0;
    let d = "";
    for (const ch of str) {
      const rows = (DESCENDERS[ch] ?? GLYPHS[ch] ?? GLYPHS[" "] ?? "").match(/../g)?.map((h) => parseInt(h, 16)) ?? [];
      const w = Math.max(...rows).toString(2).length;
      rows.forEach((row, j) => {
        for (let i = 0; i < w; i++) {
          if (!((row >> (w - i - 1)) & 1)) continue;
          const start = i;
          while (i + 1 < w && (row >> (w - i - 2)) & 1) i++;
          d += "M" + (width + start) + " " + j + "h" + (i - start + 1) + "v1h-" + (i - start + 1) + "Z";
        }
      });
      width += (ch === " " ? 3 : w) + space;
    }
    cached = [width - space, d];
    fontCache.set(key, cached);
  }
  const [w, d] = cached;
  const k = Math.min(size / 7, limit / w);
  return group(
    sc(x - (align === "middle" ? (w * k) / 2 : 0), y - 3.5 * k, k),
    path(d, "#120c28", 'opacity=".7" transform="translate(.65 1)"') + path(d, fill),
  );
}
const icon = (name: string, x: number, y: number, w: number): string =>
  group(
    sc(x - w / 2, y - w / 2, w / 16),
    path(ICONS[name] ?? "", "#130c24", 'transform="translate(0 1)" fill-rule="evenodd"') +
      path(ICONS[name] ?? "", "#fffaff", 'fill-rule="evenodd"'),
  );

function load(key: string): string | null {
  try {
    return localStorage.getItem(key);
  } catch {
    return null;
  }
}
function save(key: string, value: string | null): boolean {
  try {
    if (value === null) localStorage.removeItem(key);
    else localStorage.setItem(key, value);
    return true;
  } catch {
    return false;
  }
}

/** Adds the menu to the page, hidden until the game shows it, and `window.__unstable` for the game. */
export function installUnstable(page: Window & { __unstable?: UnstableBridge }): void {
  const document = page.document;
  const $ = <T extends Element>(s: string): T => document.querySelector(s) as T;

  const style = document.createElement("style");
  style.textContent = CSS;
  document.head.append(style);
  const root = document.createElement("div");
  root.id = "unstable";
  root.hidden = true;
  root.innerHTML =
    '<main id="u-stage" aria-label="Unstable SMP main menu"><img alt="" id="u-world" draggable="false">' +
    '<svg xmlns="http://www.w3.org/2000/svg" id="u-view" preserveAspectRatio="none"><defs>' +
    DEFS +
    '</defs><g id="u-scene"></g></svg><input type="file" id="u-file" accept=".png,image/png" hidden>' +
    '<output id="u-notice" role="status"></output></main>';
  document.body.append(root);

  const scene = $<SVGGElement>("#u-scene");
  const view = $<SVGSVGElement>("#u-view");
  const world = $<HTMLImageElement>("#u-world");
  const stage = $<HTMLElement>("#u-stage");
  const picker = $<HTMLInputElement>("#u-file");
  const notice = $<HTMLOutputElement>("#u-notice");

  let audio: AudioContext | null = null;
  const volume = 0.55;
  let muted = load(STORE.muted) === "1";
  let motion =
    load(STORE.motion) !== null
      ? load(STORE.motion) === "1"
      : !page.matchMedia("(prefers-reduced-motion: reduce)").matches;
  let screenName: "home" | "settings" = "home";
  let skin: Skin | null = null;
  let slim = false;
  let actions: Record<string, Action> = {};
  let timer = 0;
  let visible = false;
  let busy = false;
  let pending = "";
  let worldUrl = "";
  let raf = 0;

  const bridge: UnstableBridge = {
    setVisible(show: boolean) {
      if (show !== visible) setVisible(show);
    },
    takeAction() {
      const action = pending;
      pending = "";
      return action;
    },
    muted,
    skinVersion: 0,
    skinData: "",
    skinSlim: false,
  };
  page.__unstable = bridge;

  // The pictures, as blobs: the single-file build answers these fetches from its embedded files.
  const picture = async (name: string): Promise<string> => URL.createObjectURL(await (await page.fetch(name)).blob());
  picture("unstable/world.jpg")
    .then((url) => {
      worldUrl = url;
      if (visible) world.src = url;
    })
    .catch(() => {});
  picture("unstable/logo.webp")
    .then((url) => $<SVGImageElement>("#u-wordmark").setAttribute("href", url))
    .catch(() => {});

  function sound(kind: "hover" | "tap" | "start" | "back"): void {
    if (muted || !volume || typeof AudioContext === "undefined") return;
    if (audio === null && kind === "hover") return;
    audio ??= new AudioContext();
    void audio.resume();
    const ctx = audio;
    const notes = { hover: [784], tap: [440, 660], start: [330, 494, 659, 988], back: [494, 330] }[kind];
    notes.forEach((hz, i) => {
      const o = ctx.createOscillator();
      const g = ctx.createGain();
      const t = ctx.currentTime + 0.066 * i;
      const d = kind === "hover" ? 0.065 : kind === "start" ? 0.55 : 0.18;
      o.type = i ? "sine" : "triangle";
      o.frequency.setValueAtTime(hz, t);
      o.frequency.exponentialRampToValueAtTime(hz * 0.97, t + d);
      g.gain.setValueAtTime(0.0001, t);
      g.gain.exponentialRampToValueAtTime(volume * (kind === "hover" ? 0.055 : 0.24), t + 0.006);
      g.gain.exponentialRampToValueAtTime(0.0001, t + d);
      o.connect(g).connect(ctx.destination);
      o.start(t);
      o.stop(t + d + 0.01);
    });
  }

  function control(
    id: string,
    label: string,
    x: number,
    y: number,
    w: number,
    h: number,
    symbol: string,
    doIt: Action,
    primary = false,
    compact = false,
  ): string {
    actions[id] = doIt;
    const tiny = !symbol || !label;
    const c = Math.round(Math.min(9, h * 0.092));
    const rim = primary ? "#fbb2ff" : "#89819d";
    const edge = cut(w, h, c);
    const fw = primary ? Math.min(h * 0.296, w * 0.054) : Math.min(h * 0.292, w * 0.061);
    const mid = h * 0.468;
    let face = path(cut(w, h, c, 0, 5), "#09051b") + path(edge, "#0e0920");
    face += path(cut(w - 6, h - 6, c, 3, 3), primary ? "#621684" : "#211e36");
    face += path(cut(w - 10, h - 16, c - 1, 5, 5), paint(primary ? "pink" : "dark"));
    face += outline(cut(w - 8, h - 9, c, 4, 4), rim, primary ? 3 : 1.8);
    face += rect(c + 6, 6, w - 2 * c - 12, primary ? 4 : 2, "white", primary ? 0.44 : 0.12);
    face += rect(c + 5, h - 12, w - 2 * c - 10, 2, primary ? "#f27dff" : "#6d6187", 0.38);
    if (primary) {
      face += path(
        "M" + w * 0.67 + " 10h" + 0.116 * w + "l-" + h * 0.53 + " " + (h - 24) + "h-" + 0.116 * w + "Z",
        "#fff",
        'opacity=".065"',
      );
      face += star(w - 24, 7, 1.25, "#fff") + star(22, h - 7, 0.82);
    }
    if (tiny) face += icon(symbol, w / 2, mid, h * 0.43);
    else if (compact) {
      face += icon(symbol, w * 0.156, mid, h * 0.416) + text(label, w * 0.574, mid, fw, "#fff", "middle", 1, w * 0.67);
    } else {
      face += icon(symbol, w * 0.098, mid, h * 0.394);
      face += text(label, w * 0.18, mid, fw, "#fff", "left", 1, w * 0.68);
      if (primary) face += use("arrow", w * 0.916, mid - h * 0.148, h * 0.021, "#fff");
    }
    face += outline(cut(w + 3, h + 3, c, -1.5, -1.5), "white", 3, 'class="rim"');
    const desc =
      label ||
      (symbol === "full"
        ? "Enter fullscreen"
        : symbol === "shrink"
          ? "Exit fullscreen"
          : symbol === "sound"
            ? "Mute sound"
            : "Enable sound");
    return group(
      sc(x - w / 2, y - h / 2),
      rect(0, 0, w, h, "transparent") + '<g class="surface">' + face + "</g>",
      'data-act="' + id + '" role="button" tabindex="0" aria-label="' + desc + '"',
    );
  }

  // The 3D player: only the projected faces change while it idles; the feet stay planted.
  let surfaces: Surface[] = [];
  function mannequin(): string {
    surfaces = [];
    let markup = "";
    const legacy = skin?.height === 32;
    function block(
      x: number,
      y: number,
      w: number,
      h: number,
      d: number,
      base: [number, number],
      extra: [number, number],
      arm = 0,
      head = false,
      mirror = false,
    ): void {
      const project = (a: number, b: number, z: number, t: number): [number, number] => {
        const roll = arm * (0.084 + 0.039 * Math.sin(t * 1.85));
        const turn = head ? 0.125 * Math.sin(0.85 * t) + 0.035 * Math.sin(1.85 * t) : 0;
        const yaw = -0.39 + turn;
        const co = Math.cos(yaw),
          si = Math.sin(yaw),
          cr = Math.cos(roll),
          sr = Math.sin(roll);
        const X = a * cr - b * sr,
          Y = a * sr + b * cr;
        return [14 * (0.925 * x + X * co + z * si), 14 * ((y - 32 + Y) * 0.995 + 0.113 * (0.38 * x - X * si + z * co))];
      };
      type P = [number, number, number];
      function face(a: P, b: P, c: P, u: number, v: number, W: number, H: number, shade: number): void {
        const id = "u-f" + surfaces.length;
        const mat: Pose = (t) => {
          const A = project(...a, t),
            B = project(...b, t),
            C = project(...c, t);
          return (
            "matrix(" +
            [(B[0] - A[0]) / W, (B[1] - A[1]) / W, (C[0] - A[0]) / H, (C[1] - A[1]) / H, ...A]
              .map((n) => n.toFixed(4))
              .join(" ") +
            ")"
          );
        };
        surfaces.push({ id, mat, animated: !!arm || head });
        let surface: string;
        if (skin) {
          const patch = ([U, V]: [number, number]): string =>
            '<svg x="0" y="0" width="' +
            W +
            '" height="' +
            H +
            '" viewBox="' +
            (U + u) +
            " " +
            (V + v) +
            " " +
            W +
            " " +
            H +
            '" preserveAspectRatio="none" overflow="hidden"><use href="#u-atlas"/></svg>';
          surface = rect(0, 0, W, H, "#251636") + patch(base);
          if (!legacy || head) surface += patch(extra);
          if (mirror) surface = group("translate(" + W + " 0) scale(-1 1)", surface);
          surface += rect(0, 0, W, H, "#0c0d22", shade === 2 ? 0.27 : shade === 1 ? 0.025 : 0);
        } else {
          surface = rect(0, 0, W, H, shade === 2 ? paint("side") : shade === 0 ? "#edeaff" : paint("glass"));
          surface += rect(0, 0, W, 0.16, "#ffffff", 0.65) + rect(0, 0, 0.13, H, "#f8eaff", 0.52);
          surface += rect(0, H - 0.26, W, 0.26, "#543485", 0.34) + rect(W - 0.17, 0, 0.17, H, "#583493", 0.32);
          if (shade !== 0) {
            for (let j = 1; j < H * 2; j++) surface += rect(0, j / 2, W, 0.033, "#fff", 0.16);
            surface += rect(0.12, H - 0.17, W - 0.24, 0.11, "#f5bcff", 0.78);
            if (shade === 1) surface += path("M0 0H" + W + "L0 " + 0.56 * H + "Z", "#fff", 'opacity=".085"');
          }
        }
        markup += group(mat(0), surface, 'id="' + id + '"');
      }
      const l = -w / 2,
        r = w / 2,
        z = d / 2;
      face([l, 0, -z], [r, 0, -z], [l, 0, z], d, 0, w, d, 0);
      face([r, 0, z], [r, 0, -z], [r, h, z], mirror ? 0 : d + w, d, d, h, 2);
      face([l, 0, z], [r, 0, z], [l, h, z], d, d, w, h, 1);
    }
    const w = skin && slim ? 3 : 4;
    block(-2, 20, 4, 12, 4, [0, 16], [0, 32]);
    block(2, 20, 4, 12, 4, legacy ? [0, 16] : [16, 48], [0, 48], 0, false, legacy);
    block(-4 - w / 2, 8, w, 12, 4, [40, 16], [40, 32], 1);
    block(0, 8, 8, 12, 4, [16, 16], [16, 32]);
    block(4 + w / 2, 8, w, 12, 4, legacy ? [40, 16] : [32, 48], [48, 48], -1, false, legacy);
    block(0, 0, 8, 8, 8, [0, 0], [32, 0], 0, true);
    return markup;
  }
  function displayPlayer(): string {
    let s = ellipse(0, -179, 235, 338, paint("halo"), 0.77) + ellipse(0, 3, 99, 16, paint("pool"), 0.85);
    for (let i = 0; i < 28; i++) {
      const x = (i % 2 ? 1 : -1) * (100 + ((i * 23) % 87)),
        y = -30 - ((i * 59 + 7) % 383);
      const part =
        i % 5
          ? rect(x, y, 3 + (i % 4), 3 + (i % 4), i % 3 ? "#ffc3ff" : "#fc88fd", 0.5 + 0.09 * (i % 6))
          : star(x, y, ((i % 5) + 5) * 0.23);
      s +=
        '<g class="atmos" style="animation-delay:-' +
        i * 0.37 +
        "s;animation-duration:" +
        (2.4 + (i % 5)) +
        's">' +
        part +
        "</g>";
    }
    return s + mannequin();
  }
  function title(width: number, x: number, y: number): string {
    const k = width / 3000;
    return group(
      sc(x, y),
      ellipse(0, 4, width * 0.7, width * 0.29, paint("pool"), 0.75) +
        group(sc(-width / 2, -478 * k, k), use("wordmark"), 'filter="url(#u-shade)"') +
        group(
          "scale(" + width / 663 + ")",
          star(-223, -96, 1.9, "#fff") + star(271, -101, 1.3, "white") + star(97, 24, 1.18, "#fff"),
          'class="blink"',
        ),
    );
  }
  function caption(str: string, x: number, y: number, width: number): string {
    const m = width / 540;
    let bits = text(str, 0, 0, 14, "#fbe6ff", "middle", 3, 208);
    for (const side of [-1, 1]) {
      bits += group(
        "scale(" + side + " 1)",
        rect(125, -1, 106, 2, "#f0b4ff", 0.76) +
          rect(231, -1, 22, 2, "#efacff", 0.42) +
          star(115, 0, 1.16) +
          path("M252 0l5-5 5 5-5 5Z", "#ebacf9"),
      );
    }
    return group(sc(x, y, m), bits);
  }

  function drawScene(W: number, H: number): string {
    actions = {};
    const mobile = W / H < 1.08;
    const k = mobile ? Math.min(W / 410, H / 815) : Math.min(W / 1440, H / 810);
    const v = mobile ? Math.min(k * 1.27, H / 815) : Math.min(W / 1120, H / 810);
    const fx = mobile ? W * 0.5 : W * 0.273,
      ax = mobile ? W * 0.5 : W * 0.747;
    const cy = H * 0.5;
    let result =
      rect(0, 0, W, H, paint("veil")) + rect(0, 0, W, H, paint("horizon")) + rect(0, 0, W, H, paint("vignette"));
    if (screenName !== "home") result += rect(0, 0, W, H, "#100a20", 0.42);
    const short = mobile && screenName !== "home";
    const size = mobile ? k : Math.min(1.12 * k, v);
    const nameW = mobile ? Math.min(W * 0.84, 357 * v) : k * 663,
      row = mobile ? Math.min(W * 0.865, 387 * v) : k * 590;
    const playerScale = mobile ? 0.605 * v : 1.005 * v,
      feet = mobile ? cy + 91 * v : cy + 152 * v;
    const controls = mobile ? Math.max(34, 44 * size) : Math.max(35, 52 * size);
    let menu = "",
      player = "",
      toolbar = "";
    const button = (id: string, label: string, y: number, sym: string, action: Action, big = false): string =>
      control(id, label, fx, y, row, (mobile ? (big ? 69 : 59) : big ? 94 : 80) * size, sym, action, big);
    if (screenName === "home") {
      const center = mobile ? cy - 282 * v : cy - 165 * size;
      menu += title(nameW, fx, center);
      menu += caption("STORY MODE", fx, center + nameW * 0.219, nameW * 0.8);
      const start = mobile ? cy + 235 * v : cy + 88 * size;
      menu += button("start", "Start your journey", start, "play", startJourney, true);
      menu += button("settings", "Settings", start + (mobile ? 80 : 108) * size, "settings", () => page_("settings"));
    } else {
      const rows: [string, string, string, Action][] = [
        ["audio", "Sound: " + (muted ? "Off" : "On"), muted ? "mute" : "sound", toggleAudio],
        [
          "motion",
          "Motion: " + (motion ? "On" : "Off"),
          "motion",
          () => {
            motion = !motion;
            save(STORE.motion, motion ? "1" : "0");
            reset();
            refresh();
          },
        ],
        ["options", "Game Options", "settings", () => ask("options")],
      ];
      if (skin) rows.push(["clear", "Remove Skin", "skin", removeSkin]);
      rows.push(["done", "Done", "check", () => page_("home")]);
      const step = Math.min(98, (H / size - 260) / rows.length) * size;
      const top = cy - ((rows.length - 1) * step) / 2 + 50 * size;
      menu += text("Settings", fx, top - 111 * size, 34 * size);
      rows.forEach(([id, label, sym, action], i) => (menu += button(id, label, top + i * step, sym, action)));
    }
    if (!short) {
      player = group(sc(ax, feet, playerScale), displayPlayer());
      player += control(
        "upload",
        skin ? "Change Skin" : "Upload Skin",
        ax,
        cy + (mobile ? 148 : 222) * v,
        (mobile ? 225 : 278) * size,
        (mobile ? 51 : 65) * size,
        "skin",
        () => picker.click(),
        false,
        true,
      );
    } else surfaces = [];
    const pad = mobile ? 8 * size : 32 * k;
    const tools: [string, string, Action][] = [["volume", muted ? "mute" : "sound", toggleAudio]];
    if (document.fullscreenEnabled)
      tools.push(["expand", document.fullscreenElement ? "shrink" : "full", () => void fullscreen()]);
    tools.forEach(([id, sym, fn], i) => {
      toolbar += control(
        id,
        "",
        W - pad - controls * (0.5 + (tools.length - 1 - i) * 1.16),
        pad + controls / 2,
        controls,
        controls,
        sym,
        fn,
      );
    });
    return result + menu + player + toolbar;
  }

  // Input and state.
  let loadID = 0;
  let drag: { id: number; left: number; top: number; x: number; y: number } | null = null;
  let dx = 0,
    dy = 0,
    x = 0,
    y = 0,
    lastFrame = 0,
    lastPose = 0;
  function notify(message: string): void {
    page.clearTimeout(timer);
    notice.textContent = message;
    timer = page.setTimeout(() => (notice.textContent = ""), 4200);
  }
  function page_(name: "home" | "settings"): void {
    screenName = name;
    refresh(false);
  }
  function refresh(restore = true): void {
    if (!visible) return;
    const active = restore ? document.activeElement?.getAttribute("data-act") : null;
    const w = page.innerWidth,
      h = page.innerHeight;
    view.setAttribute("viewBox", "0 0 " + w + " " + h);
    root.classList.toggle("still", !motion);
    scene.innerHTML = drawScene(w, h);
    surfaces = surfaces.filter((f) => f.animated).map((f) => ({ ...f, node: document.getElementById(f.id) }));
    pose(performance.now());
    if (active)
      (document.querySelector('[data-act="' + active + '"]') as SVGElement | null)?.focus({ preventScroll: true });
  }
  function pose(now: number): void {
    for (const f of surfaces) f.node?.setAttribute("transform", f.mat(motion ? now / 1000 : 0));
  }
  function toggleAudio(): void {
    muted = !muted;
    bridge.muted = muted;
    save(STORE.muted, muted ? "1" : "0");
    if (!muted) sound("tap");
    refresh();
  }
  /** Hands the pick to the game, which reads it on its next tick. */
  function ask(action: string): void {
    if (busy) return;
    pending = action;
    busy = true;
    page.setTimeout(() => (busy = false), 1500);
  }
  function startJourney(): void {
    // The campaign's hook: a listener may cancel this to start its own flow; else the game opens the story world.
    if (page.dispatchEvent(new CustomEvent("unstable:journey", { cancelable: true }))) ask("start");
  }
  async function fullscreen(): Promise<void> {
    try {
      if (document.fullscreenElement) await document.exitFullscreen();
      else await document.documentElement.requestFullscreen();
    } catch {
      notify("Fullscreen is unavailable in this viewer.");
    }
  }
  function activate(id: string): void {
    const fn = actions[id];
    if (!fn || busy) return;
    try {
      sound(id === "start" ? "start" : id === "done" ? "back" : "tap");
    } catch {
      // No audio: the pick still counts.
    }
    fn();
  }
  const controlAt = (target: EventTarget | null): HTMLElement | null =>
    (target as Element | null)?.closest?.("[data-act]") as HTMLElement | null;
  scene.addEventListener("click", (e) => {
    const b = controlAt(e.target);
    if (b?.dataset.act) activate(b.dataset.act);
  });
  scene.addEventListener("pointerover", (e) => {
    if (
      e.pointerType === "mouse" &&
      audio &&
      !drag &&
      controlAt(e.target) !== controlAt(e.relatedTarget ?? stage) &&
      controlAt(e.target)
    )
      sound("hover");
  });
  document.addEventListener("keydown", (e) => {
    if (!visible) return;
    const focus = controlAt(e.target);
    if (e.key === "Escape" && screenName !== "home") {
      e.preventDefault();
      page_("home");
      sound("back");
    } else if (e.key === "Enter" || e.key === " ") {
      if (e.repeat) return;
      e.preventDefault();
      if (focus?.dataset.act) activate(focus.dataset.act);
      else if (screenName === "home") activate("start");
    } else if (["ArrowUp", "ArrowDown", "ArrowLeft", "ArrowRight"].includes(e.key)) {
      e.preventDefault();
      const list = [...scene.querySelectorAll<SVGElement>("[data-act]")];
      const index = focus ? list.indexOf(focus as unknown as SVGElement) : -1;
      const step = e.key === "ArrowUp" || e.key === "ArrowLeft" ? -1 : 1;
      list[index === -1 ? 0 : (index + step + list.length) % list.length]?.focus({ preventScroll: true });
    }
  });

  // Skins: the PNG stays on the player's device.
  function giveGame(url: string): void {
    bridge.skinData = url.slice(url.indexOf(",") + 1);
    bridge.skinSlim = slim;
    bridge.skinVersion++;
  }
  function removeSkin(): void {
    loadID++;
    skin = null;
    slim = false;
    save(STORE.skin, null);
    bridge.skinData = "";
    bridge.skinSlim = false;
    bridge.skinVersion++;
    refresh();
  }
  async function importSkin(url: string, remember: boolean): Promise<void> {
    const id = ++loadID;
    try {
      const image = new Image();
      image.src = url;
      await image.decode();
      if (id !== loadID) return;
      if (image.width !== 64 || ![64, 32].includes(image.height)) throw new Error("size");
      const temp = document.createElement("canvas");
      temp.width = 64;
      temp.height = 64;
      const ctx = temp.getContext("2d");
      if (ctx === null) throw new Error("canvas");
      ctx.drawImage(image, 0, 0);
      const pixels = ctx.getImageData(0, 0, 64, 64).data;
      if (!pixels.some((a, i) => i % 4 === 3 && a)) throw new Error("empty");
      // Slim (Alex) arms leave the 4th column of the right arm's front clear.
      slim = image.height === 64 && [54, 55].every((px) => !pixels[(64 * 25 + px) * 4 + 3]);
      const atlas = $<SVGImageElement>("#u-atlas");
      atlas.setAttribute("height", String(image.height));
      atlas.setAttribute("href", url);
      atlas.setAttributeNS(XLINK, "xlink:href", url);
      skin = { height: image.height };
      giveGame(url);
      if (remember && !save(STORE.skin, url)) notify("Skin changes apply to this session only.");
      refresh();
    } catch {
      if (remember) notify("Choose a 64×64 or 64×32 PNG skin.");
    }
  }
  picker.addEventListener("change", () => {
    const f = picker.files?.[0];
    picker.value = "";
    if (!f) return;
    if (f.type !== "image/png" || f.size > 2097152) {
      notify("Choose a PNG skin under 2 MB.");
      return;
    }
    const reader = new FileReader();
    reader.onload = () => void importSkin(String(reader.result), true);
    reader.onerror = () => notify("Could not open this PNG.");
    reader.readAsDataURL(f);
  });

  // Mouse follow and drag share one damped camera; the interface stays anchored.
  function reset(): void {
    drag = null;
    dx = dy = 0;
    stage.classList.remove("drag");
    if (!motion) {
      x = y = 0;
      world.style.transform = "none";
    }
  }
  stage.addEventListener("pointerdown", (e) => {
    if (controlAt(e.target) || e.target === picker || e.button !== 0 || drag || !motion) return;
    stage.setPointerCapture(e.pointerId);
    drag = { id: e.pointerId, left: e.clientX, top: e.clientY, x, y };
    stage.classList.add("drag");
  });
  page.addEventListener("pointermove", (e) => {
    if (!motion || !visible) return;
    if (drag) {
      if (e.pointerId !== drag.id) return;
      const limit = (n: number, s: number): number => s * 0.026 * Math.tanh(n / (s * 0.026));
      dx = limit(drag.x + (e.clientX - drag.left) * 0.32, page.innerWidth);
      dy = limit(drag.y + (e.clientY - drag.top) * 0.32, page.innerHeight);
    } else if (e.pointerType === "mouse") {
      dx = (e.clientX / page.innerWidth - 0.5) * Math.min(36, page.innerWidth * 0.034);
      dy = (e.clientY / page.innerHeight - 0.5) * Math.min(24, page.innerHeight * 0.034);
    }
  });
  const release = (e: PointerEvent): void => {
    if (e.pointerId === drag?.id) reset();
  };
  stage.addEventListener("lostpointercapture", release);
  page.addEventListener("pointerup", release);
  page.addEventListener("pointercancel", release);
  document.addEventListener("mouseleave", () => {
    if (!drag) reset();
  });
  page.addEventListener("blur", reset);
  page.addEventListener("resize", () => {
    reset();
    x = y = 0;
    world.style.transform = "none";
    refresh();
  });
  document.addEventListener("fullscreenchange", () => refresh());
  function frame(now: number): void {
    if (!visible) {
      raf = 0;
      return;
    }
    if (motion) {
      const k = 1 - Math.exp(-Math.min(65, now - lastFrame) * (drag ? 0.034 : 0.009));
      if (Math.abs(dx - x) + Math.abs(dy - y) > 0.01) {
        x += (dx - x) * k;
        y += (dy - y) * k;
        world.style.transform = "translate3d(" + x.toFixed(3) + "px," + y.toFixed(3) + "px,0)";
      }
      if (now - lastPose > 15) {
        pose(now);
        lastPose = now;
      }
    }
    lastFrame = now;
    raf = page.requestAnimationFrame(frame);
  }

  /** Shown over the game's menu screen; while a world plays, the scene and the decoded background go. */
  function setVisible(show: boolean): void {
    visible = show;
    root.hidden = !show;
    // For the browser checks (ci-steps.txt), which wait for these.
    console.log(show ? "[Unstable] Menu shown" : "[Unstable] Menu hidden");
    busy = false;
    pending = "";
    if (show) {
      if (worldUrl) world.src = worldUrl;
      refresh(false);
      if (raf === 0) raf = page.requestAnimationFrame(frame);
    } else {
      if (raf !== 0) page.cancelAnimationFrame(raf);
      raf = 0;
      scene.innerHTML = "";
      surfaces = [];
      world.removeAttribute("src");
      reset();
      void audio?.suspend();
    }
  }

  const stored = load(STORE.skin);
  if (stored?.startsWith("data:image/png;base64,")) void importSkin(stored, false);
}
/* eslint-enable @typescript-eslint/no-base-to-string, @typescript-eslint/no-confusing-void-expression, @typescript-eslint/no-empty-function, @typescript-eslint/no-unnecessary-condition, @typescript-eslint/no-unnecessary-type-assertion, @typescript-eslint/no-unnecessary-type-parameters, @typescript-eslint/non-nullable-type-assertion-style, @typescript-eslint/restrict-plus-operands -- end of the port */
