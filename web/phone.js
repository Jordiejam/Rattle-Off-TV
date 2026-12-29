import { BoardHolder } from "./board.js";
import { Connection } from "./connection.js";
import { focusWhenTyping, laptop, QuizList } from "./laptop.js";
import { joinAs, keepPlayer, memory } from "./player.js";
import { hearts, PotatoTurn, secondsText } from "./potato.js";
import { SettingsPicker, SoundControls, Switch } from "./settings.js";
import { applyTheme, applyTint, followDevice, tintOf } from "./theme.js";
import { $, byCategory, colourOf, Countdown, el, guessReply, leaderboard, mostFor, placeOf, pointsText, quizSections, recordText, showOnly, tableSection, winsTable } from "./ui.js";

const PAUSE_MILLIS = 900;

followDevice();

keepPlayer();

const board = new BoardHolder($("board"));
const clock = new Countdown($("clock"));
const potato = new PotatoTurn($("potato"), $("said"));
const countdown = new Countdown($("countdown-number"));
let quiz = null;
const quizList = new QuizList($("find"), $("quizzes"), (id) => connection.send("select", { id }), $("start"));
let picked = null; // The clue being answered, in a quiz where players pick one
let library = [];
let categories = new Map();
let state = null;
let me = null;
let joining = Boolean(memory.get("token"));
let people = { recent: [], standings: [] };
let playing = []; // Names already in use

$("name").value = memory.get("name") ?? "";
showRegulars();

const connection = new Connection("", {
  onOpen() {
    // Until it's back in, this phone is told what everyone can see, not its own part of it.
    me = null;
    if (joining) join();
  },
  onUpdate: (update) => updates[update.type]?.(update),
  onStatus: (online) => ($("offline").hidden = online),
});

const updates = {
  joined({ id, token }) {
    me = id;
    memory.set("token", token);
    // Whatever was being typed when the connection dropped still counts.
    if ($("guess").value) guess("paused");
  },
  nameTaken({ name }) {
    leaveGame();
    $("join-note").textContent = `${name} is already playing. Pick another name.`;
  },
  people(update) {
    people = update;
    showRegulars();
  },
  sound: ({ sound: value }) => sound.show(value),
  theme: ({ id }) => applyTheme(id),
  library({ quizzes }) {
    library = quizzes;
    categories = byCategory(quizzes);
    $("quiz").replaceChildren(
      el("option", { value: "", textContent: "Pick a quiz", disabled: true }),
      ...[...categories].flatMap(([category, subcategories]) => [...subcategories].map(([subcategory, group]) =>
        el("optgroup", { label: subcategories.size > 1 ? `${category}: ${subcategory}` : category },
          ...group.map((q) => el("option", { value: q.id }))))));
    $("quiz").value = state?.selected ?? "";
    quizList.fill(categories);
    markPlayed();
  },
  quiz(update) {
    quiz = update;
    board.reset(quiz);
  },
  state(update) {
    playing = update.players.filter((player) => player.connected).map((player) => player.name);
    showRegulars();
    if (me === null) return;
    const previous = state;
    state = update;
    render(previous?.phase);
    // Anything typed while waiting goes in now.
    if (myTurn() && previous?.potato?.turn !== state.potato.turn && $("guess").value.trim()) guess("paused");
  },
  guess: showFeedback,
};

const sound = new SoundControls($("sound"), (sound) => connection.send("sound", { sound }));
const noRepeats = new Switch("No repeats", (on) => connection.send("noRepeats", { on }));
noRepeats.node.querySelector(".label").append(el("small", { textContent: "Answers you’ve used before don’t count when playing alone" }));
const resetUsed = el("button", { type: "button", className: "option" });
resetUsed.onclick = () => confirm("Let yourself use all of this quiz’s answers again?") && connection.send("resetUsed");
$("repeats").append(noRepeats.node, resetUsed);
const settings = new SettingsPicker($("settings"), (options) => connection.send("options", { options }));

