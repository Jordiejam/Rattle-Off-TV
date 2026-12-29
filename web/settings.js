import { clockText, el } from "./ui.js";

/** How the selected quiz can be played: how many to name, if that's a choice, and whether it's timed. */
export class SettingsPicker {
  /** `choose` is given the new options whenever one is pressed. */
  constructor(holder, choose) {
    this.holder = holder;
    this.choose = choose;
  }

  /** `summary` is the quiz from the library. Without one there's nothing to set. */
  show(summary, options) {
    this.holder.hidden = !summary;
    if (!summary) return;
    this.options = options;
    // Only made afresh for another quiz, so that a TV remote keeps its place.
    if (summary !== this.summary) {
      this.summary = summary;
      this.targets = summary.targets.map((target) => this.button(`Name ${target}`, () => ({ target })));
      this.timer = this.button("", () => ({ timed: !this.options.timed }));
      this.obscure = summary.hasObscure ? this.button("Obscure", () => ({ obscure: !this.options.obscure })) : null;
      this.clues = summary.hasClues ? this.button("", () => ({ clues: !this.options.clues })) : null;
      this.holder.replaceChildren(...[...this.targets, this.obscure, this.clues, this.timer].filter(Boolean));
    }
    this.targets.forEach((button, index) => mark(button, summary.targets[index] === options.target));
    mark(this.timer, options.timed);
    if (this.obscure) mark(this.obscure, options.obscure);
    if (this.clues) {
      mark(this.clues, options.clues);
      this.clues.textContent = options.clues ? "Clues: on" : "Clues: off";
    }
    this.timer.textContent = options.timed ? `Timer: ${clockText(secondsFor(summary, options.target) * 1000)}` : "Timer: off";
  }

  button(textContent, change) {
    const button = el("button", { type: "button", className: "setting", textContent });
    button.onclick = () => this.choose({ ...this.options, ...change() });
    return button;
  }
}

export function mark(button, chosen) {
  button.classList.toggle("chosen", chosen);
  button.setAttribute("aria-pressed", chosen);
}

/** `seconds` is the time for the smallest target. */
const secondsFor = ({ seconds, targets }, target) => (target === null ? seconds : (seconds * target) / targets[0]);

/** "5, 10 or 20" */
export const choicesText = (targets) => targets.join(", ").replace(/, (\d+)$/, " or $1");

/** Both controllers edit the TV's saved sound settings. */
export class SoundControls {
  constructor(holder, choose) {
    this.toggle = el("button", { className: "setting" });
    this.toggle.onclick = () => choose({ ...this.sound, muted: !this.sound.muted });
    this.level = el("span", { ariaLive: "polite" });
    const adjust = (textContent, amount) => el("button", {
      textContent, className: "setting", ariaLabel: amount < 0 ? "Quieter" : "Louder",
      onclick: () => choose({ ...this.sound, volume: Math.max(0, Math.min(100, this.sound.volume + amount)) }),
    });
    holder.append(this.toggle, adjust("−", -10), this.level, adjust("+", 10));
  }

  show(sound) {
    this.sound = sound;
    this.toggle.textContent = sound.muted ? "TV sound: off" : "TV sound: on";
    mark(this.toggle, !sound.muted);
    this.level.textContent = sound.volume + "%";
  }
}
