import { BoardHolder } from "./board.js";
import { Connection } from "./connection.js";
import { GuessBox } from "./guess-box.js";
import { focusWhenTyping, laptop, QuizList } from "./laptop.js";
import { joinAs, keepPlayer, memory } from "./player.js";
import { hearts, PotatoTurn, secondsText } from "./potato.js";
import { showMyRecords } from "./records.js";
import { SettingsPicker, SoundControls, Switch } from "./settings.js";
import { TeamForm } from "./team-form.js";
import { applyTheme, applyTint, followDevice, tintOf } from "./theme.js";
import { $, betweenText, byCategory, colourOf, Countdown, countInText, el, leaderboard, listed, mostFor, placeOf, placeRow, pointsText, quizSections, runDetails, runVerdict, showOnly, showRecord, tableSection, TEAMS_PLAY_ALONE, viewOf, winsTable } from "./ui.js";
import { nextIn, PhoneTournament, pickNote } from "./tournament.js";

followDevice();

keepPlayer();

const board = new BoardHolder($("board"));
const guessBox = new GuessBox(board, {
  send: (guess) => connection.send("guess", guess),
  // In an unlimited run the box stays open while waiting, or some phones would put the keyboard away.
  mayGuess: () => (state?.run ? state.phase === "playing" && !myself()?.done : !state?.potato || myTurn()),
  mayType: () => !waitingTurn(),
});
const clock = new Countdown($("clock"));
const potato = new PotatoTurn($("potato"), $("said"));
const countdown = new Countdown($("countdown-number"));
let quiz = null;
const quizList = new QuizList($("find"), $("quizzes"), (id) => connection.send("select", { id }), $("start"));
let library = [];
let categories = new Map();
let state = null;
let me = null;
let joining = Boolean(memory.get("token"));
let people = { recent: [], standings: [], teams: [] };
let playing = []; // Names already in use

const teamForm = new TeamForm((name, members) => {
  memory.set("name", name);
  joining = true;
  connection.send("join", { name, members });
});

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
    teamForm.close();
    memory.set("token", token);
    // Whatever was being typed when the connection dropped still counts.
    guessBox.guess("paused");
  },
  refused({ name, reason }) {
    leaveGame();
    if (reason === "taken" && teamForm.isOpen) return teamForm.complain(`${name} is taken. Pick another name.`);
    teamForm.close();
    $("join-note").textContent = {
      taken: `${name} is already playing. Pick another name.`,
      teamsPlayAlone: `Teams play alone, so ${name} can only join once everyone else has left.`,
      teamPlaying: "A team is playing. Join when they’ve finished.",
    }[reason];
  },
  myRecords: ({ records }) => showMyRecords(records, Boolean(myself()?.members)),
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
    tournament.stock(quizzes);
    if (state && me !== null) render(viewOf(state), state.tournament?.stage);
    markPlayed();
  },
  quiz(update) {
    quiz = guessBox.quiz = update;
    board.reset(quiz);
  },
  state(update) {
    playing = update.players.filter((player) => player.connected).map((player) => player.name);
    showRegulars();
    if (me === null) return;
    const previous = state;
    state = update;
    guessBox.found = state.found;
    render(previous && viewOf(previous), previous?.tournament?.stage);
  },
  guess: (update) => guessBox.showReply(update),
};

const sound = new SoundControls($("sound"), (sound) => connection.send("sound", { sound }));
const noRepeats = new Switch("No repeats", (on) => connection.send("noRepeats", { on }));
noRepeats.node.querySelector(".label").append(el("small", { textContent: "Answers you’ve used before don’t count when playing alone" }));
const resetUsed = el("button", { type: "button", className: "option" });
resetUsed.onclick = () => confirm("Let yourself use all of this quiz’s answers again?") && connection.send("resetUsed");
$("repeats").append(noRepeats.node, resetUsed);
const tournament = new PhoneTournament((type, data) => connection.send(type, data));
const settings = new SettingsPicker($("settings"), (options) => connection.send("options", { options }));

$("records-open").onclick = () => connection.send("myRecords");

