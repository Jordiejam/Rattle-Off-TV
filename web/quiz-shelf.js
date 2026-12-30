import { choicesText } from "./settings.js";
import { applyTint, subTintOf, tintOf } from "./theme.js";
import { byCategory, clockText, el, placeOf } from "./ui.js";

const LEVELS = { easy: "Easy", medium: "Medium", hard: "Hard" };

/** Which of these groups to open: the only one, the one asked for, or null to list them all. */
const pickFrom = (groups, name) => (groups.size === 1 ? [...groups.keys()][0] : groups.has(name) ? name : null);

const isDealt = (quizzes) => quizzes.every((quiz) => quiz.isDealt);

/** The TV's list of quizzes, a category at a time. It can show something else in their place, such as the themes. */
export class QuizShelf {
  /** `choose` is given a quiz's id when it's pressed, and `onFill` is called whenever the shelf shows something new. */
  constructor({ holder, title, back }, { choose, onFill }) {
    this.holder = holder;
    this.title = title;
    this.back = back;
    this.choose = choose;
    this.onFill = onFill;
    this.library = [];
    this.categories = new Map();
    this.category = null; // While null, the categories are listed instead
    this.subcategory = null; // While null, the open category's subcategories are
    this.instead = null; // What's shown in place of the quizzes: "themes" or "leaderboard"
    this.state = null;
    back.onclick = () => this.stepBack();
  }

  stock(quizzes) {
    this.library = quizzes;
    this.categories = byCategory(quizzes);
    this.open(this.category, this.subcategory);
  }

  find(id) {
    return this.library.find((quiz) => quiz.id === id);
  }

  /** The host's phone can pick a quiz from any category, so the TV follows. */
  follow(state) {
    const moved = state.selected && state.selected !== this.state?.selected;
    this.state = state;
    if (!moved) return;
    const { category, subcategory } = placeOf(this.categories, state.selected);
    this.open(category, subcategory);
  }

  /** Shows a subcategory's quizzes, a category's subcategories if it has several, or every category. */
  open(category = null, subcategory = null) {
    const focused = document.activeElement.dataset.key;
    this.category = pickFrom(this.categories, category);
    const subcategories = this.categories.get(this.category);
    this.subcategory = subcategories ? pickFrom(subcategories, subcategory) : null;
    // Those with a new prompt every round sit beside the other subcategories.
    if (this.inSubcategory() && isDealt(subcategories.get(this.subcategory))) this.subcategory = null;
    this.instead = null;
    if (this.category === null) this.fill("categories", "Pick a category", [...this.categories].map((entry) => this.categoryButton(entry)));
    else if (this.subcategory === null) this.fill("categories", this.category, [...subcategories].flatMap((entry, index) => (isDealt(entry[1]) ? entry[1].map((quiz) => this.quizButton(quiz)) : this.subcategoryButton(entry, index))));
    else this.fill("quizzes", this.inSubcategory() ? this.subcategory : this.category, subcategories.get(this.subcategory).map((quiz) => this.quizButton(quiz)));
    this.back.hidden = this.category === null || (this.categories.size === 1 && !this.inSubcategory());
    this.back.ariaLabel = this.inSubcategory() ? `All ${this.category}` : "All categories";
    applyTint(tintOf(this.categories, this.category));
    // The buttons are new, so the remote needs putting back where it was.
    if (focused) (this.buttonFor(focused) ?? this.firstButton())?.focus();
  }

  openInstead(kind, title, nodes) {
    this.instead = kind;
    this.fill(kind, title, nodes);
    this.back.hidden = false;
    this.back.ariaLabel = "Back to quizzes";
  }

  fill(kind, title, nodes) {
    this.holder.dataset.kind = kind;
    this.holder.replaceChildren(...nodes);
    this.title.textContent = title;
    this.mark();
    this.onFill();
  }

  /** Whether the quizzes showing are only part of a category that has several subcategories. */
  inSubcategory() {
    return this.subcategory !== null && this.categories.get(this.category).size > 1;
  }

  /** Out of the themes or leaderboard, or up a level with the remote on the group just left. */
  stepBack() {
    if (this.instead) {
      // Each is opened by the button with its name.
      const opener = document.getElementById(this.instead);
      this.open(this.category, this.subcategory);
      opener.focus();
      return;
    }
    const [up, left] = this.inSubcategory() ? [this.category, this.subcategory] : [null, this.category];
    this.open(up);
    this.buttonFor(left)?.focus();
  }

  groupButton(name, total, tint, onclick) {
    const button = tile(name, name, `${total} quiz${total === 1 ? "" : "zes"}`);
    button.dataset.tint = tint;
    button.onclick = onclick;
    return button;
  }

  categoryButton([category, subcategories]) {
    return this.groupButton(category, [...subcategories.values()].flat().length, tintOf(this.categories, category), () => this.open(category));
  }

  subcategoryButton([subcategory, quizzes], index) {
    return this.groupButton(subcategory, quizzes.length, subTintOf(tintOf(this.categories, this.category), index), () => this.open(this.category, subcategory));
  }

  quizButton(summary) {
    const button = tile(summary.id, summary.title, summary.isDealt ? null : detailOf(summary));
    button.classList.toggle("endless", summary.isDealt);
    if (summary.isDealt) button.append(el("b", { textContent: "∞", ariaLabel: "a new prompt every round" }));
    else button.append(el("b", { className: `level ${summary.difficulty}`, textContent: LEVELS[summary.difficulty] }));
    button.onclick = () => this.choose(summary.id);
    return button;
  }

  /** The key of the button that leads to a quiz from what's open now, if there is one. */
  keyShowing(id) {
    if (this.subcategory !== null) return id;
    const { category, subcategory } = placeOf(this.categories, id);
    if (this.category === null) return category;
    if (category !== this.category) return null;
    return this.find(id).isDealt ? id : subcategory;
  }

  /** Shows which one is chosen, and ticks the quizzes that someone here has played before. */
  mark() {
    const chosen = this.instead === "themes" ? document.documentElement.dataset.theme : this.state?.selected && this.keyShowing(this.state.selected);
    for (const button of this.buttons()) {
      button.classList.toggle("chosen", button.dataset.key === chosen);
      button.classList.toggle("played", this.holder.dataset.kind === "quizzes" && Boolean(this.state?.played.includes(button.dataset.key)));
    }
  }

  buttons() {
    return [...this.holder.querySelectorAll(".quiz")];
  }

  buttonFor(key) {
    return this.buttons().find((button) => button.dataset.key === key);
  }

  /** Where the remote starts: on what's chosen, if that's showing. */
  firstButton() {
    return this.holder.querySelector(".quiz.chosen") ?? this.holder.querySelector(".quiz");
  }
}

function tile(key, title, detail) {
  const button = el("button", { className: "quiz" }, el("strong", { textContent: title }), detail && el("span", { textContent: detail }));
  button.dataset.key = key;
  return button;
}

function detailOf({ targets, drawnFrom, total, seconds, isMap }) {
  if (targets.length) return `Name any ${choicesText(targets)}`;
  const answers = drawnFrom ? `${total} of ${drawnFrom} at random` : `${total} answers`;
  return `${answers}, ${clockText(seconds * 1000)}${isMap ? ", map" : ""}`;
}
