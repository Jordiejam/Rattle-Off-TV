import { clockText, el } from "./ui.js";

/** How the selected quiz can be played: how many to name, if that's a choice, and whether it's timed. */
export class SettingsPicker {
  /** `choose` is given the new options whenever one is pressed. */
  constructor(holder, choose) {
    this.holder = holder;
    this.choose = choose;
  }

  /** `summary` is the quiz from the library. Without one there's nothing to set. Some settings only matter `inCompany`. */
  show(summary, options, inCompany) {
    this.holder.hidden = !summary;
    if (!summary) return;
    this.options = options;
    // Only made afresh for another quiz, so that a TV remote keeps its place.
    if (summary !== this.summary) {
      this.summary = summary;
      this.targets = summary.targets.map((target) => el("button", { type: "button", textContent: target, ariaLabel: `Name ${target}`, onclick: () => this.change({ target }) }));
      this.level = summary.isDealt ? new Switch("Level", (hard) => this.change({ hard })) : null;
      const count = this.targets.length ? option("Name", el("span", { className: "choices" }, ...this.targets)) : null;
      this.obscure = summary.hasObscure ? new Switch("Obscure", (obscure) => this.change({ obscure })) : null;
      this.clues = summary.hasClues ? new Switch("Clues", (clues) => this.change({ clues })) : null;
      this.unlimited = summary.isDealt ? new Switch("Unlimited", (unlimited) => this.change({ unlimited })) : null;
      this.timer = new Switch("Timer", (timed) => this.change({ timed }));
      this.count = count;
      this.potato = this.targets.length ? new Switch("Hot potato", (potato) => this.change({ potato })) : null;
      this.firstToIt = this.targets.length ? null : new Switch("First to it", (firstToIt) => this.change({ firstToIt }));
      this.holder.replaceChildren(...[this.level?.node, this.potato?.node, this.firstToIt?.node, count, this.obscure?.node, this.clues?.node, this.unlimited?.node, this.timer.node].filter(Boolean));
    }
    this.targets.forEach((button, index) => button.setAttribute("aria-pressed", summary.targets[index] === options.target));
    this.level?.show(options.hard, "Hard", "Easy");
    this.obscure?.show(options.obscure);
    this.clues?.show(options.clues);
    this.potato?.show(options.potato);
    this.firstToIt?.show(options.firstToIt);
    if (this.firstToIt) this.firstToIt.node.hidden = !inCompany;
    // Hot potato has its own clock, and goes on until people are out.
    this.timer.node.hidden = options.potato;
    if (this.count) this.count.hidden = options.potato;
    this.unlimited?.show(options.unlimited);
    if (this.unlimited) this.unlimited.node.hidden = options.potato;
    this.timer.show(options.timed, clockText(secondsFor(summary, options.target) * 1000));
  }

  change(options) {
    this.choose({ ...this.options, ...options });
  }
}

/** A setting's name with what changes it. */
const option = (label, control) => el("div", { className: "option" }, el("span", { className: "label", textContent: label }), control);

/** A setting that's on or off, pressed anywhere along it. Phones draw a switch, and the TV writes the value out. */
export class Switch {
  /** `choose` is given what it would change to. */
  constructor(label, choose) {
    this.value = el("span", { className: "value" });
    this.node = el("button", { type: "button", className: "option" }, el("span", { className: "label", textContent: label }), this.value, el("i", { className: "switch" }));
    this.node.setAttribute("role", "switch");
    this.node.onclick = () => choose(!this.on);
  }

  /** `detail` is written instead of "On", and `offDetail` instead of "Off". Phones show them beside the switch. */
  show(on, detail = null, offDetail = null) {
    this.on = on;
    this.value.classList.toggle("detail", (on ? detail : offDetail) !== null);
    this.node.setAttribute("aria-checked", on);
    this.value.textContent = on ? detail ?? "On" : offDetail ?? "Off";
  }
}

/** `seconds` is the time for the smallest target. */
const secondsFor = ({ seconds, targets }, target) => (target === null ? seconds : (seconds * target) / targets[0]);

/** "5, 10 or 20" */
export const choicesText = (targets) => targets.join(", ").replace(/, (\d+)$/, " or $1");

/** Both controllers edit the TV's saved sound settings. */
export class SoundControls {
  constructor(holder, choose) {
    this.toggle = new Switch("TV sound", (on) => choose({ ...this.sound, muted: !on }));
    const adjust = (textContent, amount) => el("button", {
      type: "button", textContent, className: "step", ariaLabel: amount < 0 ? "Quieter" : "Louder",
      onclick: () => choose({ ...this.sound, volume: Math.max(0, Math.min(100, this.sound.volume + amount)) }),
    });
    this.level = el("span", { className: "volume", ariaLive: "polite" });
    holder.append(this.toggle.node, option("Volume", el("span", {}, adjust("−", -10), this.level, adjust("+", 10))));
  }

  show(sound) {
    this.sound = sound;
    this.toggle.show(!sound.muted);
    this.level.textContent = sound.volume + "%";
  }
}
