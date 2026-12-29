#!/usr/bin/env node
/**
 * Makes quizzes/Brands/zoomed-in-logos.json and its pictures, each one a close-up of part of a logo.
 * The drawings come from Simple Icons (https://github.com/simple-icons/simple-icons), which is CC0. The logos
 * themselves are trademarks of their owners. Run `npm install` in this folder first.
 */
import { mkdirSync, rmSync, writeFileSync } from "node:fs";
import sharp from "sharp";
import * as icons from "simple-icons";

const WIDTH = 320;
const HEIGHT = 240;

/**
 * Each brand's file in Simple Icons, its name, the left, top and width of the part shown (the whole drawing is 24 square),
 * and anything that differs from the brand's own colour on white.
 */
const LOGOS = [
  ["mcdonalds", "McDonald's", 7, 0.6, 10, { fg: "#ffc72c", bg: "#da291c", accept: ["McDonalds", "Maccies"] }],
  ["burgerking", "Burger King", 4, 3, 10],
  ["kfc", "KFC", 4, 6.5, 9, { accept: ["Kentucky Fried Chicken"] }],
  ["starbucks", "Starbucks", 6.5, 13, 10],
  ["tacobell", "Taco Bell", 3, 9, 11],
  ["cocacola", "Coca-Cola", 0, 7, 10, { fg: "#fff", bg: "#e61a27", accept: ["Coke"] }],
  ["redbull", "Red Bull", -1, 5.5, 10],
  ["monster", "Monster", 4, 6, 12, { fg: "#6cc24a", bg: "#000", accept: ["Monster Energy"] }],
  ["nike", "Nike", -1, 8, 10],
  ["adidas", "Adidas", 6, 7, 10],
  ["puma", "Puma", 15.5, -0.6, 9],
  ["reebok", "Reebok", 6, 7, 11],
  ["underarmour", "Under Armour", 0, 5, 10],
  ["newbalance", "New Balance", 1, 8, 10],
  ["thenorthface", "The North Face", 12, 4, 12, { accept: ["North Face"] }],
  ["fila", "Fila", 9, 7, 11],
  ["jordan", "Jordan", 8, -0.5, 9, { accept: ["Air Jordan", "Jumpman"] }],
  ["apple", "Apple", 14.5, 5, 9],
  ["samsung", "Samsung", 0, 8.5, 8, { fg: "#fff", bg: "#1428a0" }],
  ["intel", "Intel", 2, 7, 11],
  ["nvidia", "Nvidia", 1, 6, 11],
  ["hp", "HP", 8, 9, 10, { accept: ["Hewlett-Packard", "Hewlett Packard"] }],
  ["dell", "Dell", 6, 7, 9],
  ["huawei", "Huawei", 0, 8, 12],
  ["motorola", "Motorola", 5, 1, 12],
  ["playstation", "PlayStation", -1, 12.5, 11, { fg: "#fff", bg: "#0070d1", accept: ["PS"] }],
  ["steam", "Steam", 9, 3, 12],
  ["ea", "EA", 0, 6, 11, { accept: ["Electronic Arts", "EA Sports"] }],
  ["ubisoft", "Ubisoft", 5.5, 9, 9],
  ["netflix", "Netflix", 4, -0.5, 10],
  ["spotify", "Spotify", 12.5, 4.5, 10],
  ["youtube", "YouTube", 0, 6, 12],
  ["twitch", "Twitch", 5, 3, 11],
  ["tiktok", "TikTok", 11, -0.5, 10],
  ["snapchat", "Snapchat", -0.5, 12, 11, { fg: "#000", bg: "#fffc00" }],
  ["instagram", "Instagram", 12, 0, 12],
  ["facebook", "Facebook", 8, 9, 9],
  ["whatsapp", "WhatsApp", -0.5, 13, 11],
  ["messenger", "Messenger", 2, 12, 12],
  ["reddit", "Reddit", 10, 1, 10, { accept: [] }],
  ["pinterest", "Pinterest", 4, 12, 11],
  ["x", "X", 0, 0, 11, { fg: "#fff", bg: "#000", accept: ["Twitter"] }],
  ["discord", "Discord", 2, 6, 11],
  ["googlechrome", "Google Chrome", 10, 3, 12, { accept: ["Chrome"] }],
  ["firefoxbrowser", "Firefox", 2, 3, 9, { accept: ["Mozilla Firefox"] }],
  ["safari", "Safari", 11, 3, 10],
  ["duolingo", "Duolingo", -0.5, 0, 11],
  ["dropbox", "Dropbox", 0, 6, 12],
  ["airbnb", "Airbnb", 7, 11.5, 10],
  ["tripadvisor", "Tripadvisor", 1.5, 5.5, 9, { accept: ["Trip Advisor"] }],
  ["deliveroo", "Deliveroo", 8.5, 11.5, 10, { fg: "#fff", bg: "#00ccbc" }],
  ["trivago", "Trivago", 2, 8, 12],
  ["mastercard", "Mastercard", 6, 6, 12],
  ["paypal", "PayPal", 3, 9, 11],
  ["monzo", "Monzo", 6, 4, 12],
  ["revolut", "Revolut", 5, 3, 12],
  ["barclays", "Barclays", 4, -0.5, 11],
  ["hsbc", "HSBC", -0.5, 6, 10],
  ["ryanair", "Ryanair", 1, 1, 12],
  ["lufthansa", "Lufthansa", 9, 8, 11],
  ["qantas", "Qantas", 0, 3, 12],
  ["aircanada", "Air Canada", 6, 1, 12],
  ["bmw", "BMW", 8.5, 8.5, 9],
  ["audi", "Audi", 4, 7.5, 11, { fg: "#000" }],
  ["volkswagen", "Volkswagen", 7, 9, 10, { fg: "#fff", bg: "#151f5d", accept: ["VW"] }],
  ["toyota", "Toyota", 6, 3, 11],
  ["honda", "Honda", 0, 0, 12],
  ["mazda", "Mazda", 5, 9, 13],
  ["mitsubishi", "Mitsubishi", 4, 8, 12],
  ["subaru", "Subaru", 7, 8, 11],
  ["hyundai", "Hyundai", 1, 6, 11],
  ["chevrolet", "Chevrolet", 0, 7, 11, { accept: ["Chevy"] }],
  ["tesla", "Tesla", 6, -0.5, 12],
  ["porsche", "Porsche", 6, 9, 11],
  ["ferrari", "Ferrari", 9, 0, 9, { fg: "#000", bg: "#ffeb00" }],
  ["lamborghini", "Lamborghini", 6, 0, 10, { fg: "#b6a272", bg: "#000" }],
  ["maserati", "Maserati", 6, 2, 12],
  ["renault", "Renault", 9.5, -0.5, 9, { fg: "#000", bg: "#efdf00" }],
  ["peugeot", "Peugeot", 4, 6, 10],
  ["citroen", "Citroen", 5, 5, 12],
  ["seat", "SEAT", 0, 6, 12],
  ["skoda", "Skoda", 3, 2.5, 10],
  ["shell", "Shell", -1, 13, 11, { fg: "#dd1d21", bg: "#fbce07" }],
  ["lidl", "Lidl", 4, 5, 10],
  ["aldisud", "Aldi", 3, 3, 12],
  ["target", "Target", 9, 9, 13],
  ["etsy", "Etsy", 3, 9, 13],
  ["ebay", "eBay", 8, 7, 10],
  ["ups", "UPS", 3, 0, 12, { fg: "#ffb500", bg: "#351c15" }],
  ["vodafone", "Vodafone", 11.5, -0.5, 11],
  ["nbc", "NBC", 7, 4, 10],
  ["johndeere", "John Deere", 8, 6, 11, { fg: "#ffde00", bg: "#367c2b" }],
  ["caterpillar", "Caterpillar", 6, 9, 10, { fg: "#000", bg: "#ffcd11", accept: ["CAT"] }],
];