function join() {
  joining = true;
  joinAs(connection);
}

$("join").onsubmit = (event) => {
  event.preventDefault();
  joinWithName($("name").value);
};

function joinWithName(name) {
  $("join-note").textContent = "";
  memory.set("name", name);
  join();
}

/** Everyone who has played on this TV before and isn't already in. */
function showRegulars() {
  const free = people.recent.filter((name) => !playing.includes(name));
  $("regulars").hidden = !free.length;
  $("name-label").textContent = free.length ? "Or type a new name" : "What should we call you?";
  $("people").replaceChildren(...free.map((name) => {
    const button = el("button", { type: "button", textContent: name });
    button.onclick = () => joinWithName(name);
    return button;
  }));
}

function render(previous) {
  const { phase } = state;
  const moved = phase !== previous;
  applyTint(tintOf(categories, placeOf(categories, state.selected).category));
  showOnly(phase === "playing" || phase === "finished" ? "round" : phase);
  if (phase === "lobby") renderLobby();
  if (phase === "lobby" || phase === "finished") renderScores();
  if (phase === "countdown") {
    if (moved) board.reset(quiz);
    $("countdown-title").textContent = quiz.title;
    countdown.set(state.remaining, (left) => Math.ceil(left / 1000) || "Go!");
  }
  if (phase === "playing" || phase === "finished") renderRound(phase === "finished");
  if (moved && phase === "playing") {
    $("guess").value = "";
    if (quiz.pickClue) pick(nextClue(null));
    $("feedback").textContent = "";
    $("guess").focus();
    board.settle();
  }
  if (moved && phase === "finished") {
    $("guess").blur();
    scrollTo(0, 0);
  }
}

function renderLobby() {
  const isHost = state.hostId === me;
  const host = state.players.find((player) => player.id === state.hostId);
  $("greeting").textContent = `You're in, ${state.players.find((player) => player.id === me)?.name ?? ""}`;
  $("lobby-note").textContent = isHost ? "You're the host. Pick a quiz here or on the TV." : `Waiting for ${host?.name ?? "the host"} to start.`;
  $("lobby-players").replaceChildren(...state.players.map((player) => {
    const chip = el("li", { textContent: player.name, className: player.connected ? "" : "away" });
    chip.style.setProperty("--colour", colourOf(player));
    return chip;
  }));
  $("host-tools").hidden = $("sound").hidden = $("browse").hidden = !isHost;
  $("quiz").value = state.selected ?? "";
  markPlayed();
  const selected = library.find(({ id }) => id === state.selected);
  $("chosen").textContent = selected?.title ?? "Pick a quiz";
  settings.show(selected, state.options);
  $("start").disabled = !state.selected;
  renderRepeats(state.repeats);
}

/** Ticks the quizzes that someone here has played before. */
function markPlayed() {
  quizList.show(state);
  for (const { id, title, total, targets } of library) {
    const option = $("quiz").querySelector(`option[value="${CSS.escape(id)}"]`);
    option.textContent = `${state?.played.includes(id) ? "✓ " : ""}${targets.length ? title : `${title} (${total})`}`;
  }
}

/** Only there when playing alone. */
function renderRepeats(repeats) {
  $("repeats").hidden = !repeats;
  if (!repeats) return;
  noRepeats.show(repeats.barred);
  resetUsed.hidden = !repeats.used;
  resetUsed.textContent = `Reset my ${repeats.used} used answer${repeats.used === 1 ? "" : "s"}`;
}

function renderScores() {
  const wins = winsTable(people.standings);
  if (state.hostId === me) people.standings.forEach(({ name }, index) => wins[index].append(removeButton(name)));
  document.querySelectorAll(".scores > div").forEach((place, index) => place.replaceChildren(
    tableSection("Most wins", index ? winsTable(people.standings) : wins, "Nobody has finished a round yet."),
    ...quizSections(quiz, state)));
}

