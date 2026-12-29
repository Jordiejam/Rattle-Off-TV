/** Builds an element. Text always goes in as text, so names and quizzes can't inject markup. */
export function el(tag, props = {}, ...children) {
  const node = Object.assign(document.createElement(tag), props);
  node.append(...children.filter((child) => child !== null && child !== undefined));
  return node;
}

export const $ = (id) => document.getElementById(id);

/** Shows the one section named after the current phase. */
export function showOnly(name) {
  document.querySelectorAll("[data-view]").forEach((view) => (view.hidden = view.dataset.view !== name));
}

/** Quizzes by category, in the order they came. */
export function byCategory(quizzes) {
  const categories = new Map();
  for (const quiz of quizzes) categories.set(quiz.category, [...(categories.get(quiz.category) ?? []), quiz]);
  return categories;
}

/** The category a quiz is in, or null. */
export const categoryOf = (categories, id) => [...categories].find(([, quizzes]) => quizzes.some((quiz) => quiz.id === id))?.[0] ?? null;

export function clockText(millis) {
  const seconds = Math.ceil(millis / 1000);
  return `${Math.floor(seconds / 60)}:${String(seconds % 60).padStart(2, "0")}`;
}

/** Counts down between updates, writing to every element it was given. */
export class Countdown {
  constructor(...nodes) {
    this.nodes = nodes;
    setInterval(() => this.draw(), 100);
  }

  set(remaining, format = clockText) {
    this.endsAt = remaining === null ? null : performance.now() + remaining;
    this.format = format;
    this.draw();
  }

  draw() {
    if (this.endsAt === null || this.endsAt === undefined) return;
    const left = Math.max(0, this.endsAt - performance.now());
    for (const node of this.nodes) {
      node.textContent = this.format(left);
      node.classList.toggle("hurry", left < 15000);
    }
  }
}

const COLOURS = 8;
/** The theme decides what each one looks like. */
export const colourOf = (player) => `var(--player-${(player.colour % COLOURS) + 1})`;

/** Leave out `total` before a round, when there are no scores to show. */
export function leaderboard(players, { total, finished = false } = {}) {
  return players.map((player, index) => {
    const row = el("li", { className: "racer" + (player.connected ? "" : " away") },
      el("span", { className: "place", textContent: index + 1 }),
      el("span", { className: "name", textContent: player.name }),
      el("span", { className: "note", textContent: finished ? "" : !player.connected ? "reconnecting" : player.done ? "done" : "" }),
      el("span", { className: "score", textContent: total ? player.score : "" }));
    row.style.setProperty("--colour", colourOf(player));
    row.style.setProperty("--progress", total ? player.score / total : 0);
    return row;
  });
}

/** Everyone's colour and score in one line, for above a race. */
export function scoreStrip(players, total) {
  return players.map((player) => {
    const chip = el("li", { className: player.connected ? "" : "away" },
      el("span", { textContent: player.name }), el("strong", { textContent: player.score }), player.done ? "✓" : null);
    chip.style.setProperty("--colour", colourOf(player));
    chip.style.setProperty("--progress", player.score / total);
    return chip;
  });
}

export function recordText(record, total) {
  return record ? `Best so far: ${record.score}/${total} by ${record.name}, last answer at ${clockText(record.millis)}` : "No best score yet";
}
