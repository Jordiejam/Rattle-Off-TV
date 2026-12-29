#!/usr/bin/env node
/**
 * Makes quizzes/Countries/flags-of-the-world.json and its pictures, from the countries in the map quizzes beside it.
 * Flags come from flag-icons (https://github.com/lipis/flag-icons), under the MIT licence. Run `npm install` in this folder first.
 */
import { copyFileSync, mkdirSync, readdirSync, readFileSync, writeFileSync } from "node:fs";
import { createRequire } from "node:module";
import { dirname, join } from "node:path";
import sharp from "sharp";

const WIDTH = 320;

/** Countries that flag-icons lists under another name. */
const CODES = { Micronesia: "fm" };

/** Flags that can't be told apart, so either answer is right. */
const TWINS = [["Chad", "Romania"], ["Indonesia", "Monaco"]];

const flags = dirname(createRequire(import.meta.url).resolve("flag-icons/package.json"));
const quizzes = new URL("../quizzes/Countries/", import.meta.url);
const pictures = new URL("../pictures/flags/", import.meta.url);

/** A name without its accents and punctuation. */
const plain = (name) => name.normalize("NFD").toLowerCase().replaceAll("&", "and").replace(/[^a-z]/g, "");

const codes = new Map(JSON.parse(readFileSync(join(flags, "country.json"))).map(({ name, code }) => [plain(name), code]));

const countries = readdirSync(quizzes).filter((file) => file.startsWith("countries-"))
  .flatMap((file) => JSON.parse(readFileSync(new URL(file, quizzes))).slots)
  .sort((a, b) => a.answer.localeCompare(b.answer, "en"));

mkdirSync(pictures, { recursive: true });
copyFileSync(join(flags, "LICENSE"), new URL("licence.txt", pictures));

const slots = [];
for (const { answer, accept = [] } of countries) {
  const code = CODES[answer] ?? [answer, ...accept].map((name) => codes.get(plain(name))).find(Boolean);
  if (!code) throw new Error(`No flag for ${answer}`);
  const twins = TWINS.filter((pair) => pair.includes(answer)).flat().filter((name) => name !== answer);
  await sharp(join(flags, "flags/4x3", `${code}.svg`), { density: 144 }).resize(WIDTH).webp({ quality: 85 })
    .toFile(new URL(`${code}.webp`, pictures).pathname);
  slots.push({ answer, ...(accept.length + twins.length && { accept: [...accept, ...twins] }), picture: `flags/${code}.webp` });
}

writeFileSync(new URL("flags-of-the-world.json", quizzes), JSON.stringify({
  title: "Flags of the world",
  category: "Geography",
  subcategory: "Countries",
  seconds: 300,
  draw: 20,
  pickClue: true,
  answerLabel: "Country",
  source: "The 193 UN members and four other states. Flags: flag-icons.",
  slots,
}));
console.log(`${slots.length} flags`);
