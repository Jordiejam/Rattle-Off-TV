/** Builds an element. Text always goes in as text, so names and quizzes can't inject markup. */
export function el(tag, props = {}, ...children) {
  const node = Object.assign(document.createElement(tag), props);
  node.append(...children.filter((child) => child !== null && child !== undefined));
  return node;
}

/** "Ann", "Ann and Bob" or "Ann, Bob and Cat" */
export const listed = (names) => names.join(", ").replace(/, ([^,]*)$/, " and $1");

export const $ = (id) => document.getElementById(id);

/** Shows the one section named after the current phase. */
export function showOnly(name) {
  document.querySelectorAll("[data-view]").forEach((view) => (view.hidden = view.dataset.view !== name));
}

/** Quizzes by category and then subcategory, in the order they came. Those without a subcategory go under General. */
export function byCategory(quizzes) {
  const categories = new Map();
  for (const quiz of quizzes) {
    const subcategory = quiz.subcategory ?? "General";
    if (!categories.has(quiz.category)) categories.set(quiz.category, new Map());
    const subcategories = categories.get(quiz.category);
    subcategories.set(subcategory, [...(subcategories.get(subcategory) ?? []), quiz]);
  }
  return categories;
}

/** The category and subcategory a quiz is in, or nulls. */
export function placeOf(categories, id) {
  for (const [category, subcategories] of categories) {
    for (const [subcategory, quizzes] of subcategories) {
      if (quizzes.some((quiz) => quiz.id === id)) return { category, subcategory };
    }
  }
  return { category: null, subcategory: null };
}

/** What a screen should be showing. Between a tournament's quizzes, it takes the lobby's place. */
export const viewOf = ({ phase, tournament }) => (phase === "lobby" && tournament ? "tournament" : phase);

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

  set(remaining, format = clockText, hurry = 15000) {
    this.endsAt = remaining === null ? null : performance.now() + remaining;
    this.format = format;
    this.hurry = hurry;
    this.draw();
  }

  draw() {
    if (this.endsAt === null || this.endsAt === undefined) return;
    const left = Math.max(0, this.endsAt - performance.now());
    this.onTick?.(left);
    for (const node of this.nodes) {
      node.textContent = this.format(left);
      node.classList.toggle("hurry", left < this.hurry);
    }
  }
}

const COLOURS = 8;
/** The theme decides what each one looks like. */
export const colourOf = (player) => `var(--player-${(player.colour % COLOURS) + 1})`;

/** Leave out `total` before a round, when there are no scores to show. */
export function leaderboard(players, { total, finished = false } = {}) {
  return players.map((player, index) => {
    const row = placeRow({
      place: index + 1,
      name: player.name,
      note: finished ? (player.earned === null || player.earned === undefined ? "" : `+${player.earned}`) : !player.connected ? "reconnecting" : player.hasWon ? "has won" : player.done ? "done" : player.givingUp ? "⚑" : "",
      score: total ? player.score : "",
      colour: colourOf(player),
      progress: total ? player.score / total : 0,
    });
    row.classList.toggle("away", !player.connected);
    return row;
  });
}

export function placeRow({ place, name, note, score, colour, progress }) {
  const row = el("li", { className: "racer" },
    el("span", { className: "place", textContent: place }),
    el("span", { className: "name", textContent: name }),
    el("span", { className: "note", textContent: note }),
    el("span", { className: "score", textContent: score }));
  row.style.setProperty("--colour", colour);
  row.style.setProperty("--progress", progress);
  return row;
}

/** What to say about a guess, on the phone it came from and on the TV. */
export const guessReply = ({ outcome, answer, text, note }, potato = false) => note ?? ({ found: `✓ ${answer}`, already: potato ? "Already said" : `Already got ${answer}`, miss: "Not on the list", wrong: `Not ${text.trim()}`, known: `${answer} is too well known`, used: `You’ve used ${answer} before` })[outcome];

/** Everyone's wins on this TV. */
export function winsTable(standings) {
  const most = Math.max(1, ...standings.map(({ wins }) => wins));
  return standings.map(({ name, wins, races }, index) => placeRow({
    place: index + 1,
    name,
    note: `${races} race${races === 1 ? "" : "s"}`,
    score: wins,
    colour: "var(--accent)",
    progress: wins / most,
  }));
}

