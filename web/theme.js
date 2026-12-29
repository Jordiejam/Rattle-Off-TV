import { $ } from "./ui.js";

const root = document.documentElement;

/** To add one, list it here, write its theme-….css, and link that from the pages. */
export const THEMES = [
  { id: "standard", name: "Standard" },
  { id: "full-volume", name: "Full volume" },
  { id: "split-flap", name: "Split-flap" },
  { id: "marbles", name: "Marbles" },
];
const TINTS = 6;

/** The TV's choice, which every phone follows. Remembered here only so the next visit opens in it. */
export function applyTheme(id) {
  root.dataset.theme = THEMES.some((theme) => theme.id === id) ? id : "standard";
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
