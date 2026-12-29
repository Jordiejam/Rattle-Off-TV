import { GameSounds } from "./game-sounds.js";
import { SoundPlayer } from "./sound-player.js";
import { BoardHolder } from "./board.js";
import { Connection } from "./connection.js";
import { PotatoTable, secondsText } from "./potato.js";
import { choicesText, SettingsPicker, SoundControls } from "./settings.js";
import { applyTheme, applyTint, followButton, subTintOf, THEMES, tintOf } from "./theme.js";
import { $, byCategory, colourOf, Countdown, clockText, el, guessReply, leaderboard, mostFor, placeOf, pointsText, quizSections, recordText, scoreStrip, showOnly, tableSection, winsTable } from "./ui.js";

const CONFIRM_MILLIS = 3000;
const SMALLEST_NAME = 0.58; // Of the usual size
const MOST_ROWS = 8; // In a leaderboard table
const MOST_QUIZ_ROWS = 6; // When two of them share a column
const LEVELS = { easy: "Easy", medium: "Medium", hard: "Hard" };
const TALL_MAP = 1.35; // Width over height. Below this, scores fit beside the map without shrinking it

followButton("mode");
$("mode").addEventListener("click", tellApp);

const player = new SoundPlayer();
const sounds = new GameSounds(player);
for (const event of ["keydown", "pointerdown"]) document.addEventListener(event, () => player.resume());
const board = new BoardHolder($("board"), { paged: true });
const potato = new PotatoTable($("potato"));
const clock = new Countdown($("round-clock"), potato.clock);
const countdown = new Countdown($("countdown-number"));
clock.onTick = countdown.onTick = (left) => sounds.tick(left);
let quiz = null;
let state = null;
let justPicked = false;
let library = [];
let categories = new Map();
let openCategory = null; // While null, the lobby lists the categories instead
let openSubcategory = null; // While null, it lists the open category's subcategories
let instead = null; // What the lobby shows in place of the quizzes: "themes" or "leaderboard"
let standings = [];
let hasAdditions = false;

const connection = new Connection("?tv", {
  onOpen: showAddress,
  onStatus() {
    sounds.reset();
    countdown.set(null);
    clock.set(null);
  },
  onUpdate: (update) => updates[update.type]?.(update),
});

const updates = {
  sound({ sound: value }) {
    sound.show(value);
    player.setMuted(value.muted);
    player.setVolume(value.volume);
  },
  theme({ id }) {
    applyTheme(id);
    player.setTheme(document.documentElement.dataset.theme);
    syncLauncher();
    markChosen();
    fitNames();
    if (state) tellApp();
  },
  library({ quizzes, additions }) {
    library = quizzes;
    categories = byCategory(quizzes);
    hasAdditions = additions.length > 0;
    open(openCategory, openSubcategory);
  },
  people(update) {
    standings = update.standings;
  },
  quiz(update) {
    quiz = update;
    board.reset(quiz);
  },
  state(update) {
    const previous = state;
    state = update;
    // The host's phone can pick a quiz from any category, so the TV follows.
    if (state.selected && state.selected !== previous?.selected) {
      const { category, subcategory } = placeOf(categories, state.selected);
      open(category, subcategory);
    }
    sounds.update(previous, state, quiz?.slots.length);
    render(previous?.phase);
    if (state.potato && state.phase === "playing") potato.show(previous, state);
    // Its settings and the note take room from the shelf, which mustn't hide the quiz they're for.
    if (state.selected !== previous?.selected) buttonFor(state.selected)?.scrollIntoView({ block: "nearest" });
    // Two frames on, all this has been drawn.
    if (!previous) requestAnimationFrame(() => requestAnimationFrame(tellApp));
  },
  guess: showGuess,
};

const sound = new SoundControls($("sound"), (sound) => connection.send("sound", { sound }));
const settings = new SettingsPicker($("settings"), (options) => connection.send("options", { options }));

const buttonFor = (key) => [...document.querySelectorAll(".quiz")].find((button) => button.dataset.key === key);

