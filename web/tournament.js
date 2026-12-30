import { $, byCategory, colourOf, el, listed, pointsText } from "./ui.js";

const POINTS = { place: "By place", share: "By answers" };
/** What to call a quiz that isn't played the usual way. */
const WAYS = { potato: "hot potato", firstToIt: "First to it" };
const MOST_EACH = 3;
const LINEUP_ON_TV = 6;

/** The next quiz to play, or undefined. */
export const nextIn = (tournament) => tournament.lineup.find((pick) => !pick.played);

/** "Quiz 2 of 4, picked by Ann" */
export function pickNote({ lineup }, pick) {
  return `Quiz ${lineup.indexOf(pick) + 1} of ${lineup.length}, picked by ${pick.by}`;
}

const groupName = ({ category, subcategory }) => (subcategory ? `${category}: ${subcategory}` : category);
const sameGroup = (a, b) => a.category === b.category && a.subcategory === b.subcategory;
const waitingFor = ({ entrants }) => entrants.filter((entrant) => !entrant.ready).map(({ name }) => name);

function row({ name, colour, connected }, note, score = "", progress = 0, place = "") {
  const node = el("li", { className: `racer${connected ? "" : " away"}` },
    el("span", { className: "place", textContent: place }),
    el("span", { className: "name", textContent: name }),
    el("span", { className: "note", textContent: note }),
    el("span", { className: "score", textContent: score }));
  node.style.setProperty("--colour", colourOf({ colour }));
  node.style.setProperty("--progress", progress);
  return node;
}

function standingRows({ entrants }) {
  const most = Math.max(1, ...entrants.map(({ total }) => total));
  return entrants.map((entrant) => row(entrant, !entrant.connected ? "away" : entrant.wins ? `won ${entrant.wins}` : "", entrant.total, entrant.total / most, entrant.place));
}

function choosingRows({ stage, rules, entrants }) {
  // By name, so that nobody moves about while people choose.
  return [...entrants].sort((a, b) => a.name.localeCompare(b.name)).map((entrant) => {
    const doing = !entrant.connected && !entrant.ready ? "away" : "choosing…";
    const note = stage === "veto" ? (entrant.veto ? `vetoed ${groupName(entrant.veto)}` : doing)
      : entrant.ready ? "picked" : rules.each > 1 ? `${entrant.picked} of ${rules.each} picked` : doing;
    return row(entrant, note, entrant.ready ? "✓" : "", entrant.ready ? 1 : 0);
  });
}

/** `most` is how many fit. The next quiz always shows, with the one before it if there's room. */
function lineupRows(tournament, most = Infinity) {
  const { lineup } = tournament;
  const next = nextIn(tournament);
  const from = Math.max(0, Math.min((next ? lineup.indexOf(next) : lineup.length) - 1, lineup.length - most));
  return lineup.slice(from, from + most).map((pick) => el("li", { className: pick === next ? "next" : pick.played ? "played" : "" },
    el("strong", { textContent: pick.title }),
    el("span", { className: "quiet", textContent: [`${pick.by}’s pick`, WAYS[pick.way], pick.played && (pick.winner ? `won by ${pick.winner}` : "nobody scored")].filter(Boolean).join(", ") })));
}

/** Everything both screens show the same way: headings, settings, and who's where. */
class TournamentScreen {
  /** `send` takes a message for the server. */
  constructor(send, lineupLength) {
    this.send = send;
    this.lineupLength = lineupLength;
    const change = (rules) => send("tournament", { rules: { ...this.tournament.rules, ...rules } });
    this.each = Array.from({ length: MOST_EACH }, (_, index) => el("button", { type: "button", textContent: index + 1, ariaLabel: `${index + 1} each`, onclick: () => change({ each: index + 1 }) }));
    this.points = Object.entries(POINTS).map(([points, textContent]) => el("button", { type: "button", textContent, value: points, onclick: () => change({ points }) }));
    const setting = (label, buttons) => el("div", { className: "option" }, el("span", { className: "label", textContent: label }), el("span", { className: "choices" }, ...buttons));
    $("tournament-rules").append(setting("Quizzes each", this.each), setting("Points", this.points));
    $("tournament-go").onclick = () => this.go();
    $("tournament-end").onclick = () => this.end();
  }

  go() {
    const { stage, rules } = this.tournament;
    if (stage === "play") this.send("start");
    else if (stage === "over") this.send("tournament", { rules });
    else this.send("advance", { from: stage });
  }

