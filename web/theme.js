import { $ } from "./ui.js";

const root = document.documentElement;

function apply(theme) {
  root.dataset.theme = theme;
}

/** Phones and computers follow whatever their owner has already chosen. */
export function followDevice() {
  const light = matchMedia("(prefers-color-scheme: light)");
  const update = () => apply(light.matches ? "light" : "dark");
  light.addEventListener("change", update);
  update();
}

/** TVs rarely offer the choice, so they get a button, and remember it. */
export function followButton(id) {
  const button = $(id);
  const show = (theme) => {
    apply(theme);
    button.textContent = theme === "dark" ? "Light mode" : "Dark mode";
  };
  button.onclick = () => {
    const theme = root.dataset.theme === "dark" ? "light" : "dark";
    localStorage.setItem("theme", theme);
    show(theme);
  };
  show(localStorage.getItem("theme") ?? "dark");
}
