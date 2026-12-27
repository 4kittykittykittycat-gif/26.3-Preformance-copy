/*
 * Who the player is: a name and a skin, asked for the first time the menu opens and changed from it
 * whenever they like. The name's what the game calls them everywhere (over their head, in chat, in what
 * they say); the skin's theirs in every mission and scene.
 */

const NAME = "unstable.name";
/** What a name can be: what the real game allows. */
const FITS = /^\w{3,16}$/;

/** The skins to start from, beside the page (unstable/skins). */
const SKINS: [string, string][] = [
  ["spoke", "SpokeIsHere"],
  ["parrotx2", "ParrotX2"],
  ["wemmbu", "Wemmbu"],
  ["flamefrags", "FlameFrags"],
];

const CSS = `
#u-who{position:fixed;inset:0;z-index:45;display:flex;align-items:center;justify-content:center;background:#07040fd9;color:#fff;font-family:monospace;font-weight:700;overflow:auto}
#u-who[hidden]{display:none}
#u-who form{box-sizing:border-box;width:min(94vw,760px);margin:auto;padding:clamp(18px,4vh,38px);background:#120b26;border:3px solid #cf6bff;box-shadow:0 0 0 5px #05030c,0 0 60px #a736c955;text-align:center}
#u-who h2{margin:0 0 6px;font-size:clamp(22px,4.4vh,34px);letter-spacing:1px;color:#fbb2ff}
#u-who p{margin:0 0 clamp(12px,3vh,24px);font-size:clamp(13px,2.1vh,17px);color:#cfc6ea}
#u-who input[type=text]{box-sizing:border-box;width:min(100%,420px);padding:14px 16px;font:inherit;font-size:clamp(18px,3.4vh,26px);text-align:center;color:#fff;background:#05030c;border:2px solid #8a7bb8;outline:none;border-radius:0;user-select:text;-webkit-user-select:text}
#u-who input[type=text]:focus{border-color:#fbb2ff}
#u-who output{display:block;min-height:1.5em;margin:8px 0;font-size:14px;color:#ff9a8c}
#u-who .skins{display:grid;grid-template-columns:repeat(4,1fr);gap:clamp(6px,1.4vw,14px)}
#u-who .skins button{padding:10px 4px 8px;background:#1e1539;border:3px solid #3a2a63;color:#cfc6ea;font-size:clamp(10px,1.7vh,14px)}
#u-who .skins button:hover,#u-who button:focus-visible{border-color:#fbb2ff}
#u-who .skins button[aria-pressed=true]{background:#4a1a68;border-color:#fbb2ff;color:#fff}
#u-who canvas{display:block;margin:0 auto 8px;height:clamp(110px,28vh,230px);image-rendering:pixelated;pointer-events:none}
#u-who button{font:inherit;cursor:pointer;color:#fff;background:#2b2050;border:3px solid #8a7bb8;padding:12px 20px;outline:none}
#u-who .row{display:flex;flex-wrap:wrap;gap:12px;justify-content:center;margin-top:clamp(12px,2.6vh,22px)}
#u-who .main{background:#a736c9;border-color:#fbb2ff}
#u-who button:disabled{opacity:.45;cursor:default}
@media(max-width:560px){#u-who .skins{grid-template-columns:repeat(2,minmax(0,1fr))}#u-who canvas{height:clamp(80px,17vh,170px)}}
`;

/** What the menu gives this: how a skin's put on, whether one's on, a file picker, and what to do once it's settled. */
export interface Wardrobe {
  fetch: (path: string) => Promise<Response>;
  wear: (url: string) => void;
  worn: () => string | null;
  upload: () => void;
  changed: (name: string) => void;
}

export function playerName(): string {
  try {
    const name = localStorage.getItem(NAME) ?? "";
    return FITS.test(name) ? name : "";
  } catch {
    return "";
  }
}

/** A skin seen from the front, both its layers. */
async function front(url: string, canvas: HTMLCanvasElement): Promise<void> {
  const image = new Image();
  image.src = url;
  await image.decode();
  canvas.width = 16;
  canvas.height = 32;
  const to = canvas.getContext("2d", { willReadFrequently: true });
  if (!to) return;
  to.drawImage(image, 0, 0);
  const old = image.height === 32;
  const probe = document.createElement("canvas");
  probe.width = probe.height = 64;
  const read = probe.getContext("2d");
  read?.drawImage(image, 0, 0);
  const slim = !old && (read?.getImageData(54, 24, 1, 1).data[3] ?? 255) === 0,
    w = slim ? 3 : 4;
  to.clearRect(0, 0, 16, 32);
  const part = (x: number, y: number, wide: number, high: number, ...from: [number, number][]): void => {
    for (const [u, v] of from) to.drawImage(image, u, v, wide, high, x, y, wide, high);
  };
  part(4, 20, 4, 12, [4, 20], ...(old ? [] : ([[4, 36]] as [number, number][])));
  part(
    8,
    20,
    4,
    12,
    ...((old
      ? [[4, 20]]
      : [
          [20, 52],
          [4, 52],
        ]) as [number, number][]),
  );
  part(4, 8, 8, 12, [20, 20], ...(old ? [] : ([[20, 36]] as [number, number][])));
  part(4 - w, 8, w, 12, [44, 20], ...(old ? [] : ([[44, 36]] as [number, number][])));
  part(
    12,
    8,
    w,
    12,
    ...((old
      ? [[44, 20]]
      : [
          [36, 52],
          [52, 52],
        ]) as [number, number][]),
  );
  part(4, 0, 8, 8, [8, 8], [40, 8]);
}

