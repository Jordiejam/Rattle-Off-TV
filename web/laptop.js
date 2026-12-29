import { choicesText } from "./settings.js";
import { el } from "./ui.js";

/** Wide screens with a mouse or trackpad. Tablets keep the phone page. Matches the link to laptop.css. */
export const laptop = matchMedia("(min-width: 60rem) and (pointer: fine)");

/** Ignores capitals and accents, so "beyonce" finds "Beyoncé". */
const plain = (text) => text.normalize("NFD").replace(/\p{M}/gu, "").toLowerCase();

/** Sends typing to `boxFor()` when nothing else is taking it, so nobody has to click back into the box. */
export function focusWhenTyping(boxFor) {
  document.addEventListener("keydown", ({ key, ctrlKey, metaKey, altKey, target }) => {
    // Space presses buttons, so it's left alone.
    if (!laptop.matches || key.length !== 1 || key === " " || ctrlKey || metaKey || altKey || target.matches("input, select, textarea")) return;
    boxFor()?.focus({ preventScroll: true });
  });
}

/** Every quiz in one searchable list, in place of the phone's drop-down. */
export class QuizList {
  /** `choose` is given a quiz's id. Enter picks the top result and moves on to `start`. */
  constructor(search, holder, choose, start) {
    this.search = search;
    this.holder = holder;
    this.choose = choose;
    this.rows = [];
    search.oninput = () => this.filter();
    search.onkeydown = (event) => {
      if (event.key === "Escape") {
        search.value = "";
        this.filter();
      }
      const [first] = this.found();
      if (event.key !== "Enter" || !search.value.trim() || !first) return;
      event.preventDefault();
      choose(first.dataset.id);
      start.disabled = false;
      start.focus();
    };
    // Holding Enter down to pick a quiz shouldn't start it too.
    start.addEventListener("keydown", (event) => event.repeat && event.preventDefault());
    search.closest("section").addEventListener("keydown", (event) => this.move(event));
    document.addEventListener("keydown", (event) => {
      if (event.key !== "/" || event.target.matches("input, select, textarea") || !search.checkVisibility()) return;
      event.preventDefault();
      search.focus();
    });
  }

  fill(categories) {
    this.holder.replaceChildren(...[...categories].flatMap(([category, subcategories]) => [...subcategories].map(([subcategory, quizzes]) => {
      const heading = subcategories.size > 1 ? `${category}: ${subcategory}` : category;
      return el("section", {}, el("h3", { className: "quiet", textContent: heading }), ...quizzes.map((quiz) => {
        const row = el("button", { type: "button", onclick: () => this.choose(quiz.id) },
          el("span", { className: "name", textContent: quiz.title }),
          el("span", { className: "quiet", textContent: quiz.targets.length ? choicesText(quiz.targets) : quiz.total }));
        row.dataset.id = quiz.id;
        row.dataset.words = plain(`${quiz.title} ${category} ${subcategory}`);
        return row;
      }));
    })));
    this.none = el("p", { className: "quiet", textContent: "No quizzes match that." });
    this.holder.append(this.none);
    this.rows = [...this.holder.querySelectorAll("button")];
    this.selected = undefined;
    this.filter();
  }

  /** Marks the chosen quiz and the ones someone here has played. */
  show(state) {
    const selected = state?.selected ?? null;
    for (const row of this.rows) {
      row.classList.toggle("played", Boolean(state?.played.includes(row.dataset.id)));
      row.setAttribute("aria-pressed", row.dataset.id === selected);
    }
    // Brings a quiz picked on the TV into view, but only once the list is there to scroll.
    if (selected === this.selected || !this.holder.checkVisibility()) return;
    this.selected = selected;
    this.rows.find((row) => row.dataset.id === selected)?.scrollIntoView({ block: "nearest" });
  }

  filter() {
    const words = plain(this.search.value).split(/\s+/).filter(Boolean);
    for (const row of this.rows) row.hidden = !words.every((word) => row.dataset.words.includes(word));
    for (const section of this.holder.querySelectorAll("section")) section.hidden = !section.querySelector("button:not([hidden])");
    this.none.hidden = this.found().length > 0;
    this.holder.scrollTop = 0;
  }

  found() {
    return this.rows.filter((row) => !row.hidden);
  }

  /** Up and down go through the list, and back up to the search box. */
  move(event) {
    const step = { ArrowDown: 1, ArrowUp: -1 }[event.key];
    if (!step) return;
    event.preventDefault();
    const stops = [this.search, ...this.found()];
    stops[stops.indexOf(document.activeElement) + step]?.focus();
  }
}
