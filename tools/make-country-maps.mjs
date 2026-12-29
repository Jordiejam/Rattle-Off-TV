#!/usr/bin/env node
/**
 * Draws the map in each quizzes/Countries/countries-*.json, keeping the names and spellings already there.
 * Borders come from Natural Earth, which is public domain. Run `npm install` in this folder first.
 */
import { readFileSync, writeFileSync } from "node:fs";
import { createRequire } from "node:module";
import { geoAzimuthalEqualArea, geoPath } from "d3-geo";
import polylabel from "polylabel";
import { feature } from "topojson-client";
import { presimplify, simplify } from "topojson-simplify";

const CREDIT = " Borders: Natural Earth.";
const HEIGHT = 1160;
const DETAIL = 0.015; // Smaller keeps more wiggles in the coastline
const SMALLEST_AREA = 260; // Anything smaller on the map becomes a dot, or nobody could see it

/** What each map frames, as west, south, east, north. East can pass 180 to cross the date line. */
const FRAMES = {
  africa: [-26, -35.5, 60, 38],
  asia: [27, -10.5, 146, 53],
  europe: [-38, 34.5, 44, 71],
  "north-america": [-122, 7, -48, 48],
  "south-america": [-82, -56, -34, 13],
  oceania: [111, -48, 211, 20],
};

/** Zoomed-in boxes for crowded corners: the middle of the area, how much bigger, and where the box goes on the map. */
const INSETS = {
  africa: [
    { centre: [-12.3, 10.6], zoom: 2.1, box: [5, 640, 460, 290] },
    { centre: [29.9, -2.8], zoom: 3.4, box: [5, 942, 300, 213] },
  ],
  asia: [
    { centre: [35.8, 33], zoom: 3, box: [5, 740, 335, 415] },
    { centre: [51.8, 26.3], zoom: 2, box: [350, 740, 335, 415] },
  ],
  europe: [{ centre: [19.4, 43.4], zoom: 2, box: [5, 560, 520, 595] }],
  "north-america": [{ centre: [-61.2, 14], zoom: 2.55, box: [1330, 180, 520, 640] }],
};

/** Quiz names that Natural Earth spells differently. */
const ATLAS_NAMES = {
  "Antigua and Barbuda": "Antigua and Barb.", "Bosnia and Herzegovina": "Bosnia and Herz.", "Central African Republic": "Central African Rep.",
  "DR Congo": "Dem. Rep. Congo", "Republic of the Congo": "Congo", "Dominican Republic": "Dominican Rep.", "Equatorial Guinea": "Eq. Guinea",
  Eswatini: "eSwatini", "Marshall Islands": "Marshall Is.", "North Macedonia": "Macedonia", "Saint Kitts and Nevis": "St. Kitts and Nevis",
  "Saint Vincent and the Grenadines": "St. Vin. and Gren.", "Solomon Islands": "Solomon Is.", "South Sudan": "S. Sudan",
  "São Tomé and Príncipe": "São Tomé and Principe", "United States": "United States of America", "Vatican City": "Vatican",
};

/** Too small for this atlas to include. */
const MISSING = { Tuvalu: [179.2, -8.52] };

const require = createRequire(import.meta.url);
const original = JSON.parse(readFileSync(require.resolve("world-atlas/countries-50m.json")));
const weighted = presimplify(original);
const countriesAt = (detail) => {
  const atlas = simplify(weighted, detail);
  return feature(atlas, atlas.objects.countries).features;
};
const countries = countriesAt(DETAIL);
/** Smoothing wipes out the smallest islands, so their positions come from the original. */
const exact = feature(original, original.objects.countries).features;

function projectionFor([west, south, east, north]) {
  const edge = [];
  for (let step = 0; step <= 20; step++) {
    const lon = west + ((east - west) * step) / 20;
    const lat = south + ((north - south) * step) / 20;
    edge.push([lon, south], [lon, north], [west, lat], [east, lat]);
  }
  const projection = geoAzimuthalEqualArea().rotate([-(west + east) / 2, -(south + north) / 2]).precision(0.3);
  projection.fitHeight(HEIGHT, { type: "MultiPoint", coordinates: edge });
  const xs = edge.map((point) => projection(point)[0]);
  const [x, y] = projection.translate();
  const width = Math.round(Math.max(...xs) - Math.min(...xs));
  projection.translate([x - Math.min(...xs), y]).clipExtent([[0, 0], [width, HEIGHT]]);
  return { projection, width };
}

