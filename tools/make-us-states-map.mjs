#!/usr/bin/env node
/**
 * Draws the map in quizzes/Geography/us-states.json, keeping the state names already there.
 * Borders are from the US Census Bureau, public domain, by way of us-atlas. Run `npm install` in this folder first.
 */
import { readFileSync, writeFileSync } from "node:fs";
import { createRequire } from "node:module";
import polylabel from "polylabel";
import { feature } from "topojson-client";
import { presimplify, simplify } from "topojson-simplify";

const FILE = new URL("../quizzes/Geography/us-states.json", import.meta.url);
const [WIDTH, HEIGHT] = [1960, 1160];
/** us-atlas's "albers" map is 975 wide and already has Alaska and Hawaii in the bottom left corner. */
const SCALE = 1.62;
const TOP = (HEIGHT - 610 * SCALE) / 2;
/** The small north-eastern states again, bigger: the part of the atlas to copy, and where it goes. */
const INSET = { from: [815, 100, 108, 190], box: { x: 1590, y: 250, width: 360, height: 634 } };
/** Anything smaller than this on the main map is left as a dot, or nobody could see it. */
const SMALLEST_AREA = 120;

const require = createRequire(import.meta.url);
const atlas = JSON.parse(readFileSync(require.resolve("us-atlas/states-albers-10m.json")));
const weighted = presimplify(atlas);
const statesAt = (detail) => {
  const simpler = simplify(weighted, detail);
  return feature(simpler, simpler.objects.states).features;
};

const [fromX, fromY, fromWidth, fromHeight] = INSET.from;
const { box } = INSET;
const zoom = box.width / fromWidth;
const onMain = ([x, y]) => [x * SCALE, y * SCALE + TOP];
const onInset = ([x, y]) => [box.x + (x - fromX) * zoom, box.y + (y - fromY) * zoom];

/** A feature's rings, moved onto the drawing. Points that round to the same place are dropped. */
function ringsOf({ geometry }, place) {
  const polygons = geometry.type === "Polygon" ? [geometry.coordinates] : geometry.coordinates;
  return polygons.flat().map((ring) => ring.map((point) => place(point).map((value) => Math.round(value * 10) / 10))
    .filter((point, i, all) => i === 0 || point[0] !== all[i - 1][0] || point[1] !== all[i - 1][1]));
}

/** The ring cut to the box: Sutherland–Hodgman, one side at a time. */
function clip(ring) {
  const sides = [[0, box.x, 1], [0, box.x + box.width, -1], [1, box.y, 1], [1, box.y + box.height, -1]];
  return sides.reduce((points, [axis, edge, way]) => points.flatMap((point, i) => {
    const before = points.at(i - 1);
    const [isIn, wasIn] = [point, before].map((p) => (p[axis] - edge) * way >= 0);
    if (isIn === wasIn) return isIn ? [point] : [];
    const share = (edge - before[axis]) / (point[axis] - before[axis]);
    const crossing = before.map((value, side) => Math.round((value + (point[side] - value) * share) * 10) / 10);
    return isIn ? [crossing, point] : [crossing];
  }), ring);
}

const areaOf = (ring) => Math.abs(ring.reduce((sum, [x, y], i) => {
  const [nextX, nextY] = ring[(i + 1) % ring.length];
  return sum + x * nextY - nextX * y;
}, 0)) / 2;
const largestOf = (rings) => rings.reduce((best, ring) => (areaOf(ring) > areaOf(best) ? ring : best));
const pathOf = (rings) => rings.map((ring) => `M${ring.map((point) => point.join(",")).join("L")}Z`).join("");

const quiz = JSON.parse(readFileSync(FILE, "utf8"));
const main = statesAt(0.3);
const fine = statesAt(0.05);
const slots = quiz.slots.map(({ answer, accept }) => {
  const index = main.findIndex((state) => state.properties.name === answer);
  if (index < 0) throw new Error(`${answer} isn't in the atlas`);
  const rings = ringsOf(main[index], onMain);
  const zoomed = ringsOf(fine[index], onInset).map(clip).filter((ring) => ring.length > 2 && areaOf(ring) > SMALLEST_AREA);
  const whole = largestOf(ringsOf(fine[index], onInset));
  const middle = polylabel([whole], 1);
  // A state belongs in the box if its middle is in there, and is then named there.
  const boxed = middle[0] > box.x && middle[0] < box.x + box.width && middle[1] > box.y && middle[1] < box.y + box.height;
  const [x, y] = boxed ? middle : polylabel([largestOf(rings)], 1);
  const shapes = areaOf(largestOf(rings)) < SMALLEST_AREA ? [] : rings;
  return { answer, ...(accept && { accept }), x: Math.round(x), y: Math.round(y), shape: pathOf([...shapes, ...zoomed]) };
});

const from = { x: Math.round(fromX * SCALE), y: Math.round(fromY * SCALE + TOP), width: Math.round(fromWidth * SCALE), height: Math.round(fromHeight * SCALE) };
const { slots: _, map: __, hintLabel: ___, ...details } = quiz;
const head = JSON.stringify({
  ...details,
  source: "The 50 states. Borders: US Census Bureau.",
  map: { width: WIDTH, height: HEIGHT, insets: [{ box, from, land: "" }] },
}).slice(0, -1);
writeFileSync(FILE, `${head},"slots":[\n${slots.map((slot) => JSON.stringify(slot)).join(",\n")}\n]}\n`);
console.log(`${slots.length} states, ${WIDTH}x${HEIGHT}`);