function removeButton(name) {
  const button = el("button", { textContent: "Remove", ariaLabel: `Remove ${name}` });
  button.onclick = () => confirm(`Remove ${name} and all their scores from this TV?`) && connection.send("forget", { name });
  return button;
}

function renderRound(finished) {
  const mine = state.players.find((player) => player.id === me);
  const total = mostFor(quiz, state.players);
  const isHost = state.hostId === me;
  const passing = quiz.potato && !finished;
  $("play-bar").hidden = finished;
  $("results").hidden = !finished;
  $("give-up").hidden = finished || mine.done;
  $("guess").disabled = mine.done;
  $("guess").placeholder = passing && mine.done ? (me in state.potato.lives ? "Watch the TV" : "You’ll be in the next game") : passing && !myTurn() ? "Get one ready" : mine.done ? "All done. Waiting for the others" : `Type a${/^[aeiou]/i.test(quiz.answerLabel) ? "n" : ""} ${quiz.answerLabel.toLowerCase()}`;
  $("count").replaceChildren(...(passing ? [pointsText(mine.score), hearts(state.potato.lives[me] ?? 0)] : [`${mine.score} / ${total}`]));
  $("potato").hidden = $("said").hidden = !passing;
  $("board").hidden = passing;
  if (passing) potato.show(state, me);
  if (passing && mine.done) $("guess").value = "";
  $("clock").hidden = state.remaining === null;
  if (passing) clock.set(state.remaining, secondsText, 3000);
  else clock.set(state.remaining);
  $("scores").hidden = finished || state.players.length === 1;
  $("scores").querySelector("ol").replaceChildren(...leaderboard(state.players, { total }).map((row, index) => (passing ? withLives(row, state.players[index]) : row)));
  $("keys").hidden = finished || mine.done;
  $("source").textContent = finished ? quiz.source ?? "" : "";
  if (finished) {
    const place = state.players.indexOf(mine) + 1;
    const score = quiz.potato ? pointsText(mine.score) : mine.score;
    $("verdict").textContent = state.players.length === 1 ? (quiz.potato ? score : quiz.target && mine.score === total ? `That’s ${total}!` : `${mine.score} of ${total}`)
      : place === 1 ? `You won with ${score}` : `You came ${ordinal(place)} with ${score}`;
    $("record").hidden = quiz.potato ? state.players.length > 1 : !state.options.timed;
    $("record").textContent = state.newRecord ? "New best score on this TV!" : recordText(state.bests, quiz);
    $("racers").replaceChildren(...leaderboard(state.players, { total, finished }));
    $("host-after").hidden = !isHost;
  }
  if (!passing) board.show(state, me);
  const picking = quiz.pickClue && !finished && !mine.done;
  $("board").classList.toggle("picking", picking);
  $("picked").hidden = !picking;
  document.querySelectorAll(".clue-key").forEach((key) => (key.hidden = !picking));
  if (!picking && quiz.pickClue) board.pick(null);
  else if (picking && (picked === null || picked in state.found)) pick(nextClue(picked));
}

/** Adds how someone is doing in hot potato to their score. */
function withLives(row, { id }) {
  const lives = state.potato.lives[id];
  row.classList.toggle("holding", id === state.potato.holder);
  row.querySelector(".note").replaceChildren(lives ? hearts(lives) : lives === 0 ? "Out" : "Next game");
  return row;
}

function ordinal(n) {
  const ending = { one: "st", two: "nd", few: "rd", other: "th" }[new Intl.PluralRules("en", { type: "ordinal" }).select(n)];
  return n + ending;
}

/** Back to the name box, with nothing tying this phone to who it was. */
function leaveGame() {
  memory.forget("token");
  joining = false;
  me = null;
  state = null;
  showOnly("join");
}

function leave() {
  leaveGame();
  connection.restart();
}

document.querySelectorAll(".leave").forEach((button) => (button.onclick = leave));

/** The first clue still to answer after this one, or before it if `step` is -1, going round to the other end if need be. */
function nextClue(from, step = 1) {
  const { length } = quiz.slots;
  const start = (from ?? -1) + step;
  const order = quiz.slots.map((_, index) => (start + step * index + length * 2) % length);
  return order.find((slot) => !(slot in state.found)) ?? null;
}