const myself = () => state?.players.find((player) => player.id === me);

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
  const nameButton = (name, ...more) => el("button", { type: "button", textContent: name, onclick: () => joinWithName(name) }, ...more);
  $("people").replaceChildren(...free.map((name) => nameButton(name)));
  $("teams").replaceChildren(...people.teams.filter(({ name }) => !playing.includes(name)).map(({ name, members }) => nameButton(name, el("small", { textContent: listed(members) }))));
  teamForm.fill(people.recent);
}

function render(previous, previousStage) {
  const { phase } = state;
  const view = viewOf(state);
  const moved = view !== previous || (view === "tournament" && state.tournament.stage !== previousStage);
  applyTint(tintOf(categories, placeOf(categories, state.selected).category));
  showOnly(["playing", "between", "finished"].includes(view) ? "round" : view);
  if (view === "tournament") {
    const find = (wanted) => state.players.find((player) => player.id === wanted);
    tournament.show(state.tournament, state.players, find(me), find(state.hostId));
    if (moved) scrollTo(0, 0);
  }
  if (view !== "lobby") $("records").close();
  if (view === "lobby") renderLobby();
  if (view === "lobby" || phase === "finished") renderScores();
  if (phase === "countdown") {
    if (moved) board.reset(quiz);
    $("countdown-title").textContent = quiz.title;
    $("countdown-note").textContent = state.tournament ? pickNote(state.tournament, nextIn(state.tournament)) : "";
    countdown.set(state.remaining, countInText);
  }
  if (["playing", "between", "finished"].includes(phase)) renderRound(phase === "finished");
  if (moved && phase === "playing") {
    guessBox.start();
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
  $("lobby-note").textContent = state.teamHasCompany ? `${TEAMS_PLAY_ALONE}.` : isHost && myself()?.members ? `${listed(myself().members)}, pick a quiz here or on the TV.` : isHost ? "You're the host. Pick a quiz here or on the TV." : `Waiting for ${host?.name ?? "the host"} to start.`;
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
  settings.show(selected, state.options, state.players.length > 1);
  $("start").disabled = !state.selected || state.teamHasCompany;
  $("tournament-open").hidden = state.players.length < 2 || state.teamHasCompany;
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
    ...quizSections(quiz, state),
    ...(index || !people.teams.length || state.hostId !== me ? [] : [tableSection("Teams", people.teams.map(teamRow))])));
}

function teamRow({ name, members }) {
  const row = placeRow({ place: "", name, note: listed(members), score: "", colour: "var(--accent)", progress: 0 });
  row.append(removeButton(name));
  return row;
}

function removeButton(name) {
  const button = el("button", { textContent: "Remove", ariaLabel: `Remove ${name}` });
  button.onclick = () => confirm(`Remove ${name} and all their scores from this TV?`) && connection.send("forget", { name });
  return button;
}

