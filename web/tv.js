import { GameSounds } from "./game-sounds.js";
import { SoundPlayer } from "./sound-player.js";
import { BoardHolder } from "./board.js";
import { Connection } from "./connection.js";
import { PotatoTable, secondsText } from "./potato.js";
import { QuizShelf } from "./quiz-shelf.js";
import { Remote } from "./remote.js";
import { SettingsPicker, SoundControls } from "./settings.js";
import { applyTheme, followButton, THEMES } from "./theme.js";
import { $, betweenText, colourOf, Countdown, countInText, el, guessReply, leaderboard, mostFor, pointsText, quizSections, recordText, runDetails, runVerdict, scoreStrip, showOnly, showRecord, tableSection, TEAMS_PLAY_ALONE, viewOf, winsTable } from "./ui.js";
import { nextIn, pickNote, TvTournament } from "./tournament.js";

const CONFIRM_MILLIS = 3000;
const SMALLEST_NAME = 0.58; // Of the usual size
const MOST_ROWS = 8; // In a leaderboard table
const MOST_QUIZ_ROWS = 6; // When two of them share a column
const TALL_MAP = 1.35; // Width over height. Below this, scores fit beside the map without shrinking it

followButton("mode");
$("mode").addEventListener("click", tellApp);

const player = new SoundPlayer();
const sounds = new GameSounds(player);
for (const event of ["keydown", "pointerdown"]) document.addEventListener(event, () => player.resume());
const board = new BoardHolder($("board"), { paged: true });
const shelf = new QuizShelf({ holder: $("shelf"), title: $("shelf-title"), back: $("back") }, { choose: chooseQuiz, onFill: dressShelf });
const potato = new PotatoTable($("potato"));
const clock = new Countdown($("round-clock"), potato.clock);
const countdown = new Countdown($("countdown-number"));
clock.onTick = countdown.onTick = (left) => sounds.tick(left);
let quiz = null;
let state = null;
let justPicked = false;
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
    shelf.mark();
    fitNames();
    if (state) tellApp();
  },
  library({ quizzes, additions }) {
    hasAdditions = additions.length > 0;
    shelf.stock(quizzes);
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
    shelf.follow(state);
    sounds.update(previous, state, quiz?.slots.length);
    render(previous && viewOf(previous), previous?.tournament?.stage);
    if (state.potato && state.phase === "playing") potato.show(previous, state);
    // Its settings and the note take room from the shelf, which mustn't hide the quiz they're for.
    if (state.selected !== previous?.selected) shelf.buttonFor(state.selected)?.scrollIntoView({ block: "nearest" });
    // Two frames on, all this has been drawn.
    if (!previous) requestAnimationFrame(() => requestAnimationFrame(tellApp));
  },
  guess: showGuess,
};

const sound = new SoundControls($("sound"), (sound) => connection.send("sound", { sound }));
const tournament = new TvTournament((type, data) => connection.send(type, data), () => window.goBack());
const settings = new SettingsPicker($("settings"), (options) => connection.send("options", { options }));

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
  shelf.openInstead("themes", "Themes", choices);
  shelf.firstButton().focus();
}

function openLeaderboard() {
  shelf.openInstead("leaderboard", "Leaderboard", [
    tableSection("Most wins", winsTable(standings.filter(({ races }) => races).slice(0, MOST_ROWS)), "Race someone to get on here."),
    el("div", { className: "tables" }, ...quizSections(quiz, state, MOST_QUIZ_ROWS)),
  ]);
}

