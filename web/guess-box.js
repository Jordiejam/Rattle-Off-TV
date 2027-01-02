import { $, guessReply } from "./ui.js";

const PAUSE_MILLIS = 900;

/**
 * The phone's typing box. Guesses are checked on every keystroke, again after a pause, and most forgivingly on enter.
 * In a quiz where players pick a clue, it keeps track of which one, and only enter counts.
 */
export class GuessBox {
  /** `send` is given each guess, unless `mayGuess()` says to hold on to it. Nothing stays in the box unless `mayType()`. */
  constructor(board, { send, mayGuess, mayType }) {
    this.board = board;
    this.send = send;
    this.mayGuess = mayGuess;
    this.input = $("guess");
    this.quiz = null;
    this.found = {};
    this.picked = null; // The clue being answered
    this.pause = null;
    // Turning the box off instead would put the keyboard away, and iPhones only bring it back with a tap.
    this.input.oninput = () => (mayType() ? this.guess("typing") : this.clear());
    this.input.onkeydown = (event) => this.pressKey(event);
    $("guess-form").onsubmit = (event) => {
      event.preventDefault();
      this.guess("enter");
    };
    $("board").onclick = ({ target }) => this.tapBoard(target);
    $("skip").onclick = () => {
      this.pick(this.nextClue(this.picked));
      this.focus();
    };
    // Tapping a clue shouldn't take the focus, which would hide the keyboard.
    for (const id of ["board", "skip"]) $(id).onmousedown = (event) => this.quiz?.pickClue && event.preventDefault();
  }

  clear() {
    this.input.value = "";
  }

  focus() {
    this.input.focus({ preventScroll: true });
  }

  /** Ready for a new round. */
  start() {
    this.clear();
    if (this.quiz.pickClue) this.pick(this.nextClue(null));
    $("feedback").textContent = "";
    this.input.focus();
  }

  guess(entry) {
    clearTimeout(this.pause);
    if (!this.mayGuess()) return;
    const text = this.input.value;
    // An emptied box is only worth sending so that the TV can empty its copy.
    if (!text.trim() && entry !== "typing") return;
    this.send({ text, entry, clue: this.quiz.pickClue ? this.picked : null });
    this.input.dataset.entry = entry;
    if (entry === "typing" && text.trim() && !this.quiz.pickClue) this.pause = setTimeout(() => this.guess("paused"), PAUSE_MILLIS);
  }

  /** How a guess went. */
  showReply(update) {
    const { text, outcome, note } = update;
    const { input } = this;
    const entered = input.dataset.entry === "enter";
    const beaten = outcome === "already" && note; // Someone else got it first
    if (outcome === "miss" && !entered) return;
    $("feedback").textContent = guessReply(update, this.quiz.potato);
    $("feedback").className = outcome;
    if (outcome === "miss" || outcome === "wrong") {
      input.select();
    } else if ((["found", "known", "used"].includes(outcome) || entered || beaten) && input.value.startsWith(text)) {
      // Keep anything typed since the guess was sent.
      input.value = input.value.slice(text.length).trimStart();
      clearTimeout(this.pause);
      this.guess("typing");
    }
  }

  /** Whether there's a clue to pick now, moving on from one that has been answered. */
  showPicking(picking) {
    $("board").classList.toggle("picking", picking);
    $("picked").hidden = !picking;
    document.querySelectorAll(".clue-key").forEach((key) => (key.hidden = !picking));
    if (!picking && this.quiz.pickClue) this.board.pick(null);
    else if (picking && (this.picked === null || this.picked in this.found)) this.pick(this.nextClue(this.picked));
  }

  isPicking() {
    return $("board").classList.contains("picking");
  }

  /** The first clue still to answer after this one, or before it if `step` is -1, going round to the other end if need be. */
  nextClue(from, step = 1) {
    const { length } = this.quiz.slots;
    const start = (from ?? -1) + step;
    const order = this.quiz.slots.map((_, index) => (start + step * index + length * 2) % length);
    return order.find((slot) => !(slot in this.found)) ?? null;
  }

  pick(slot) {
    this.picked = slot;
    this.board.pick(slot);
    const { hint, picture } = this.quiz.slots[slot] ?? {};
    $("picked-clue").textContent = hint ?? "";
    $("picked-picture").hidden = !picture;
    if (picture) $("picked-picture").src = picture;
    // Lets the TV follow along.
    this.guess("typing");
  }

  tapBoard(target) {
    if (!this.isPicking()) return;
    const slot = this.board.slotOf(target);
    if (slot < 0 || slot in this.found) return;
    this.pick(slot);
    this.focus();
  }

  /** On a real keyboard, Esc clears the box, and up and down move between clues. */
  pressKey(event) {
    if (event.isComposing) return;
    if (event.key === "Escape") {
      this.clear();
      this.guess("typing");
    }
    const step = { ArrowDown: 1, ArrowUp: -1 }[event.key];
    if (!step || !this.isPicking()) return;
    event.preventDefault();
    this.pick(this.nextClue(this.picked, step));
    $("board").querySelector(".picked").scrollIntoView({ block: "nearest" });
  }
}