/** The rings of a drawn shape, back out of its SVG path. */
const ringsOf = (shape) => shape.split("M").filter(Boolean).map((ring) => ring.replace("Z", "").split("L").map((point) => point.split(",").map(Number)));

function areaOf(ring) {
  return Math.abs(ring.reduce((sum, [x, y], index) => {
    const [nextX, nextY] = ring[(index + 1) % ring.length];
    return sum + x * nextY - nextX * y;
  }, 0)) / 2;
}

/** The same view, magnified into a box, so what it shows is a plain rectangle of the main map. */
function insetFor(main, { centre, zoom, box: [x, y, width, height] }) {
  const [centreX, centreY] = main(centre);
  const [mainX, mainY] = main.translate();
  const projection = geoAzimuthalEqualArea().rotate(main.rotate()).precision(0.3).scale(main.scale() * zoom)
    .translate([x + width / 2 + (mainX - centreX) * zoom, y + height / 2 + (mainY - centreY) * zoom])
    .clipExtent([[x, y], [x + width, y + height]]);
  const from = { x: centreX - width / 2 / zoom, y: centreY - height / 2 / zoom, width: width / zoom, height: height / zoom };
  return { box: { x, y, width, height }, from: mapValues(from, Math.round), path: geoPath(projection).digits(1), countries: countriesAt(DETAIL / zoom ** 2) };
}

const mapValues = (object, change) => Object.fromEntries(Object.entries(object).map(([key, value]) => [key, change(value)]));
const inside = ([x, y], box) => x >= box.x && y >= box.y && x <= box.x + box.width && y <= box.y + box.height;
const largestOf = (shape) => ringsOf(shape).reduce((best, ring) => (areaOf(ring) > areaOf(best) ? ring : best));

function drawMap(name, frame) {
  const file = new URL(`../quizzes/Countries/countries-${name}.json`, import.meta.url);
  const quiz = JSON.parse(readFileSync(file, "utf8"));
  const { projection, width } = projectionFor(frame);
  const path = geoPath(projection).digits(1);
  const answers = new Set();
  const insets = (INSETS[name] ?? []).map((inset) => insetFor(projection, inset));

  const slots = quiz.slots.map(({ answer, accept }) => {
    const place = (x, y, shape) => ({ answer, ...(accept && { accept }), x: Math.round(x), y: Math.round(y), ...(shape && { shape }) });
    if (MISSING[answer]) return place(...projection(MISSING[answer]));
    const index = countries.findIndex((c) => c.properties.name === (ATLAS_NAMES[answer] ?? answer));
    const country = countries[index];
    if (!country) throw new Error(`${answer} isn't in the atlas`);
    answers.add(index);
    const shape = path(country) ?? path(exact[index]);
    if (!shape) throw new Error(`${answer} is outside the ${name} map`);
    let largest = largestOf(shape);
    let middle = polylabel([largest], 1);
    // Far-off islands would otherwise show through the boxes.
    const visible = ringsOf(shape).filter((ring) => !insets.some(({ box }) => ring.every((point) => inside(point, box))));
    const shapes = areaOf(largest) < SMALLEST_AREA ? [] : visible.map((ring) => `M${ring.map((point) => point.join(",")).join("L")}Z`);
    for (const inset of insets) {
      const zoomed = inset.path(inset.countries[index]) ?? "";
      const isHome = inside(middle, inset.from);
      if (zoomed && isHome) {
        largest = largestOf(zoomed);
        middle = polylabel([largest], 1);
      }
      if (zoomed && !(isHome && areaOf(largest) < SMALLEST_AREA)) shapes.push(zoomed);
    }
    return place(...middle, shapes.join(""));
  });

  const landOf = (draw, all) => draw({ type: "FeatureCollection", features: all.filter((_, index) => !answers.has(index)) }) ?? "";
  const land = landOf(path, countries);
  const boxes = insets.map(({ box, from, path: draw, countries: all }) => ({ box, from, land: landOf(draw, all) }));
  const { slots: _, map: __, source, ...details } = quiz;
  const head = JSON.stringify({ ...details, source: source.replace(CREDIT, "") + CREDIT, map: { width, height: HEIGHT, land, ...(boxes.length && { insets: boxes }) } }).slice(0, -1);
  writeFileSync(file, `${head},"slots":[\n${slots.map((slot) => JSON.stringify(slot)).join(",\n")}\n]}\n`);
  console.log(`${name}: ${slots.length} countries, ${slots.filter((slot) => !slot.shape).length} as dots, ${width}x${HEIGHT}`);
}

for (const [name, frame] of Object.entries(FRAMES)) drawMap(name, frame);
