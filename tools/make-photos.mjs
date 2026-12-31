#!/usr/bin/env node
/**
 * Makes quizzes/Pictures/zoomed-in-photos.json and its pictures from the list in photos.json, each one a close-up of
 * part of a photo and the whole of it. The photos come from Open Images (https://storage.googleapis.com/openimages/web),
 * which lists them as CC BY 2.0, so each is credited on screen and in pictures/photos/licence.txt.
 * Run `npm install` in this folder first.
 */
import { mkdirSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import sharp from "sharp";

const LICENCE = "https://creativecommons.org/licenses/by/2.0/";

const photos = JSON.parse(readFileSync(new URL("photos.json", import.meta.url)));
const pictures = new URL("../pictures/photos/", import.meta.url);
rmSync(pictures, { recursive: true, force: true });
mkdirSync(pictures, { recursive: true });

/** The photographer's name and the licence, within the 100 characters the screen has room for. */
const credit = (author) => {
  const end = ", CC BY 2.0";
  const name = [...author];
  return (name.length > 100 - end.length ? `${name.slice(0, 99 - end.length).join("")}…` : author) + end;
};

const slots = [];
const credits = [];
for (const [index, { answer, accept, image, crop: [x, y, size], author, title, page }] of photos.entries()) {
  const response = await fetch(`https://open-images-dataset.s3.amazonaws.com/${image}.jpg`);
  if (!response.ok) throw new Error(`${image}: ${response.status}`);
  // The middle of the photo at 4:3, which the close-up is cut from.
  const full = await sharp(Buffer.from(await response.arrayBuffer())).resize(960, 720, { fit: "cover" }).removeAlpha().toBuffer();
  // Numbered, so that a file's name says nothing about what it shows.
  const number = String(index + 1).padStart(3, "0");
  await sharp(full)
    .extract({ left: Math.floor(x * 960), top: Math.floor(y * 720), width: Math.floor(size * 960), height: Math.floor(size * 720) })
    .resize(320, 240).webp({ quality: 70, effort: 6 }).toFile(new URL(`${number}.webp`, pictures).pathname);
  await sharp(full).resize(480, 360).webp({ quality: 50, effort: 6 }).toFile(new URL(`${number}-whole.webp`, pictures).pathname);
  const whole = { picture: `photos/${number}-whole.webp`, x, y, size, credit: credit(author) };
  slots.push({ answer, ...(accept && { accept }), picture: `photos/${number}.webp`, whole });
  credits.push(`${number}. "${title || "Untitled"}" by ${author}\n    ${page}`);
}

writeFileSync(new URL("licence.txt", pictures), `These photos are from Open Images, which lists each one as licensed under CC BY 2.0
(${LICENCE}). Each has been cropped and resized. The photographers
do not endorse Rattle Off.

${credits.join("\n")}
`);
mkdirSync(new URL("../quizzes/Pictures/", import.meta.url), { recursive: true });
writeFileSync(new URL("../quizzes/Pictures/zoomed-in-photos.json", import.meta.url), JSON.stringify({
  title: "Zoomed-in photos",
  category: "Pictures",
  seconds: 300,
  draw: 20,
  answerLabel: "Thing",
  source: "Photos: Open Images, CC BY 2.0.",
  slots,
}));
console.log(`${slots.length} photos`);