/** Shows what goes with the quizzes, or with what's on the shelf in their place. */
function dressShelf() {
  const { instead } = shelf;
  $("leaderboard").hidden = $("themes").hidden = instead !== null;
  $("sound").hidden = $("mode").hidden = instead !== "themes";
  $("picked-quiz").hidden = $("start").hidden = instead === "themes";
  $("more").hidden = hasAdditions || instead !== null;
  showSettings();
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

function chooseQuiz(id) {
  justPicked = state?.players.length > 0;
  connection.send("select", { id });
  if (state?.selected === id) offerStart();
}

/** Start only becomes pressable once the server confirms the pick, so moving to it waits for that. */
function offerStart() {
  if (!justPicked || $("start").disabled) return;
  justPicked = false;
  $("start").focus();
}

/** The TV's address can change between games, so it's looked up on every connection. */
async function showAddress() {
  const address = await (await fetch("/join")).text();
  $("address").textContent = $("tournament-address").textContent = address.replace("http://", "");
  $("qr").src = `/join.svg?${encodeURIComponent(address)}`;
}

function render(previous, previousStage) {
  const { phase, players } = state;
  const view = viewOf(state);
  const moved = view !== previous || (view === "tournament" && state.tournament.stage !== previousStage);
  showOnly(["playing", "between", "finished"].includes(view) ? "round" : view);
  if (view === "tournament") tournament.show(state.tournament, players);
  if (moved) hideToast();
  if (view === "lobby") renderLobby();
  if (phase === "countdown") {
    if (moved) {
      board.reset(quiz);
      clearGuess();
    }
    $("countdown-title").textContent = quiz.title;
    $("countdown-note").textContent = state.tournament ? pickNote(state.tournament, nextIn(state.tournament)) : quiz.potato ? "Name one nobody’s said before your time runs out. The most points wins" : state.options.firstToIt && quiz.target ? `Once someone names one, nobody else can use it. The first to ${quiz.target} wins` : state.options.firstToIt ? "Once someone gets an answer, it’s gone. The most answers wins" : players.length > 1 ? "The TV shows who’s got what, but the answers stay on your phone" : "Type your answers on your phone";
    countdown.set(state.remaining, countInText);
  }
  if (phase === "playing" && previous === "between") clearGuess();
  if (["playing", "between", "finished"].includes(phase)) renderRound(phase === "finished");
  if (moved) {
    if (phase !== "countdown") countdown.set(null);
    if (phase !== "playing") clock.set(null);
    focusFirst(view);
  }
}

function renderLobby() {
  $("lobby-players").replaceChildren(...state.players.map((player) => {
    const chip = el("li", { textContent: player.name });
    chip.style.setProperty("--colour", colourOf(player));
    return chip;
  }));
  $("start").disabled = !state.players.length || !state.selected || state.teamHasCompany;
  $("picked").textContent = shelf.find(state.selected)?.title ?? "";
  $("lobby-note").textContent = !state.players.length ? "Waiting for someone to join"
    : state.teamHasCompany ? TEAMS_PLAY_ALONE
    : !state.selected ? "Pick a quiz"
    : state.options.potato && state.players.length > 1 ? "The most points wins"
    : state.options.potato ? (state.bests.length ? recordText(state.bests, quiz) : "No best score yet")
    : shelf.find(state.selected)?.isDealt && !state.options.timed ? (state.options.hard ? "Two things at once" : "One thing at a time")
    : !state.options.timed ? "Not scored"
    : state.options.firstToIt && state.players.length > 1 ? "Get it first or it’s gone"
    : state.bests.length ? `Best: ${state.bests[0].score}/${quiz.slots.length} by ${state.bests[0].name}` : "No best score yet";
  if (shelf.instead === "leaderboard") openLeaderboard();
  $("tournament-open").hidden = state.players.length < 2 || state.teamHasCompany;
  showSettings();
  shelf.mark();
  offerStart();
  fitNames();
}

function showSettings() {
  const selected = shelf.instead ? null : shelf.find(state?.selected);
  settings.show(selected, state?.options, state?.players.length > 1);
  $("play").classList.toggle("dealing", Boolean(selected?.isDealt));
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
  const between = state.phase === "between";
  const wholeRun = finished ? state.run : null;
  const total = wholeRun ? wholeRun.played : mostFor(quiz, players);
  const solo = players.length === 1;
  $("round").dataset.shape = quiz.map && quiz.map.width / quiz.map.height < TALL_MAP ? "tall" : "wide";
  $("round").dataset.stage = finished ? "finished" : "playing";
  $("round").style.setProperty("--winner", colourOf(players[0]));
  $("round-title").textContent = wholeRun ? `Unlimited: ${shelf.find(state.selected)?.title}` : quiz.title;
  const passing = quiz.potato && !finished;
  $("potato").hidden = !passing;
  $("round-body").hidden = passing;
  $("round-clock").hidden = state.remaining === null || passing || between;
  if (passing) clock.set(state.remaining, secondsText, 3000);
  else clock.set(between ? null : state.remaining);
  $("round-count").textContent = quiz.potato ? `${state.potato.saidCount} said` : wholeRun ? "" : solo ? `${players[0].score} / ${total}` : finished ? "" : state.options.firstToIt && !quiz.target ? `${Object.keys(state.found).length} of ${total} gone` : `out of ${total}`;
  $("side").hidden = !finished;
  $("strip").hidden = solo || finished || passing || between;
  $("guess").hidden = !solo || finished || passing || between;
  $("between").hidden = !between;
  if (between) $("between").textContent = betweenText(state, quiz);
  $("skip").hidden = finished || !state.run;
  $("skip").textContent = between ? "Next" : "Skip";
  $("round").style.setProperty("--players", players.length);
  $("side").classList.toggle("crowded", players.length > 4);
  $("strip").replaceChildren(...scoreStrip(players, total));
  $("racers").replaceChildren(...leaderboard(players, { total, finished }));
  $("racers").hidden = solo;
  $("again").hidden = Boolean(state.tournament) || state.teamHasCompany;
  $("another").textContent = !state.tournament ? "Pick another quiz" : nextIn(state.tournament) ? "Standings" : "Final standings";
  $("another").classList.toggle("primary", Boolean(state.tournament));
  for (const id of ["verdict", "after", "record", "source"]) $(id).hidden = !finished;
  if (finished) {
    $("verdict").textContent = wholeRun ? runVerdict(state) : verdict(players, total);
    $("verdict").style.setProperty("--longest", Math.max(...$("verdict").textContent.split(" ").map((word) => word.length)));
    if (wholeRun) $("record").textContent = runDetails(state);
    else showRecord($("record"), quiz, state);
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
$("skip").onclick = () => connection.send("skip", { prompt: state.run.prompt });
$("another").onclick = () => connection.send("lobby");
$("themes").onclick = openThemes;
$("tournament-open").onclick = () => connection.send("tournament");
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

function focusFirst(phase) {
  if (phase === "finished") $(state.tournament ? "another" : "again").focus();
  if (state.run && phase === "playing") $("skip").focus();
  if (phase === "tournament") tournament.focus();
  if (phase === "lobby") (shelf.firstButton() ?? $("back")).focus();
}

let confirming = null;

/** Called by the TV app's Back button. Returns false when there's nowhere left to go but out. */
window.goBack = () => {
  if (!state) return false;
  const running = viewOf(state) === "tournament";
  if (running && ["setup", "over"].includes(state.tournament.stage)) {
    connection.send("endTournament");
    return true;
  }
  if (state.phase === "lobby" && !running) {
    if ($("back").hidden) return false;
    shelf.stepBack();
    return true;
  }
  if (state.phase === "finished") {
    connection.send("lobby");
  } else if (confirming) {
    hideToast();
    connection.send(running ? "endTournament" : "end");
  } else {
    $("toast").textContent = running ? "Press again to end the tournament" : state.run ? "Press back again to finish" : "Press back again to end the round";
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

/** The buttons beside the results are stacked, so left and right are free for the board's pages. */
function turnPage(step) {
  return !$("round").hidden && !$("round-body").hidden && board.browse(step);
}

new Remote({ onMove: () => sounds.navigate(), onBack: () => window.goBack(), turnPage });