function renderRound(finished) {
  const mine = state.players.find((player) => player.id === me);
  const between = state.phase === "between";
  const wholeRun = finished ? state.run : null;
  const total = wholeRun ? wholeRun.played : mostFor(quiz, state.players);
  const isHost = state.hostId === me;
  const passing = quiz.potato && !finished;
  $("round-title").hidden = !library.find(({ id }) => id === state.selected)?.isDealt;
  $("round-title").textContent = wholeRun ? "Prompts you played" : quiz.title;
  $("play-bar").hidden = finished;
  $("results").hidden = !finished;
  $("run-tools").hidden = finished || !state.run || !isHost;
  $("skip-prompt").textContent = between ? "Next" : "Skip";
  $("give-up").hidden = finished || mine.done || (state.run && (between || state.players.length === 1));
  $("give-up").textContent = giveUpText(mine);
  $("guess").disabled = mine.done && !state.run;
  $("guess").placeholder = between ? "Next one coming up" : passing && mine.done ? (me in state.potato.lives ? "Watch the TV" : "You’ll be in the next game") : passing && !myTurn() ? "Wait for your turn" : mine.hasWon ? "You’ve won! Waiting for the others" : mine.done ? "All done. Waiting for the others" : `Type a${/^[aeiou]/i.test(quiz.answerLabel) ? "n" : ""} ${quiz.answerLabel.toLowerCase()}`;
  $("count").replaceChildren(...(passing ? [pointsText(mine.score), hearts(state.potato.lives[me] ?? 0)] : [`${mine.score} / ${total}`]));
  $("potato").hidden = $("said").hidden = !passing;
  $("board").hidden = passing;
  if (passing) potato.show(state, me);
  $("guess").classList.toggle("waiting", waitingTurn());
  if (waitingTurn() || (passing && mine.done) || mine.hasWon) guessBox.clear();
  if (between) {
    guessBox.clear();
    $("feedback").textContent = betweenText(state, quiz);
    $("feedback").className = "found";
  }
  $("clock").hidden = state.remaining === null || between;
  if (passing) clock.set(state.remaining, secondsText, 3000);
  else clock.set(between ? null : state.remaining);
  $("scores").hidden = finished || state.players.length === 1;
  $("scores").querySelector("ol").replaceChildren(...leaderboard(state.players, { total }).map((row, index) => (passing ? withLives(row, state.players[index]) : row)));
  $("keys").hidden = finished || mine.done;
  $("source").textContent = finished ? quiz.source ?? "" : "";
  if (finished) {
    const place = state.players.indexOf(mine) + 1;
    const score = quiz.potato ? pointsText(mine.score) : mine.score;
    $("verdict").textContent = wholeRun ? runVerdict(state) : state.players.length === 1 ? (quiz.potato ? score : quiz.target && mine.score === total ? `That’s ${total}!` : `${mine.score} of ${total}`)
      : place === 1 ? `You won with ${score}` : `You came ${ordinal(place)} with ${score}`;
    $("record").hidden = false;
    if (wholeRun) $("record").textContent = runDetails(state);
    else showRecord($("record"), quiz, state);
    $("racers").replaceChildren(...leaderboard(state.players, { total, finished }));
    $("host-after").hidden = !isHost;
    $("again").hidden = Boolean(state.tournament) || state.teamHasCompany;
    $("another").textContent = !state.tournament ? "Another quiz" : nextIn(state.tournament) ? "Standings" : "Final standings";
    $("another").classList.toggle("primary", Boolean(state.tournament));
  }
  // With one board between them, everyone sees who got what.
  if (!passing) board.show(state, state.options.firstToIt ? null : me);
  guessBox.showPicking(quiz.pickClue && !finished && !mine.done);
}

/** Everyone who has to agree before giving up ends the round. */
const stillPlaying = () => state.players.filter((player) => !player.done);

function giveUpText(mine) {
  const votes = stillPlaying().filter((player) => player.givingUp).length;
  return `${mine.givingUp ? "Keep playing" : "Give up"}${votes ? ` (${votes} of ${stillPlaying().length} want to give up)` : ""}`;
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

const myTurn = () => state?.phase === "playing" && state.potato?.holder === me;
/** Someone else has the potato. Not while reconnecting, when `me` isn't known and what's been typed is kept. */
const waitingTurn = () => me !== null && state?.phase === "playing" && Boolean(state.potato) && !myTurn();

$("quiz").onchange = () => connection.send("select", { id: $("quiz").value });
$("start").onclick = () => connection.send("start");
$("again").onclick = () => connection.send("start");
$("skip-prompt").onclick = () => connection.send("skip", { prompt: state.run.prompt });
$("end-run").onclick = () => connection.send("end");
// Tapping it shouldn't put the keyboard away.
$("skip-prompt").onmousedown = (event) => event.preventDefault();
$("another").onclick = () => connection.send("lobby");
$("tournament-open").onclick = () => connection.send("tournament");
/* Laptops: a real keyboard, and room to show more. */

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

$("give-up").onclick = () => {
  const on = !myself().givingUp;
  // A vote can be taken back, so it only asks when it's the one that ends the round.
  const isLast = on && stillPlaying().every((player) => player.id === me || player.givingUp);
  const question = quiz.potato ? "Give up and drop out?" : isLast ? "Give up and end the round?" : null;
  if (!question || confirm(question)) connection.send("giveUp", { on });
};
