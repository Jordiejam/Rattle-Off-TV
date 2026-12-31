#!/usr/bin/env node
/**
 * Draws the map in each quizzes/Countries/countries-*.json, keeping the names and spellings already there.
 * Then puts all of those countries on one map of the world, in light-up-world-map.json.
 * Borders come from Natural Earth, which is public domain. Run `npm install` in this folder first.
 */
import { readFileSync, writeFileSync } from "node:fs";
import { createRequire } from "node:module";
import { geoAzimuthalEqualArea, geoNaturalEarth1, geoPath } from "d3-geo";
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

const WORLD = {
  width: 2000,
  height: 970,
  detail: 0.12,
  meridian: 11, // In the middle, so that the edges cut through the Bering Strait
  north: 84,
  smallestArea: 100, // Lit up, even these are easy to spot
  insets: [
    { centre: [13.4, 44.7], zoom: 3.1, box: [5, 575, 500, 390] },
    { centre: [-66.3, 16.2], zoom: 3.3, box: [5, 280, 295, 285] },
    { centre: [-7.5, 9.2], zoom: 2.3, box: [680, 745, 330, 220] },
    { centre: [29.9, -2.2], zoom: 4, box: [1020, 745, 140, 220] },
    { centre: [43.6, 33.3], zoom: 2.4, box: [1230, 665, 300, 300] },
  ],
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
function insetFor(main, detail, { centre, zoom, box: [x, y, width, height] }, kind = geoAzimuthalEqualArea) {
  const [centreX, centreY] = main(centre);
  const [mainX, mainY] = main.translate();
  const projection = kind().rotate(main.rotate()).precision(0.3).scale(main.scale() * zoom)
    .translate([x + width / 2 + (mainX - centreX) * zoom, y + height / 2 + (mainY - centreY) * zoom])
    .clipExtent([[x, y], [x + width, y + height]]);
  const from = { x: centreX - width / 2 / zoom, y: centreY - height / 2 / zoom, width: width / zoom, height: height / zoom };
  return { box: { x, y, width, height }, from: mapValues(from, Math.round), path: geoPath(projection).digits(1), countries: countriesAt(detail / zoom ** 2) };
}

const mapValues = (object, change) => Object.fromEntries(Object.entries(object).map(([key, value]) => [key, change(value)]));
const inside = ([x, y], box) => x >= box.x && y >= box.y && x <= box.x + box.width && y <= box.y + box.height;
const largestOf = (shape) => ringsOf(shape).reduce((best, ring) => (areaOf(ring) > areaOf(best) ? ring : best));

/** Where each answer goes on the map, and the shape to colour in for all but the tiniest. Also says which countries they are. */
function placeSlots(slots, { projection, insets, countries, smallestArea = SMALLEST_AREA }) {
  const path = geoPath(projection).digits(1);
  const answers = new Set();
  const placed = slots.map(({ answer, accept }) => {
    const place = (x, y, shape) => ({ answer, ...(accept && { accept }), x: Math.round(x), y: Math.round(y), ...(shape && { shape }) });
    if (MISSING[answer]) return place(...projection(MISSING[answer]));
    const index = countries.findIndex((c) => c.properties.name === (ATLAS_NAMES[answer] ?? answer));
    const country = countries[index];
    if (!country) throw new Error(`${answer} isn't in the atlas`);
    answers.add(index);
    const shape = path(country) ?? path(exact[index]);
    if (!shape) throw new Error(`${answer} is outside the map`);
    let largest = largestOf(shape);
    let middle = polylabel([largest], 1);
    // Far-off islands would otherwise show through the boxes.
    const visible = ringsOf(shape).filter((ring) => !insets.some(({ box }) => ring.every((point) => inside(point, box))));
    const shapes = areaOf(largest) < smallestArea ? [] : visible.map((ring) => `M${ring.map((point) => point.join(",")).join("L")}Z`);
    for (const inset of insets) {
      const zoomed = inset.path(inset.countries[index]) ?? "";
      const isHome = inside(middle, inset.from);
      if (zoomed && isHome) {
        largest = largestOf(zoomed);
        middle = polylabel([largest], 1);
      }
      if (zoomed && !(isHome && areaOf(largest) < smallestArea)) shapes.push(zoomed);
    }
    return place(...middle, shapes.join(""));
  });
  return { slots: placed, answers };
}

const landOf = (draw, all) => draw({ type: "FeatureCollection", features: all }) ?? "";

function save(file, name, { map: { insets, ...map }, slots, ...details }) {
  const head = JSON.stringify({ ...details, map: { ...map, ...(insets.length && { insets }) } }).slice(0, -1);
  writeFileSync(file, `${head},"slots":[\n${slots.map((slot) => JSON.stringify(slot)).join(",\n")}\n]}\n`);
  console.log(`${name}: ${slots.length} countries, ${slots.filter((slot) => !slot.shape).length} as dots, ${map.width}x${map.height}`);
}

const fileOf = (name) => new URL(`../quizzes/Countries/${name}.json`, import.meta.url);
const quizIn = (name) => JSON.parse(readFileSync(fileOf(name), "utf8"));

function drawMap(name, frame) {
  const file = `countries-${name}`;
  const { source, map: _, ...quiz } = quizIn(file);
  const { projection, width } = projectionFor(frame);
  const insets = (INSETS[name] ?? []).map((inset) => insetFor(projection, DETAIL, inset));
  const { slots, answers } = placeSlots(quiz.slots, { projection, insets, countries });
  const others = (all) => all.filter((_, index) => !answers.has(index));
  const land = landOf(geoPath(projection).digits(1), others(countries));
  const boxes = insets.map(({ box, from, path, countries: all }) => ({ box, from, land: landOf(path, others(all)) }));
  save(fileOf(file), name, { ...quiz, source: source.replace(CREDIT, "") + CREDIT, map: { width, height: HEIGHT, land, insets: boxes }, slots });
}

/** Every country is part of the backdrop, as only the ones being asked for light up. */
function drawWorld() {
  const { width, height, detail, meridian, north, smallestArea, insets: zooms } = WORLD;
  const projection = geoNaturalEarth1().rotate([-meridian, 0]).precision(0.3).fitWidth(width, { type: "Sphere" });
  const [x, y] = projection.translate();
  projection.translate([x, y - projection([meridian, north])[1]]).clipExtent([[0, 0], [width, height]]);
  const countries = countriesAt(detail).filter((country) => country.properties.name !== "Antarctica");
  const insets = zooms.map((inset) => insetFor(projection, detail, inset, geoNaturalEarth1));
  const all = Object.keys(FRAMES).flatMap((name) => quizIn(`countries-${name}`).slots).sort((a, b) => a.answer.localeCompare(b.answer, "en"));
  const { slots } = placeSlots(all, { projection, insets, countries, smallestArea });
  const land = landOf(geoPath(projection).digits(1), countries);
  const boxes = insets.map(({ box, from, path, countries: zoomed }) => ({ box, from, land: landOf(path, zoomed) }));
  save(fileOf("light-up-world-map"), "world", {
    title: "Light-up world map", category: "Geography", subcategory: "Countries", seconds: 300, draw: 20, answerLabel: "Country",
    source: "The 193 UN members and four other states." + CREDIT, map: { width, height, land, insets: boxes }, slots,
  });
}

for (const [name, frame] of Object.entries(FRAMES)) drawMap(name, frame);
drawWorld();
