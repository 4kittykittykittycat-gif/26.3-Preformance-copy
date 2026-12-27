import assert from "node:assert/strict";
import { test } from "node:test";
import { Easing } from "../../main/ts/ease.ts";

/** Runs it for {@code seconds}, at a rate that depends on the scale. */
function run(easing: Easing, from: number, seconds: number, rate: (scale: number) => number): number {
  let now = from;
  while (now < from + seconds * 1000) {
    now += 1000 / rate(easing.scale);
    easing.frame(now);
  }
  return now;
}

void test("slow graphics get a smaller picture, until it's quick enough", () => {
  const easing = new Easing();
  run(easing, 0, 120, (s) => 25 / (s * s));
  assert.ok(easing.scale < 0.85 && easing.scale >= 0.5);
  assert.ok(25 / (easing.scale * easing.scale) >= 36);
});

void test("where it doesn't help, the picture stays as it was", () => {
  const easing = new Easing();
  run(easing, 0, 50, () => 20);
  assert.equal(easing.scale, 1);
});

void test("a quick computer is left alone, and comes back up after a slow stretch", () => {
  const easing = new Easing();
  let now = run(easing, 0, 60, () => 60);
  assert.equal(easing.scale, 1);
  now = run(easing, now, 60, (s) => 22 / (s * s));
  const lowest: number = easing.scale;
  assert.ok(lowest < 1);
  run(easing, now, 400, () => 60);
  assert.equal(easing.scale, 1);
});
