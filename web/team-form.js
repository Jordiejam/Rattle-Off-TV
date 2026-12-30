import { $, el } from "./ui.js";

const FEWEST = 2;
const MOST = 12;
const same = (a, b) => a.toLowerCase() === b.toLowerCase();

/** Makes a team out of people who have played before and new ones. */
export class TeamForm {
  /** `make` is given the team's name and its members' names. */
  constructor(make) {
    this.known = [];
    this.added = [];
    this.members = new Set();
    $("team-new").onclick = () => this.open();
    $("team-cancel").onclick = () => this.close();
    $("team-add-button").onclick = () => this.add();
    $("team-add").onkeydown = (event) => {
      if (event.key !== "Enter") return;
      event.preventDefault();
      this.add();
    };
    $("team-form").onsubmit = (event) => {
      event.preventDefault();
      // Whoever was typed but not added is surely meant to be in it.
      this.add();
      if (this.members.size < FEWEST) return this.complain("Choose at least two people.");
      if (this.members.size > MOST) return this.complain(`A team can have up to ${MOST} people.`);
      this.complain("");
      make($("team-name").value, [...this.members]);
    };
  }

  get isOpen() {
    return !$("team-form").hidden;
  }

  open() {
    this.added = [];
    this.members.clear();
    $("team-form").reset();
    this.complain("");
    this.swap(true);
    this.draw();
    $("team-name").focus();
  }

  close() {
    this.swap(false);
  }

  swap(open) {
    $("team-form").hidden = !open;
    $("join").hidden = $("team-choice").hidden = open;
  }

  complain(problem) {
    $("team-note").textContent = problem;
  }

  /** Everyone this TV knows. */
  fill(names) {
    this.known = names;
    this.draw();
  }

  add() {
    const name = $("team-add").value.trim();
    $("team-add").value = "";
    if (!name) return;
    const known = this.names().find((other) => same(other, name));
    if (!known) this.added.push(name);
    this.members.add(known ?? name);
    this.draw();
  }

  names() {
    return [...this.known, ...this.added.filter((name) => !this.known.some((other) => same(other, name)))];
  }

  draw() {
    $("team-people").replaceChildren(...this.names().map((name) => {
      const button = el("button", { type: "button", textContent: name });
      button.setAttribute("aria-pressed", this.members.has(name));
      button.onclick = () => {
        if (!this.members.delete(name)) this.members.add(name);
        button.setAttribute("aria-pressed", this.members.has(name));
      };
      return button;
    }));
  }
}