/** Which of these groups to open: the only one, the one asked for, or null to list them all. */
const pickFrom = (groups, name) => (groups.size === 1 ? [...groups.keys()][0] : groups.has(name) ? name : null);

/** Whether the quizzes showing are only part of a category that has several subcategories. */
const inSubcategory = () => openSubcategory !== null && categories.get(openCategory).size > 1;

/** Shows a subcategory's quizzes, a category's subcategories if it has several, or every category. */
function open(category = null, subcategory = null) {
  const focused = document.activeElement.dataset.key;
  openCategory = pickFrom(categories, category);
  const subcategories = categories.get(openCategory);
  openSubcategory = subcategories ? pickFrom(subcategories, subcategory) : null;
  instead = null;
  if (openCategory === null) fill("categories", "Pick a category", [...categories].map(categoryButton));
  else if (openSubcategory === null) fill("categories", openCategory, [...subcategories].map(subcategoryButton));
  else fill("quizzes", inSubcategory() ? openSubcategory : openCategory, subcategories.get(openSubcategory).map(quizButton));
  $("back").hidden = openCategory === null || (categories.size === 1 && !inSubcategory());
  $("back").ariaLabel = inSubcategory() ? `All ${openCategory}` : "All categories";
  applyTint(tintOf(categories, openCategory));
  // The buttons are new, so the remote needs putting back where it was.
  if (focused) (buttonFor(focused) ?? firstQuiz())?.focus();
}

function openInstead(kind, title, nodes) {
  instead = kind;
  fill(kind, title, nodes);
  $("back").hidden = false;
  $("back").ariaLabel = "Back to quizzes";
}

// The launcher belongs to this TV. Phones always follow the game.
const launcherChoices = [{ id: "auto", name: "Follow theme" }, ...THEMES];
let launcher = launcherChoices.find(choice => choice.id === localStorage.getItem("launcher")) ?? launcherChoices[0];

function syncLauncher() {
  window.tvApp?.setLauncher?.(launcher.id === "auto" ? document.documentElement.dataset.theme : launcher.id);
}

/** Lets the TV app take its loading screen away, and match it to this look next time. */
function tellApp() {
  const look = getComputedStyle(document.documentElement);
  const colour = (name) => look.getPropertyValue(name).trim();
  window.tvApp?.showing?.(document.documentElement.dataset.theme, colour("--ground"), colour("--strong"));
}

function launcherButton() {
  const button = el("button", { className: "quiz" });
  button.style.gridColumn = "1 / -1";
  const label = () => button.textContent = "App icon · " + launcher.name;
  button.onclick = () => {
    launcher = launcherChoices[(launcherChoices.indexOf(launcher) + 1) % launcherChoices.length];
    localStorage.setItem("launcher", launcher.id);
    label();
    syncLauncher();
  };
  label();
  return button;
}

function openThemes() {
  const choices = THEMES.map(themeButton);
  if (window.tvApp?.setLauncher) choices.push(launcherButton());
  openInstead("themes", "Themes", choices);
  firstQuiz().focus();
}

function openLeaderboard() {
  openInstead("leaderboard", "Leaderboard", [
    tableSection("Most wins", winsTable(standings.filter(({ races }) => races).slice(0, MOST_ROWS)), "Race someone to get on here."),
    el("div", { className: "tables" }, ...quizSections(quiz, state, MOST_QUIZ_ROWS)),
  ]);
}

function fill(kind, title, nodes) {
  $("shelf").dataset.kind = kind;
  $("shelf").replaceChildren(...nodes);
  $("shelf-title").textContent = title;
  $("leaderboard").hidden = $("themes").hidden = instead !== null;
  $("sound").hidden = $("mode").hidden = kind !== "themes";
  $("picked-quiz").hidden = $("start").hidden = kind === "themes";
  $("more").hidden = hasAdditions || instead !== null;
  showSettings();
  markChosen();
  markPlayed();
}

/** Out of the themes or leaderboard, or up a level with the remote on the group just left. */
function stepBack() {
  if (instead) {
    const opener = $(instead);
    open(openCategory, openSubcategory);
    opener.focus();
    return;
  }
  const up = inSubcategory() ? openCategory : null;
  const left = inSubcategory() ? openSubcategory : openCategory;
  open(up);
  buttonFor(left)?.focus();
}