  show(tournament, players) {
    this.tournament = tournament;
    const { stage, rules, entrants } = tournament;
    const next = nextIn(tournament);
    const waiting = waitingFor(tournament);
    const leaders = entrants.filter(({ place, total }) => place === 1 && total).map(({ name }) => name);
    const started = tournament.lineup.some(({ played }) => played);
    $("tournament").dataset.stage = stage;
    $("tournament-title").textContent = {
      setup: "Tournament",
      veto: "Veto a category",
      pick: rules.each > 1 ? `Pick ${rules.each} quizzes` : "Pick a quiz",
      play: started ? "Standings" : "The line-up",
      over: !leaders.length ? "Nobody scored!" : leaders.length > 1 ? `${listed(leaders)} share it!` : `${leaders[0]} is the champion!`,
    }[stage];
    $("tournament-rules").hidden = $("tournament-points").hidden = stage !== "setup";
    this.each.forEach((button, index) => button.setAttribute("aria-pressed", index + 1 === rules.each));
    this.points.forEach((button) => button.setAttribute("aria-pressed", button.value === rules.points));
    $("tournament-points").textContent = rules.points === "place"
      ? "Each quiz gives 10 points for first, then 8, 6, 5, 4, 3, 2 and 1. No answers, no points."
      : "Each quiz is out of 100. Get half the answers and that’s 50 points. In hot potato and First to it, the best score gets 100.";
    const playing = stage === "play" || stage === "over";
    $("tournament-people").replaceChildren(...(playing ? standingRows(tournament) : stage === "setup" ? players.map((player) => row(player, "", "", 1)) : choosingRows(tournament)));
    $("tournament-people").classList.toggle("crowded", (playing || stage !== "setup" ? entrants : players).length > 6);
    $("tournament-lineup").hidden = !playing;
    $("tournament-lineup").replaceChildren(...lineupRows(tournament, this.lineupLength));
    const go = $("tournament-go");
    go.textContent = {
      setup: "Start tournament",
      veto: waiting.length === entrants.length ? "Skip vetoes" : `Carry on without ${listed(waiting)}`,
      pick: `Carry on without ${listed(waiting)}`,
      play: started ? "Next quiz" : "First quiz",
      over: "New tournament",
    }[stage];
    // While people are choosing, it moves on by itself.
    go.classList.toggle("primary", stage !== "veto" && stage !== "pick");
    go.disabled = (stage === "setup" && players.length < 2) || (stage === "pick" && !entrants.some(({ picked }) => picked)) || (stage === "play" && !next);
    $("tournament-end").textContent = stage === "setup" ? "Cancel" : stage === "over" ? "Back to quizzes" : "End tournament";
  }
}

export class TvTournament extends TournamentScreen {
  constructor(send, confirmEnd) {
    super(send, LINEUP_ON_TV);
    this.confirmEnd = confirmEnd;
  }

  show(tournament, players) {
    const moved = tournament.stage !== this.tournament?.stage;
    super.show(tournament, players);
    $("tournament-note").textContent = {
      setup: "Everyone vetoes a category, then picks from what’s left. Most points at the end wins.",
      veto: "On your phone, choose one that nobody gets to pick from.",
      pick: "On your phone, from whatever wasn’t vetoed. The TV keeps it secret until everyone’s ready.",
      play: "",
      over: "",
    }[tournament.stage];
    return moved;
  }

  /** Where the remote starts. Nowhere while people choose, so that a double press can't cut them off. */
  focus() {
    if (["veto", "pick"].includes(this.tournament.stage)) document.activeElement.blur();
    else $("tournament-go").focus();
  }

  end() {
    if (["setup", "over"].includes(this.tournament.stage)) this.send("endTournament");
    else this.confirmEnd();
  }
}

export class PhoneTournament extends TournamentScreen {
  constructor(send) {
    super(send);
    this.library = [];
    $("tournament-find").oninput = () => this.filter();
  }

  stock(library) {
    this.library = library;
    this.listed = null;
  }

  end() {
    const { stage } = this.tournament;
    if (["setup", "over"].includes(stage) || confirm("End the tournament for everyone?")) this.send("endTournament");
  }