/** People's and teams' scores at one quiz, saying how many `tries` they've had if given. */
function scoresTable(records, total, tries) {
  return records.map(({ name, score, millis, team }, index) => placeRow({
    place: index + 1,
    name,
    note: [team && "team", clockText(millis), tries && triesText(tries[name])].filter(Boolean).join(", "),
    score,
    colour: "var(--accent)",
    progress: score / total,
  }));
}

export const triesText = (tries) => `${tries} tr${tries === 1 ? "y" : "ies"}`;

/** What stops a round when a team has company. */
export const TEAMS_PLAY_ALONE = "Teams play alone, so someone has to leave first";

/** A heading and its table, or a line saying why there isn't one yet. */
export function tableSection(title, rows, whenEmpty) {
  return el("section", { className: "table" }, el("h3", { textContent: title }),
    rows.length ? el("ol", {}, ...rows) : el("p", { className: "quiet", textContent: whenEmpty }));
}

/** Everyone's best at a quiz, and what they got the first time. `most` is how many rows each has room for. */
export function quizSections(quiz, state, most) {
  if (!quiz || !state?.selected) return [tableSection("Best scores", [], "Pick a quiz to see its scores.")];
  const total = mostFor(quiz, [...state.bests, ...state.firsts]);
  return [
    tableSection(`Best: ${quiz.title}`, scoresTable(state.bests.slice(0, most), total, state.tries), "No scores yet."),
    tableSection("First attempts", scoresTable(state.firsts.slice(0, most), total), "No first attempts yet."),
  ];
}

/** Everyone's colour and score in one line, for above a race. */
export function scoreStrip(players, total) {
  return players.map((player) => {
    const chip = el("li", { className: player.connected ? "" : "away" },
      el("span", { textContent: player.name }), el("strong", { textContent: player.score }), player.hasWon ? "★" : player.done ? "✓" : player.givingUp ? "⚑" : null);
    chip.style.setProperty("--colour", colourOf(player));
    chip.style.setProperty("--progress", player.score / total);
    return chip;
  });
}

/** What a full bar stands for: every answer, or in hot potato, which has no end, the most anyone got. */
export const mostFor = (quiz, results) => (quiz.potato ? Math.max(1, ...results.map(({ score }) => score)) : quiz.slots.length);

/** Whether a round beat the best score or what that is, for as long as it was one that could. */
export function showRecord(node, quiz, { players, options, newRecord, bests }) {
  node.hidden = quiz.potato ? players.length > 1 : !options.timed || options.firstToIt;
  node.textContent = newRecord ? "New best score on this TV!" : recordText(bests, quiz);
}

const promptsText = (count) => `${count} prompt${count === 1 ? "" : "s"}`;

/** What to say between an unlimited run's prompts. */
export function betweenText({ players, timedOut }, { target }) {
  const [first] = players;
  if (players.length === 1) return first.score >= target ? `Well done, that’s ${target}!` : timedOut ? `Time’s up! You got ${first.score} of ${target}` : `You got ${first.score} of ${target}`;
  return !first.score ? "Nobody got any!" : first.score >= target ? `${first.name} got ${target} first!` : `${timedOut ? "Time’s up! " : ""}${first.name} wins with ${first.score}`;
}

/** How a whole unlimited run went, for one person or for everyone. */
export function runVerdict({ players, run }) {
  const [first, second] = players;
  if (!run.played) return "No prompts finished";
  if (!second) return `${first.score} of ${promptsText(run.played)} done`;
  return !first.score ? "Nobody got any!" : first.score === second.score ? "It’s a draw" : `${first.name} wins`;
}

export function runDetails({ players, run }) {
  const skipped = run.skipped ? `, ${run.skipped} skipped` : "";
  return players.length > 1 ? `Prompts won, out of ${run.played}${skipped}` : `${run.named} answer${run.named === 1 ? "" : "s"}${skipped}`;
}

/** The countdown to a round. */
export const countInText = (left) => Math.ceil(left / 1000) || "Go!";

export const pointsText = (points) => `${points} point${points === 1 ? "" : "s"}`;

export function recordText([record], quiz) {
  if (record && quiz.potato) return `Best alone: ${pointsText(record.score)} by ${record.name}`;
  const total = quiz.slots.length;
  return record ? `Best so far: ${record.score}/${total} by ${record.name}, last answer at ${clockText(record.millis)}` : "No best score yet";
}