function tile(key, title, detail) {
  const button = el("button", { className: "quiz" }, el("strong", { textContent: title }), el("span", { textContent: detail }));
  button.dataset.key = key;
  return button;
}

/** Drawn in its own theme, as a sample. */
function themeButton({ id, name }) {
  const button = el("button", { className: "quiz theme" }, el("strong", { textContent: name }),
    el("span", { className: "swatches" }, ...[0, 1, 2, 3].map((colour) => {
      const swatch = el("i");
      swatch.style.setProperty("--colour", colourOf({ colour }));
      return swatch;
    })));
  button.dataset.key = button.dataset.theme = id;
  button.onclick = () => connection.send("theme", { id });
  return button;
}

function groupButton(name, total, tint, onclick) {
  const button = tile(name, name, `${total} quiz${total === 1 ? "" : "zes"}`);
  button.dataset.tint = tint;
  button.onclick = onclick;
  return button;
}

const categoryButton = ([category, subcategories]) =>
  groupButton(category, [...subcategories.values()].flat().length, tintOf(categories, category), () => open(category));

const subcategoryButton = ([subcategory, quizzes], index) =>
  groupButton(subcategory, quizzes.length, subTintOf(tintOf(categories, openCategory), index), () => open(openCategory, subcategory));

function quizButton(summary) {
  const button = tile(summary.id, summary.title, summary.targets.length ? `Name any ${choicesText(summary.targets)}`
    : `${summary.drawnFrom ? `${summary.total} of ${summary.drawnFrom} at random` : `${summary.total} answers`}, ${clockText(summary.seconds * 1000)}${summary.isMap ? ", map" : ""}`);
  button.append(el("b", { className: `level ${summary.difficulty}`, textContent: LEVELS[summary.difficulty] }));
  button.onclick = () => {
    justPicked = state?.players.length > 0;
    connection.send("select", { id: summary.id });
    if (state?.selected === summary.id) offerStart();
  };
  return button;
}

/** Start only becomes pressable once the server confirms the pick, so moving to it waits for that. */
function offerStart() {
  if (!justPicked || $("start").disabled) return;
  justPicked = false;
  $("start").focus();
}

/** The key of the button that leads to a quiz from what's open now, if there is one. */
function keyShowing(id) {
  if (openSubcategory !== null) return id;
  const { category, subcategory } = placeOf(categories, id);
  if (openCategory === null) return category;
  return category === openCategory ? subcategory : null;
}

function markChosen() {
  const chosen = instead === "themes" ? document.documentElement.dataset.theme : state?.selected && keyShowing(state.selected);
  document.querySelectorAll(".quiz").forEach((button) => button.classList.toggle("chosen", button.dataset.key === chosen));
}

/** Ticks the quizzes that someone here has played before. */
function markPlayed() {
  document.querySelectorAll('[data-kind="quizzes"] .quiz').forEach((button) => button.classList.toggle("played", Boolean(state?.played.includes(button.dataset.key))));
}

/** The TV's address can change between games, so it's looked up on every connection. */
async function showAddress() {
  const address = await (await fetch("/join")).text();
  $("address").textContent = address.replace("http://", "");
  $("qr").src = `/join.svg?${encodeURIComponent(address)}`;
}

function render(previous) {
  const { phase, players } = state;
  const moved = phase !== previous;
  showOnly(phase === "playing" || phase === "finished" ? "round" : phase);
  if (phase === "lobby") renderLobby();
  if (phase === "countdown") {
    if (moved) {
      board.reset(quiz);
      clearGuess();
    }
    $("countdown-title").textContent = quiz.title;
    $("countdown-note").textContent = quiz.potato ? "Name one nobody’s said before your time runs out. The most points wins" : players.length > 1 ? "The TV shows who’s got what, but the answers stay on your phone" : "Type your answers on your phone";
    countdown.set(state.remaining, (left) => Math.ceil(left / 1000) || "Go!");
  }
  if (phase === "playing" || phase === "finished") renderRound(phase === "finished");
  if (moved) {
    if (phase !== "countdown") countdown.set(null);
    if (phase !== "playing") clock.set(null);
    focusFirst(phase);
  }
}