const pictures = new URL("../pictures/logos/", import.meta.url);

rmSync(pictures, { recursive: true, force: true });
mkdirSync(pictures, { recursive: true });
writeFileSync(new URL("licence.txt", pictures), `The logos are close-ups of drawings from Simple Icons, released under CC0 1.0
(https://github.com/simple-icons/simple-icons/blob/develop/LICENSE.md).

CC0 covers the drawings only. Each logo and name is a trademark of its owner, shown here only so that players can
name the brand. Rattle Off has no connection with, or endorsement from, any of them.
`);

const slots = [];
for (const [index, [slug, answer, x, y, width, { fg, bg = "#fff", accept = [] } = {}]] of LOGOS.entries()) {
  const icon = icons[`si${slug[0].toUpperCase()}${slug.slice(1)}`];
  const svg = icon.svg.replace(/viewBox="[^"]*"/, `viewBox="${x} ${y} ${width} ${width * 0.75}" width="${WIDTH}" height="${HEIGHT}" fill="${fg ?? `#${icon.hex}`}"`);
  // Numbered, so that a file's name says nothing about what it shows.
  const file = `${String(index + 1).padStart(3, "0")}.webp`;
  await sharp(Buffer.from(svg)).flatten({ background: bg }).webp({ quality: 85 }).toFile(new URL(file, pictures).pathname);
  slots.push({ answer, ...(accept.length && { accept }), picture: `logos/${file}` });
}

writeFileSync(new URL("../quizzes/Brands/zoomed-in-logos.json", import.meta.url), JSON.stringify({
  title: "Zoomed-in logos",
  category: "Brands",
  seconds: 300,
  draw: 20,
  answerLabel: "Brand",
  source: "Logos are trademarks of their owners. Drawings: Simple Icons.",
  slots,
}));
console.log(`${slots.length} logos`);
