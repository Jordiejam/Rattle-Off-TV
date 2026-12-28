import { BoardHolder } from "./board.js";
import { Connection } from "./connection.js";
import { followButton } from "./theme.js";
import { $, colourOf, Countdown, clockText, el, leaderboard, recordText, scoreStrip, showOnly } from "./ui.js";

const CONFIRM_MILLIS = 3000;

followButton("theme");

const board = new BoardHolder($("board"), { paged: true });
const clock = new Countdown($("round-clock"));
const countdown = new Countdown($("countdown-number"));
let quiz = null;
let state = null;
let justPicked = false;

const connection = new Connection("?tv", {
  onOpen: showAddress,
  onUpdate: (update) => updates[update.type]?.(update),
});

const updates = {
  library({ quizzes, additions }) {
    const shelves = byCategory(quizzes);
    $("quizzes").replaceChildren(...[...shelves].flatMap(([category, shelf]) => [
      el("h2", { textContent: category }),
      el("div", { className: "shelf" }, ...shelf.map(quizButton)),
    ]), additions.length ? "" : el("p", { className: "quiet", textContent: "For more quizzes, tap “Add quizzes” on your phone." }));
    markChosen();
  },
  quiz(update) {
    quiz = update;
    board.reset(quiz);
  },
  state(update) {
    const previous = state?.phase;
    state = update;
    render(previous);
  },
};

function byCategory(quizzes) {
  const shelves = new Map();
  for (const q of quizzes) shelves.set(q.category, [...(shelves.get(q.category) ?? []), q]);
  return shelves;
}

function quizButton(summary) {
  const button = el("button", { className: "quiz" },
    el("strong", { textContent: summary.title }),
    el("span", { textContent: `${summary.total} answers, ${clockText(summary.seconds * 1000)}${summary.isMap ? ", map" : ""}` }));
  button.dataset.id = summary.id;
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

function markChosen() {
  document.querySelectorAll(".quiz").forEach((button) => button.classList.toggle("chosen", button.dataset.id === state?.selected));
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
    if (moved) board.reset(quiz);
    $("countdown-title").textContent = quiz.title;
    $("countdown-note").textContent = players.length > 1 ? "The TV shows who’s got what, but the answers stay on your phone" : "Type your answers on your phone";
    countdown.set(state.remaining, (left) => Math.ceil(left / 1000) || "Go!");
  }
  if (phase === "playing" || phase === "finished") renderRound(phase === "finished");
  if (moved) focusFirst(phase);
}

function renderLobby() {
  $("lobby-players").replaceChildren(...state.players.map((player) => {
    const chip = el("li", { textContent: player.name });
    chip.style.setProperty("--colour", colourOf(player));
    return chip;
  }));
  $("start").disabled = !state.players.length || !state.selected;
  $("lobby-note").textContent = !state.players.length ? "Waiting for someone to join"
    : !state.selected ? "Pick a quiz"
    : recordText(state.record, quiz.slots.length);
  markChosen();
  offerStart();
}

function renderRound(finished) {
  const { players } = state;
  const total = quiz.slots.length;
  const solo = players.length === 1;
  $("round-title").textContent = quiz.title;
  $("round-clock").hidden = finished;
  clock.set(state.remaining);
  $("round-count").textContent = solo ? `${players[0].score} / ${total}` : finished ? "" : `out of ${total}`;
  $("side").hidden = !finished;
  $("strip").hidden = solo || finished;
  $("strip").style.setProperty("--players", players.length);
  $("strip").replaceChildren(...scoreStrip(players));
  $("racers").replaceChildren(...leaderboard(players, { total, finished }));
  $("racers").hidden = solo;
  for (const id of ["verdict", "after", "record", "source"]) $(id).hidden = !finished;
  if (finished) {
    $("verdict").textContent = verdict(players, total);
    $("record").textContent = state.newRecord ? "New best score on this TV!" : recordText(state.record, total);
    $("source").textContent = quiz.source ?? "";
  }
  board.show(state, solo ? players[0].id : null);
}

function verdict(players, total) {
  const [first] = players;
  if (players.length > 1) return first.score ? `${first.name} wins` : "Nobody got any!";
  return first.score === total ? "Every single one!" : `${first.name} got ${first.score} of ${total}`;
}

$("start").onclick = () => connection.send("start");
$("again").onclick = () => connection.send("start");
$("another").onclick = () => connection.send("lobby");

/** Called by the TV app with its version, and the newer one if there is one. */
window.showVersion = (installed, newer) => {
  $("version").textContent = installed;
  $("update").hidden = !newer;
  $("update").disabled = false;
  $("update").textContent = `Update to ${newer}`;
};

$("update").onclick = () => {
  $("update").disabled = true;
  $("update").textContent = "Downloading…";
  $("version").textContent = "Rattle Off closes to update. Open it again afterwards.";
  window.tvApp.update();
};

/* Remote control: arrows move to the nearest button, OK presses it, Back steps out. */

function focusFirst(phase) {
  if (phase === "finished") $("again").focus();
  if (phase === "lobby") (document.querySelector(".quiz.chosen") ?? document.querySelector(".quiz"))?.focus();
}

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
  nearest.focus();
  nearest.scrollIntoView({ block: "nearest", behavior: "smooth" });
}

let confirming = null;

/** Called by the TV app's Back button. Returns false when there's nowhere left to go but out. */
window.goBack = () => {
  if (!state || state.phase === "lobby") return false;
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