  /** `me` is this phone's player, and `host` whoever has the controls. */
  show(tournament, players, me, host) {
    const isHost = me === host;
    super.show(tournament, players);
    const { stage, rules, mine } = tournament;
    const entrant = tournament.entrants.find(({ name }) => name === me.name);
    const next = nextIn(tournament);
    const left = rules.each - Object.keys(mine).length;
    const waiting = waitingFor(tournament);
    const choosing = Boolean(entrant) && (stage === "veto" || stage === "pick");
    $("tournament-note").textContent = {
      setup: isHost ? "Everyone vetoes a category, then picks from what’s left." : `${host?.name ?? "The host"} is setting it up.`,
      veto: entrant?.veto ? `You’ve vetoed ${groupName(entrant.veto)}. Waiting for ${listed(waiting)}.` : "Nobody gets to pick from the one you choose.",
      pick: left > 0 ? `${left} left to pick. Tap one again to take it back.` : `You’re ready. Waiting for ${listed(waiting)}.`,
      play: next ? `Next is ${next.title}${WAYS[next.way] ? `, as ${WAYS[next.way]}` : ""}.${isHost ? "" : ` Waiting for ${host?.name ?? "the host"} to start.`}` : "",
      over: entrant ? `You finished with ${pointsText(entrant.total)}.` : "",
    }[stage];
    $("tournament-rules").hidden = stage !== "setup" || !isHost;
    $("tournament-host").hidden = !isHost;
    $("tournament-find").hidden = !choosing || stage !== "pick";
    $("tournament-choices").hidden = !choosing;
    if (choosing) this.showChoices(entrant, left);
  }

  /** Only made afresh when what's in it changes, so that nothing moves under a thumb. */
  showChoices(entrant, left) {
    const { stage, entrants, taken, mine } = this.tournament;
    const vetoes = entrants.filter(({ veto }) => veto);
    const contents = stage + (stage === "pick" ? JSON.stringify(vetoes.map(({ veto }) => veto)) : "");
    if (contents !== this.listed) {
      this.listed = contents;
      this.groups = [...byCategory(this.library)].flatMap(([category, subcategories]) => [...subcategories.values()].map((quizzes) => ({ group: { category, subcategory: quizzes[0].subcategory }, quizzes })));
      if (stage === "veto") this.listGroups();
      else this.listQuizzes(vetoes.map(({ veto }) => veto));
    }
    if (stage === "veto") {
      for (const { node, group, detail } of this.rows) {
        const by = vetoes.find(({ veto }) => sameGroup(veto, group));
        node.setAttribute("aria-pressed", by === entrant);
        node.disabled = Boolean(by) && by !== entrant;
        node.lastChild.textContent = by && by !== entrant ? `Vetoed by ${by.name}` : detail;
      }
      return;
    }
    for (const { node, quiz, buttons } of this.rows) {
      const isMine = quiz.id in mine;
      const isTaken = taken.includes(quiz.id) && !isMine;
      node.classList.toggle("taken", isTaken);
      node.classList.toggle("mine", isMine);
      for (const { button, way } of buttons) {
        button.disabled = isTaken || (!isMine && left <= 0);
        button.setAttribute("aria-pressed", isMine && mine[quiz.id] === way);
      }
    }
  }

  listGroups() {
    this.rows = this.groups.map(({ group, quizzes }) => {
      const detail = `${quizzes.length} quiz${quizzes.length === 1 ? "" : "zes"}`;
      const node = el("button", { type: "button", className: "choice", onclick: () => this.send("veto", { group }) },
        el("strong", { textContent: groupName(group) }), el("span", { className: "quiet" }));
      return { node, group, detail };
    });
    $("tournament-choices").replaceChildren(...this.rows.map(({ node }) => node));
  }

  listQuizzes(vetoed) {
    this.rows = [];
    $("tournament-choices").replaceChildren(...this.groups.filter(({ group }) => !vetoed.some((veto) => sameGroup(veto, group))).map(({ group, quizzes }) =>
      el("details", { className: "card" }, el("summary", { className: "option", textContent: groupName(group) }), ...quizzes.map((quiz) => this.quizRow(quiz, group)))));
    $("tournament-find").value = "";
  }

  /** Each can be played two ways, with a button for either. */
  quizRow(quiz, group) {
    const button = (textContent, way) => ({ way, button: el("button", { type: "button", textContent, ariaLabel: `${textContent}: ${quiz.title}`, onclick: () => this.send("pick", { id: quiz.id, way }) }) });
    const buttons = quiz.targets.length ? [button(`Name ${quiz.targets[0]}`, "usual"), button("Hot potato", "potato")] : [button("Pick", "usual"), button("First to it", "firstToIt")];
    const node = el("div", { className: "option pick" }, el("span", { className: "label", textContent: quiz.title }), el("span", { className: "choices" }, ...buttons.map(({ button }) => button)));
    this.rows.push({ node, quiz, buttons, words: `${quiz.title} ${groupName(group)}`.toLowerCase() });
    return node;
  }

  /** Searching opens every category with a match, and clearing it shuts them again. */
  filter() {
    const words = $("tournament-find").value.toLowerCase().split(/\s+/).filter(Boolean);
    for (const row of this.rows) row.node.hidden = !words.every((word) => row.words.includes(word));
    for (const section of $("tournament-choices").children) {
      section.hidden = !section.querySelector(".pick:not([hidden])");
      section.open = words.length > 0;
    }
  }
}
