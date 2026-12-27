import assert from "node:assert/strict";
import { readFileSync, readdirSync } from "node:fs";
import { describe, it } from "node:test";

// A script that's imported but not packed leaves the single-file page stuck on its loading screen.
describe("the page's scripts", () => {
  const source = new URL("../../main/ts/", import.meta.url);
  const lists = [
    new URL("../../../build.gradle.kts", import.meta.url),
    new URL("../../../../tools/webbuild/src/main/java/incari/tools/webbuild/WebFolder.java", import.meta.url),
  ].map((file) => readFileSync(file, "utf8"));
  const kept = readFileSync(new URL("cache-policy.ts", source), "utf8");
  for (const name of readdirSync(source).filter((n) => n.endsWith(".ts"))) {
    for (const [, imported = ""] of readFileSync(new URL(name, source), "utf8").matchAll(
      /from\s+["']\.\/([\w-]+)\.ts["']/g,
    )) {
      it(`packs ${imported}, which ${name} imports`, () => {
        for (const list of lists) assert.ok(list.includes(`"${imported}"`));
        if (name !== "sw.ts" && name !== "offline.ts") assert.ok(kept.includes(`"${imported}.js"`));
      });
    }
  }
});
