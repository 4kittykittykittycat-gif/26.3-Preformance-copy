/* eslint-disable @typescript-eslint/restrict-plus-operands, @typescript-eslint/no-confusing-void-expression, @typescript-eslint/no-empty-function, @typescript-eslint/no-misused-spread, @typescript-eslint/no-unnecessary-type-parameters, @typescript-eslint/no-base-to-string -- ported from the Unstable SMP design script, kept close to it so the two compare line by line */

import { battleMusic, playSongs } from "./battlemusic.ts";
import { easePicture } from "./ease.ts";
import { installIdentity, playerName } from "./identity.ts";
/**
 * The Unstable SMP menus: the design's own SVG interface (Unstable-Adaptive), drawn over the game's
 * canvas while the game shows its menu screen (client `incari.client.unstable`), and gone while a
 * world plays. Home, Settings, and Game Options with every page under it.
 *
 * Home and Settings live here. Game Options is the game's: the game sends its pages (every option,
 * key bind, language and resource pack, with their values) as JSON (`putModel`, client `MenuModel`),
 * this draws them in the design's style, and every change goes back as an event (`takeEvents`) for
 * the game to apply with its own setters. The game polls `window.__unstable` once a tick.
 *
 * The pictures (`unstable/...`) are fetched as the page's other files are, so they work from a
 * server and from the single-file build alike. Each place has a small and a large picture; the large
 * one loads only for big screens. While hidden, the scene, its animation and the decoded pictures
 * are let go.
 */

/** What the game reads; see app-web `WebMenuBridge`. */
export interface UnstableBridge {
  setVisible(visible: boolean): void;
  takeAction(): string;
  takeEvents(): string;
  putModel(json: string): void;
  wantsModel: boolean;
  muted: boolean;
  /** What the player calls themself, or "" before they've said. */
  playerName: string;
  skinVersion: number;
  skinData: string;
  skinSlim: boolean;
  /** The mission HUD (client MissionClient), each frame; "{}" for none. */
  hud(json: string): void;
  /** The menu's picture as a PNG in Base64, for the game's own screens; taken once. */
  backdrop: string;
  /** Developer control: queues a game command (the browser check; no menu offers it). */
  dev(command: string): void;
  /** The game takes the queued command, or "". */
  takeDev(): string;
  /** The last HUD state the game sent, for the browser check. */
  lastHud: string;
  /** The main menu's difficulty, 0 Easy, 1 Medium, 2 Hard: the game reads it each frame. */
  difficulty: number;
  /** One of the mission's own files (`unstable/mission/...`) in Base64: "" while it loads, "-" if it can't. */
  asset(name: string): string;
  /** How far the campaign is, for the menu's own words (client StoryWorld.progress). */
  campaign(json: string): void;
}

/** The campaign as the menu tells it: the mission to play, whether it's under way, and whether it's all done. */
interface Campaign {
  mission: number;
  begun: boolean;
  fresh: boolean;
  done: boolean;
}

/** One row of a Game Options page, as the game sends it (client `MenuModel.item`). */
interface Item {
  /** s slider, c cycle, n page, l locked, k key bind, i text, r action, g language, p pack */
  k: string;
  id: string;
  name: string;
  val?: string;
  pos?: number;
  tog?: boolean;
  tip?: string;
  off?: boolean;
  wide?: boolean;
  to?: string;
  ico?: string;
  key?: string;
  def?: boolean;
  clash?: boolean;
  part?: string;
  js?: string;
  ev?: string;
  url?: string;
  sel?: boolean;
  can?: boolean;
  up?: boolean;
  down?: boolean;
  desc?: string;
  img?: string;
  bad?: string;
}
interface Page {
  id: string;
  title: string;
  place: string;
  blocks: [string, Item[]][];
  note?: string;
  available?: string;
  selected?: string;
}
interface Model {
  pages: Record<string, Page>;
  all: boolean;
  capture: string;
  master: number;
  ui: number;
}
type Action = () => void;
type Pose = (t: number) => string;
interface Surface {
  id: string;
  mat: Pose;
  animated: boolean;
  node?: Element | null;
}