function renderLobby() {
  $("lobby-players").replaceChildren(...state.players.map((player) => {
    const chip = el("li", { textContent: player.name });
    chip.style.setProperty("--colour", colourOf(player));
    return chip;
  }));
  $("start").disabled = !state.players.length || !state.selected;
  $("picked").textContent = library.find(({ id }) => id === state.selected)?.title ?? "";
  $("lobby-note").textContent = !state.players.length ? "Waiting for someone to join"
    : !state.selected ? "Pick a quiz"
    : state.options.potato && state.players.length > 1 ? "The most points wins"
    : state.options.potato ? (state.bests.length ? recordText(state.bests, quiz) : "No best score yet")
    : !state.options.timed ? "Not scored"
    : state.bests.length ? `Best: ${state.bests[0].score}/${quiz.slots.length} by ${state.bests[0].name}` : "No best score yet";
  if (instead === "leaderboard") openLeaderboard();
  showSettings();
  markChosen();
  markPlayed();
  offerStart();
  fitNames();
}

function showSettings() {
  const summary = instead ? null : library.find(({ id }) => id === state?.selected);
  settings.show(summary, state?.options);
}

/** Shrinks the players' names until everyone's fits, as the Update button can leave little room. */
function fitNames() {
  const names = $("lobby-players");
  for (let size = 1; size >= SMALLEST_NAME; size -= 0.05) {
    names.style.fontSize = `${size}em`;
    if ([names, ...names.children].every((node) => node.scrollHeight <= node.clientHeight && node.scrollWidth <= node.clientWidth)) return;
  }
}

document.fonts.addEventListener("loadingdone", fitNames);

function renderRound(finished) {
  const { players } = state;
  const total = mostFor(quiz, players);
  const solo = players.length === 1;
  $("round").dataset.shape = quiz.map && quiz.map.width / quiz.map.height < TALL_MAP ? "tall" : "wide";
  $("round").dataset.stage = finished ? "finished" : "playing";
  $("round").style.setProperty("--winner", colourOf(players[0]));
  $("round-title").textContent = quiz.title;
  const passing = quiz.potato && !finished;
  $("potato").hidden = !passing;
  $("round-body").hidden = passing;
  $("round-clock").hidden = state.remaining === null || passing;
  if (passing) clock.set(state.remaining, secondsText, 3000);
  else clock.set(state.remaining);
  $("round-count").textContent = quiz.potato ? `${state.potato.saidCount} said` : solo ? `${players[0].score} / ${total}` : finished ? "" : `out of ${total}`;
  $("side").hidden = !finished;
  $("strip").hidden = solo || finished || passing;
  $("guess").hidden = !solo || finished || passing;
  $("round").style.setProperty("--players", players.length);
  $("side").classList.toggle("crowded", players.length > 4);
  $("strip").replaceChildren(...scoreStrip(players, total));
  $("racers").replaceChildren(...leaderboard(players, { total, finished }));
  $("racers").hidden = solo;
  for (const id of ["verdict", "after", "record", "source"]) $(id).hidden = !finished;
  if (finished) {
    $("verdict").textContent = verdict(players, total);
    $("verdict").style.setProperty("--longest", Math.max(...$("verdict").textContent.split(" ").map((word) => word.length)));
    $("record").hidden = quiz.potato ? !solo : !state.options.timed;
    $("record").textContent = state.newRecord ? "New best score on this TV!" : recordText(state.bests, quiz);
    $("source").textContent = quiz.source ?? "";
  }
  if (!passing) board.show(state, solo ? players[0].id : null);
  if (quiz.pickClue && (finished || !solo)) board.pick(null);
}