function dataUrl(blob: Blob): Promise<string> {
  return new Promise((done, failed) => {
    const reader = new FileReader();
    reader.onload = () => {
      done(typeof reader.result === "string" ? reader.result : "");
    };
    reader.onerror = () => {
      failed(new Error("unreadable"));
    };
    reader.readAsDataURL(blob);
  });
}

/** Adds the two pages it's asked on. Returns what opens them, and what to call when a skin's been put on from a file. */
export function installIdentity(wardrobe: Wardrobe): { open: () => void; worn: () => void; settled: () => boolean } {
  const style = document.createElement("style");
  style.textContent = CSS;
  document.head.append(style);
  const over = document.createElement("div");
  over.id = "u-who";
  over.hidden = true;
  over.setAttribute("role", "dialog");
  over.setAttribute("aria-label", "Your name and skin");
  document.body.append(over);
  const own = new Map<string, string>();
  let first = false;
  let chosen = "";

  // The game listens to the whole window: what's typed here is only for here.
  for (const kind of ["keydown", "keyup", "keypress", "mousedown", "mouseup", "wheel", "pointerdown", "pointerup"])
    over.addEventListener(kind, (e) => {
      e.stopPropagation();
      if (kind === "keydown" && (e as KeyboardEvent).key === "Escape" && !first) close();
    });

  function close(): void {
    over.hidden = true;
    over.replaceChildren();
    wardrobe.changed(playerName());
  }

  function button(words: string, act: string, kind: string, go: () => void): HTMLButtonElement {
    const made = document.createElement("button");
    made.type = "button";
    made.className = kind;
    made.dataset.who = act;
    made.textContent = words;
    made.addEventListener("click", go);
    return made;
  }

  function page(title: string, words: string): HTMLFormElement {
    const form = document.createElement("form"),
      head = document.createElement("h2"),
      line = document.createElement("p");
    head.textContent = title;
    line.textContent = words;
    form.append(head, line);
    over.replaceChildren(form);
    over.hidden = false;
    return form;
  }

  function askName(): void {
    const form = page("What's your name?", "It's what everyone in the game calls you."),
      input = document.createElement("input"),
      wrong = document.createElement("output"),
      row = document.createElement("div");
    input.type = "text";
    input.maxLength = 16;
    input.autocomplete = "off";
    input.spellcheck = false;
    input.placeholder = "Your name";
    input.setAttribute("aria-label", "Your name");
    input.value = playerName();
    input.addEventListener("input", () => {
      input.value = input.value.replace(/\s/g, "_").replace(/\W/g, "");
      wrong.textContent = "";
    });
    row.className = "row";
    if (!first) row.append(button("Cancel", "cancel", "", close));
    const next = button("Next", "next", "main", () => {
      form.requestSubmit();
    });
    row.append(next);
    form.append(input, wrong, row);
    form.addEventListener("submit", (e) => {
      e.preventDefault();
      if (!FITS.test(input.value)) {
        wrong.textContent = "3 to 16 letters, numbers or underscores.";
        input.focus();
        return;
      }
      try {
        localStorage.setItem(NAME, input.value);
      } catch {
        // No storage: it's theirs until the page closes.
      }
      wardrobe.changed(input.value);
      askSkin();
    });
    input.focus({ preventScroll: true });
  }

  function askSkin(): void {
    const form = page("Pick your skin", "You can change it any time from the main menu."),
      list = document.createElement("div"),
      row = document.createElement("div");
    list.className = "skins";
    const done = button(first ? "Let's go" : "Done", "done", "main", close);
    done.disabled = !wardrobe.worn();
    const mark = (): void => {
      for (const one of list.querySelectorAll<HTMLButtonElement>("button"))
        one.setAttribute("aria-pressed", String(one.dataset.who === chosen));
    };
    for (const [file, name] of SKINS) {
      const canvas = document.createElement("canvas"),
        one = button("", file, "", () => {
          const url = own.get(file);
          if (!url) return;
          chosen = file;
          mark();
          done.disabled = false;
          wardrobe.wear(url);
        });
      one.setAttribute("aria-label", name);
      one.append(canvas, name);
      list.append(one);
      void (async () => {
        const url = own.get(file) ?? (await dataUrl(await (await wardrobe.fetch(`unstable/skins/${file}.png`)).blob()));
        own.set(file, url.replace(/^data:[^;,]*/, "data:image/png"));
        if (wardrobe.worn() === own.get(file)) {
          chosen = file;
          mark();
        }
        await front(url, canvas);
      })().catch(() => undefined);
    }
    row.className = "row";
    row.append(button("Back", "back", "", askName), button("Upload my own", "upload", "", wardrobe.upload), done);
    form.append(list, row);
    form.addEventListener("submit", (e) => {
      e.preventDefault();
    });
    mark();
    done.focus({ preventScroll: true });
  }

  return {
    open: () => {
      first = !playerName() || !wardrobe.worn();
      if (first && playerName()) askSkin();
      else askName();
    },
    settled: () => !!playerName() && !!wardrobe.worn(),
    worn: () => {
      // One of their own's on: none of these, then, and it can go on.
      if (over.hidden) return;
      const url = wardrobe.worn();
      if (url && ![...own.values()].includes(url)) {
        chosen = "";
        close();
      }
    },
  };
}