const XLINK = "http://www.w3.org/1999/xlink";
const STORE = {
  skin: "unstable.skin",
  muted: "unstable.muted",
  motion: "unstable.motion",
  // The second key: Medium became the starting level, for everyone once.
  difficulty: "unstable.difficulty2",
};
/** The main menu's difficulty (Playtest-Update section 2): Medium on first launch. */
const LEVELS = ["Easy", "Medium", "Hard"] as const;
const LEVEL_COLORS = ["#79f3b3", "#ffcf6c", "#ff857b"] as const;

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
#u-rack,#unstable .place{position:absolute;inset:0;width:100%;height:100%;pointer-events:none;overflow:hidden}
#unstable .place{object-fit:cover;transform-origin:0 50%;transform:translateX(0%) scale(1.54)}
#unstable .place.highwater-city,#unstable .place.merchant-city{transform:scale(1.06);transform-origin:50% 50%}
#u-find{position:absolute;font-family:monospace;color:white;caret-color:var(--shine);background:transparent;border:0;padding-left:.65em;outline:none}
#u-find:focus{outline:2px solid var(--shine);background:var(--ink)}
#unstable [data-slide]{cursor:ew-resize;touch-action:none}
#unstable [data-slide]:hover .surface{transform:none}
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
<linearGradient id="u-panel"><stop stop-color="#0c0921" stop-opacity=".94"/><stop offset=".47" stop-color="#100b2c" stop-opacity=".8"/><stop offset=".77" stop-color="#110c2b" stop-opacity=".23"/><stop offset="1" stop-color="#110a25" stop-opacity=".3"/></linearGradient>
<linearGradient id="u-floor" x2="0" y2="1"><stop stop-color="#0b071f" stop-opacity=".33"/><stop offset=".45" stop-color="#0b071f" stop-opacity=".04"/><stop offset=".77" stop-color="#090722" stop-opacity=".38"/><stop offset="1" stop-color="#08051f" stop-opacity=".96"/></linearGradient>
`;

// The design's bitmap lettering: each glyph is rows of bits, as hex pairs.
const GLYPHS: Record<string, string> = {
  "\u00B7": "00000004000000",
  "\u2022": "00000e0e0e0000",
  "\u2019": "04040800000000",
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
  "%": "19190204081313",
  "/": "01010204081010",
  "&": "0c12140c15120d",
  "'": "03020100000000",
  "(": "01020404040201",
  ")": "04020101010204",
  "+": "0000041f040000",
  "!": "01010101010001",
  ",": "00000000010204",
  "?": "0e110102040004",
  _: "0000000000001f",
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
  wrench:
    "M10 0h4v2h-4ZM8 2h4v2h-4ZM8 4h2v2h-2ZM14 4h2v2h-2ZM8 6h8v2h-8ZM6 8h8v2h-8ZM4 10h6v2h-6ZM0 12h6v2h-6ZM0 14h4v2h-4Z",
  chest: "M1 3h14v11H1ZM3 5v3h10V5ZM3 10v2h10v-2ZM7 7h2v4H7Z",
  motion:
    "M1 1h2v2h2v2H3v6h2v2H3v2H1v-2h1v-2H0V5h2V3H1ZM6 3h4v10H6ZM13 1h2v2h-1v2h2v6h-2v2h1v2h-2v-2h-2v-2h2V5h-2V3h2Z",
  video: "M0 1H16V12H9V14H13V16H3V14H7V12H0ZM2 3V10H14V3Z",
  globe:
    "M5 0h6v1h2v2h2v2h1v6h-1v2h-2v2h-2v1H5v-1H3v-2H1v-2H0V5h1V3h2V1h2zM6 7h4V4H9V2H7v2H6zM6 9v3h1v2h2v-2h1V9zM2 7h2V4H3v1H2zM2 9v2h1v1h1V9zM12 7h2V5h-1V4h-1zM12 9v3h1v-1h1V9z",
  keys: "M0 2H16V14H0ZM2 4V6H4V4ZM7 4V6H9V4ZM12 4V6H14V4ZM4 7V9H6V7ZM10 7V9H12V7ZM4 10V12H12V10Z",
  chat: "M0 1H16V12H7V13H5V15H2V12H0ZM3 4V6H13V4ZM3 8V9H9V8Z",
  box: "M1 1H15V4H1ZM2 5H14V15H2ZM6 7V9H10V7Z",
  book: "M0 2H6V3H10V2H16V14H10V15H6V14H0ZM2 4V12H6V13H7V5H5V4ZM9 5V13H10V12H14V4H11V5Z",
  person: "M6 0H10V4H6ZM1 5H15V7H10V10H11V13H13V16H10V14H8V12H7V14H6V16H3V13H5V10H6V7H1Z",
  lock: "M4 1H12V3H13V7H15V15H1V7H3V3H4ZM6 3V4H5V7H11V4H10V3ZM7 9V13H9V9Z",
  mouse: "M4 0H12V2H14V13H12V15H10V16H6V15H4V13H2V2H4ZM7 2V7H9V2Z",
  pin: "M4 0H12V2H14V9H12V11H11V13H9V15H7V13H5V11H4V9H2V2H4ZM6 4V8H10V4Z",
  next: "M4 1H7V3H9V5H11V7H13V9H11V11H9V13H7V15H4V12H6V10H8V6H6V4H4Z",
  prev: "M12 1H9V3H7V5H5V7H3V9H5V11H7V13H9V15H12V12H10V10H8V6H10V4H12Z",
  up: "M1 12V9H3V7H5V5H7V3H9V5H11V7H13V9H15V12H12V10H10V8H6V10H4V12Z",
  down: "M1 4V7H3V9H5V11H7V13H9V11H11V9H13V7H15V4H12V6H10V8H6V6H4V4Z",
};
const PLACES: Record<string, [string, string, string]> = {
  spawn: ["Spawn", "Where new players arrive.", "The Overworld"],
  "capital-city": ["Capital City", "The central tower rises above the plaza.", "The Overworld"],
  "highwater-city": ["Highwater City", "Cliffside streets lead down to the docks.", "The Overworld"],
  "merchant-city": ["Merchant City", "Trading stalls line the market routes.", "The Overworld"],
  "clownpierce-castle": ["ClownPierce Castle", "Stronghold of the Nether Kingdom.", "The Nether"],
  cave: ["Highwater City Cave", "Underground routes beneath the harbor.", "The Overworld"],
};
// Highlight, trim, face, shadow, action light, action dark, slider, shade
const PALETTES: Record<string, string[]> = {
  cave: ["#94ecff", "#638eaa", "#233f56", "#0c192c", "#1698b0", "#075580", "#47dffe", "#06152b"],
  "capital-city": ["#ffe2a1", "#a2947d", "#393a43", "#161a28", "#cc862d", "#854216", "#ffc465", "#101522"],
  "merchant-city": ["#ffcd9b", "#ad8271", "#513439", "#21151f", "#dc6738", "#962832", "#ff9961", "#220f19"],
  "clownpierce-castle": ["#ffb3a1", "#ad635b", "#48242b", "#1e1019", "#e74936", "#90142a", "#ff6a47", "#20080f"],
  "highwater-city": ["#9fdcff", "#6d92ba", "#254468", "#101e39", "#358dd8", "#24429c", "#6cbaff", "#061530"],
  spawn: ["#a4f8d2", "#689d90", "#214640", "#0c2126", "#1c9c80", "#075955", "#57e5b1", "#061e20"],
};
const CAVE = ["#94ecff", "#638eaa", "#233f56", "#0c192c", "#1698b0", "#075580", "#47dffe", "#06152b"];
const MIST = "#d3dbe4";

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
const esc = (s: string): string => s.replaceAll("&", "&amp;").replaceAll("<", "&lt;").replaceAll('"', "&quot;");

const fontCache = new Map<string, [number, string]>();
/** How wide a line is drawn: in the pixel lettering, or in the browser's font where that's what draws it. */
function wide(str: string, size: number, space = 1): number {
  if ([...str].some((c) => GLYPHS[c] === undefined)) return str.length * size * 0.62;
  let width = 0;
  for (const ch of str) {
    let w = glyphWidth.get(ch);
    if (w === undefined) {
      const rows = (DESCENDERS[ch] ?? GLYPHS[ch] ?? "").match(/../g)?.map((h) => parseInt(h, 16)) ?? [0];
      w = ch === " " ? 3 : Math.max(...rows).toString(2).length;
      glyphWidth.set(ch, w);
    }
    width += w + space;
  }
  return (Math.max(0, width - space) * size) / 7;
}
const glyphWidth = new Map<string, number>();
/** Words broken over as many lines as they need to stay inside {@code most}; a word too long for a line is split. */
function wrap(str: string, size: number, most: number): string[] {
  const lines: string[] = [];
  let line = "";
  for (let word of str.split(" ")) {
    while (wide(word, size) > most && word.length > 1) {
      let n = word.length - 1;
      while (n > 1 && wide(word.slice(0, n), size) > most) n--;
      if (line) lines.push(line);
      line = "";
      lines.push(word.slice(0, n));
      word = word.slice(n);
    }
    const next = line ? line + " " + word : word;
    if (line && wide(next, size) > most) {
      lines.push(line);
      line = word;
    } else line = next;
  }
  if (line || !lines.length) lines.push(line);
  return lines;
}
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
/** Text in the pixel lettering, or the browser's font where it has letters the lettering lacks. */
function label(s: string, x: number, y: number, size: number, w: number, fill = "#fff", align = "left"): string {
  if ([...s].some((c) => GLYPHS[c] === undefined)) {
    const fit = s.length * size * 0.62 > w ? ' textLength="' + w + '" lengthAdjust="spacingAndGlyphs"' : "";
    return (
      '<text x="' +
      x +
      '" y="' +
      (y + size * 0.35) +
      '" font-family="monospace" font-size="' +
      size +
      '" fill="' +
      fill +
      '" text-anchor="' +
      (align === "left" ? "start" : "middle") +
      '"' +
      fit +
      ">" +
      esc(s) +
      "</text>"
    );
  }
  return text(s, x, y, size, fill, align, 1, w);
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
function store(key: string, value: string | null): boolean {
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
  const $ = <T extends Element>(s: string): T | null => document.querySelector<T>(s);

  const style = document.createElement("style");
  style.textContent = CSS;
  document.head.append(style);
  const root = document.createElement("div");
  root.id = "unstable";
  root.hidden = true;
  root.innerHTML =
    '<main id="u-stage" aria-label="Unstable SMP main menu"><img alt="" id="u-world" draggable="false"><div id="u-rack"></div>' +
    '<svg xmlns="http://www.w3.org/2000/svg" id="u-view" preserveAspectRatio="none"><defs>' +
    DEFS +
    '</defs><g id="u-scene"></g></svg><input type="file" id="u-file" accept=".png,image/png" hidden>' +
    '<input hidden type="search" id="u-find" autocomplete="off" aria-label="Search">' +
    '<input type="file" hidden id="u-zip" accept=".zip" multiple><output id="u-notice" role="status"></output></main>';
  document.body.append(root);
  const saveGuard = installSaveGuard(page);
  /** A setting of the page's own couldn't be stored: the warning stays until it can. */
  const notSaved = (): void => saveGuard.pageFailed();

  const need = <T extends Element>(s: string): T => {
    const found = $<T>(s);
    if (found === null) throw new Error("The menu is missing " + s);
    return found;
  };
  const scene = need<SVGGElement>("#u-scene");
  const view = need<SVGSVGElement>("#u-view");
  const world = need<HTMLImageElement>("#u-world");
  const stage = need<HTMLElement>("#u-stage");
  const picker = need<HTMLInputElement>("#u-file");
  const zip = need<HTMLInputElement>("#u-zip");
  const searchBox = need<HTMLInputElement>("#u-find");
  const rack = need<HTMLDivElement>("#u-rack");
  const notice = need<HTMLOutputElement>("#u-notice");
  const atlas = need<SVGImageElement>("#u-atlas");

  let audio: AudioContext | null = null;
  let volume = 0.55;
  let muted = load(STORE.muted) === "1";
  let motion =
    load(STORE.motion) !== null
      ? load(STORE.motion) === "1"
      : !page.matchMedia("(prefers-reduced-motion: reduce)").matches;
  let screenName = "home";
  /** Opened from the pause menu, a world stopped behind it. */
  let inWorld = false;
  let skin: { height: number } | null = null;
  let slim = false;
  let actions: Record<string, Action> = {};
  let timer = 0;
  let visible = false;
  let shownOnce = false;
  let busy = false;
  let pending = "";
  let events: object[] = [];
  let worldUrl = "";
  let raf = 0;
  const pages: Record<string, Page> = {};
  const parts: Record<string, boolean> = {};
  const route: [string, number, number, string, string | null][] = [];
  let tab = 0;
  let section = 0;
  let capture = "";
  let filter = "";
  let geo = "";
  let lastCount = 1;
  let wheelTime = 0;
  let registry: Record<string, { o: Item; x: number; w: number; h: number }> = {};
  let searchRect: [number, number, number, number] | null = null;
  let slider: { id: string; l: number; w: number; h: number } | null = null;
  let slideSent = 0;
  let tone = CAVE;
  let orchid = CAVE[0] ?? "#fff";
  const hue = (i: number): string => tone[i] ?? "#fff";

  const devQueue: string[] = [];
  const files: Record<string, string | undefined> = {};
  let campaign: Campaign = { mission: 1, begun: false, fresh: true, done: false };
  const send = (event: object): void => {
    events.push(event);
  };
  const bridge: UnstableBridge = {
    setVisible(show: boolean) {
      if (show !== visible) setVisible(show);
    },
    takeAction() {
      const action = pending;
      pending = "";
      return action;
    },
    takeEvents() {
      if (!events.length) return "";
      const out = JSON.stringify(events);
      events = [];
      return out;
    },
    putModel(json: string) {
      receive(JSON.parse(json) as Model);
    },
    wantsModel: false,
    difficulty: Math.max(0, LEVELS.indexOf((load(STORE.difficulty) ?? "Medium") as (typeof LEVELS)[number])),
    muted,
    playerName: playerName(),
    skinVersion: 0,
    skinData: "",
    skinSlim: false,
    hud(json: string) {
      bridge.lastHud = json;
      mission.update(json);
    },
    backdrop: "",
    dev(command: string) {
      devQueue.push(command);
    },
    takeDev() {
      return devQueue.shift() ?? "";
    },
    lastHud: "{}",
    asset(name: string) {
      const had = files[name];
      if (had !== undefined) {
        if (had.length > 1) files[name] = undefined; // the game has it now: fetched again if it asks again
        return had;
      }
      files[name] = "";
      page
        .fetch("unstable/mission/" + name)
        .then((r) => {
          if (!r.ok) throw new Error(String(r.status));
          return r.blob();
        })
        .then(
          (blob) =>
            new Promise<string>((done, fail) => {
              const reader = new FileReader();
              reader.onload = () => {
                const url = String(reader.result);
                done(url.slice(url.indexOf(",") + 1));
              };
              reader.onerror = () => fail(new Error("unreadable"));
              reader.readAsDataURL(blob);
            }),
        )
        .then(
          (data) => (files[name] = data || "-"),
          (e: unknown) => {
            files[name] = "-";
            console.warn("[Unstable] " + name + " couldn't be loaded:", e);
          },
        );
      return "";
    },
    campaign(json: string) {
      campaign = JSON.parse(json) as Campaign;
      if (visible && screenName === "home") refresh();
    },
  };
  page.__unstable = bridge;

  /** The game's pages arrived: kept, and the open one drawn again (a dragged slider only moves). */
  function receive(model: Model): void {
    Object.assign(pages, model.pages);
    volume = 0.55 * model.master * model.ui;
    capture = model.capture;
    for (const item of pages.skin?.blocks[0]?.[1] ?? []) if (item.part) parts[item.part] = !!item.tog;
    if (!visible) return;
    if (slider) {
      const reg = registry[slider.id];
      const fresh = pages[screenName]?.blocks.flatMap(([, list]) => list).find((o) => o.id === reg?.o.id);
      if (reg && fresh) {
        reg.o = { ...fresh, pos: reg.o.pos ?? fresh.pos ?? 0 };
        const bar = document.getElementById("u-bar" + slider.id);
        if (bar) bar.innerHTML = sliderFace(reg.o, reg.w, reg.h);
      }
      return;
    }
    if (!pages[screenName]) return;
    if (!scene.querySelector("#u-sheet")) redraw(1, screenName === "options");
    else refresh();
  }

  // Pictures, as blobs: the single-file build answers these fetches from its embedded files.
  const picture = async (name: string): Promise<string> => URL.createObjectURL(await (await page.fetch(name)).blob());
  const mission = installMission(
    page,
    picture,
    () => muted,
    () => startJourney(),
    (action: string) => {
      if (action === "settings") {
        // The menu's own Settings, over the stopped world: Done comes back to the pause menu.
        inWorld = true;
        screenName = "settings";
        route.length = 0;
      }
      ask(action);
    },
  );
  picture("unstable/world.webp")
    .then((url) => {
      worldUrl = url;
      if (visible) {
        world.src = url;
        // The menu came up before its picture did: the game hasn't had it yet.
        shareSoon();
      }
    })
    .catch(() => {});
  picture("unstable/logo.webp")
    .then((url) => $<SVGImageElement>("#u-wordmark")?.setAttribute("href", url))
    .catch(() => {});

  /** Once, when the menu has been up for a moment: never while the game is still starting. */
  let shared = false;
  function shareSoon(): void {
    if (shared || !worldUrl) return;
    shared = true;
    page.setTimeout(() => {
      shareBackdrop(worldUrl).catch((e: unknown) => console.warn("[Unstable] The backdrop couldn't be shared:", e));
    }, 700);
  }
  /** The home picture for the game: 1280x720, as a PNG (the only kind it reads). */
  async function shareBackdrop(url: string): Promise<void> {
    const img = new Image();
    img.src = url;
    await img.decode();
    const canvas = document.createElement("canvas");
    canvas.width = 1280;
    canvas.height = 720;
    const pen = canvas.getContext("2d");
    if (!pen) return;
    pen.imageSmoothingQuality = "high";
    pen.drawImage(img, 0, 0, canvas.width, canvas.height);
    const data = canvas.toDataURL("image/png");
    bridge.backdrop = data.slice(data.indexOf(",") + 1);
  }

  function sound(kind: "enter" | "hover" | "tap" | "start" | "back"): void {
    if (muted || !volume || typeof AudioContext === "undefined") return;
    if (audio === null && kind === "hover") return;
    audio ??= new AudioContext();
    void audio.resume();
    const ctx = audio;
    const notes = {
      enter: [392, 587, 784],
      hover: [784],
      tap: [440, 660],
      start: [330, 494, 659, 988],
      back: [494, 330],
    }[kind];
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
    name: string,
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
    const tiny = !symbol || !name;
    const c = Math.round(Math.min(9, h * 0.092));
    const rim = primary ? "#fbb2ff" : hue(1);
    const fw = primary ? Math.min(h * 0.296, w * 0.054) : Math.min(h * 0.292, w * (compact ? 0.074 : 0.061));
    const mid = h * 0.468;
    let face = path(cut(w, h, c, 0, 5), "#09051b") + path(cut(w, h, c), "#0e0920");
    face += path(cut(w - 6, h - 6, c, 3, 3), primary ? "#621684" : hue(3));
    face += path(cut(w - 10, h - 16, c - 1, 5, 5), paint(primary ? "pink" : "localDark"));
    face += outline(cut(w - 8, h - 9, c, 4, 4), rim, primary ? 3 : 1.8);
    face += rect(c + 6, 6, w - 2 * c - 12, primary ? 4 : 2, "white", primary ? 0.44 : 0.12);
    face += rect(c + 5, h - 12, w - 2 * c - 10, 2, primary ? "#f27dff" : hue(1), 0.38);
    if (primary) {
      face += path(
        "M" + w * 0.67 + " 10h" + 0.116 * w + "l-" + h * 0.53 + " " + (h - 24) + "h-" + 0.116 * w + "Z",
        "#fff",
        'opacity=".065"',
      );
      face += star(w - 24, 7, 1.25, "#fff") + star(22, h - 7, 0.82);
    }
    if (tiny) face += icon(symbol, w / 2, mid, h * 0.43);
    else if (compact)
      face += icon(symbol, w * 0.156, mid, h * 0.416) + text(name, w * 0.574, mid, fw, "#fff", "middle", 1, w * 0.67);
    else {
      face += icon(symbol, w * 0.098, mid, h * 0.394) + text(name, w * 0.18, mid, fw, "#fff", "left", 1, w * 0.68);
      if (primary) face += use("arrow", w * 0.916, mid - h * 0.148, h * 0.021, "#fff");
    }
    face += outline(cut(w + 3, h + 3, c, -1.5, -1.5), "white", 3, 'class="rim"');
    const desc =
      name ||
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
      'data-act="' + id + '" role="button" tabindex="0" aria-label="' + esc(desc) + '"',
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
      layer: string,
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
          // The Skin Customization page's layer switches show on the player here too.
          if ((!legacy || head) && parts[layer] !== false) surface += patch(extra);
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
    block(-2, 20, 4, 12, 4, [0, 16], [0, 32], "right_pants_leg");
    block(2, 20, 4, 12, 4, legacy ? [0, 16] : [16, 48], [0, 48], "left_pants_leg", 0, false, legacy);
    block(-4 - w / 2, 8, w, 12, 4, [40, 16], [40, 32], "right_sleeve", 1);
    block(0, 8, 8, 12, 4, [16, 16], [16, 32], "jacket");
    block(4 + w / 2, 8, w, 12, 4, legacy ? [40, 16] : [32, 48], [48, 48], "left_sleeve", -1, false, legacy);
    block(0, 0, 8, 8, 8, [0, 0], [32, 0], "hat", 0, true);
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

  // Location colours: every control on a page takes its place's palette.
  function themeDefs(): string {
    tone = PALETTES[pages[screenName]?.place ?? "cave"] ?? CAVE;
    orchid = hue(0);
    const gradient = (name: string, colors: [number, string][]): string =>
      '<linearGradient id="u-' +
      name +
      '" x2="0" y2="1">' +
      colors.map(([p, c]) => '<stop offset="' + p + '" stop-color="' + c + '"/>').join("") +
      "</linearGradient>";
    return (
      "<defs>" +
      gradient("localDark", [
        [0, hue(2)],
        [1, hue(3)],
      ]) +
      gradient("localAction", [
        [0, hue(4)],
        [0.35, hue(4)],
        [1, hue(5)],
      ]) +
      '<linearGradient id="u-localShade">' +
      [0, 0.47, 0.78, 1]
        .map(
          (p, i) =>
            '<stop offset="' + p + '" stop-color="' + hue(7) + '" stop-opacity="' + [0.94, 0.79, 0.32, 0.24][i] + '"/>',
        )
        .join("") +
      "</linearGradient></defs>"
    );
  }

  // Game Options parts.
  function tile(w: number, h: number, active = false): string {
    return (
      path(cut(w, h, 7, 0, 4), hue(7)) +
      path(cut(w, h, 7), hue(7)) +
      path(cut(w - 8, h - 9, 5, 4, 4), paint(active ? "localAction" : "localDark")) +
      outline(cut(w - 6, h - 7, 5, 3, 3), active ? hue(0) : hue(1), 1.6) +
      rect(10, 5, w - 20, 2, "#ffffff", 0.13) +
      rect(10, h - 9, w - 20, 2, hue(0), 0.1)
    );
  }
  /** Easy, Medium, Hard, round again: saved at once, read by the game, kept across boots. */
  function cycleLevel(dir = 1): void {
    bridge.difficulty = (bridge.difficulty + 3 + dir) % 3;
    if (!store(STORE.difficulty, LEVELS[bridge.difficulty] ?? "Easy")) notSaved();
    if (!muted) sound("tap");
    refresh();
    if (motion)
      scene.querySelector("#levelValue")?.animate(
        [
          { opacity: 0.4, translate: "0 4px" },
          { opacity: 1, translate: "0 0" },
        ],
        {
          duration: 160,
          easing: "ease-out",
        },
      );
  }
  /** The Difficulty row: signal bars in the level's colour, the label, the level and an arrow (the design's levelButton). */
  function levelButton(x: number, y: number, w: number, h: number): string {
    const i = bridge.difficulty,
      c = LEVEL_COLORS[i] ?? LEVEL_COLORS[0],
      name = LEVELS[i] ?? "Easy";
    let face = tile(w, h);
    for (let j = 0; j < 3; j++) {
      const ht = h * (0.16 + j * 0.115);
      face +=
        rect(w * 0.072 + j * w * 0.021, h * 0.675 - ht, w * 0.015, ht + 3, "#091526") +
        rect(w * 0.072 + j * w * 0.021, h * 0.675 - ht, w * 0.015, ht, j <= i ? c : "#546276");
    }
    face += text("Difficulty", w * 0.18, h * 0.475, h * 0.278, "white", "left", 1, w * 0.42);
    face += group(sc(0, 0), text(name, w * 0.769, h * 0.475, h * 0.278, c, "middle", 1, w * 0.237), 'id="levelValue"');
    face += use("arrow", w * 0.922, h * 0.31, h * 0.024, c);
    return hot("difficulty", "Difficulty " + name + ". Change difficulty", x - w / 2, y - h / 2, w, h, face, () =>
      cycleLevel(),
    );
  }

  function hot(
    id: string,
    desc: string,
    x: number,
    y: number,
    w: number,
    h: number,
    face: string,
    fn: Action | null,
    attr = "",
    tip = "",
  ): string {
    const hint = tip ? "<title>" + esc(tip) + "</title>" : "";
    if (!fn) return group(sc(x, y), hint + face, 'opacity=".63"');
    actions[id] = fn;
    return group(
      sc(x, y),
      hint +
        rect(0, 0, w, h, "transparent") +
        '<g class="surface">' +
        face +
        outline(cut(w - 3, h - 3, 6, 1.5, 1.5), hue(0), 2.5, 'class="rim"') +
        "</g>",
      'role="button" data-act="' + id + '" tabindex="0" aria-label="' + esc(desc) + '" ' + attr,
    );
  }
  function mini(
    id: string,
    name: string,
    x: number,
    y: number,
    w: number,
    h: number,
    fn: Action | null,
    on = false,
    sym = "",
  ): string {
    return hot(
      id,
      name,
      x,
      y,
      w,
      h,
      tile(w, h, on) +
        (sym
          ? icon(sym, w / 2, h / 2, Math.min(18, h * 0.7))
          : label(name, w / 2, h / 2, 15, w - 22, "white", "middle")),
      fn,
    );
  }
  function sliderFace(o: Item, w: number, h: number): string {
    const track = (w - 48) * (o.pos ?? 0);
    return (
      label(o.name, 20, h * 0.35, 16, w * 0.62) +
      label(o.val ?? "", w * 0.834, h * 0.35, 15, w * 0.26, orchid, "middle") +
      rect(21, h - 22, w - 42, 8, hue(7)) +
      rect(21, h - 21, track + 2, 5, hue(6)) +
      rect(18 + track, h - 27, 13, 17, hue(7)) +
      rect(20 + track, h - 26, 9, 14, "#fff0ff") +
      rect(20 + track, h - 16, 9, 4, hue(0))
    );
  }
  /** The design's drawn block, for a pack without a pack.png of its own. */
  const artCache = new Map<string, string>();
  function cubeArt(id: string): string {
    const cached = artCache.get(id);
    if (cached !== undefined) return cached;
    const green = id === "vanilla",
      neon = id === "high_contrast";
    const palette = neon
      ? ["#54ffde", "#04161e", "#bd85fc"]
      : green || id === "programmer_art"
        ? ["#ba9272", "#64442f", "#966a49"]
        : ["#efb4ff", "#623a89", "#995bbe"];
    let out = "";
    for (let i = 0; i < 3; i++) {
      let face = "";
      for (let j = 0; j < 8; j++) {
        for (let a = 0; a < 8; a++) {
          const v = (j * 47 + a * 31 + j * a * 17 + i * 29) % 19;
          const c =
            green && (!i || j < 2 + (v % 3 === 0 ? 1 : 0))
              ? (["#8fbe44", "#446727", "#649431"][i] ?? "")
              : (palette[i] ?? "");
          face +=
            rect(a, j, 1.02, 1.02, c) +
            rect(a, j, 1.02, 1.02, v < 10 ? "black" : "white", neon ? 0 : Math.abs(v - 9) * 0.026);
        }
      }
      out +=
        '<g shape-rendering="crispEdges" transform="matrix(' +
        ["6 3 -6 3 48 0", "6 3 0 6 0 24", "6 -3 0 6 48 48"][i] +
        ')">' +
        face +
        "</g>";
    }
    artCache.set(id, out);
    return out;
  }
  function packFace(o: Item, w: number, h: number): string {
    const sz = 96;
    const img = o.img
      ? '<image width="96" height="96" preserveAspectRatio="xMidYMid meet" style="image-rendering:pixelated" href="' +
        o.img +
        '"/>'
      : cubeArt(o.id);
    const tx = 132,
      space = w - tx - (o.sel && (o.up || o.down) ? 75 : 45),
      lines: string[] = [];
    let s = (o.bad ? o.bad + " " : "") + (o.desc ?? "");
    while (s && lines.length < 3) {
      const len = Math.floor(space / 13);
      let end = s.length <= len ? s.length : s.lastIndexOf(" ", len);
      if (end < 1) end = len;
      lines.push(s.slice(0, end));
      s = s.slice(end).trim();
    }
    if (s && lines[2] !== undefined) lines[2] = lines[2].slice(0, -3) + "...";
    const max = Math.floor(space / 16);
    const name = [...o.name].length > max ? [...o.name].slice(0, max - 2).join("") + "..." : o.name;
    const side = !o.can ? "lock" : o.sel ? "prev" : "next";
    return (
      "<title>" +
      esc(o.name + " — " + (o.desc ?? "")) +
      "</title>" +
      tile(w, h) +
      group(sc(17, (h - sz) / 2), img) +
      label(name, tx, lines.length === 3 ? 26 : 36, 20, space) +
      lines
        .map((l, i) =>
          label(l, tx, (lines.length === 3 ? 57 : 69) + i * 22, 15, space, i === 0 && o.bad ? "#ffb0a0" : MIST),
        )
        .join("") +
      icon(side, w - 27, h / 2, 18)
    );
  }
  function item(o: Item, id: string, x: number, y: number, w: number, h: number): string {
    const mid = h * 0.48;
    let face = tile(w, h);
    let fn: Action | null = null;
    if (o.k === "i") return label(o.name, x + 4, y + mid, 19, w - 12);
    if (o.k === "k") {
      const capturing = capture === o.id;
      return (
        label(o.name, x + 9, y + mid, 17, w * 0.47) +
        mini(
          id,
          capturing ? "Press a key" : (o.key ?? ""),
          x + w * 0.52,
          y,
          w * 0.29,
          h,
          () => {
            capture = o.id;
            send({ t: "capture", id: o.id });
            // The game takes keys only while nothing of the page's has focus.
            const focused = document.activeElement;
            if (focused instanceof HTMLElement || focused instanceof SVGElement) focused.blur();
            refresh();
          },
          capturing || !!o.clash,
        ) +
        mini("reset" + id, "Reset", x + w * 0.825, y, w * 0.175, h, o.def ? null : () => send({ t: "reset", id: o.id }))
      );
    }
    if (o.k === "s") {
      registry[id] = { o, x, w, h };
      return hot(
        id,
        o.name + " " + (o.val ?? ""),
        x,
        y,
        w,
        h,
        face + '<g id="u-bar' + id + '">' + sliderFace(o, w, h) + "</g>",
        o.off ? null : () => {},
        'data-slide="1"',
        o.tip,
      );
    }
    let name = o.name;
    if (o.off && (o.k === "c" || o.k === "s")) {
      // A setting this browser can't change: shown locked, as the design shows unavailable settings.
      const locked = o.tog !== undefined || !o.val ? name : name + " - " + o.val;
      return group(
        sc(x, y),
        (o.tip ? "<title>" + esc(o.tip) + "</title>" : "") +
          face +
          icon("lock", 30, mid, 17) +
          label(locked, 53, mid, 16, w - 68, MIST),
        'opacity=".63"',
      );
    }
    if (o.k === "n" || o.k === "r") {
      if (o.js === "skin" && skin) name = "Change Skin";
      face +=
        icon(o.ico ?? "next", 39, mid, 24) +
        label(name, 72, mid, 18, w - 121) +
        use("arrow", w - 36, mid - 9, 1.28, hue(0));
      const { to, url, ev } = o;
      if (to) fn = () => openPage(to);
      else if (o.js === "skin") fn = () => picker.click();
      else if (url) fn = () => void page.open(url, "_blank", "noopener");
      else if (ev) fn = () => send({ t: ev });
    } else if (o.k === "l") {
      face += icon("lock", 30, mid, 17) + label(name, 53, mid, 16, w - 68, MIST);
      return group(sc(x, y), face, 'opacity=".63"');
    } else {
      // A setting that cycles, or a switch.
      const v = o.val ?? "";
      face += label(name, 19, mid, 16, w * 0.58);
      if (o.tog !== undefined) {
        const on = o.tog;
        const shown = v.length > 1 ? (v[0] ?? "") + v.slice(1).toLowerCase() : v;
        face +=
          label(shown, w - 105, mid, 14, 40, on ? orchid : MIST) +
          path(cut(48, 23, 4, w - 66, mid - 12), on ? hue(4) : hue(3)) +
          rect(w - (on ? 40 : 62), mid - 9, 18, 17, on ? "#fff" : "#a79cb7");
      } else face += label(v, w * 0.81, mid, 15, w * 0.31, orchid, "middle");
      const part = o.part;
      if (part !== undefined) {
        fn = () => {
          parts[part] = !o.tog;
          send({ t: "part", id: o.id.slice(5) });
        };
      } else fn = () => send({ t: "cycle", id: o.id, dir: 1 });
    }
    return hot(id, name + (o.val ? " " + o.val : ""), x, y, w, h, face, o.off ? null : fn, "", o.tip);
  }
  function tileSearch(w: number): string {
    return (
      path(cut(w, 52, 6, 0, 145), hue(3)) +
      outline(cut(w, 52, 6, 0, 145), hue(1), 2) +
      (!filter ? label("Search", 17, 171, 16, w - 32, MIST) : "")
    );
  }

  function drawOptions(p: Page, W: number, H: number): string {
    actions = {};
    registry = {};
    surfaces = [];
    searchRect = null;
    const id = p.id,
      narrow = W / H < 1.24;
    const k = narrow ? Math.min(W / 540, H / 820) : Math.min(W / 1440, H / 810),
      width = W / k,
      height = H / k;
    const left = id === "packs" && !narrow ? (width - 1190) / 2 : narrow ? (width - 492) / 2 : width * 0.054,
      top = (height - 810) / 2;
    const span = narrow ? 492 : id === "packs" ? 1190 : 808,
      cx = span / 2,
      cols = narrow ? 1 : 2;
    const tabs = p.blocks.map(([n]) => n),
      hasTabs = tabs.length > 1,
      search = id === "lang" || id === "packs";
    section = Math.min(section, Math.max(0, tabs.length - 1));
    let list: (Item | undefined)[] = p.blocks[section]?.[1] ?? [];
    let body = "",
      right = "",
      oy: number;
    const small = (...a: Parameters<typeof mini>): void => {
      body += mini(...a);
    };
    body += text("SETTINGS" + (id === "options" ? "" : "  /  GAME OPTIONS"), 0, 50, 13, orchid, "left", 2, span - 20);
    body += label(p.title, 0, 95, 34, span - 60) + group(sc(span - 10, 92), star(0, 0, 1.65, orchid), 'id="u-beacon"');
    if (id === "options") {
      body += group(
        sc(span - 10, 92),
        Array.from({ length: 10 }, (_, i) => rect(-2, -2, i % 2 ? 4 : 6, i % 2 ? 4 : 6, i % 2 ? "white" : orchid)).join(
          "",
        ),
        'id="u-flare" opacity="0"',
      );
    }
    body += group(sc(0, 127), rect(0, 0, span, 2, hue(0), 0.55), 'id="u-rule"');
    if (hasTabs) {
      const s = (span + 10) / tabs.length;
      tabs.forEach((n, i) =>
        small(
          "tab" + i,
          n,
          i * s,
          148,
          s - 10,
          47,
          () => {
            section = i;
            tab = 0;
            redraw(1);
          },
          section === i,
        ),
      );
      oy = 203;
    } else oy = 141;
    if (search) {
      searchRect = [(left + 4) * k, (top + 149) * k, (span - 8) * k, 44 * k];
      body += tileSearch(span);
      oy = 207;
      const match = (n: string): boolean => n.toLowerCase().includes(filter.toLowerCase());
      if (id === "lang") list = list.filter((o) => o && match(o.name));
      else {
        const hits = list.filter((o): o is Item => !!o && (match(o.name) || match(o.desc ?? "")));
        const chosen = hits.filter((o) => o.sel),
          available = hits.filter((o) => !o.sel);
        if (narrow) {
          for (let j = 0; j < 2; j++) {
            small(
              "list" + j,
              j ? (p.selected ?? "Selected") : (p.available ?? "Available"),
              j * 251,
              208,
              241,
              42,
              () => {
                section = j;
                tab = 0;
                redraw(1);
              },
              section === j,
            );
          }
          oy = 254;
          list = section ? chosen : available;
        } else {
          body +=
            label(p.available ?? "Available", 12, 233, 18, cx - 20, orchid) +
            label(p.selected ?? "Selected", cx + 18, 233, 18, cx - 20, orchid);
          oy = 254;
          list = Array.from({ length: Math.max(chosen.length, available.length) }, (_, i) => [
            available[i],
            chosen[i],
          ]).flat();
        }
      }
      if (!list.some(Boolean)) body += text("No matches", cx, 382, 19, MIST);
    }
    if (id === "online") {
      body += label("Singleplayer only. Online services are disabled.", 2, 175, 17, span, MIST);
      oy = 201;
    }
    const groups: [Item | undefined, number, number, number, number, number][][] = [[]];
    let r = 0,
      c = 0;
    const cap = id === "packs" ? 3 : narrow ? 8 : id === "keys" ? 9 : 6;
    // Under Game Options' rows: Reset Save, the width of two of them.
    const floor = id === "options" ? 600 : 662;
    let step = (floor - oy) / cap;
    list.forEach((o, i) => {
      let units = o?.wide || (id === "options" && i === 0) ? 2 : 1;
      if ((narrow && id !== "packs") || id === "packs") units = 1;
      if (c + units > cols) {
        r++;
        c = 0;
      }
      if (r >= cap) {
        groups.push([]);
        r = c = 0;
      }
      groups.at(-1)?.push([o, i, c, r, units, cols]);
      c += units;
      if (c === cols) {
        r++;
        c = 0;
      }
    });
    lastCount = groups.length;
    tab = Math.min(tab, lastCount - 1);
    if (id === "keys") {
      const rows = groups[tab]?.length ?? 0;
      step = (662 - oy) / Math.max(6, Math.min(cap, rows));
      oy += (662 - oy - step * Math.min(cap, rows)) * 0.25;
    }
    if (id !== "keys" && groups.length === 1 && !search && r < cap) oy += (cap - r - (c ? 1 : 0)) * step * 0.34;
    for (const [o, i, col, row, len, count] of groups[tab] ?? []) {
      let w = (span + 14) / count;
      const x = col * w,
        y = oy + row * step + 7,
        h = step - (id === "keys" ? 8 : 13);
      w = w * len - 14;
      if (!o) continue;
      if (o.k === "g") {
        small(
          "lang" + i,
          o.name,
          x,
          y,
          w,
          h,
          () => {
            for (const other of list) if (other) other.sel = other === o;
            send({ t: "lang", id: o.id });
            refresh();
          },
          !!o.sel,
        );
      } else if (o.k === "p") {
        const face = packFace(o, w, h);
        // A pack the game requires (Default) shows its lock, not dimmed.
        body += o.can
          ? hot("pack" + i, o.name + " " + (o.desc ?? ""), x, y, w, h, face, () =>
              send({ t: "pack", id: o.id, op: "toggle" }),
            )
          : group(sc(x, y), face);
        if (o.sel && (o.up || o.down)) {
          const half = (h - 18) / 2;
          body += mini(
            "packup" + i,
            "Move up",
            x + w - 72,
            y + 6,
            30,
            half,
            o.up ? () => send({ t: "pack", id: o.id, op: "up" }) : null,
            false,
            "up",
          );
          body += mini(
            "packdown" + i,
            "Move down",
            x + w - 72,
            y + half + 12,
            30,
            half,
            o.down ? () => send({ t: "pack", id: o.id, op: "down" }) : null,
            false,
            "down",
          );
        }
      } else body += item(o, "row" + i, x, y, w, h);
    }
    if (id === "options" && !inWorld) {
      const h = 52;
      body += hot(
        "resetsave",
        "Reset Save",
        0,
        612,
        span,
        h,
        path(cut(span, h, 6, 0, 4), "#09051b") +
          path(cut(span, h, 6), "#5c1212") +
          path(cut(span - 8, h - 12, 5, 4, 4), "#9b2723") +
          rect(10, h * 0.55, span - 20, h * 0.45 - 9, "#741a1a", 0.8) +
          outline(cut(span - 6, h - 6, 5, 3, 3), "#ff9a8c", 2) +
          text("Reset Save", span / 2, h * 0.47, 19, "#fff"),
        () => askReset(1),
      );
    }
    if (id === "keys") small("resetall", "Reset Keys", 0, 692, span * 0.32, 61, () => send({ t: "resetkeys" }));
    if (id === "lang") small("fonts", "Font Settings", 0, 692, span * 0.32, 61, () => openPage("font"));
    if (id === "packs") small("import", "Add Pack", 0, 692, span * 0.32, 61, () => zip.click());
    const pager = groups.length > 1,
      px = id === "keys" || search ? span * 0.35 : 0;
    if (pager) {
      small("previous", "Previous page", px, 697, 47, 51, tab ? () => turn(-1) : null, false, "prev");
      body += text(tab + 1 + " / " + lastCount, px + 83, 722, 15);
      small("next", "Next page", px + 118, 697, 47, 51, tab < lastCount - 1 ? () => turn(1) : null, false, "next");
    }
    const bw = narrow ? 134 : 242;
    body += hot(
      "done",
      "Done",
      span - bw,
      692,
      bw,
      62,
      tile(bw, 62, true) +
        icon("check", bw / 2 - 42, 30, 21) +
        text("Done", bw / 2 + 17, 30, 18) +
        star(bw - 21, 6, 1, orchid),
      back,
    );
    if (id === "options" && !pager)
      body += icon("lock", 10, 724, 16) + label("Telemetry Data - Off", 32, 724, 14, span - bw - 42, MIST);
    if (id === "lang") body += label(p.note ?? "Translations may be incomplete.", 0, 675, 12, span, MIST);
    if (id === "packs") body += label("Drop a ZIP here to add a pack.", 0, 675, 12, span, MIST);
    const spot = PLACES[p.place] ?? PLACES.cave ?? ["", "", ""];
    if (!narrow && id === "packs")
      body += icon("pin", span - 144, 673, 16) + label(spot[0], span - 125, 673, 13, 125, orchid);
    if (!narrow && id !== "packs") {
      const at = width * 0.776,
        yy = height - 100;
      if (id === "skin") right += group(sc(at, height / 2 + 202, 0.92), displayPlayer());
      else {
        right +=
          icon("pin", at - 92, yy - 50, 19) + text(spot[2].toUpperCase(), at + 15, yy - 50, 13, hue(0), "middle", 2);
        right +=
          text(spot[0], at, yy - 8, 28, "white", "middle", 1, 420) +
          text(spot[1], at, yy + 32, 14, "#f1e7ff", "middle", 1, 425);
      }
    }
    let tools = control("volume", "", width - 107, 54, 49, 49, muted ? "mute" : "sound", toggleAudio);
    if (document.fullscreenEnabled)
      tools += control(
        "expand",
        "",
        width - 49,
        54,
        49,
        49,
        document.fullscreenElement ? "shrink" : "full",
        () => void fullscreen(),
      );
    return (
      rect(0, 0, W, H, paint("localShade")) +
      rect(0, 0, W, H, paint("floor")) +
      group(
        sc(0, 0, k),
        group(sc(left, top), body, 'id="u-sheet"') + group(sc(0, 0), right, 'id="u-location"') + (narrow ? "" : tools),
      )
    );
  }

  function drawScene(W: number, H: number): string {
    return themeDefs() + compose(W, H);
  }
  function compose(W: number, H: number): string {
    searchRect = null;
    const open = pages[screenName];
    if (open) return drawOptions(open, W, H);
    // Settings, or Game Options for the tick before the game's pages arrive (they're drawn then).
    const home = screenName === "home";
    actions = {};
    const mobile = W / H < 1.08;
    const k = mobile ? Math.min(W / 410, H / 815) : Math.min(W / 1440, H / 810);
    const v = mobile ? Math.min(k * 1.27, H / 815) : Math.min(W / 1120, H / 810);
    const fx = mobile ? W * 0.5 : W * 0.273,
      ax = mobile ? W * 0.5 : W * 0.747;
    const cy = H * 0.5;
    let result =
      rect(0, 0, W, H, paint("veil")) + rect(0, 0, W, H, paint("horizon")) + rect(0, 0, W, H, paint("vignette"));
    if (!home) result += rect(0, 0, W, H, "#100a20", 0.42);
    const short = mobile && !home;
    const size = mobile ? k : Math.min(1.12 * k, v);
    const nameW = mobile ? Math.min(W * 0.84, 357 * v) : k * 663,
      row = mobile ? Math.min(W * 0.865, 387 * v) : k * 590;
    const playerScale = mobile ? 0.55 * v : 1.005 * v,
      feet = mobile ? cy + 56 * v : cy + 152 * v;
    const controls = mobile ? Math.max(34, 44 * size) : Math.max(35, 52 * size);
    let menu = "",
      player = "",
      toolbar = "";
    const button = (id: string, name: string, y: number, sym: string, action: Action, big = false): string =>
      control(id, name, fx, y, row, (mobile ? (big ? 69 : 59) : big ? 94 : 80) * size, sym, action, big);
    if (home) {
      const start = mobile ? cy + 170 * v : cy + 22 * size;
      // Up from the journey button: a word for having finished, the line under the title, the title.
      const praise = campaign.done && !mobile;
      const line = start - (praise ? 98 : 72) * size;
      const center = mobile ? cy - 292 * v : line - nameW * 0.225;
      menu +=
        title(nameW, fx, center) +
        (praise
          ? text("CHAPTER ONE COMPLETE", fx, line, 19 * size, "#ffd479", "middle", 2, row)
          : caption(
              campaign.done ? "CHAPTER ONE COMPLETE" : "STORY MODE",
              fx,
              mobile ? center + nameW * 0.219 : line,
              nameW * 0.8,
            ));
      const words = campaign.done
        ? "Play it again"
        : campaign.fresh
          ? "Start your journey"
          : (campaign.begun ? "Continue Mission 0" : "Start Mission 0") + campaign.mission;
      menu += button("start", words, start, "play", startJourney, true);
      if (praise)
        menu += text(
          "Good job finishing it! The Law never stood a chance.",
          fx,
          start - 68 * size,
          14 * size,
          "#fff",
          "middle",
          1,
          row,
        );
      // The campaign's inventory and documents, right under the journey (the game's own screen).
      // Beside them the mods, the game's own screen too.
      const under = start + (mobile ? 70 : 103) * size,
        gap = 10 * size,
        half = (row - gap) / 2,
        high = (mobile ? 59 : 80) * size;
      menu += control(
        "inventory",
        "Inventory",
        fx - (half + gap) / 2,
        under,
        half,
        high,
        "chest",
        () => ask("inventory"),
        false,
        true,
      );
      menu += control(
        "mods",
        "Mods",
        fx + (half + gap) / 2,
        under,
        half,
        high,
        "wrench",
        () => ask("mods"),
        false,
        true,
      );
      menu += levelButton(fx, start + (mobile ? 135 : 199) * size, row, (mobile ? 56 : 77) * size);
      menu += button("settings", "Settings", start + (mobile ? 200 : 295) * size, "settings", () => go("settings"));
    } else {
      const rows: [string, string, string, Action][] = [
        ["audio", "Sound: " + (muted ? "Off" : "On"), muted ? "mute" : "sound", toggleAudio],
        [
          "motion",
          "Motion: " + (motion ? "On" : "Off"),
          "motion",
          () => {
            motion = !motion;
            store(STORE.motion, motion ? "1" : "0");
            reset();
            refresh();
          },
        ],
        ["options", "Game Options", "settings", () => openPage("options")],
      ];
      rows.push(["done", "Done", "check", () => go("home")]);
      const top = cy - (rows.length - 1) * 49 * size + 50 * size;
      menu += text("Settings", fx, top - 111 * size, 34 * size);
      rows.forEach(([id, name, sym, action], i) => (menu += button(id, name, top + i * 98 * size, sym, action)));
    }
    if (!short) {
      player = group(sc(ax, feet, playerScale), displayPlayer());
      player += control(
        "upload",
        "Name & Skin",
        ax,
        cy + (mobile ? 95 : 222) * v,
        (mobile ? 225 : 278) * size,
        (mobile ? 51 : 65) * size,
        "skin",
        () => identity.open(),
        false,
        true,
      );
      if (bridge.playerName)
        player += text(
          bridge.playerName,
          ax,
          Math.max(18 * size, feet - 474 * playerScale),
          (mobile ? 17 : 24) * size,
          "#fff",
          "middle",
          1,
          300 * size,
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
    return result + group(sc(0, 0), menu, 'id="u-menuLayer"') + group(sc(0, 0), player, 'id="u-hero"') + toolbar;
  }

  // Backgrounds: each place's picture, small first, then large for big screens; crossfaded.
  const images: Record<string, Promise<HTMLImageElement> | undefined> = {};
  let currentImage: HTMLImageElement | null = null;
  let serial = 0;
  function decoded(key: string, large = false): Promise<HTMLImageElement> {
    const id = key + (large ? "-lg" : "-sm");
    let found = images[id];
    if (!found) {
      found = picture("unstable/" + id + ".webp").then(async (url) => {
        const img = new Image();
        img.alt = "";
        img.decoding = "async";
        img.className = "place " + key;
        img.src = url;
        await img.decode();
        return img;
      });
      found.catch(() => (images[id] = undefined));
      images[id] = found;
    }
    return found;
  }
  function background(): void {
    const key = pages[screenName]?.place ?? "cave";
    const large = Math.max(page.innerWidth, page.innerHeight * 1.77) * page.devicePixelRatio > 2200;
    const sig = key + String(large);
    if (sig === geo) return;
    geo = sig;
    const token = ++serial;
    const show = (img: HTMLImageElement | null): void => {
      if (token !== serial || img === currentImage) return;
      const old = currentImage;
      currentImage = img;
      for (const child of [...rack.children]) if (child !== old && child !== img) child.remove();
      if (img) {
        img.getAnimations().forEach((a) => a.cancel());
        rack.append(img);
        if (motion && key === "capital-city" && screenName === "options" && !old && img === rack.children[0]) {
          img.animate(
            [
              { scale: "1.063", translate: "-1.6% 0" },
              { scale: "1", translate: "0 0" },
            ],
            { duration: 610, easing: "cubic-bezier(.18,.74,.16,1)" },
          );
        }
        img.style.opacity = "1";
        if (motion) img.animate([{ opacity: 0 }, { opacity: 1 }], { duration: 280, easing: "ease-out" });
      }
      if (old) {
        const drop = (): void => {
          if (currentImage !== old) old.remove();
        };
        if (motion && !img) old.animate([{ opacity: 1 }, { opacity: 0 }], { duration: 210 }).finished.then(drop, drop);
        else if (img && motion) page.setTimeout(drop, 290);
        else drop();
      }
    };
    if (key === "cave") {
      show(null);
      return;
    }
    decoded(key)
      .then((img) => {
        if (token !== serial) return;
        show(img);
        if (large) {
          decoded(key, true)
            .then((full) => {
              if (token !== serial) return;
              page.setTimeout(() => show(full), key === "capital-city" ? 630 : 280);
              // Only one large picture is kept decoded at a time.
              for (const s of Object.keys(images)) if (s.endsWith("-lg") && s !== key + "-lg") images[s] = undefined;
            })
            .catch(() => {});
        }
      })
      .catch(() => show(null));
  }
  async function preload(): Promise<void> {
    for (const key of ["capital-city", "spawn", "highwater-city", "clownpierce-castle", "merchant-city"]) {
      await new Promise((r) => page.setTimeout(r, 130));
      try {
        await decoded(key);
      } catch {
        // Fetched again when needed.
      }
    }
  }

  // Animations, as the design's arrive(), intro() and redraw().
  function arrive(): void {
    const sheet = $("#u-sheet");
    if (!sheet) return;
    const ease = "cubic-bezier(.16,.85,.21,1)";
    const reveal = (el: Element | null, frames: Keyframe[], duration: number, delay = 0): void => {
      el?.animate(frames, { duration, delay, easing: ease, fill: "backwards" });
    };
    const rise = [
      { opacity: 0, translate: "0 17px" },
      { opacity: 1, translate: "0 0" },
    ];
    reveal(
      sheet,
      [
        { opacity: 0, translate: "-28px 0" },
        { opacity: 1, translate: "0 0" },
      ],
      290,
    );
    reveal($("#u-rule"), [{ scale: "0 1" }, { scale: "1 1" }], 380, 28);
    reveal(
      $("#u-beacon"),
      [
        { opacity: 0, translate: "-74px 0" },
        { opacity: 1, translate: "0 0" },
      ],
      340,
      80,
    );
    reveal($("#u-location"), rise, 380, 95);
    sheet.querySelectorAll("[data-act]").forEach((el, i) => reveal(el, rise, 260, 25 + Math.ceil(i / 2) * 19));
    const flare = $("#u-flare");
    if (flare) {
      flare.animate(
        [
          { opacity: 0, translate: "-104px 0" },
          { opacity: 1, offset: 0.32 },
          { opacity: 0, translate: "0 0" },
        ],
        { duration: 410, easing: "ease-out" },
      );
      [...flare.children].forEach((el, i) => {
        const a = i * 2.4,
          d = 16 + 8 * (i % 4);
        el.animate([{ translate: "0 0" }, { translate: Math.cos(a) * d + "px " + Math.sin(a) * d + "px" }], {
          duration: 390,
          easing: "ease-out",
        });
      });
    }
  }
  function intro(): void {
    if (!motion) return;
    const opts = { duration: 550, easing: "cubic-bezier(.18,.8,.22,1)" };
    $("#u-menuLayer")?.animate(
      [
        { opacity: 0, translate: "0 28px" },
        { opacity: 1, translate: "0 0" },
      ],
      opts,
    );
    $("#u-hero")?.animate(
      [
        { opacity: 0, translate: "24px 0" },
        { opacity: 1, translate: "0 0" },
      ],
      { ...opts, delay: 70, fill: "backwards" },
    );
    world.animate([{ scale: "1.065" }, { scale: "1" }], { ...opts, duration: 830 });
  }
  function redraw(dir: number, grand = false): void {
    refresh(false);
    const el = $("#u-sheet") ?? $("#u-menuLayer");
    if (motion && grand) {
      arrive();
      return;
    }
    if (motion && el)
      el.animate(
        [
          { opacity: 0.26, translate: dir * 18 + "px 0" },
          { opacity: 1, translate: "0px 0" },
        ],
        { duration: 175, easing: "cubic-bezier(.18,.78,.2,1)" },
      );
  }

  // Navigation. The game hears of each page change: leaving a page applies it, as its screen would on closing.
  function openPage(id: string): void {
    route.push([screenName, section, tab, filter, document.activeElement?.getAttribute("data-act") ?? null]);
    screenName = id;
    section = tab = 0;
    filter = capture = "";
    slider = null;
    send({ t: "page", id });
    bridge.wantsModel = true;
    redraw(1, id === "options");
  }
  function back(): void {
    const [id, s, t, f, focus] = route.pop() ?? ["settings", 0, 0, "", null];
    screenName = id;
    section = s;
    tab = t;
    filter = f;
    capture = "";
    slider = null;
    send({ t: "page", id });
    redraw(-1);
    if (focus) scene.querySelector<SVGElement>('[data-act="' + focus + '"]')?.focus({ preventScroll: true });
  }
  function go(name: string): void {
    if (inWorld && name === "home") {
      ask("paused");
      return;
    }
    screenName = name;
    route.length = 0;
    send({ t: "page", id: name });
    bridge.wantsModel = name !== "home";
    redraw(name === "home" ? -1 : 1);
  }
  function turn(d: number): void {
    if (tab + d >= 0 && tab + d < lastCount) {
      tab += d;
      redraw(d);
    }
  }

  // Sliders: dragged here, applied by the game (at most once a frame while dragging).
  function adjust(id: string, pos: number, done: boolean): void {
    const reg = registry[id];
    if (!reg) return;
    reg.o = { ...reg.o, pos: Math.max(0, Math.min(1, pos)) };
    const bar = document.getElementById("u-bar" + id);
    if (bar) bar.innerHTML = sliderFace(reg.o, reg.w, reg.h);
    const now = performance.now();
    if (done || now - slideSent > 16) {
      slideSent = now;
      send({ t: "slide", id: reg.o.id, pos: reg.o.pos, done });
    }
  }
  function moveBar(e: PointerEvent): void {
    if (slider) adjust(slider.id, (e.clientX - slider.l) / slider.w, false);
  }
  function finishBar(e?: PointerEvent): void {
    if (!slider) return;
    const { id, l, w } = slider;
    slider = null;
    const reg = registry[id];
    if (reg) adjust(id, e ? (e.clientX - l) / w : (reg.o.pos ?? 0), true);
  }
  const controlAt = (target: EventTarget | null): HTMLElement | null =>
    target instanceof Element ? target.closest<HTMLElement>("[data-act]") : null;
  // Binding a key: any mouse button pressed anywhere on the page is the key (DOM 0 left, 1 middle,
  // 2 right, 3 back, 4 forward; the game's 1 left, 2 middle, 3 right, 4, 5: one more). Caught before anything else sees it, and
  // the back and forward buttons kept from navigating.
  page.addEventListener(
    "pointerdown",
    (e) => {
      // pointerdown, not mousedown: a cancelled pointerdown (the menu's own) stops mousedown firing.
      if (capture || e.button > 2)
        console.log(
          "[Unstable] Pointer down: button " + e.button + " (" + e.pointerType + "), binding '" + capture + "'",
        );
      if (!visible || !capture || e.pointerType !== "mouse") return;
      e.preventDefault();
      e.stopPropagation();
      send({ t: "mouse", button: e.button + 1 });
      capture = "";
    },
    true,
  );
  page.addEventListener(
    "mousedown",
    (e) => {
      if (e.button > 2) console.log("[Unstable] Mouse down: button " + e.button + ", binding '" + capture + "'");
    },
    true,
  );
  for (const kind of ["pointerup", "mouseup", "auxclick", "contextmenu"] as const)
    page.addEventListener(
      kind,
      (e) => {
        if (visible && (capture || e.button > 2)) e.preventDefault();
      },
      true,
    );
  scene.addEventListener("pointerdown", (e) => {
    const b = controlAt(e.target);
    if (capture) {
      e.preventDefault();
      e.stopPropagation();
      return;
    }
    if (!b?.hasAttribute("data-slide")) return;
    const id = b.dataset.act ?? "";
    const reg = registry[id];
    if (!reg || reg.o.off) return;
    e.stopPropagation();
    e.preventDefault();
    b.focus({ preventScroll: true });
    const box = b.firstElementChild?.getBoundingClientRect();
    if (!box) return;
    slider = { id, l: box.left + (box.width * 24) / reg.w, w: (box.width * (reg.w - 48)) / reg.w, h: reg.h };
    scene.setPointerCapture(e.pointerId);
    moveBar(e);
  });
  scene.addEventListener("pointermove", moveBar);
  scene.addEventListener("lostpointercapture", () => finishBar());
  scene.addEventListener("pointerup", (e) => finishBar(e));
  page.addEventListener(
    "wheel",
    (e) => {
      if (
        !visible ||
        !pages[screenName] ||
        lastCount < 2 ||
        performance.now() - wheelTime < 200 ||
        Math.abs(e.deltaY) < 1 ||
        capture ||
        slider
      )
        return;
      wheelTime = performance.now();
      turn(Math.sign(e.deltaY));
    },
    { passive: true },
  );
  function optionsKey(e: KeyboardEvent): boolean {
    if (!pages[screenName]) return false;
    if (capture) {
      // The game binds the key itself (it sees every key, Escape cancelling); the menu stays still.
      e.preventDefault();
      if (!e.repeat) {
        capture = "";
        page.setTimeout(() => refresh(), 0);
      }
      return true;
    }
    if (e.key === "Escape") {
      e.preventDefault();
      if (slider) finishBar();
      back();
      sound("back");
      return true;
    }
    if (e.target === searchBox) return true;
    const reg = registry[controlAt(e.target)?.dataset.act ?? ""];
    if (reg && (e.key === "ArrowLeft" || e.key === "ArrowRight")) {
      e.preventDefault();
      send({ t: "nudge", id: reg.o.id, dir: e.key === "ArrowRight" ? 1 : -1 });
      return true;
    }
    if (e.key === "PageDown" || e.key === "PageUp") {
      e.preventDefault();
      turn(e.key === "PageDown" ? 1 : -1);
      return true;
    }
    return false;
  }
  searchBox.addEventListener("input", () => {
    filter = searchBox.value;
    tab = 0;
    refresh(false);
  });
  searchBox.addEventListener("pointerdown", (e) => e.stopPropagation());

  // Resource packs: the ZIP goes to the game, which adds it to its packs folder.
  function packs(files: FileList | null): void {
    for (const f of Array.from(files ?? [])) {
      if (!/\.zip$/i.test(f.name)) {
        notify("Choose a ZIP resource pack.");
        continue;
      }
      if (f.size > 268435456) {
        notify("This pack is too large.");
        continue;
      }
      const reader = new FileReader();
      reader.onload = () => {
        const url = String(reader.result);
        send({ t: "packfile", name: f.name, data: url.slice(url.indexOf(",") + 1) });
        notify("Adding " + f.name);
      };
      reader.onerror = () => notify("Could not open " + f.name);
      reader.readAsDataURL(f);
    }
    if (screenName === "packs") {
      tab = section = 0;
      filter = "";
    }
  }
  zip.addEventListener("change", () => {
    packs(zip.files);
    zip.value = "";
  });
  stage.addEventListener("dragover", (e) => e.preventDefault());
  stage.addEventListener("drop", (e) => {
    e.preventDefault();
    if (screenName === "packs") packs(e.dataTransfer?.files ?? null);
  });

  // Reset Save: asked three times, and the yes is never twice in the same place.
  const asking = document.createElement("div");
  asking.id = "u-ask";
  asking.hidden = true;
  asking.setAttribute("role", "dialog");
  document.body.append(asking);
  let asked = 0;
  function askReset(time: number): void {
    asked = time;
    asking.hidden = !time;
    if (!time) {
      asking.replaceChildren();
      return;
    }
    const [head, words, yes] = [
      ["", "", ""],
      ["Reset your save?", "Every mission, item and trade goes back to the very start.", "Yes, reset it"],
      ["Are you sure?", "There is no way to get it back. Not even Wemmbu can break it out.", "I'm sure"],
      ["Last chance", "This deletes your whole campaign, right now.", "Delete it all"],
    ][time] as [string, string, string];
    const W = page.innerWidth,
      H = page.innerHeight,
      narrow = W / H < 0.9,
      w = narrow ? 460 : 700,
      lines = wrap(words, 17, w - 80),
      gap = 18,
      bh = 62,
      h = 176 + lines.length * 27 + bh * (narrow ? 2 : 1) + (narrow ? gap : 0),
      k = Math.min((W * 0.94) / w, (H * 0.94) / h, Math.max(1, H / 810)),
      x = (W - w * k) / 2,
      y = (H - h * k) / 2;
    let face = path(cut(w, h, 10, 0, 6), "#05030c") + path(cut(w, h, 10), "#120b26");
    face += outline(cut(w - 10, h - 10, 8, 5, 5), "#ff9a8c", 2.5);
    face += text(head, w / 2, 52, 32, "#ff9a8c", "middle", 1, w - 60);
    lines.forEach((l, i) => (face += label(l, w / 2, 100 + i * 27, 17, w - 60, "#fff", "middle")));
    const dots = 116 + lines.length * 27;
    for (let i = 1; i <= 3; i++)
      face += rect(w / 2 + (i - 2) * 26 - 7, dots - 7, 14, 14, i <= time ? "#ff6a52" : "#3a2a52");
    const bw = narrow ? w - 60 : (w - 60 - gap) / 2,
      by = dots + 28;
    const yesFirst = time === 2;
    const at = (first: boolean): [number, number] =>
      narrow ? [30, by + (first ? 0 : bh + gap)] : [first ? 30 : 30 + bw + gap, by];
    asking.innerHTML =
      '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ' +
      W +
      " " +
      H +
      '">' +
      group(sc(x, y, k), face) +
      "</svg>";
    for (const [which, words2, kind, first] of [
      ["yes", yes, "danger", yesFirst],
      ["no", "Keep my save", "plain", !yesFirst],
    ] as const) {
      const [bx, byy] = at(first);
      const b = document.createElement("button");
      b.type = "button";
      b.dataset.ask = which;
      b.setAttribute("aria-label", words2);
      b.style.cssText =
        "left:" + (x + bx * k) + "px;top:" + (y + byy * k) + "px;width:" + bw * k + "px;height:" + bh * k + "px";
      b.innerHTML =
        '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ' +
        bw +
        " " +
        bh +
        '">' +
        plate(words2, "", bw, bh, kind) +
        "</svg>";
      asking.append(b);
    }
    asking.querySelector<HTMLElement>("[data-ask=no]")?.focus({ preventScroll: true });
  }
  asking.addEventListener("click", (e) => {
    const which = (e.target as Element).closest<HTMLElement>("[data-ask]")?.dataset.ask;
    if (!which) return;
    if (which === "no") {
      sound("back");
      askReset(0);
      return;
    }
    if (asked < 3) {
      sound("tap");
      askReset(asked + 1);
      return;
    }
    askReset(0);
    sound("start");
    try {
      for (const key of ["unstable.mission", "unstable.loadingPlace"]) localStorage.removeItem(key);
    } catch {
      // No storage: nothing kept there.
    }
    mission.forget();
    send({ t: "resetsave" });
    notify("Your save is reset. A fresh start.");
    go("home");
  });
  asking.addEventListener("keydown", (e) => {
    e.stopPropagation();
    if (e.key === "Escape") askReset(0);
  });
  page.addEventListener("resize", () => {
    if (asked) askReset(asked);
  });

  function notify(message: string): void {
    page.clearTimeout(timer);
    notice.textContent = message;
    timer = page.setTimeout(() => (notice.textContent = ""), 4200);
  }
  function refresh(restore = true): void {
    if (!visible) return;
    const active = restore ? document.activeElement?.getAttribute("data-act") : null;
    const w = page.innerWidth,
      h = page.innerHeight;
    view.setAttribute("viewBox", "0 0 " + w + " " + h);
    root.classList.toggle("still", !motion);
    slider = null;
    scene.innerHTML = drawScene(w, h);
    background();
    stage.style.cssText = "--shine:" + orchid + ";--ink:" + hue(3);
    searchBox.hidden = !searchRect;
    if (searchRect) {
      const [l, t, b, d] = searchRect;
      searchBox.style.cssText =
        "left:" + l + "px;top:" + t + "px;width:" + b + "px;height:" + d + "px;font-size:" + d * 0.48 + "px";
      if (searchBox.value !== filter) searchBox.value = filter;
    }
    surfaces = surfaces.filter((f) => f.animated).map((f) => ({ ...f, node: document.getElementById(f.id) }));
    pose(performance.now());
    if (active) document.querySelector<SVGElement>('[data-act="' + active + '"]')?.focus({ preventScroll: true });
  }
  function pose(now: number): void {
    for (const f of surfaces) f.node?.setAttribute("transform", f.mat(motion ? now / 1000 : 0));
  }
  function toggleAudio(): void {
    muted = !muted;
    bridge.muted = muted;
    store(STORE.muted, muted ? "1" : "0");
    if (!muted) sound("tap");
    refresh();
  }
  /** Hands the pick to the game, which reads it on its next tick. */
  function ask(action: string): void {
    if (busy) return;
    pending = action;
    busy = true;
    page.setTimeout(() => (busy = false), action === "start" ? 1500 : 250);
  }
  function startJourney(): void {
    // The campaign's hook: a listener may cancel this to start its own flow; else the game opens the story world.
    if (page.dispatchEvent(new CustomEvent("unstable:mission", { cancelable: true, detail: { id: 1 } }))) {
      ask("start");
      mission.opens(campaign.mission);
      mission.loading();
    }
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
    // Nothing happens while hidden (a world, a reload): the menu takes picks only where it shows.
    if (!fn || busy || !visible) return;
    try {
      sound(id === "options" ? "enter" : id === "start" ? "start" : id === "done" ? "back" : "tap");
    } catch {
      // No audio: the pick still counts.
    }
    fn();
  }
  scene.addEventListener("click", (e) => {
    const b = controlAt(e.target);
    if (b?.dataset.act && !b.hasAttribute("data-slide")) activate(b.dataset.act);
  });
  scene.addEventListener("pointerover", (e) => {
    const over = controlAt(e.target);
    if (e.pointerType === "mouse" && audio && !slider && over && over !== controlAt(e.relatedTarget ?? stage))
      sound("hover");
  });
  document.addEventListener("keydown", (e) => {
    if (!visible || optionsKey(e)) return;
    const focus = controlAt(e.target);
    if (focus?.dataset.act === "difficulty" && (e.key === "ArrowLeft" || e.key === "ArrowRight")) {
      e.preventDefault();
      if (!e.repeat) cycleLevel(e.key === "ArrowLeft" ? -1 : 1);
      return;
    }
    if (e.key === "Escape" && screenName !== "home") {
      e.preventDefault();
      go("home");
      sound("back");
    } else if (e.key === "Enter" || e.key === " ") {
      if (e.repeat || e.target === searchBox) return;
      e.preventDefault();
      if (focus?.dataset.act) activate(focus.dataset.act);
      else if (screenName === "home") activate("start");
    } else if (["ArrowUp", "ArrowDown", "ArrowLeft", "ArrowRight"].includes(e.key)) {
      e.preventDefault();
      const list = [...scene.querySelectorAll<HTMLElement>("[data-act]")];
      const index = focus ? list.indexOf(focus) : -1;
      const step = e.key === "ArrowUp" || e.key === "ArrowLeft" ? -1 : 1;
      list[index === -1 ? 0 : (index + step + list.length) % list.length]?.focus({ preventScroll: true });
    }
  });

  // Skins: the PNG stays on the player's device; the game gets a copy for the player in the world.
  let loadID = 0;
  function giveGame(url: string): void {
    bridge.skinData = url.slice(url.indexOf(",") + 1);
    bridge.skinSlim = slim;
    bridge.skinVersion++;
  }
  /** The skin that's on, as it was given. */
  let wearing: string | null = null;
  const identity = installIdentity({
    fetch: (path) => page.fetch(path),
    wear: (url) => void importSkin(url, true),
    worn: () => wearing,
    upload: () => picker.click(),
    changed: (name) => {
      if (name) bridge.playerName = name;
      refresh();
    },
  });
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
      atlas.setAttribute("height", String(image.height));
      atlas.setAttribute("href", url);
      atlas.setAttributeNS(XLINK, "xlink:href", url);
      skin = { height: image.height };
      giveGame(url);
      wearing = url;
      if (remember && !store(STORE.skin, url)) notify("Skin changes apply to this session only.");
      identity.worn();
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
  let drag: { id: number; left: number; top: number; x: number; y: number } | null = null;
  let dx = 0,
    dy = 0,
    x = 0,
    y = 0,
    lastFrame = 0,
    lastPose = 0;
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
    if (pages[screenName] || controlAt(e.target) || e.target === picker || e.button !== 0 || drag || !motion) return;
    stage.setPointerCapture(e.pointerId);
    drag = { id: e.pointerId, left: e.clientX, top: e.clientY, x, y };
    stage.classList.add("drag");
  });
  page.addEventListener("pointermove", (e) => {
    if (!motion || !visible || pages[screenName]) return;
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
    if (motion && !document.hidden && (!pages[screenName] || surfaces.length)) {
      const k = 1 - Math.exp(-Math.min(65, now - lastFrame) * (drag ? 0.034 : 0.009));
      if (Math.abs(dx - x) + Math.abs(dy - y) > 0.01) {
        x += (dx - x) * k;
        y += (dy - y) * k;
        world.style.transform = "translate3d(" + x.toFixed(3) + "px," + y.toFixed(3) + "px,0)";
      }
      if (surfaces.length && now - lastPose > 30) {
        pose(now);
        lastPose = now;
      }
    }
    lastFrame = now;
    raf = page.requestAnimationFrame(frame);
  }

  /** Shown over the game's menu screen; while a world plays, the scene and the decoded pictures go. */
  function setVisible(show: boolean): void {
    // Back at the menu while the mission was loading: it didn't open.
    if (show && !inWorld) mission.backAtMenu();
    if (!show && inWorld) {
      inWorld = false;
      screenName = "home";
    }
    visible = show;
    root.hidden = !show;
    busy = false;
    pending = "";
    // For the browser checks (ci-steps.txt), which wait for these.
    console.log(show ? "[Unstable] Menu shown" : "[Unstable] Menu hidden");
    if (show) {
      bridge.wantsModel = screenName !== "home";
      if (worldUrl) world.src = worldUrl;
      shareSoon();
      geo = "";
      refresh(false);
      if (!shownOnce) {
        shownOnce = true;
        intro();
        void preload();
        // A moment for the skin that's kept to be put back on; then, the first time, who they are.
        page.setTimeout(() => {
          if (visible && !inWorld && !identity.settled()) identity.open();
        }, 400);
      }
      if (raf === 0) raf = page.requestAnimationFrame(frame);
    } else {
      if (raf !== 0) page.cancelAnimationFrame(raf);
      raf = 0;
      if (slider) finishBar();
      capture = "";
      scene.innerHTML = "";
      surfaces = [];
      world.removeAttribute("src");
      for (const child of [...rack.children]) child.remove();
      currentImage = null;
      for (const key of Object.keys(images)) images[key] = undefined;
      reset();
      void audio?.suspend();
    }
  }

  const stored = load(STORE.skin);
  if (stored?.startsWith("data:image/png;base64,")) void importSkin(stored, false);
}
/** The mission HUD's state, as the game sends it (client `MissionClient.frame`). */
interface Hud {
  ready?: boolean;
  /** The mods' menu is up: the HUD makes way for it. */
  mods?: boolean;
  load?: string;
  cine?: boolean;
  /** Black over the picture at a cut, 0..1, while the next place's terrain loads. */
  fade?: number;
  /** The skip hold's progress, 0..1 (750 ms held). */
  skipHold?: number;
  /** The quest item held outside the hotbar ("book"). */
  quest?: string;
  /** A short toast under the objective. */
  toast?: string;
  /** Just died: the result card while the checkpoint is put back. */
  downed?: boolean;
  /** The player's height, for the browser check. */
  py?: number;
  speaker?: string;
  caption?: string;
  skip?: string;
  title?: string;
  passed?: {
    apples: number;
    charges: number;
    pearls: number;
    tray: number;
    next: boolean;
    replay: boolean;
    title: string;
    name: string;
    /** Each line and its colour. */
    lines: [string, string][];
    /** Each button's action and words. */
    buttons: [string, string][];
    /** The next mission: the one big button. */
    big?: { action: string; label: string; under: string; mission: number };
  };
  /** The pause menu is up: what's being played. */
  pause?: { mission: number; name: string; goal: string; level: string; missions: boolean };
  /** Time left to hold out, and how many are down (Mission 04). */
  timer?: string;
  count?: string;
  /** Black before a scene: its mission's name shows meanwhile. */
  wait?: boolean;
  /** Which mission this is, for the next loading screen. */
  mission?: number;
  /** The caption once it's all typed out: its panel is sized for this. */
  whole?: string;
  /** What a click or a key does in a conversation. */
  hint?: string;
  /** A replay's running time, and the time to beat. */
  clock?: string;
  clockBest?: string;
  doc?: { title: string; text: string };
  grace?: number;
  missing?: number;
  parry?: boolean;
  prompt?: string;
  objective?: { text: string; icon: string; color: string };
  marker?: {
    x: number;
    y: number;
    dist: number;
    icon: string;
    color: string;
    edge?: boolean;
    angle?: number;
    name?: string;
    fresh?: boolean;
    turn?: number;
  };
  music?: {
    mode: string;
    cue?: string;
    at?: number;
    nuke?: number;
    epoch: number;
    parry: number;
    volume: number;
    sfx: number;
    paused: boolean;
    duck: boolean;
  };
}

const MISSION_CSS = `
#u-load{position:fixed;inset:0;z-index:30;background:#071119;color:#fff;overflow:hidden;font-family:monospace}
#u-load[hidden],#u-hud[hidden]{display:none}
#u-load img{position:absolute;inset:0;width:100%;height:100%;object-fit:cover;opacity:0;transition:opacity 1.3s}
#u-load .shade{position:absolute;inset:0;background:linear-gradient(0deg,#040810f5,transparent 60%,#08111c40),linear-gradient(90deg,#030b175c,transparent)}
#u-load svg,#u-hud svg{position:absolute;inset:0;width:100%;height:100%;pointer-events:none}
#u-load .bar{position:absolute;left:6%;right:6%;bottom:6%;height:4px;background:#ffffff3a;overflow:hidden}
#u-load .bar i{display:block;height:100%;width:23%;background:#ffdc93;animation:u-load 2s ease-in-out infinite alternate}
#u-load.done .bar i{animation:none;width:100%}
@keyframes u-load{to{transform:translateX(335%)}}
#u-load .buttons{position:absolute;right:6%;bottom:11%;display:flex;gap:12px}
#u-load .buttons[hidden]{display:none}
#u-load button{font:600 16px monospace;color:#fff;background:#091420da;border:2px solid #ecd19a;padding:.6em 1.1em;cursor:pointer;box-shadow:0 4px #030610}
#u-hud{position:fixed;inset:0;z-index:12;pointer-events:none}
#u-next,#u-ask{position:fixed;inset:0;z-index:14;pointer-events:none;overflow:hidden}
#u-pause{position:fixed;inset:0;z-index:15;overflow:hidden;font-family:monospace;background:linear-gradient(90deg,#0a0618e8,#120a26b8 46%,#0a061899)}
#u-pause[hidden]{display:none}
#u-pause.tall{background:linear-gradient(180deg,#0a0618d0,#120a26c4 40%,#0a0618ec)}
#u-pause>svg{position:absolute;inset:0;width:100%;height:100%;pointer-events:none}
#u-pause>img{position:absolute;pointer-events:none;filter:drop-shadow(0 5px 0 #05030c)}
#u-ask{z-index:40;pointer-events:auto;background:#07040fd9}
#u-next[hidden],#u-ask[hidden]{display:none}
#u-next>img{position:absolute;inset:0;width:100%;height:100%;object-fit:cover;opacity:0;transition:opacity .7s}
#u-next>.shade{position:absolute;inset:0;background:radial-gradient(ellipse at 50% 45%,#0a071685,#05030ce8 88%)}
#u-next>svg,#u-ask>svg{position:absolute;inset:0;width:100%;height:100%;pointer-events:none}
#u-pause button,#u-next button,#u-ask button{position:absolute;padding:0;margin:0;border:0;background:none;cursor:pointer;pointer-events:auto;outline:none;-webkit-tap-highlight-color:transparent}
#u-pause button svg,#u-next button svg,#u-ask button svg{display:block;width:100%;height:100%;overflow:visible;transition:transform .14s ease,filter .14s ease;pointer-events:none}
#u-pause button .rim,#u-next button .rim,#u-ask button .rim{opacity:0;transition:opacity .13s}
#u-pause button:focus-visible .rim,#u-next button:focus-visible .rim,#u-ask button:focus-visible .rim{opacity:1}
#u-pause button:active svg,#u-next button:active svg,#u-ask button:active svg{transform:translateY(3px);filter:brightness(.92)}
@media(hover:hover){#u-pause button:hover svg,#u-next button:hover svg,#u-ask button:hover svg{transform:translateY(-3px);filter:brightness(1.14)}#u-pause button:hover .rim,#u-next button:hover .rim,#u-ask button:hover .rim{opacity:1}}
@media(prefers-reduced-motion:reduce){#u-load img{transition:none}#u-load .bar i{animation:none}}
`;

// The loading screen's places: the first rotates across tries; the large art is the menu's small backdrops.
const POIS: [string, string][] = [
  ["unstable/mission/harbor.webp", "Highwater City Cave"],
  ["unstable/highwater-city-sm.webp", "Highwater City"],
  ["unstable/spawn-sm.webp", "Spawn"],
  ["unstable/merchant-city-sm.webp", "Merchant City"],
  ["unstable/clownpierce-castle-sm.webp", "ClownPierce Castle"],
  ["unstable/capital-city-sm.webp", "Capital City"],
];
const HUD_ICONS: Record<string, string> = {
  diamond: "M8 0L16 8L8 16L0 8Z",
  lock: "M4 1H12V3H13V7H15V15H1V7H3V3H4ZM6 3V4H5V7H11V4H10V3ZM7 9V13H9V9Z",
  book: "M2 1H13V2H14V15H3V14H2ZM4 3V12H12V3ZM6 5H10V6H6Z",
  swords:
    "M1 1H4V2H5V3H6V4H7V5H9V4H10V3H11V2H12V1H15V4H14V5H13V6H12V7H11V9H12V10H13V11H14V12H15V15H12V14H11V13H10V12H9V11H7V12H6V13H5V14H4V15H1V12H2V11H3V10H4V9H5V7H4V6H3V5H2V4H1Z",
  stash: "M2 2H14V14H2ZM4 4V7H12V4ZM4 9V12H12V9ZM7 7H9V9H7Z",
};
const HUD_COLORS: Record<string, [string, string]> = {
  gold: ["#ffd479", "#5a3a08"],
  red: ["#ff6a52", "#4a0c0c"],
  green: ["#7cf0a2", "#0b3a22"],
};
/** The missions, for the loading screen, the card and the main menu. */
const MISSIONS = ["The Prison Book", "The Market Run", "Breaking Wemmbu Out", "The Northern Council"];
/** The place behind each mission's card. */
const MISSION_PLACES = ["highwater-city", "capital-city", "clownpierce-castle", "spawn"];
/** Whose words they are: a colour of their own, and a voice (how high, in hertz). */
const VOICES: Record<string, [string, number]> = {
  maz_35: ["#ffd479", 172],
  Wemmbu: ["#cf9bff", 226],
  FlameFrags: ["#ff8f66", 146],
  LettuceK: ["#9be27c", 196],
  "Law captain": ["#8fbcff", 112],
  "Law guard": ["#8fbcff", 126],
};
const voice = (who: string): [string, number] =>
  VOICES[who] ?? ["#8ff3ea", 130 + ([...who].reduce((n, c) => (n * 31 + c.charCodeAt(0)) >>> 0, 7) % 140)];

/** A button's face, in the menu's own shapes: its words fit whatever its size is. */
function plate(
  words: string,
  under: string,
  w: number,
  h: number,
  kind: "main" | "plain" | "danger",
  bare = false,
): string {
  const [rim, edge, fill, low, shine] = {
    main: ["#fbb2ff", "#621684", "#a736c9", "#7a1f9c", "#f7b8ff"],
    plain: ["#8a7bb8", "#251a45", "#2b2050", "#1e1539", "#b9abe6"],
    danger: ["#ff9a8c", "#5c1212", "#a42a26", "#761a1a", "#ffb9ac"],
  }[kind] as [string, string, string, string, string];
  const c = Math.round(Math.min(10, h * 0.1));
  let out =
    path(cut(w, h, c, 0, 6), "#05030c") + path(cut(w, h, c), "#0e0920") + path(cut(w - 6, h - 6, c, 3, 3), edge);
  out += path(cut(w - 12, h - 16, c - 1, 6, 5), fill) + rect(6 + c / 2, h * 0.56, w - 12 - c, h * 0.44 - 13, low, 0.75);
  out += outline(cut(w - 8, h - 9, c, 4, 4), rim, kind === "main" ? 3 : 2);
  out += rect(c + 6, 7, w - 2 * c - 12, kind === "main" ? 4 : 2, "#fff", kind === "main" ? 0.4 : 0.16);
  out += rect(c + 6, h - 13, w - 2 * c - 12, 2, shine, 0.4);
  const arrow = kind === "main" && w > 360 && !bare;
  const room = w - 44 - (arrow || bare ? 96 : 0);
  const big = Math.min(under ? h * 0.33 : h * 0.34, (room / Math.max(1, wide(words, 7))) * 7);
  out += text(words, w / 2, under ? h * 0.38 : h * 0.48, big, "#fff", "middle", 1, room);
  if (under) {
    const small = Math.min(h * 0.15, (room / Math.max(1, wide(under, 7))) * 7);
    out += text(under, w / 2, h * 0.7, small, kind === "main" ? "#ffe0a3" : "#d3dbe4", "middle", 1, room);
  }
  if (arrow)
    out +=
      group(sc(w - 40, h * 0.47, h / 150), path("M-9 -20H-3V-14H3V-8H9V-2H15V4H9V10H3V16H-3V22H-9Z", "#ffe0a3")) +
      star(44, h * 0.47, h / 95, "#ffe0a3");
  return out + outline(cut(w + 6, h + 6, c, -3, -3), "#fff", 3, 'class="rim"');
}

/**
 * The mission's page side: the loading screen (from the journey click: the places cycling every
 * 8 s with a 1.3 s crossfade, the game's real loading stage, Before Dawn playing, Retry and Back if
 * the world didn't open), and the HUD over the game, in the menu's pixel style.
 */
/** What the game's storage worker reports (BrowserStore: `window.incariStorage`). */
interface StorageStatus {
  kind: string;
  saving: boolean;
  lastOk: boolean;
  failed: number;
  pending: number;
}
interface IncariStorage {
  read(path: string): Promise<string | null>;
  list(path: string): Promise<string[]>;
  pending(): number;
  status?(): StorageStatus;
}

const SAVE_CSS = `
#u-save{position:fixed;left:50%;top:14px;transform:translateX(-50%);z-index:60;display:flex;gap:10px;align-items:center;
 max-width:min(94vw,760px);padding:10px 12px 10px 16px;background:#2a0d18f2;border:2px solid #ff857b;color:#fff;
 font:600 14px/1.35 monospace;box-shadow:0 6px 0 #0008}
#u-save[hidden]{display:none}
#u-save span{flex:1}
#u-save button{font:700 13px monospace;color:#fff;background:#4a1626;border:2px solid #ff857b;padding:6px 10px;cursor:pointer}
#u-save button:hover,#u-save button:focus-visible{background:#6a2236;outline:none}
`;

/**
 * Playtest-Update section 1: a save that didn't happen is never hidden. The game's storage worker
 * says where files go and whether the last change was kept; the page's own settings say whether
 * the browser kept them. Until both are kept, a bar stays at the top of the screen: "Changes not
 * saved", with Retry and Export (and Import where this launch can't keep anything at all).
 */
function installSaveGuard(page: Window): { pageFailed(): void } {
  const document = page.document;
  const style = document.createElement("style");
  style.textContent = SAVE_CSS;
  document.head.append(style);
  const bar = document.createElement("div");
  bar.id = "u-save";
  bar.hidden = true;
  bar.setAttribute("role", "alert");
  bar.innerHTML =
    '<span></span><button type="button" data-save="retry">Retry</button>' +
    '<button type="button" data-save="export">Export</button>' +
    '<button type="button" data-save="import" hidden>Import</button>' +
    '<input type="file" accept=".json,application/json" hidden>';
  document.body.append(bar);
  const label = bar.querySelector("span") ?? document.createElement("span");
  const importButton = bar.querySelector<HTMLButtonElement>('[data-save="import"]') ?? document.createElement("button");
  const picker = bar.querySelector("input") ?? document.createElement("input");
  let pageBroken = false;
  let quietUntil = 0;
  const storage = (): IncariStorage | undefined => (page as Window & { incariStorage?: IncariStorage }).incariStorage;

  /** The page's settings, written again: true when the browser takes them. */
  function pageWritable(): boolean {
    try {
      const probe = "unstable.probe";
      page.localStorage.setItem(probe, String(Date.now()));
      page.localStorage.removeItem(probe);
      return true;
    } catch (error) {
      console.warn("[Unstable] The browser won't keep the menu's settings:", error);
      return false;
    }
  }

  function check(): void {
    const status = storage()?.status?.();
    let message = "";
    let offerImport = false;
    if (status && !status.saving && status.kind === "memory") {
      message =
        "This launch can't save: the browser gives this page no storage. Export a backup to keep your settings.";
      offerImport = true;
    } else if (status && !status.saving) {
      message = "Changes not saved: the game is open in another tab, which keeps the files. Close it, then Retry.";
    } else if (status && (!status.lastOk || status.failed > 0)) {
      message = "Changes not saved: the browser refused the last save. Your changes are kept here until it works.";
    } else if (pageBroken) {
      message = "Changes not saved: the browser won't keep the menu's settings. Export a backup to keep them.";
      offerImport = true;
    }
    if (Date.now() < quietUntil && message && !bar.hidden) return;
    label.textContent = message;
    importButton.hidden = !offerImport;
    if (bar.hidden !== !message) {
      bar.hidden = !message;
      if (message) console.warn("[Unstable] " + message);
      else console.log("[Unstable] Saving works");
    }
  }

  async function exportBackup(): Promise<void> {
    const backup: { version: 1; page: Record<string, string>; files: Record<string, string> } = {
      version: 1,
      page: {},
      files: {},
    };
    try {
      for (let i = 0; i < page.localStorage.length; i++) {
        const key = page.localStorage.key(i);
        if (key?.startsWith("unstable.") && key !== "unstable.pendingImport")
          backup.page[key] = page.localStorage.getItem(key) ?? "";
      }
    } catch (error) {
      console.warn("[Unstable] Export: the menu's settings couldn't be read:", error);
    }
    const files = storage();
    if (files) {
      for (const path of ["/incari/game/options.txt"]) {
        const text = await files.read(path);
        if (text !== null) backup.files[path] = text;
      }
    }
    const link = document.createElement("a");
    link.href = URL.createObjectURL(new Blob([JSON.stringify(backup)], { type: "application/json" }));
    link.download = "unstable-settings-backup.json";
    link.click();
    setTimeout(() => URL.revokeObjectURL(link.href), 10000);
  }

  async function importBackup(file: File): Promise<void> {
    try {
      const backup = JSON.parse(await file.text()) as {
        version?: number;
        page?: Record<string, string>;
        files?: Record<string, string>;
      };
      if (backup.version !== 1) throw new Error("not an Unstable settings backup");
      for (const [key, value] of Object.entries(backup.page ?? {}))
        if (key.startsWith("unstable.")) page.localStorage.setItem(key, value);
      // The game's files go in as it starts, before it reads its options (WebMain.applyImport).
      page.localStorage.setItem("unstable.pendingImport", JSON.stringify(backup.files ?? {}));
      page.location.reload();
    } catch (error) {
      label.textContent = "That backup couldn't be read: " + String(error);
      console.warn("[Unstable] Import failed:", error);
    }
  }

  bar.addEventListener("click", (e) => {
    const act = (e.target as HTMLElement).dataset.save;
    if (act === "retry") {
      pageBroken = !pageWritable();
      const status = storage()?.status?.();
      if (status && !status.saving && status.kind !== "memory") page.location.reload();
      label.textContent = "Trying again\u2026";
      quietUntil = Date.now() + 6000;
    } else if (act === "export") {
      void exportBackup();
    } else if (act === "import") {
      picker.click();
    }
  });
  picker.addEventListener("change", () => {
    const file = picker.files?.[0];
    if (file) void importBackup(file);
    picker.value = "";
  });
  page.setInterval(check, 1000);
  return {
    pageFailed(): void {
      pageBroken = true;
      check();
    },
  };
}

function installMission(
  page: Window,
  picture: (name: string) => Promise<string>,
  muted: () => boolean,
  retry: () => void,
  act: (action: string) => void,
) {
  const document = page.document;
  const style = document.createElement("style");
  style.textContent = MISSION_CSS;
  document.head.append(style);
  const load = document.createElement("div");
  load.id = "u-load";
  load.hidden = true;
  load.innerHTML =
    '<img alt=""><img alt=""><div class="shade"></div><svg xmlns="http://www.w3.org/2000/svg"></svg><div class="bar"><i></i></div><div class="buttons" hidden><button data-load="retry">Retry</button><button data-load="back">Back</button></div>';
  document.body.append(load);
  const hud = document.createElement("div");
  hud.id = "u-hud";
  hud.hidden = true;
  hud.innerHTML = '<svg xmlns="http://www.w3.org/2000/svg"></svg>';
  document.body.append(hud);
  const loadSvg = load.querySelector("svg") ?? document.createElementNS("http://www.w3.org/2000/svg", "svg");
  const hudSvg = hud.querySelector("svg") ?? document.createElementNS("http://www.w3.org/2000/svg", "svg");
  const frames = [...load.querySelectorAll("img")];
  const buttons = load.querySelector<HTMLElement>(".buttons") ?? document.createElement("div");
  const still = page.matchMedia("(prefers-reduced-motion: reduce)").matches;

  let loading = false;
  let slide = 0;
  let slideTimer = 0;
  let stage = "Preparing the world";
  let place = "";
  let lastHud = "";
  let drawnFor = "";
  // The mission last played, so the loading screen names the right one.
  let seen = 1;
  try {
    seen = Number(localStorage.getItem("unstable.mission") ?? "1") || 1;
  } catch {
    // No storage: Mission 01's name.
  }

  // Music: Before Dawn over the loading screen, the vault cue over the fight. Both follow the
  // game's master and music levels and the menu's sound switch.
  const tracks: Record<string, HTMLAudioElement | null> = { dawn: null, combat: null };
  const audio = (name: string, file: string): HTMLAudioElement => {
    let found = tracks[name];
    if (!found) {
      found = new Audio();
      found.loop = true;
      found.preload = "auto";
      void picture(file).then((url) => {
        if (found) found.src = url;
      });
      tracks[name] = found;
    }
    return found;
  };
  const fades = new Map<HTMLAudioElement, number>();
  function fade(el: HTMLAudioElement, to: number, ms: number, stop = false): void {
    page.clearInterval(fades.get(el));
    const from = el.volume,
      t0 = performance.now();
    if (to > 0 && el.paused) void el.play().catch(() => {});
    fades.set(
      el,
      page.setInterval(() => {
        const k = Math.min(1, (performance.now() - t0) / Math.max(1, ms));
        el.volume = Math.max(0, Math.min(1, from + (to - from) * k));
        if (k >= 1) {
          page.clearInterval(fades.get(el));
          if (stop) {
            el.pause();
            el.currentTime = 0;
          }
        }
      }, 30),
    );
  }

  function nextSlide(): void {
    const [file, name] = POIS[slide % POIS.length] ?? POIS[0] ?? ["", ""];
    const el = frames[slide % 2],
      old = frames[1 - (slide % 2)];
    slide++;
    if (el && old) {
      void picture(file).then(async (url) => {
        const previous = el.src;
        el.src = url;
        await el.decode().catch(() => {});
        if (previous.startsWith("blob:")) URL.revokeObjectURL(previous);
        if (!still)
          el.animate([{ transform: "scale(1.03) translateX(-0.8%)" }, { transform: "scale(1.095) translateX(1.2%)" }], {
            duration: 9800,
            fill: "forwards",
          });
        el.style.opacity = "1";
        old.style.opacity = "0";
        place = name;
        drawLoad();
      });
    }
    slideTimer = page.setTimeout(nextSlide, 8000);
  }
  function drawLoad(): void {
    const W = page.innerWidth,
      H = page.innerHeight,
      k = Math.min(W / 1440, H / 810);
    const small = Math.max(12, 15 * k);
    let s = text("MISSION 0" + seen, W * 0.06, H * 0.64, small, "#ffdd97", "left", 3);
    s += text(MISSIONS[seen - 1] ?? "", W * 0.06, H * 0.71, Math.max(26, 64 * k), "#fff", "left", 1, W * 0.88);
    s += text(stage.toUpperCase(), W * 0.06, H * 0.88, Math.max(10, 13 * k), "#afd7d0", "left", 3, W * 0.5);
    const across = Math.min(W * 0.34, wide(place, small));
    s += label(place, W * 0.94 - across, H * 0.88, small, across + 1, "#fff");
    loadSvg.setAttribute("viewBox", "0 0 " + W + " " + H);
    loadSvg.innerHTML = s;
  }

  function hideLoad(): void {
    if (!loading) return;
    loading = false;
    page.clearTimeout(slideTimer);
    const dawn = tracks.dawn;
    if (dawn) fade(dawn, 0, 700, true);
    load.classList.add("done");
    load.animate([{ opacity: 1 }, { opacity: 0 }], { duration: still ? 1 : 600 }).finished.then(
      () => {
        load.hidden = true;
        load.classList.remove("done");
        for (const f of frames) {
          if (f.src.startsWith("blob:")) URL.revokeObjectURL(f.src);
          f.removeAttribute("src");
          f.style.opacity = "0";
        }
      },
      () => {},
    );
  }

  load.addEventListener("click", (e) => {
    const which = (e.target as HTMLElement).dataset.load;
    if (which === "retry") {
      buttons.hidden = true;
      retry();
    } else if (which === "back") {
      buttons.hidden = true;
      hideLoad();
    }
  });

  // The HUD's layers, each written only when it has changed: the marker moves every frame, the panels don't.
  const layers: Record<string, { node: SVGGElement; had: string }> = {};
  for (const name of ["back", "panels", "pointer", "marker", "front"]) {
    const node = document.createElementNS("http://www.w3.org/2000/svg", "g");
    hudSvg.append(node);
    layers[name] = { node, had: "" };
  }
  function put(name: string, markup: string): void {
    const layer = layers[name];
    if (!layer || layer.had === markup) return;
    layer.had = markup;
    layer.node.innerHTML = markup;
  }

  // Someone's talking: their words come out a letter at a time, with a quiet mumble in their own voice.
  let typing = false;
  let typed = { key: "", at: 0, shown: 0 };
  let lastBlip = 0;
  function blip(who: string): void {
    const now = performance.now();
    if (now - lastBlip < 62 || muted() || mumble <= 0) return;
    lastBlip = now;
    prepare();
    if (!ctx) return;
    if (ctx.state !== "running") {
      void ctx.resume();
      return;
    }
    const t = ctx.currentTime,
      low = voice(who)[1] * (0.9 + Math.random() * 0.24);
    const cord = ctx.createOscillator(),
      mouth = ctx.createBiquadFilter(),
      g = ctx.createGain();
    cord.type = "sawtooth";
    cord.frequency.setValueAtTime(low * 1.06, t);
    cord.frequency.exponentialRampToValueAtTime(low * 0.92, t + 0.06);
    // A vowel or another: where the mouth rings.
    mouth.type = "bandpass";
    mouth.frequency.value = [420, 620, 840, 1080][Math.floor(Math.random() * 4)] ?? 620;
    mouth.Q.value = 2.6;
    g.gain.setValueAtTime(0.0001, t);
    g.gain.exponentialRampToValueAtTime(0.085 * mumble, t + 0.012);
    g.gain.exponentialRampToValueAtTime(0.0001, t + 0.075);
    cord.connect(mouth).connect(g).connect(ctx.destination);
    cord.start(t);
    cord.stop(t + 0.09);
    cord.onended = () => g.disconnect();
  }

  function drawHud(h: Hud): void {
    const W = page.innerWidth,
      H = page.innerHeight,
      k = Math.max(0.72, Math.min(W / 1440, H / 810)),
      edge = Math.max(10, 24 * k),
      most = W - edge * 2;
    hudSvg.setAttribute("viewBox", "0 0 " + W + " " + H);
    if (h.music) mumble = Math.max(0, Math.min(1, h.music.sfx));
    const panel = (x: number, y: number, w: number, hh: number, rim: string, fill = "#0d1018e6"): string =>
      path(cut(w, hh, 6, x, y + 3), "#05060b") +
      path(cut(w, hh, 6, x, y), fill) +
      outline(cut(w - 6, hh - 6, 4, x + 3, y + 3), rim, 2);
    const glyph = (name: string, color: string, x: number, y: number, size: number): string => {
      const [light, dark] = HUD_COLORS[color] ?? ["#fff", "#000"];
      return group(
        sc(x - size / 2, y - size / 2, size / 16),
        path(HUD_ICONS[name] ?? "", dark, 'transform="translate(1 1)" fill-rule="evenodd"') +
          path(HUD_ICONS[name] ?? "", light, 'fill-rule="evenodd"'),
      );
    };
    /** Lines of words in a panel of their own size, centred on {@code cx}: never wider than the window. */
    const box = (
      words: string,
      cx: number,
      y: number,
      size: number,
      rim: string,
      limit = most,
    ): { markup: string; h: number; w: number } => {
      const pad = 18 * k,
        lines = wrap(words, size, limit - pad * 2),
        w = Math.max(...lines.map((l) => wide(l, size))) + pad * 2,
        lead = size * 1.5,
        hh = lines.length * lead + 16 * k;
      let out = panel(cx - w / 2, y, w, hh, rim);
      lines.forEach((l, i) => (out += label(l, cx, y + 8 * k + (i + 0.5) * lead, size, w - pad, "#fff", "middle")));
      return { markup: out, h: hh, w };
    };
    /** Someone's words in a box at the bottom, their name on its edge. */
    const caption = (bottom: number): { markup: string; top: number } => {
      const who = h.speaker ?? "",
        whole = h.whole ?? h.caption ?? "",
        size = Math.max(12.5, 18 * k),
        pad = 26 * k,
        [colour] = voice(who);
      const lines = wrap(whole, size, Math.min(most, 860 * k) - pad * 2);
      const name = who.toUpperCase(),
        nameSize = Math.max(10.5, 13 * k),
        nameW = wide(name, nameSize, 2) + 26 * k,
        lead = size * 1.62;
      const w = Math.max(...lines.map((l) => wide(l, size)), nameW + 20 * k, 220 * k) + pad * 2,
        hh = lines.length * lead + 40 * k,
        y = bottom - hh,
        x = W / 2 - w / 2;
      let left = h.whole === undefined ? typed.shown : (h.caption ?? "").length;
      let out = panel(x, y, w, hh, colour, "#0b0d16f0");
      out += path(cut(nameW, 26 * k, 4, x + 18 * k, y - 13 * k), "#05060b");
      out += path(cut(nameW - 4 * k, 22 * k, 4, x + 20 * k, y - 11 * k), colour);
      out += group("", text(name, x + 18 * k + nameW / 2, y, nameSize, "#14101f", "middle", 2, nameW - 14 * k));
      lines.forEach((l, i) => {
        const part = l.slice(0, Math.max(0, left));
        left -= l.length + 1;
        if (part) out += label(part, x + pad, y + 22 * k + (i + 0.5) * lead, size, w - pad * 2 + 1, "#fff");
      });
      return { markup: out, top: y - 14 * k };
    };

    // How much of it is said by now.
    const words = h.whole ?? h.caption ?? "";
    const key = words ? (h.speaker ?? "") + "|" + words : "";
    if (key !== typed.key) typed = { key, at: performance.now(), shown: 0 };
    if (words) {
      const said =
        h.whole !== undefined
          ? (h.caption ?? "").length
          : still
            ? words.length
            : Math.min(words.length, Math.floor((performance.now() - typed.at) / 27));
      if (said > typed.shown && /[^ .,!?]/.test(words.slice(typed.shown, said))) blip(h.speaker ?? "");
      typed.shown = said;
    }
    typing = !!words && h.whole === undefined && typed.shown < words.length;

    // Along the top: the goal at the left, the pointer in the middle, a clock at the right. Where the
    // window's too narrow for them side by side, they go under one another.
    let s = "";
    let under = 22 * k,
      right = 0;
    const size = Math.max(12, 16 * k);
    if (h.objective && !h.cine) {
      const o = h.objective,
        [light] = HUD_COLORS[o.color] ?? ["#fff"];
      const lines = wrap(o.text, size, Math.min(most, W < 760 ? most : W * 0.36) - 66 * k);
      const w = Math.max(...lines.map((l) => wide(l, size))) + 66 * k,
        lead = size * 1.45,
        hh = Math.max(46 * k, lines.length * lead + 20 * k);
      s += panel(edge, under, w, hh, light);
      s += glyph(o.icon, o.color, edge + 26 * k, under + hh / 2, 20 * k);
      lines.forEach(
        (l, i) =>
          (s += label(l, edge + 46 * k, under + hh / 2 + (i - (lines.length - 1) / 2) * lead, size, w - 54 * k)),
      );
      right = edge + w;
      under += hh + 10 * k;
    }
    const m = h.cine ? undefined : h.marker;
    let point = "",
      pointerRight = 0,
      pointerUnder = 22 * k;
    if (m) {
      const [glow] = HUD_COLORS[m.color] ?? ["#fff"];
      const beat = still ? 0 : Math.sin(performance.now() / 260);
      const name = (m.name ? m.name + "  " : "") + m.dist + " m";
      const pw = Math.min(most, wide(name, size) + 70 * k),
        apart = W / 2 - pw / 2 > right + 12 * k,
        px = apart ? W / 2 - pw / 2 : edge,
        py = apart ? 22 * k : under;
      point += panel(px, py, pw, 46 * k, glow);
      point += group(
        "translate(" +
          (px + 28 * k).toFixed(1) +
          " " +
          (py + 23 * k).toFixed(1) +
          ") rotate(" +
          (m.turn ?? 0) +
          ") scale(" +
          (k * (m.fresh ? 1.12 + beat * 0.12 : 1)).toFixed(3) +
          ")",
        path("M0 -15L11 11L0 5L-11 11Z", glow, 'stroke="#05060b" stroke-width="2"'),
      );
      point += label(name, px + 50 * k, py + 23 * k, size, pw - 58 * k);
      pointerRight = px + pw;
      pointerUnder = py + 56 * k;
      if (!apart) under = pointerUnder;
    }
    // The quest slot: the red book, kept outside the hotbar, under the objective.
    if (h.quest && !h.cine) {
      s += panel(edge, under, 46 * k, 46 * k, "#ff857b");
      s += glyph("book", "red", edge + 23 * k, under + 23 * k, 22 * k);
    }
    let clockUnder = 0;
    const clock = h.clock ?? h.timer;
    if ((clock || h.count) && !h.cine) {
      // A replay against the clock; or how long to hold out, and how many are down.
      const head = clock ?? h.count ?? "",
        foot = h.clock ? (h.clockBest ?? "") : clock ? (h.count ?? "") : "";
      const a = Math.max(15, (h.timer ? 28 : 22) * k),
        b = Math.max(10.5, 13 * k);
      const w = Math.max(wide(head, a), wide(foot, b)) + 40 * k,
        hh = a * 1.35 + (foot ? b * 1.7 : 0) + 18 * k,
        x = W - edge - w,
        y = x > Math.max(right, pointerRight) + 10 * k ? 22 * k : Math.max(under, pointerUnder);
      clockUnder = y + hh + 10 * k;
      s += panel(x, y, w, hh, h.timer ? "#ffd479" : "#8ff3ea");
      s += label(head, x + w / 2, y + 9 * k + a * 0.68, a, w - 20 * k, "#fff", "middle");
      if (foot) s += label(foot, x + w / 2, y + 9 * k + a * 1.35 + b * 0.8, b, w - 16 * k, "#8ff3ea", "middle");
    }
    const toastTop = Math.max(H * 0.17, under, pointerUnder, W < 760 ? clockUnder : 0);
    if (h.toast && !h.cine)
      s += box(h.toast, W / 2, toastTop, Math.max(12, 15 * k), "#ffd479", Math.min(most, 760 * k)).markup;
    put("panels", s);
    put("pointer", point);

    s = "";
    if (m) {
      const now = performance.now(),
        beat = still ? 0 : Math.sin(now / 260);
      const x = m.x * W,
        y = m.y * H + (m.edge ? 0 : beat * 3 * k);
      const [glow] = HUD_COLORS[m.color] ?? ["#fff"];
      if (m.fresh && !m.edge && !still) {
        // Just won the gate: rings go out from the marker.
        const t = (now % 1100) / 1100;
        s +=
          '<circle cx="' +
          x +
          '" cy="' +
          y +
          '" r="' +
          (18 + t * 46) * k +
          '" fill="none" stroke="' +
          glow +
          '" stroke-width="' +
          3 * k +
          '" opacity="' +
          (1 - t) +
          '"/>';
      }
      if (m.edge) {
        s += group(
          "translate(" + x + " " + y + ") rotate(" + (m.angle ?? 0) + ")",
          path("M22 0L-13 -17L-5 0L-13 17Z", glow, 'stroke="#05060b" stroke-width="2"'),
        );
      } else {
        s += glyph(m.icon, m.color, x, y, 38 * k);
        s += text(m.dist + " m", x, y + 34 * k, 15 * k, "#fff");
      }
    }
    put("marker", s);

    // Behind the words: the dark of a scene, and what covers the picture.
    s = "";
    if (h.downed) s += rect(0, 0, W, H, "#3a0610", 0.35);
    if (h.cine) {
      if (h.fade) s += rect(0, 0, W, H, "#000", Math.min(1, h.fade));
      s += rect(0, 0, W, H * 0.085, "#000", 0.9) + rect(0, H * 0.915, W, H * 0.085, "#000", 0.9);
    }
    put("back", s);

    s = "";
    if (h.downed) {
      // The result card: down, and back to the checkpoint.
      const w = Math.min(most, 420 * k);
      s += panel(W / 2 - w / 2, H * 0.36, w, 110 * k, "#ff857b", "#14060be8");
      s += text("DOWN", W / 2, H * 0.36 + 44 * k, 36 * k, "#ff857b", "middle", 2);
      s += label("Retrying from the checkpoint", W / 2, H * 0.36 + 82 * k, 15 * k, w - 30 * k, "#fff", "middle");
    }
    if (h.wait && h.mission) {
      // The dark before a mission's first picture: its name.
      s += text("MISSION 0" + h.mission, W / 2, H * 0.42, Math.max(12, 16 * k), "#ffdd97", "middle", 4, most);
      s += text(MISSIONS[h.mission - 1] ?? "", W / 2, H * 0.5, Math.max(24, 56 * k), "#fff", "middle", 1, most);
      s += rect(W / 2 - 90 * k, H * 0.5 + 48 * k, 180 * k, 3 * k, "#ffd479", 0.8);
    }
    // The words sit over the hotbar in play, and over the black in a scene.
    let floor = h.cine ? H * 0.895 : H * 0.745;
    if (h.caption !== undefined && words) {
      const said = caption(floor);
      s += said.markup;
      floor = said.top - 10 * k;
    }
    if (h.prompt && !h.cine) {
      const y = Math.min(floor, H * 0.72);
      const it = box(h.prompt, W / 2, 0, Math.max(12, 15 * k), "#ffd479", Math.min(most, 760 * k));
      s += group("translate(0 " + (y - it.h).toFixed(1) + ")", it.markup);
    }
    if (h.cine) {
      const small = Math.max(11, 14 * k),
        y = H * 0.9575;
      if (h.hint) s += label(h.hint, W - edge - wide(h.hint, small), y, small, most, "#d3dbe4");
      if (h.skip) {
        // Bottom right: the hint and a ring that fills while the key is held (750 ms skips).
        const r = Math.min(13 * k, H * 0.03),
          rx = W - edge - r,
          p = Math.max(0, Math.min(1, h.skipHold ?? 0));
        const ring = (colour: string, extra: string): string =>
          '<circle cx="' +
          rx +
          '" cy="' +
          y +
          '" r="' +
          r +
          '" fill="none" stroke="' +
          colour +
          '" stroke-width="' +
          3 * k +
          '"' +
          extra +
          "/>";
        s += label(h.skip, rx - r - 10 * k - wide(h.skip, small), y, small, most, "#d3dbe4");
        s += ring("#ffffff33", "");
        if (p > 0)
          s += ring(
            "#ffd479",
            ' stroke-dasharray="' +
              2 * Math.PI * r * p +
              " " +
              2 * Math.PI * r +
              '" transform="rotate(-90 ' +
              rx +
              " " +
              y +
              ')"',
          );
      }
    }
    if (h.title && !h.wait) {
      const big = Math.max(20, 40 * k);
      s += text(h.title, W / 2, H * 0.3, big, "#fff", "middle", 2, most);
      s += rect(W / 2 - 150 * k, H * 0.3 + big * 0.85, 300 * k, 3 * k, "#ffd479", 0.8);
    }
    if (h.doc && !h.cine) {
      // A document, read without pausing: a card at the right.
      const w = Math.min(most, Math.max(W * 0.3, 420 * k)),
        a = Math.max(12, 14 * k),
        lead = a * 1.6;
      const lines = wrap(h.doc.text, a, w - 44 * k),
        head = wrap(h.doc.title.toUpperCase(), a, w - 60 * k);
      const hh = (head.length + lines.length) * lead + 44 * k,
        x = W - w - edge,
        y = Math.max(edge, Math.min(H * 0.24, H * 0.72 - hh));
      s += panel(x, y, w, hh, "#e8d7a8", "#1a160ee8");
      head.forEach(
        (l, i) => (s += text(l, x + 22 * k, y + 16 * k + (i + 0.5) * lead, a, "#ffd479", "left", 1, w - 40 * k)),
      );
      lines.forEach(
        (l, i) =>
          (s += label(l, x + 22 * k, y + 28 * k + (head.length + i + 0.5) * lead, a, w - 40 * k, "#fff", "left")),
      );
    }
    if (h.grace !== undefined && !h.cine)
      s += text(String(Math.max(1, h.grace)), W / 2, H * 0.32, 64 * k, "#ff6a52", "middle", 2);
    if (h.parry) s += text("PERFECT PARRY", W / 2, H * 0.62, 22 * k, "#ffd479", "middle", 3, most);
    const p = h.passed;
    if (p && !p.next) {
      // Done, and the last words said over the place itself; the card comes after them.
      const big = Math.max(26, 58 * k);
      s += text(p.title, W / 2, H * 0.24, big, "#ffd479", "middle", 2, most);
      s += text(p.name, W / 2, H * 0.24 + big * 0.95, Math.max(13, 22 * k), "#fff", "middle", 1, most);
      s += rect(W / 2 - 130 * k, H * 0.24 + big * 1.4, 260 * k, 3 * k, "#ffd479", 0.8);
    }
    put("front", s);
    drawCard(p?.next ? p : undefined);
    drawPause(h.pause);
  }

  // Last Crossing (tools/mission/score.mjs): four stems on one clock, only their gains change.
  const STEMS = ["road", "suspicion", "ambush", "danger", "delivered", "parry"];
  const LEVELS: Record<string, number[]> = {
    road: [1, 0, 0, 0],
    gate: [0.95, 0.92, 0.38, 0],
    warning: [0.85, 1, 0.15, 0],
    fight: [0.9, 1, 1, 0],
    danger: [0.85, 0.95, 0.98, 1],
    escape: [1, 0.56, 0, 0],
    silent: [0, 0, 0, 0],
  };
  let ctx: AudioContext | null = null;
  let buffers: AudioBuffer[] | null = null;
  let preparing = false;
  let busMusic: GainNode | null = null;
  let busSfx: GainNode | null = null;
  let loops: { s: AudioBufferSourceNode; g: GainNode }[] = [];
  let mixMode = "";
  let epoch = -1;
  /** How loud people talk: the game's own sound level. */
  let mumble = 0.5;
  let parries = -1;
  let deliveredDone = false;
  function prepare(): void {
    if (preparing || typeof AudioContext === "undefined") return;
    preparing = true;
    ctx = new AudioContext();
    busMusic = ctx.createGain();
    busSfx = ctx.createGain();
    busMusic.connect(ctx.destination);
    busSfx.connect(ctx.destination);
    const audio = ctx;
    void Promise.all(
      STEMS.map(async (n) =>
        audio.decodeAudioData(await (await page.fetch("unstable/mission/Last-Crossing-" + n + ".ogg")).arrayBuffer()),
      ),
    ).then(
      (b) => {
        buffers = b;
      },
      (e: unknown) => console.warn("[Unstable] Last Crossing couldn't load:", e),
    );
  }
  function stopScore(): void {
    for (const { s: src, g } of loops) {
      try {
        src.stop();
      } catch {
        // already stopped
      }
      src.disconnect();
      g.disconnect();
    }
    loops = [];
    mixMode = "";
  }
  function oneShot(i: number, out: GainNode | null): void {
    const b = buffers?.[i];
    if (!ctx || !b || !out) return;
    const src = ctx.createBufferSource();
    src.buffer = b;
    src.connect(out);
    src.onended = () => src.disconnect();
    src.start();
  }
  function setMix(next: string, d = 0.45): void {
    const levels = LEVELS[next];
    if (!ctx || !loops.length || next === mixMode || !levels) return;
    mixMode = next;
    const now = ctx.currentTime;
    loops.forEach(({ g }, i) => g.gain.setTargetAtTime(levels[i] ?? 0, now, Math.max(0.005, d / 4)));
  }
  battleMusic((path) => page.fetch(path));
  easePicture(page, () => ["unstable", "u-load"].every((id) => page.document.getElementById(id)?.hidden ?? true));
  function music(m: Hud["music"]): void {
    if (!m) {
      stopScore();
      playSongs(undefined, 0);
      return;
    }
    const off = muted();
    // The player's own songs in the last fight, and the score everywhere else (and there, without any).
    const own = playSongs(m, off ? 0 : Math.max(0, Math.min(1, m.volume)));
    prepare();
    if (!ctx || !busMusic || !busSfx) return;
    busMusic.gain.value = off ? 0 : Math.max(0, Math.min(1, m.volume)) * (m.duck ? 0.4 : 1);
    busSfx.gain.value = off ? 0 : Math.max(0, Math.min(1, m.sfx));
    if (m.paused) {
      if (ctx.state === "running") void ctx.suspend();
      return;
    }
    if (ctx.state !== "running") void ctx.resume();
    if (!buffers) return;
    if (m.epoch !== epoch) {
      // A retry or a new world: the old sources stop.
      epoch = m.epoch;
      stopScore();
      deliveredDone = false;
    }
    if (parries < 0) parries = m.parry;
    if (m.parry > parries) {
      parries = m.parry;
      oneShot(5, busSfx);
    }
    if (m.mode === "delivered") {
      if (!deliveredDone && loops.length) {
        deliveredDone = true;
        setMix("silent", 0.35);
        oneShot(4, busMusic);
      }
      return;
    }
    if (!m.mode || own) {
      if (loops.length) setMix("silent", 1.2);
      return;
    }
    if (!loops.length) {
      const t = ctx.currentTime + 0.055;
      const audio = ctx,
        out = busMusic;
      loops = buffers.slice(0, 4).map((buffer) => {
        const src = audio.createBufferSource(),
          g = audio.createGain();
        g.gain.value = 0;
        src.buffer = buffer;
        src.loop = true;
        src.connect(g);
        g.connect(out);
        src.start(t);
        return { s: src, g };
      });
    }
    setMix(m.mode);
  }

  // The end of a mission: what was done, and the way on. One picture's worth of card, scaled as a
  // whole to whatever window it's in, so nothing ever runs out of its box.
  const next = document.createElement("div");
  next.id = "u-next";
  next.hidden = true;
  next.innerHTML = '<img alt=""><div class="shade"></div><svg xmlns="http://www.w3.org/2000/svg"></svg>';
  document.body.append(next);
  const nextArt = next.querySelector("img") ?? document.createElement("img");
  const nextSvg = next.querySelector("svg") ?? document.createElementNS("http://www.w3.org/2000/svg", "svg");
  let shownCard = "";
  let artFor = "";
  function drawCard(p: Hud["passed"]): void {
    if (!p) {
      if (shownCard) {
        shownCard = "";
        next.hidden = true;
        nextSvg.innerHTML = "";
        next.querySelectorAll("button").forEach((b) => b.remove());
        nextArt.style.opacity = "0";
      }
      return;
    }
    const W = page.innerWidth,
      H = page.innerHeight;
    const wanted = JSON.stringify([p.title, p.name, p.lines, p.next, p.buttons, p.big, W, H]);
    if (wanted === shownCard) return;
    const arriving = !shownCard;
    shownCard = wanted;
    next.hidden = false;
    const art = MISSION_PLACES[(p.big?.mission ?? 4) - 1] ?? "spawn";
    if (art !== artFor) {
      artFor = art;
      void picture("unstable/" + art + "-sm.webp").then((url) => {
        if (nextArt.src.startsWith("blob:")) URL.revokeObjectURL(nextArt.src);
        nextArt.src = url;
        nextArt.style.opacity = shownCard ? "0.55" : "0";
      });
    } else nextArt.style.opacity = "0.55";

    const narrow = W / H < 0.95,
      w = narrow ? 520 : 1000,
      mid = w / 2;
    let s = "",
      y = 0;
    const buttons: { action: string; words: string; face: string; x: number; y: number; w: number; h: number }[] = [];
    const add = (
      action: string,
      words: string,
      foot: string,
      x: number,
      bw: number,
      bh: number,
      kind: "main" | "plain",
    ): void => {
      buttons.push({ action, words, face: plate(words, foot, bw, bh, kind), x, y, w: bw, h: bh });
    };
    y += narrow ? 30 : 36;
    for (const line of wrap(p.title, narrow ? 44 : 60, w)) {
      s += text(line, mid, y, narrow ? 44 : 60, "#ffd479", "middle", 2, w);
      y += narrow ? 60 : 74;
    }
    s += text(p.name, mid, y - 6, 24, "#fff", "middle", 1, w);
    y += 24;
    s += rect(mid - 130, y, 260, 3, "#ffd479", 0.75);
    y += 32;
    for (const [line, colour] of p.lines)
      for (const row of wrap(line, 18, w - 30)) {
        s += label(row, mid, y, 18, w, colour, "middle");
        y += 30;
      }
    y += 14;
    if (p.big) {
      const bw = narrow ? w : 820,
        bh = narrow ? 150 : 172;
      add(p.big.action, p.big.label, p.big.under, mid - bw / 2, bw, bh, "main");
      y += bh + 26;
      const mw = narrow ? w * 0.8 : 460;
      const menu = p.buttons.find(([action]) => action === "menu");
      if (menu) {
        add(menu[0], "Back to Main Menu", "", mid - mw / 2, mw, 70, "plain");
        y += 70 + 24;
      }
    }
    const rest = p.big ? p.buttons.filter(([action]) => action !== "menu") : p.buttons;
    const across = p.big ? (narrow ? Math.min(2, rest.length) : Math.min(3, rest.length)) : narrow ? 1 : 2;
    const rh = p.big ? 50 : 68,
      gap = 16;
    const rw = p.big
      ? Math.min(narrow ? 252 : 300, (w - gap * (across - 1)) / Math.max(1, across))
      : (w - gap * (across - 1)) / across;
    rest.forEach(([action, words], i) => {
      const inRow = Math.min(across, rest.length - Math.floor(i / across) * across);
      const x = mid - (inRow * rw + (inRow - 1) * gap) / 2 + (i % across) * (rw + gap);
      add(action, words, "", x, rw, rh, !p.big && i === 0 ? "main" : "plain");
      if (i % across === across - 1 || i === rest.length - 1) y += rh + gap;
    });
    const k = Math.min((W * 0.92) / w, (H * 0.94) / y, Math.max(1.35, H / 700)),
      left = (W - w * k) / 2,
      top = (H - y * k) / 2;
    nextSvg.setAttribute("viewBox", "0 0 " + W + " " + H);
    nextSvg.innerHTML = group(sc(left, top, k), s);
    next.querySelectorAll("button").forEach((b) => b.remove());
    if (p.next)
      for (const b of buttons) {
        const button = document.createElement("button");
        button.type = "button";
        button.dataset.next = b.action;
        button.setAttribute("aria-label", b.words);
        button.style.cssText =
          "left:" +
          (left + b.x * k) +
          "px;top:" +
          (top + b.y * k) +
          "px;width:" +
          b.w * k +
          "px;height:" +
          b.h * k +
          "px";
        button.innerHTML =
          '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ' + b.w + " " + b.h + '">' + b.face + "</svg>";
        next.append(button);
        if (!still)
          button.animate(
            [
              { opacity: 0, translate: "0 16px" },
              { opacity: 1, translate: "0 0" },
            ],
            { duration: 320, easing: "cubic-bezier(.16,.85,.21,1)", fill: "backwards", delay: 60 * buttons.indexOf(b) },
          );
      }
    if (arriving && !still) nextSvg.animate([{ opacity: 0 }, { opacity: 1 }], { duration: 420 });
  }
  next.addEventListener("click", (e) => {
    const which = (e.target as Element).closest<HTMLElement>("[data-next]")?.dataset.next;
    if (!which) return;
    if (which !== "inventory") next.querySelectorAll("button").forEach((b) => b.remove());
    act(which === "menu" ? "leave" : which);
  });

  // Escape in a mission: the campaign's own pause menu, over the stopped game.
  const paused = document.createElement("div");
  paused.id = "u-pause";
  paused.hidden = true;
  paused.setAttribute("role", "dialog");
  paused.setAttribute("aria-label", "Paused");
  paused.innerHTML = '<svg xmlns="http://www.w3.org/2000/svg"></svg><img alt="Unstable SMP">';
  document.body.append(paused);
  const pauseSvg = paused.querySelector("svg") ?? document.createElementNS("http://www.w3.org/2000/svg", "svg");
  const logo = paused.querySelector("img") ?? document.createElement("img");
  picture("unstable/logo.webp")
    .then((url) => (logo.src = url))
    .catch(() => logo.remove());
  let shownPause = "";
  function drawPause(p: Hud["pause"]): void {
    if (!p) {
      if (shownPause) {
        shownPause = "";
        paused.hidden = true;
        pauseSvg.innerHTML = "";
        paused.querySelectorAll("button").forEach((b) => b.remove());
      }
      return;
    }
    const W = page.innerWidth,
      H = page.innerHeight,
      wanted = JSON.stringify([p, W, H]);
    if (wanted === shownPause) return;
    const arriving = !shownPause;
    shownPause = wanted;
    paused.hidden = false;
    // Side by side where there's room for it, one under the other where there isn't: drawn at one size, scaled whole.
    const tall = W / H < 1.2;
    paused.classList.toggle("tall", tall);
    const list: [string, string, string, "main" | "plain" | "danger"][] = [["resume", "Resume", "play", "main"]];
    if (p.missions) list.push(["missions", "Missions", "book", "plain"]);
    list.push(["inventory", "Inventory", "chest", "plain"]);
    list.push(["mods", "Mods", "wrench", "plain"]);
    list.push(["settings", "Settings", "settings", "plain"]);
    list.push(["leave", "Save & Quit", "back", "danger"]);
    const col = 470,
      w = tall ? 520 : 1130,
      big = 92,
      one = 72,
      gap = 16,
      stack = big + (list.length - 1) * (one + gap);
    const goal = wrap(p.goal, 18, 400).slice(0, 4),
      infoH = 128 + goal.length * 26;
    const logoW = tall ? 400 : 520,
      logoH = (logoW * 956) / 3000,
      left = logoH + 20 + infoH;
    const h = tall ? left + 26 + stack : Math.max(left, stack);
    const k = Math.min((W * 0.9) / w, (H * 0.9) / h, Math.max(1.1, H / 760)),
      x0 = (W - w * k) / 2,
      y0 = (H - h * k) / 2;
    const lx = tall ? (w - col) / 2 : 40,
      ly = tall ? 0 : (h - left) / 2,
      bx = tall ? (w - col) / 2 : w - col,
      by = tall ? left + 26 : (h - stack) / 2;
    const middle = lx + (tall ? col : 520) / 2,
      iy = ly + logoH + 20,
      iw = 450,
      ix = middle - iw / 2;
    logo.style.cssText =
      "left:" +
      (x0 + (middle - logoW / 2) * k) +
      "px;top:" +
      (y0 + ly * k) +
      "px;width:" +
      logoW * k +
      "px;height:" +
      logoH * k +
      "px";
    let s =
      path(cut(iw, infoH, 9, ix, iy + 6), "#05030c", 'opacity=".8"') + path(cut(iw, infoH, 9, ix, iy), "#160d2ef0");
    s += outline(cut(iw - 8, infoH - 8, 8, ix + 4, iy + 4), "#8a7bb8", 2);
    s += text("PAUSED", middle, iy + 34, 27, "#fbb2ff", "middle", 3, iw - 40);
    s += label("MISSION 0" + p.mission + "  \u00B7  " + p.level, middle, iy + 68, 15, iw - 40, "#ffd479", "middle");
    s += label(p.name, middle, iy + 94, 19, iw - 40, "#fff", "middle");
    goal.forEach((line, i) => (s += label(line, middle, iy + 126 + i * 26, 17, iw - 40, "#cfc4ee", "middle")));
    pauseSvg.setAttribute("viewBox", "0 0 " + W + " " + H);
    pauseSvg.innerHTML = group(sc(x0, y0, k), s);
    paused.querySelectorAll("button").forEach((b) => b.remove());
    let y = by;
    list.forEach(([action, words, sign, kind], i) => {
      const bh = i ? one : big;
      const button = document.createElement("button");
      button.type = "button";
      button.dataset.pause = action;
      button.setAttribute("aria-label", words);
      button.style.cssText =
        "left:" + (x0 + bx * k) + "px;top:" + (y0 + y * k) + "px;width:" + col * k + "px;height:" + bh * k + "px";
      button.innerHTML =
        '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ' +
        col +
        " " +
        bh +
        '">' +
        plate(words, "", col, bh, kind, true) +
        icon(sign, 46, bh * 0.47, bh * 0.4) +
        "</svg>";
      paused.append(button);
      y += bh + gap;
      if (arriving && !still)
        button.animate(
          [
            { opacity: 0, translate: tall ? "0 14px" : "26px 0" },
            { opacity: 1, translate: "0 0" },
          ],
          { duration: 240, easing: "cubic-bezier(.16,.85,.21,1)", fill: "backwards", delay: 35 * i },
        );
    });
    if (arriving) {
      console.log("[Unstable] Pause menu shown");
      if (!still) paused.animate([{ opacity: 0 }, { opacity: 1 }], { duration: 160 });
    }
  }
  paused.addEventListener("click", (e) => {
    const which = (e.target as Element).closest<HTMLElement>("[data-pause]")?.dataset.pause;
    if (which) act(which === "missions" ? "card" : which === "resume" ? "unpause" : which);
  });
  document.addEventListener("keydown", (e) => {
    if (!shownPause || !["ArrowUp", "ArrowDown", "Enter", " "].includes(e.key)) return;
    const all = [...paused.querySelectorAll<HTMLElement>("button")];
    const at = all.indexOf(document.activeElement as HTMLElement);
    if (e.key.startsWith("Arrow")) {
      const to = at < 0 ? 0 : at + (e.key === "ArrowUp" ? -1 : 1);
      all[(to + all.length) % all.length]?.focus({ preventScroll: true });
      e.preventDefault();
    } else if (at < 0 && e.key === "Enter" && !e.repeat) {
      act("unpause");
      e.preventDefault();
    }
  });

  return {
    /** The journey click: the loading screen, and Before Dawn starts (the click lets it play). */
    loading(): void {
      if (loading) return;
      loading = true;
      buttons.hidden = true;
      stage = "Preparing the world";
      let first = 0;
      try {
        first = Number(localStorage.getItem("unstable.loadingPlace") ?? "0") || 0;
        localStorage.setItem("unstable.loadingPlace", String((first + 1) % POIS.length));
      } catch {
        // No storage: start from the first place.
      }
      slide = first;
      load.hidden = false;
      drawLoad();
      nextSlide();
      const dawn = audio("dawn", "unstable/mission/Before-Dawn.ogg");
      dawn.currentTime = 0;
      dawn.volume = muted() ? 0 : 0.72;
      void dawn.play().catch(() => {});
    },
    /** The campaign starts over: the next loading screen is Mission 01's. */
    forget(): void {
      seen = 1;
    },
    /** The mission the journey button opens, for the loading screen. */
    opens(which: number): void {
      seen = which;
    },
    /** The menu came back while loading: the world didn't open. */
    backAtMenu(): void {
      if (!loading) return;
      stage = "The mission couldn't load";
      drawLoad();
      buttons.hidden = false;
    },
    update(json: string): void {
      // The same words in a window of another shape are drawn anew.
      const shape = page.innerWidth + "x" + page.innerHeight;
      if (json === lastHud && !typing && shape === drawnFor) return;
      drawnFor = shape;
      lastHud = json;
      let h: Hud;
      try {
        h = JSON.parse(json) as Hud;
      } catch {
        return;
      }
      if (h.load && loading) {
        stage = h.load;
        drawLoad();
      }
      if (h.ready && loading) hideLoad();
      if (h.mission && h.mission !== seen) {
        seen = h.mission;
        try {
          localStorage.setItem("unstable.mission", String(seen));
        } catch {
          // No storage: only the loading screen's name.
        }
      }
      hud.hidden = !h.ready || !!h.mods;
      music(h.music);
      if (h.ready) drawHud(h);
      else {
        // No world: nothing of the mission stays up, its card's buttons included.
        for (const layer of Object.keys(layers)) put(layer, "");
        typing = false;
        drawCard(undefined);
        drawPause(undefined);
      }
    },
  };
}

/* eslint-enable @typescript-eslint/restrict-plus-operands, @typescript-eslint/no-confusing-void-expression, @typescript-eslint/no-empty-function, @typescript-eslint/no-misused-spread, @typescript-eslint/no-unnecessary-type-parameters, @typescript-eslint/no-base-to-string -- end of the port */
