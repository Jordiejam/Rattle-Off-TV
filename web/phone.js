import { BoardHolder } from "./board.js";
import { Connection } from "./connection.js";
import { joinAs, keepPlayer, memory } from "./player.js";
import { applyTheme, applyTint, followDevice, tintOf } from "./theme.js";
import { $, byCategory, categoryOf, Countdown, el, leaderboard, recordText, showOnly } from "./ui.js";

const PAUSE_MILLIS = 900;

followDevice();

keepPlayer();

const board = new BoardHolder($("board"));
const clock = new Countdown($("clock"));
const countdown = new Countdown($("countdown-number"));
let quiz = null;
let categories = new Map();
let state = null;
let me = null;
let joining = Boolean(memory.get("token"));

$("name").value = memory.get("name") ?? "";

const connection = new Connection("", {
  onOpen: () => joining && join(),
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
  theme: ({ id }) => applyTheme(id),
  library({ quizzes }) {
    categories = byCategory(quizzes);
    $("quiz").replaceChildren(
      el("option", { value: "", textContent: "Pick a quiz", disabled: true }),
      ...[...categories].map(([category, group]) => el("optgroup", { label: category },
        ...group.map((q) => el("option", { value: q.id, textContent: `${q.title} (${q.total})` })))));
    $("quiz").value = state?.selected ?? "";
  },
  quiz(update) {
    quiz = update;
    board.reset(quiz);
  },
  state(update) {
    if (me === null) return;
    const previous = state?.phase;
    state = update;
    render(previous);
  },
  guess: showFeedback,
};

function join() {
  joining = true;
  joinAs(connection);
}

$("join").onsubmit = (event) => {
  event.preventDefault();
  memory.set("name", $("name").value);
  join();
};

function render(previous) {
  const { phase } = state;
  const moved = phase !== previous;
  applyTint(tintOf(categories, categoryOf(categories, state.selected)));
  showOnly(phase === "playing" || phase === "finished" ? "round" : phase);
  if (phase === "lobby") renderLobby();
  if (phase === "countdown") {
    if (moved) board.reset(quiz);
    $("countdown-title").textContent = quiz.title;
    countdown.set(state.remaining, (left) => Math.ceil(left / 1000) || "Go!");
  }
  if (phase === "playing" || phase === "finished") renderRound(phase === "finished");
  if (moved && phase === "playing") {
    $("guess").value = "";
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
  $("lobby-players").replaceChildren(...leaderboard(state.players));
  $("host-tools").hidden = !isHost;
  $("quiz").value = state.selected ?? "";
  $("start").disabled = !state.selected;
}

function renderRound(finished) {
  const mine = state.players.find((player) => player.id === me);
  const total = quiz.slots.length;
  const isHost = state.hostId === me;
  $("play-bar").hidden = finished;
  $("results").hidden = !finished;
  $("give-up").hidden = finished || mine.done;
  $("guess").disabled = mine.done;
  $("guess").placeholder = mine.done ? "All done. Waiting for the others" : `Type a${/^[aeiou]/i.test(quiz.answerLabel) ? "n" : ""} ${quiz.answerLabel.toLowerCase()}`;
  $("count").textContent = `${mine.score} / ${total}`;
  clock.set(state.remaining);
  $("source").textContent = finished ? quiz.source ?? "" : "";
  if (finished) {
    const place = state.players.indexOf(mine) + 1;
    $("verdict").textContent = state.players.length === 1 ? `${mine.score} of ${total}`
      : place === 1 ? `You won with ${mine.score}` : `You came ${ordinal(place)} with ${mine.score}`;
    $("record").textContent = state.newRecord ? "New best score on this TV!" : recordText(state.record, total);
    $("racers").replaceChildren(...leaderboard(state.players, { total, finished }));
    $("host-after").hidden = !isHost;
  }
  board.show(state, me);
}

function ordinal(n) {
  const ending = { one: "st", two: "nd", few: "rd", other: "th" }[new Intl.PluralRules("en", { type: "ordinal" }).select(n)];
  return n + ending;
}

/** Back to the name box, with nothing tying this phone to who it was. */
function leave() {
  memory.forget("token");
  joining = false;
  me = null;
  state = null;
  showOnly("join");
  connection.restart();
}

document.querySelectorAll(".leave").forEach((button) => (button.onclick = leave));

/* Guessing: checked on every keystroke, again after a pause, and most forgivingly on enter. */

let pause = null;

function guess(entry) {
  clearTimeout(pause);
  const text = $("guess").value;
  if (!text.trim()) return;
  connection.send("guess", { text, entry });
  $("guess").dataset.entry = entry;
  if (entry === "typing") pause = setTimeout(() => guess("paused"), PAUSE_MILLIS);
}

$("guess").oninput = () => guess("typing");
$("guess-form").onsubmit = (event) => {
  event.preventDefault();
  guess("enter");
};

function showFeedback({ text, outcome, answer }) {
  const input = $("guess");
  const entered = input.dataset.entry === "enter";
  if (outcome === "miss" && !entered) return;
  const messages = { found: `✓ ${answer}`, already: `Already got ${answer}`, miss: "Not on the list" };
  $("feedback").textContent = messages[outcome];
  $("feedback").className = outcome;
  if (outcome === "miss") {
    input.select();
  } else if ((outcome === "found" || entered) && input.value.startsWith(text)) {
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
$("give-up").onclick = () => confirm("Give up and stop answering?") && connection.send("giveUp");
