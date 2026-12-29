import { $ } from "./ui.js";

const root = document.documentElement;

/** To add one, list it here, write its theme-….css, and link that from the pages. */
export const THEMES = [
  { id: "standard", name: "Standard" },
  { id: "full-volume", name: "Full volume" },
  { id: "split-flap", name: "Split-flap" },
  { id: "marbles", name: "Marbles" },
];
/** The letter takes the text colour where the page draws it, and its own colour on an icon. */
const ICONS = {
  "standard": { ground: "#11241f", letter: "#f7f0df", marks: [
    ["#6fd8b0", "M25 24a5 5 0 0 1 0 10h-5a5 5 0 0 1 0 -10Z"],
    ["#ffb52e", "M21 40a5 5 0 0 1 0 10h-5a5 5 0 0 1 0 -10Z"],
    ["#6fd8b0", "M17 56a5 5 0 0 1 0 10h-5a5 5 0 0 1 0 -10Z"],
  ] },
  "full-volume": { ground: "#1d2fd1", letter: "#ffffff", marks: [
    ["#ff487a", "M25 24a5 5 0 0 1 0 10h-5a5 5 0 0 1 0 -10Z"],
    ["#ffb52e", "M21 40a5 5 0 0 1 0 10h-5a5 5 0 0 1 0 -10Z"],
    ["#ff487a", "M17 56a5 5 0 0 1 0 10h-5a5 5 0 0 1 0 -10Z"],
    ["#ffb52e", "M76 15L88 5L83 20Z M82 23L94 20L91 28Z"],
  ] },
  "split-flap": { ground: "#0f1012", letter: "#f4f4f0", marks: [
    ["currentColor", "M25 24a5 5 0 0 1 0 10h-5a5 5 0 0 1 0 -10Z"],
    ["#ffd21f", "M21 40a5 5 0 0 1 0 10h-5a5 5 0 0 1 0 -10Z"],
    ["currentColor", "M17 56a5 5 0 0 1 0 10h-5a5 5 0 0 1 0 -10Z"],
    ["var(--ground, #0f1012)", "M0 44H96V47H0Z"],
  ] },
  "marbles": { ground: "#17204a", letter: "#ffffff", marks: [
    ["#49dbee", "M25 24a5 5 0 0 1 0 10h-0a5 5 0 0 1 0 -10Z"],
    ["#ffffff", "M22 27a1.5 1.5 0 1 0 3 0a1.5 1.5 0 1 0 -3 0"],
    ["#ffc61a", "M21 40a5 5 0 0 1 0 10h-0a5 5 0 0 1 0 -10Z"],
    ["#ffffff", "M18 43a1.5 1.5 0 1 0 3 0a1.5 1.5 0 1 0 -3 0"],
    ["#49dbee", "M17 56a5 5 0 0 1 0 10h-0a5 5 0 0 1 0 -10Z"],
    ["#ffffff", "M14 59a1.5 1.5 0 1 0 3 0a1.5 1.5 0 1 0 -3 0"],
  ] },
};
const LETTER = "M34 16H58Q79 16 79 35Q79 49 66 53L81 76H62L49 55V76H34Z M49 29V42H56Q64 42 64 35Q64 29 56 29Z";

const drawPath = ([fill, d]) => `<path style="fill: ${fill}" fill-rule="evenodd" d="${d}"/>`;
const drawLetter = ({ marks }) => [["currentColor", LETTER], ...marks].map(drawPath).join("");
const drawIcon = (icon) => `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 96 96" color="${icon.letter}"><rect width="96" height="96" rx="18" fill="${icon.ground}"/>${drawLetter(icon)}</svg>`;
/** Just the letter and its marks, with nothing behind them. */
const drawEmblem = (icon) => `<svg viewBox="7 16 74 60" aria-hidden="true">${drawLetter(icon)}</svg>`;

const favicon = document.createElement("link");
favicon.rel = "icon";
document.head.append(favicon);

const TINTS = 6;

/** The TV's choice, which every phone follows. Remembered here only so the next visit opens in it. */
export function applyTheme(id) {
  root.dataset.theme = THEMES.some((theme) => theme.id === id) ? id : "standard";
  const drawing = ICONS[root.dataset.theme];
  const icon = "data:image/svg+xml," + encodeURIComponent(drawIcon(drawing));
  favicon.href = icon;
  root.style.setProperty("--brand-icon", `url("${icon}")`);
  for (const emblem of document.querySelectorAll(".emblem")) emblem.innerHTML = drawEmblem(drawing);
  localStorage.setItem("last-theme", root.dataset.theme);
}

/** Lets a theme colour each category differently. */
export const tintOf = (categories, category) => Math.max(0, [...categories.keys()].indexOf(category)) % TINTS;
/** Tells a category's subcategories apart, and from the category's own colour behind them. */
export const subTintOf = (tint, index) => (tint + 1 + (index % (TINTS - 1))) % TINTS;
export const applyTint = (tint) => (root.dataset.tint = tint);

applyTheme(localStorage.getItem("last-theme"));

/** Phones and computers follow whatever their owner has already chosen. */
export function followDevice() {
  const light = matchMedia("(prefers-color-scheme: light)");
  const update = () => (root.dataset.mode = light.matches ? "light" : "dark");
  light.addEventListener("change", update);
  update();
}

/** TVs rarely offer the choice, so they get a button, and remember it. */
export function followButton(id) {
  const button = $(id);
  const show = (mode) => {
    root.dataset.mode = mode;
    button.textContent = mode === "dark" ? "Light mode" : "Dark mode";
  };
  button.onclick = () => {
    const mode = root.dataset.mode === "dark" ? "light" : "dark";
    localStorage.setItem("theme", mode); // Named before there were other themes
    show(mode);
  };
  show(localStorage.getItem("theme") ?? "dark");
}