/** Playing alone or in hot potato, so that a team sharing one phone can all see what's being typed and how it went. */
function showGuess(update) {
  if (quiz.potato) return potato.showGuess(update);
  if (quiz.pickClue) board.pick(update.clue);
  const replying = update.outcome !== "miss" || update.entry === "enter";
  if (!update.text.trim()) {
    // The phone empties its box after an answer, which shouldn't take the reply away.
    if (!$("guess-reply").textContent) clearGuess();
    return;
  }
  $("guess-text").textContent = update.text;
  $("guess-reply").textContent = replying ? guessReply(update) : "";
  $("guess-reply").className = update.outcome;
}

function clearGuess() {
  $("guess-text").textContent = $("guess-reply").textContent = "";
  potato.clear();
}

function verdict(players, total) {
  const [first] = players;
  if (quiz.potato && players.length === 1) return `${first.name} got ${pointsText(first.score)}`;
  if (players.length > 1) return first.score ? `${first.name} wins` : "Nobody got any!";
  return first.score === total ? (quiz.target ? `That’s ${total}!` : "Every single one!") : `${first.name} got ${first.score} of ${total}`;
}

$("start").onclick = () => connection.send("start");
$("again").onclick = () => connection.send("start");
$("another").onclick = () => connection.send("lobby");
$("back").onclick = stepBack;
$("themes").onclick = openThemes;
$("leaderboard").onclick = () => {
  openLeaderboard();
  $("back").focus();
};

/** Called by the TV app with its version, and the newer one if there is one. */
window.showVersion = (installed, newer) => {
  $("version").textContent = installed;
  $("update").hidden = !newer;
  $("update").disabled = false;
  $("update").textContent = `Update to ${newer}`;
  fitNames();
};

$("update").onclick = () => {
  $("update").disabled = true;
  $("update").textContent = "Downloading…";
  $("version").textContent = "Rattle Off closes to update. Open it again afterwards.";
  fitNames();
  window.tvApp.update();
};

/* Remote control: arrows move to the nearest button, OK presses it, Back steps out. */

function focusFirst(phase) {
  if (phase === "finished") $("again").focus();
  if (phase === "lobby") (firstQuiz() ?? $("back")).focus();
}

const firstQuiz = () => document.querySelector(".quiz.chosen") ?? document.querySelector(".quiz");

const DIRECTIONS = { ArrowUp: [0, -1], ArrowDown: [0, 1], ArrowLeft: [-1, 0], ArrowRight: [1, 0] };

function moveFocus([dx, dy]) {
  const buttons = [...document.querySelectorAll("button:enabled")].filter((button) => button.offsetParent);
  const current = document.activeElement;
  if (!buttons.includes(current)) return buttons[0]?.focus();
  const from = current.getBoundingClientRect();
  const distance = (button) => {
    const to = button.getBoundingClientRect();
    const across = (to.left + to.right - from.left - from.right) / 2;
    const down = (to.top + to.bottom - from.top - from.bottom) / 2;
    const ahead = across * dx + down * dy;
    return ahead > 1 ? ahead + 3 * Math.abs(across * dy + down * dx) : Infinity;
  };
  const nearest = buttons.reduce((best, button) => (distance(button) < distance(best) ? button : best), current);
  if (nearest !== current) sounds.navigate();
  nearest.focus();
  nearest.scrollIntoView({ block: "nearest", behavior: "smooth" });
}

let confirming = null;

/** Called by the TV app's Back button. Returns false when there's nowhere left to go but out. */
window.goBack = () => {
  if (!state) return false;
  if (state.phase === "lobby") {
    if ($("back").hidden) return false;
    stepBack();
    return true;
  }
  if (state.phase === "finished") {
    connection.send("lobby");
  } else if (confirming) {
    hideToast();
    connection.send("end");
  } else {
    $("toast").textContent = "Press back again to end the round";
    $("toast").hidden = false;
    confirming = setTimeout(hideToast, CONFIRM_MILLIS);
  }
  return true;
};

function hideToast() {
  clearTimeout(confirming);
  confirming = null;
  $("toast").hidden = true;
}

addEventListener("keydown", (event) => {
  if (event.key === "Escape") window.goBack();
  if (!DIRECTIONS[event.key]) return;
  event.preventDefault();
  moveFocus(DIRECTIONS[event.key]);
});