function pick(slot) {
  picked = slot;
  board.pick(slot);
  $("picked-clue").textContent = quiz.slots[slot]?.hint ?? "";
  const picture = quiz.slots[slot]?.picture;
  $("picked-picture").hidden = !picture;
  if (picture) $("picked-picture").src = picture;
  // Lets the TV follow along.
  guess("typing");
}

$("board").onclick = ({ target }) => {
  if (!$("board").classList.contains("picking")) return;
  const slot = board.slotOf(target);
  if (slot < 0 || slot in state.found) return;
  pick(slot);
  $("guess").focus({ preventScroll: true });
};
$("skip").onclick = () => {
  pick(nextClue(picked));
  $("guess").focus({ preventScroll: true });
};
// Tapping a clue shouldn't take the typing box's focus, which would hide the keyboard.
for (const id of ["board", "skip"]) $(id).onmousedown = (event) => quiz?.pickClue && event.preventDefault();

/* Guessing: checked on every keystroke, again after a pause, and most forgivingly on enter. With a clue picked, only enter counts. */

let pause = null;

const myTurn = () => state?.phase === "playing" && state.potato?.holder === me;

function guess(entry) {
  clearTimeout(pause);
  if (state?.potato && !myTurn()) return;
  const text = $("guess").value;
  // An emptied box is only worth sending so that the TV can empty its copy.
  if (!text.trim() && entry !== "typing") return;
  connection.send("guess", { text, entry, clue: quiz.pickClue ? picked : null });
  $("guess").dataset.entry = entry;
  if (entry === "typing" && text.trim() && !quiz.pickClue) pause = setTimeout(() => guess("paused"), PAUSE_MILLIS);
}

$("guess").oninput = () => guess("typing");
$("guess-form").onsubmit = (event) => {
  event.preventDefault();
  guess("enter");
};

function showFeedback(update) {
  const { text, outcome } = update;
  const input = $("guess");
  const entered = input.dataset.entry === "enter";
  if (outcome === "miss" && !entered) return;
  $("feedback").textContent = guessReply(update, quiz.potato);
  $("feedback").className = outcome;
  if (outcome === "miss" || outcome === "wrong") {
    input.select();
  } else if ((["found", "known", "used"].includes(outcome) || entered) && input.value.startsWith(text)) {
    // Keep anything typed since the guess was sent.
    input.value = input.value.slice(text.length).trimStart();
    clearTimeout(pause);
    guess("typing");
  }
}

$("quiz").onchange = () => connection.send("select", { id: $("quiz").value });
$("start").onclick = () => connection.send("start");
$("again").onclick = () => connection.send("start");
$("another").onclick = () => connection.send("lobby");
/* Laptops: a real keyboard, and room to show more. */

$("guess").onkeydown = (event) => {
  if (event.isComposing) return;
  if (event.key === "Escape") {
    $("guess").value = "";
    guess("typing");
  }
  const step = { ArrowDown: 1, ArrowUp: -1 }[event.key];
  if (!step || !$("board").classList.contains("picking")) return;
  event.preventDefault();
  pick(nextClue(picked, step));
  $("board").querySelector(".picked").scrollIntoView({ block: "nearest" });
};
focusWhenTyping(() => (state?.phase === "playing" ? $("guess") : null));

/** The potato sits above the typing box on a phone, and gets the space below it on a laptop. */
function layOut() {
  $("choose-verb").textContent = laptop.matches ? "Pick" : "Tap";
  if (laptop.matches) $("said").before($("potato"));
  else $("guess-form").before($("potato"));
}
laptop.addEventListener("change", layOut);
layOut();
if (laptop.matches) $("name").focus();

$("give-up").onclick = () => confirm(quiz.potato ? "Give up and drop out?" : "Give up and stop answering?") && connection.send("giveUp");
